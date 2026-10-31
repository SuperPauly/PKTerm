#!/usr/bin/env python3
"""
convert_phonon.py

Converts Gradium Phonon-40M Text-to-Speech + Mimi Neural Audio Codec Decoder
into a single, self-contained, multi-signature, Int8-quantized LiteRT (.tflite) model
optimized for streaming on-device inference on Android ARM64 (XNNPACK).

Signatures:
  1. prefill:
     Inputs:
       prompt_ids: int32[1, 192]
       prompt_len: int32[1]
       voice_latents: float32[1, 125, 512]
     Outputs:
       first_latent_32d: float32[1, 1, 32]
       first_eos_logit: float32[1, 1]
       out_kv_cache: float32[18, 1, 8, 512, 64]
       next_pos: int32[1]

  2. decode_step:
     Inputs:
       prev_latent_32d: float32[1, 1, 32]
       seq_pos: int32[1]
       in_kv_cache: float32[18, 1, 8, 512, 64]
       noise: float32[1, 32]
     Outputs:
       next_latent_32d: float32[1, 1, 32]
       eos_logit: float32[1, 1]
       out_kv_cache: float32[18, 1, 8, 512, 64]
       next_pos: int32[1]

  3. mimi_decode:
     Inputs:
       latent_32d: float32[1, 1, 32]
     Outputs:
       pcm_1920: float32[1, 1920]
"""

import os
import sys
import math
import logging
import torch
import torch.nn as nn
from transformers import AutoModelForTextToWaveform, PocketTTSProcessor
import transformers.models.pocket_tts_audio_tokenizer.modeling_pocket_tts_audio_tokenizer as m_tok
from transformers.models.gradium_phonon_tts.modeling_gradium_phonon_tts import apply_rotary_pos_emb
import litert_torch
import litert_torch.odml_torch.lowerings._convolution as conv_module
from jax._src.lib.mlir.dialects import hlo as stablehlo
from jax._src.lib.mlir import ir
import ai_edge_quantizer as aeq

logging.basicConfig(level=logging.INFO, format="%(asctime)s [%(levelname)s] %(message)s")

MAX_SEQ_LEN = 512
MAX_PROMPT_LEN = 192

# ==============================================================================
# Patch 1: Fix grouped ConvTranspose1d lowering in litert_torch StableHLO builder
# ==============================================================================
orig_build_transpose_conv = conv_module.build_transpose_conv

def patched_build_transpose_conv(
    lctx,
    output_type: ir.RankedTensorType,
    lhs: ir.Value,
    rhs: ir.Value,
    stride: list[int],
    padding: list[int],
    dilation: list[int],
    output_padding: list[int],
    groups: int,
):
    del lctx, output_padding
    lhs_type: ir.RankedTensorType = lhs.type
    num_spatial_dims = len(lhs_type.shape) - 2
    rhs = stablehlo.reverse(rhs, list(range(2, 2 + num_spatial_dims)))

    kernel_size = rhs.type.shape
    adjusted_padding = [
        dilation[dim] * (kernel_size[dim + 2] - 1) - padding[dim]
        for dim in range(num_spatial_dims)
    ]
    spatial_dimensions = list(range(2, 2 + num_spatial_dims))

    if groups > 1:
        # Depthwise transpose conv
        k_in, k_out = 1, 0
    else:
        k_in, k_out = 0, 1

    dim_numbers = stablehlo.ConvDimensionNumbers.get(
        input_batch_dimension=0,
        input_feature_dimension=1,
        input_spatial_dimensions=spatial_dimensions,
        kernel_input_feature_dimension=k_in,
        kernel_output_feature_dimension=k_out,
        kernel_spatial_dimensions=spatial_dimensions,
        output_batch_dimension=0,
        output_feature_dimension=1,
        output_spatial_dimensions=spatial_dimensions,
    )

    return stablehlo.convolution(
        result=output_type,
        lhs=lhs,
        rhs=rhs,
        dimension_numbers=dim_numbers,
        feature_group_count=groups,
        batch_group_count=1,
        padding=conv_module.make_padding(adjusted_padding),
        lhs_dilation=stride,
        rhs_dilation=dilation,
    )

conv_module.build_transpose_conv = patched_build_transpose_conv


# ==============================================================================
# Export Wrappers
# ==============================================================================
class PhononPrefill(nn.Module):
    def __init__(self, model):
        super().__init__()
        self.model = model.model
        self.flow_head = model.flow_head
        self.eos_head = model.eos_head
        self.register_buffer("latent_mean", model.latent_mean)
        self.register_buffer("latent_std", model.latent_std)
        self.num_layers = len(self.model.layers)

    def forward(self, prompt_ids, prompt_len, voice_latents):
        # prompt_ids: [1, 192], prompt_len: [1], voice_latents: [1, 125, 512]
        embeds = self.model.embed_tokens(prompt_ids)
        voice_proj = self.model.audio_prompt_proj(voice_latents)
        embeds = torch.cat([voice_proj, embeds[:, 125:, :]], dim=1)
        bos_embed = self.model.embed_audio_latents(self.model.bos_latent).view(1, 1, 512)
        idx_bos = (prompt_len - 1).view(1, 1, 1).expand(1, 1, 512)
        embeds = torch.scatter(embeds, 1, idx_bos, bos_embed)

        pos_ids = torch.arange(MAX_PROMPT_LEN, device=embeds.device).view(1, MAX_PROMPT_LEN)
        cos, sin = self.model.rotary_emb(embeds, position_ids=pos_ids)

        q_pos = torch.arange(MAX_PROMPT_LEN, device=embeds.device).view(MAX_PROMPT_LEN, 1)
        k_pos = torch.arange(MAX_PROMPT_LEN, device=embeds.device).view(1, MAX_PROMPT_LEN)
        causal = (k_pos <= q_pos) & (k_pos < prompt_len) & (q_pos < prompt_len)
        mask = torch.where(causal, 0.0, -10000.0).view(1, 1, MAX_PROMPT_LEN, MAX_PROMPT_LEN)

        h = embeds
        k_caches = []
        v_caches = []

        for layer in self.model.layers:
            residual = h
            h_norm = layer.input_layernorm(h)
            q = layer.self_attn.q_proj(h_norm).view(1, MAX_PROMPT_LEN, 8, 64).transpose(1, 2)
            k = layer.self_attn.k_proj(h_norm).view(1, MAX_PROMPT_LEN, 8, 64).transpose(1, 2)
            v = layer.self_attn.v_proj(h_norm).view(1, MAX_PROMPT_LEN, 8, 64).transpose(1, 2)
            q, k = apply_rotary_pos_emb(q, k, cos, sin)

            k_pad = torch.zeros(1, 8, MAX_SEQ_LEN - MAX_PROMPT_LEN, 64, device=embeds.device)
            v_pad = torch.zeros(1, 8, MAX_SEQ_LEN - MAX_PROMPT_LEN, 64, device=embeds.device)
            k_full = torch.cat([k, k_pad], dim=2)
            v_full = torch.cat([v, v_pad], dim=2)
            k_caches.append(k_full)
            v_caches.append(v_full)

            scores = torch.matmul(q, k.transpose(-1, -2)) / 8.0
            scores = scores + mask
            attn_weights = torch.softmax(scores, dim=-1)
            attn_out = torch.matmul(attn_weights, v).transpose(1, 2).reshape(1, MAX_PROMPT_LEN, 512)
            out = layer.self_attn.o_proj(attn_out)
            h = residual + out
            h = h + layer.mlp(layer.post_attention_layernorm(h))

        h = self.model.norm(h)
        cond_idx = (prompt_len - 1).view(1, 1, 1).expand(1, 1, 512)
        condition = torch.gather(h, 1, cond_idx)

        noise = torch.zeros(1, 32, device=embeds.device)
        times = [torch.zeros(1, 1, device=embeds.device), torch.ones(1, 1, device=embeds.device)]
        velocity = self.flow_head(noise, condition.squeeze(1), times=times)
        sample = noise + velocity
        denorm = sample * self.latent_std + self.latent_mean
        eos_logit = self.eos_head(condition) - 4.0

        kv_cache = torch.stack(k_caches + v_caches, dim=0)
        return denorm.view(1, 1, 32), eos_logit.view(1, 1), kv_cache, prompt_len


class PhononDecodeStep(nn.Module):
    def __init__(self, model):
        super().__init__()
        self.model = model.model
        self.flow_head = model.flow_head
        self.eos_head = model.eos_head
        self.register_buffer("latent_mean", model.latent_mean)
        self.register_buffer("latent_std", model.latent_std)
        self.num_layers = len(self.model.layers)

    def forward(self, prev_latent_32d, seq_pos, in_kv_cache, noise):
        # 1. Normalize latent
        norm_latent = (prev_latent_32d - self.latent_mean) / self.latent_std
        # 2. Embed
        embeds = self.model.embed_audio_latents(norm_latent)

        # 3. RoPE
        pos_id = seq_pos.view(1, 1)
        cos, sin = self.model.rotary_emb(embeds, position_ids=pos_id)

        # 4. Causal mask
        k_pos = torch.arange(MAX_SEQ_LEN, device=embeds.device).view(1, 1, 1, MAX_SEQ_LEN)
        mask = torch.where(k_pos <= seq_pos.view(1, 1, 1, 1), 0.0, -10000.0)

        # 5. Scatter index
        idx = seq_pos.view(1, 1, 1, 1).expand(1, 8, 1, 64)

        k_caches = []
        v_caches = []
        h = embeds

        for i, layer in enumerate(self.model.layers):
            k_cur = in_kv_cache[i]
            v_cur = in_kv_cache[i + self.num_layers]

            residual = h
            h_norm = layer.input_layernorm(h)
            q = layer.self_attn.q_proj(h_norm).view(1, 1, 8, 64).transpose(1, 2)
            k_new = layer.self_attn.k_proj(h_norm).view(1, 1, 8, 64).transpose(1, 2)
            v_new = layer.self_attn.v_proj(h_norm).view(1, 1, 8, 64).transpose(1, 2)
            q, k_new = apply_rotary_pos_emb(q, k_new, cos, sin)

            k_updated = torch.scatter(k_cur, 2, idx, k_new)
            v_updated = torch.scatter(v_cur, 2, idx, v_new)
            k_caches.append(k_updated)
            v_caches.append(v_updated)

            scores = torch.matmul(q, k_updated.transpose(-1, -2)) / 8.0
            scores = scores + mask
            attn_weights = torch.softmax(scores, dim=-1)
            attn_out = torch.matmul(attn_weights, v_updated).transpose(1, 2).reshape(1, 1, 512)
            out = layer.self_attn.o_proj(attn_out)
            h = residual + out
            h = h + layer.mlp(layer.post_attention_layernorm(h))

        h = self.model.norm(h)
        condition = h

        times = [torch.zeros(1, 1, device=embeds.device), torch.ones(1, 1, device=embeds.device)]
        velocity = self.flow_head(noise, condition.squeeze(1), times=times)
        sample = noise + velocity
        denorm = sample * self.latent_std + self.latent_mean
        eos_logit = self.eos_head(condition) - 4.0

        out_kv_cache = torch.stack(k_caches + v_caches, dim=0)
        next_pos = seq_pos + 1
        return denorm.view(1, 1, 32), eos_logit.view(1, 1), out_kv_cache, next_pos


class PhononMimiDecode(nn.Module):
    def __init__(self, tok):
        super().__init__()
        self.tok = tok

    def forward(self, latent_32d):
        # latent_32d: [1, 1, 32]
        audio = self.tok.decode(latent_32d).audio_values # [1, 1, 1920]
        return audio.squeeze(1) # [1, 1920]


def patch_audio_tokenizer(tok):
    """Replaces non-persistent buffer tensors in Conv1d with Python ints for MLIR tracing."""
    for mod in tok.modules():
        if isinstance(mod, m_tok.PocketTTSAudioTokenizerConv1d):
            for buf in ["stride", "kernel_size", "padding_total", "padding_right", "padding_left"]:
                if buf in mod._buffers:
                    val = int(mod._buffers[buf].item())
                    del mod._buffers[buf]
                    setattr(mod, buf, val)

    def _get_extra_padding_for_conv1d(self, hidden_states):
        length = int(hidden_states.shape[-1])
        n_frames = (length - self.kernel_size + self.padding_total) // self.stride + 1
        ideal_length = (n_frames - 1) * self.stride + self.kernel_size - self.padding_total
        return int(ideal_length - length)

    m_tok.PocketTTSAudioTokenizerConv1d._get_extra_padding_for_conv1d = _get_extra_padding_for_conv1d


def main():
    model_dir = "./repos/phonon"
    dist_dir = "./dist_android_litert"
    os.makedirs(dist_dir, exist_ok=True)
    unquant_path = os.path.join(dist_dir, "phonon_40m_en_unquant.tflite")
    final_path = os.path.join(dist_dir, "phonon_40m_en_int8.tflite")

    logging.info("Loading PyTorch model and tokenizer...")
    model = AutoModelForTextToWaveform.from_pretrained(model_dir).float().eval()
    processor = PocketTTSProcessor.from_pretrained(model_dir)
    tok = processor.audio_tokenizer.float().eval()

    logging.info("Patching audio tokenizer Conv1d layers...")
    patch_audio_tokenizer(tok)

    prefill_mod = PhononPrefill(model).eval()
    decode_mod = PhononDecodeStep(model).eval()
    mimi_mod = PhononMimiDecode(tok).eval()

    # Sample arguments for tracing
    sample_p_ids = torch.zeros((1, MAX_PROMPT_LEN), dtype=torch.int32)
    sample_p_len = torch.tensor([148], dtype=torch.int32)
    sample_voice = torch.zeros((1, 125, 512), dtype=torch.float32)

    sample_latent = torch.zeros((1, 1, 32), dtype=torch.float32)
    sample_pos = torch.tensor([148], dtype=torch.int32)
    sample_kv = torch.zeros((18, 1, 8, MAX_SEQ_LEN, 64), dtype=torch.float32)
    sample_noise = torch.zeros((1, 32), dtype=torch.float32)

    logging.info("Initiating LiteRT multi-signature compilation...")
    conv = (
        litert_torch.signature("prefill", prefill_mod, (sample_p_ids, sample_p_len, sample_voice))
        .signature("decode_step", decode_mod, (sample_latent, sample_pos, sample_kv, sample_noise))
        .signature("mimi_decode", mimi_mod, (sample_latent,))
    )

    logging.info("Converting multi-signature model to TFLite flatbuffer...")
    edge_model = conv.convert()
    edge_model.export(unquant_path)
    logging.info(f"Exported unquantized model: {unquant_path} ({os.path.getsize(unquant_path) / 1024 / 1024:.2f} MB)")

    logging.info("Applying XNNPACK-compatible symmetric Int8 quantization via ai-edge-quantizer...")
    qt = aeq.Quantizer(unquant_path)
    qt.add_dynamic_config(".*", aeq.qtyping.TFLOperationName.ALL_SUPPORTED, 8)
    res = qt.quantize()

    with open(final_path, "wb") as f:
        f.write(res.quantized_model)

    if os.path.exists(final_path):
        size_mb = os.path.getsize(final_path) / 1024 / 1024
        logging.info(f"SUCCESS: Created {final_path} ({size_mb:.2f} MB)")
        # Clean up temporary unquantized model
        if os.path.exists(unquant_path):
            os.remove(unquant_path)
    else:
        logging.error("Quantization failed to produce output file!")
        sys.exit(1)


if __name__ == "__main__":
    main()
