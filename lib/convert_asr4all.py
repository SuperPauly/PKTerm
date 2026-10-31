#!/usr/bin/env python3
"""
convert_asr4all.py
End-to-end reproducible export script to compile futo-org/asr4all-m into
a standalone Int8 multi-signature LiteRT (.tflite) model optimized for Android ARM64 XNNPACK.
"""

import os
import sys
import copy
import math
import numpy as np
import torch
import torch.nn as nn
import torch.nn.functional as F
import onnx
from onnx import helper, numpy_helper

import litert_torch
import ai_edge_quantizer as aeq
from ai_edge_quantizer.utils import tfl_flatbuffer_utils as fbu

sys.path.insert(0, './repos/asr4all')
from modeling_asr4all import Asr4AllForCTC, StreamingEncoder, ConvSTFTLogMel, silence_gate, fold_bn


class VadDftWrapper(nn.Module):
    """ARM64 NEON in-graph DFT Voice Activity Detector (vad_dft)."""
    def __init__(self, vad_core, spec, mel_fb):
        super().__init__()
        self.vad_core = vad_core
        self.spec = spec
        self.pad = spec.n_fft // 2
        lpad = (spec.n_fft - spec.win) // 2
        win = torch.hann_window(spec.win, periodic=True)
        win_full = F.pad(win, (lpad, spec.n_fft - spec.win - lpad))
        n = torch.arange(spec.n_fft)
        k = torch.arange(spec.n_fft // 2 + 1)
        ang = 2 * math.pi * k[:, None] * n[None, :] / spec.n_fft
        dft_weight = torch.cat([torch.cos(ang) * win_full, -torch.sin(ang) * win_full], 0)[:, lpad:lpad+spec.win].float()
        self.register_buffer('dft_weight', dft_weight)
        self.register_buffer('mel_fb', mel_fb.float())
        self.lpad = lpad
        self.win = spec.win
        self.hop = spec.hop
        self.nf = spec.n_fft // 2 + 1

    def forward(self, vad_pcm: torch.Tensor) -> torch.Tensor:
        # vad_pcm: [1, 16000]
        xp = F.pad(vad_pcm, (self.pad, self.pad), mode='reflect')
        T = 101  # 16000 // 160 + 1
        need = (T - 1) * self.hop + self.win
        x_slice = xp[:, self.lpad : self.lpad + need]
        fr = x_slice.unfold(1, self.win, self.hop)  # [1, 101, 400]
        c = torch.matmul(fr, self.dft_weight.t())  # [1, 101, 514]
        power = c[:, :, :self.nf] ** 2 + c[:, :, self.nf:] ** 2
        mel = torch.matmul(power, self.mel_fb)
        logmel = torch.log10(torch.clamp(mel, min=1e-10)).transpose(1, 2)
        w = logmel.unfold(2, 20, 4)
        w = w.permute(0, 2, 1, 3).reshape(21, 80, 20)
        lv = w.mean(dim=(-2, -1))
        mu = w.mean(-1, keepdim=True)
        w = (w - mu) / (w.std(-1, keepdim=True) + 1e-5)
        logits = self.vad_core(w)
        probs = torch.sigmoid(silence_gate(logits, lv)).unsqueeze(0)
        return probs


class StreamWrapper(nn.Module):
    """Streaming acoustic trunk wrapper for commit_chunk C and right_ctx R."""
    def __init__(self, conv_stft, st):
        super().__init__()
        self.conv_stft = conv_stft
        self.st = st

    def forward(self, pcm: torch.Tensor, filter_cache: torch.Tensor, attn_cache: torch.Tensor):
        feat, _ = self.conv_stft(pcm)
        filter_state, attn_state = self.st.unpack_state(filter_cache, attn_cache)
        log_probs, new_filt, new_attn, hidden = self.st(
            feat, filter_state, attn_state, return_hidden=True
        )
        new_filt_c, new_attn_c = self.st.pack_state(new_filt, new_attn)
        return log_probs, hidden, new_filt_c, new_attn_c


def decompose_onnx_splits(onnx_path, out_path):
    """Replace problematic custom Split nodes with standard Slice nodes."""
    m = onnx.load(onnx_path, load_external_data=True)
    graph = m.graph
    new_nodes = []
    for node in graph.node:
        if node.op_type == 'Split' and len(node.output) == 2 and node.name.startswith('node_Split_'):
            in_name = node.input[0]
            out0, out1 = node.output[0], node.output[1]
            axis = 1
            for a in node.attribute:
                if a.name == 'axis':
                    axis = a.i
            c_s0 = numpy_helper.from_array(np.array([0], dtype=np.int64), name=f'{node.name}_s0')
            c_e0 = numpy_helper.from_array(np.array([256], dtype=np.int64), name=f'{node.name}_e0')
            c_a0 = numpy_helper.from_array(np.array([axis], dtype=np.int64), name=f'{node.name}_ax0')
            graph.initializer.extend([c_s0, c_e0, c_a0])
            slice0 = helper.make_node('Slice', [in_name, c_s0.name, c_e0.name, c_a0.name], [out0], name=f'{node.name}_sl0')

            c_s1 = numpy_helper.from_array(np.array([256], dtype=np.int64), name=f'{node.name}_s1')
            c_e1 = numpy_helper.from_array(np.array([512], dtype=np.int64), name=f'{node.name}_e1')
            c_a1 = numpy_helper.from_array(np.array([axis], dtype=np.int64), name=f'{node.name}_ax1')
            graph.initializer.extend([c_s1, c_e1, c_a1])
            slice1 = helper.make_node('Slice', [in_name, c_s1.name, c_e1.name, c_a1.name], [out1], name=f'{node.name}_sl1')
            new_nodes.extend([slice0, slice1])
        else:
            new_nodes.append(node)
    graph.ClearField('node')
    graph.node.extend(new_nodes)
    onnx.save(m, out_path)


def merge_models(base_model, donor_model, sig_key, prefix=''):
    opcode_map = {}
    for i, op_b in enumerate(donor_model.operatorCodes):
        match = None
        for j, op_a in enumerate(base_model.operatorCodes):
            if (op_a.deprecatedBuiltinCode == op_b.deprecatedBuiltinCode and
                op_a.customCode == op_b.customCode and
                op_a.version == op_b.version and
                op_a.builtinCode == op_b.builtinCode):
                match = j
                break
        if match is not None:
            opcode_map[i] = match
        else:
            new_idx = len(base_model.operatorCodes)
            base_model.operatorCodes.append(copy.deepcopy(op_b))
            opcode_map[i] = new_idx

    buffer_map = {0: 0}
    for b_idx in range(1, len(donor_model.buffers)):
        new_b_idx = len(base_model.buffers)
        base_model.buffers.append(copy.deepcopy(donor_model.buffers[b_idx]))
        buffer_map[b_idx] = new_b_idx

    sg = copy.deepcopy(donor_model.subgraphs[0])
    for op in sg.operators:
        op.opcodeIndex = opcode_map[op.opcodeIndex]
    for tensor in sg.tensors:
        tensor.buffer = buffer_map[tensor.buffer]
        if prefix and tensor.name:
            tensor.name = prefix.encode('utf-8') + tensor.name

    new_sg_idx = len(base_model.subgraphs)
    base_model.subgraphs.append(sg)

    sig = copy.deepcopy(donor_model.signatureDefs[0])
    sig.subgraphIndex = new_sg_idx
    sig.signatureKey = sig_key.encode('utf-8')
    if prefix:
        for inp in sig.inputs:
            inp.name = prefix.encode('utf-8') + inp.name
        for out in sig.outputs:
            out.name = prefix.encode('utf-8') + out.name
    base_model.signatureDefs.append(sig)


def main():
    print("Loading PyTorch asr4all model...")
    model = Asr4AllForCTC.from_pretrained('./repos/asr4all').eval()
    vad_core = fold_bn(model.vad_model).eval()
    conv_stft = ConvSTFTLogMel().eval()
    spec = conv_stft.spec

    vad_mod = VadDftWrapper(vad_core, spec, conv_stft.mel_fb).eval()
    st16 = StreamingEncoder(model, commit_chunk=16, right_ctx=4).eval()
    m16 = StreamWrapper(conv_stft, st16).eval()

    st256 = StreamingEncoder(model, commit_chunk=256, right_ctx=32).eval()
    m256 = StreamWrapper(conv_stft, st256).eval()

    pcm_vad = torch.randn(1, 16000)
    pcm16 = torch.randn(1, 24960)
    pcm256 = torch.randn(1, 268160)
    fc = torch.zeros(1728000)
    ac = torch.zeros(548354)

    os.makedirs('/tmp/asr4all_build', exist_ok=True)
    os.makedirs('./dist_android_litert', exist_ok=True)

    print("Step 1: Exporting PyTorch signatures (vad_dft, stream_c16r4, stream_c256r32)...")
    base_tflite_path = '/tmp/asr4all_build/stt_base.tflite'
    edge_model = (
        litert_torch.signature('vad_dft', vad_mod, (pcm_vad,))
        .signature('stream_c16r4', m16, (pcm16, fc, ac))
        .signature('stream_c256r32', m256, (pcm256, fc, ac))
        .convert()
    )
    edge_model.export(base_tflite_path)

    print("Step 2: Decomposing ONNX Split nodes for pcec and pcec_flush...")
    decompose_onnx_splits('./repos/asr4all/onnx/pcec_c16.onnx', '/tmp/asr4all_build/pcec_c16_dec.onnx')
    decompose_onnx_splits('./repos/asr4all/onnx/pcec_c16_flush.onnx', '/tmp/asr4all_build/pcec_c16_flush_dec.onnx')

    print("Step 3: Converting pcec and pcec_flush to standard TFLite flatbuffers...")
    import subprocess
    subprocess.run([
        sys.executable, '-m', 'onnx2tf',
        '-i', '/tmp/asr4all_build/pcec_c16_dec.onnx',
        '-o', '/tmp/asr4all_build/pcec_clean'
    ], check=True)
    subprocess.run([
        sys.executable, '-m', 'onnx2tf',
        '-i', '/tmp/asr4all_build/pcec_c16_flush_dec.onnx',
        '-o', '/tmp/asr4all_build/pcec_flush_clean'
    ], check=True)

    print("Step 4: Merging all 5 signatures into a unified ModelT...")
    m_base = fbu.read_model(base_tflite_path)
    m_pcec = fbu.read_model('/tmp/asr4all_build/pcec_clean/pcec_c16_dec_float32.tflite')
    m_flush = fbu.read_model('/tmp/asr4all_build/pcec_flush_clean/pcec_c16_flush_dec_float32.tflite')

    merge_models(m_base, m_pcec, 'pcec')
    merge_models(m_base, m_flush, 'pcec_flush', prefix='flush_')

    merged_f32_path = '/tmp/asr4all_build/asr4all_5sig_f32.tflite'
    fbu.write_model(m_base, merged_f32_path)

    print("Step 5: Applying symmetric Int8 per-channel dynamic quantization...")
    qt = aeq.Quantizer(merged_f32_path)
    qt.add_dynamic_config('.*', aeq.qtyping.TFLOperationName.ALL_SUPPORTED, 8)
    res = qt.quantize()

    out_file = './dist_android_litert/asr4all_m_int8.tflite'
    with open(out_file, 'wb') as f:
        f.write(res.quantized_model)

    print(f"Complete! Standalone Int8 STT model saved to {out_file} ({os.path.getsize(out_file)/(1024*1024):.2f} MB)")


if __name__ == '__main__':
    main()
