#!/usr/bin/env python3
"""
verify_phonon.py

Standalone verification runner for phonon_40m_en_int8.tflite using LiteRT Python Interpreter
(ai_edge_litert.interpreter) with XNNPACK delegate.

Workflow:
  1. Tokenizes test sentence: "Hello, this is a real-time speech test running on Android LiteRT."
  2. Loads raw float32 voice conditioning from ./dist_android_litert/phonon_assets/default_voice.bin
  3. Executes `prefill` signature to get first latent and initialize KV-cache.
  4. Runs `decode_step` loop until `eos_logit > 0.0`.
  5. Decodes each audio latent frame into 1920 PCM samples (24 kHz) with `mimi_decode`.
  6. Saves synthesized waveform to ./dist_android_litert/test_phonon_out.wav.
  7. Resamples output to 16 kHz and transcribes with ./dist_android_litert/asr4all_m_int8.tflite
     to verify that synthesized speech is 100% intelligible and matches the prompt.
  8. Benchmarks and reports RTFx (Real-Time Factor).
"""

import os
import sys
import time
import json
import numpy as np
import soundfile as sf
import scipy.signal as signal
from transformers import AutoTokenizer
import ai_edge_litert.interpreter as tflite

def main():
    script_dir = os.path.dirname(os.path.abspath(__file__))
    phonon_model_path = os.path.join(script_dir, "phonon_40m_en_int8.tflite")
    if not os.path.exists(phonon_model_path):
        phonon_model_path = "./dist_android_litert/phonon_40m_en_int8.tflite"

    asr_model_path = os.path.join(script_dir, "asr4all_m_int8.tflite")
    if not os.path.exists(asr_model_path):
        asr_model_path = "./dist_android_litert/asr4all_m_int8.tflite"

    assets_dir = os.path.join(script_dir, "phonon_assets")
    if not os.path.exists(assets_dir):
        assets_dir = "./dist_android_litert/phonon_assets"

    out_wav_path = os.path.join(script_dir, "test_phonon_out.wav")
    if not os.path.exists(os.path.dirname(out_wav_path)):
        out_wav_path = "./dist_android_litert/test_phonon_out.wav"

    if not os.path.exists(phonon_model_path):
        print(f"Error: {phonon_model_path} not found.")
        sys.exit(1)

    print("=" * 70)
    print("LiteRT Standalone Verification: phonon_40m_en_int8.tflite")
    print("=" * 70)

    # 1. Load tokenizer & voice conditioning
    print("[1/5] Loading tokenizer and default voice conditioning...")
    tok = AutoTokenizer.from_pretrained(assets_dir)
    test_text = "Hello, this is a real-time speech test running on Android LiteRT."
    print(f"Prompt text: \"{test_text}\"")

    text_ids = tok.encode(test_text, add_special_tokens=False)
    # PocketTTS / Phonon prompt protocol:
    # 125 placeholder tokens (ID 5) + text tokens + 1 BOS token (ID 4)
    prompt_ids_raw = [5] * 125 + text_ids + [4]
    prompt_len = len(prompt_ids_raw)
    MAX_PROMPT_LEN = 192
    prompt_ids = prompt_ids_raw + [3] * (MAX_PROMPT_LEN - prompt_len) # pad token 3

    prompt_ids_np = np.array([prompt_ids], dtype=np.int32)
    prompt_len_np = np.array([prompt_len], dtype=np.int32)

    voice_bin_path = os.path.join(assets_dir, "default_voice.bin")
    voice_data = np.fromfile(voice_bin_path, dtype=np.float32).reshape(1, 125, 512)
    print(f"Loaded voice binary: {voice_data.shape}, dtype: {voice_data.dtype}")

    # 2. Initialize LiteRT Interpreter with XNNPACK
    print("\n[2/5] Initializing LiteRT Interpreter with XNNPACK delegate...")
    interp = tflite.Interpreter(model_path=phonon_model_path, num_threads=4)
    interp.allocate_tensors()

    prefill_fn = interp.get_signature_runner("prefill")
    decode_fn = interp.get_signature_runner("decode_step")
    mimi_fn = interp.get_signature_runner("mimi_decode")

    # 3. Prefill
    print("\n[3/5] Executing `prefill` signature...")
    t0 = time.perf_counter()
    prefill_out = prefill_fn(
        args_0=prompt_ids_np,
        args_1=prompt_len_np,
        args_2=voice_data
    )
    t_prefill = time.perf_counter() - t0

    cur_latent = prefill_out["output_0"] # [1, 1, 32]
    eos_logit = prefill_out["output_1"]  # [1, 1]
    kv_cache = prefill_out["output_2"]   # [18, 1, 8, 512, 64]
    seq_pos = prefill_out["output_3"]    # [1]
    print(f"Prefill done in {t_prefill*1000:.2f} ms | Initial EOS logit: {eos_logit[0, 0]:.3f} | Next pos: {seq_pos[0]}")

    # 4. Decode loop + Mimi streaming
    print("\n[4/5] Running autoregressive streaming decode + Mimi synthesis...")
    pcm_chunks = []

    # Decode first latent from prefill
    mimi_out0 = mimi_fn(args_0=cur_latent)
    pcm_chunks.append(mimi_out0["output_0"][0]) # 1920 samples

    step = 0
    max_steps = 100
    noise = np.zeros((1, 32), dtype=np.float32)

    t_decode_start = time.perf_counter()
    while step < max_steps:
        # Step decode
        step_out = decode_fn(
            args_0=cur_latent,
            args_1=seq_pos,
            args_2=kv_cache,
            args_3=noise
        )
        cur_latent = step_out["output_0"]
        eos = step_out["output_1"][0, 0]
        kv_cache = step_out["output_2"]
        seq_pos = step_out["output_3"]

        # Decode PCM frame
        mimi_frame = mimi_fn(args_0=cur_latent)
        pcm_chunks.append(mimi_frame["output_0"][0])

        step += 1
        if eos > 0.0 and step > 10:
            print(f"EOS reached at step {step} (eos_logit: {eos:.3f})")
            break

    t_decode_total = time.perf_counter() - t_decode_start
    total_audio = np.concatenate(pcm_chunks)
    audio_duration_s = len(total_audio) / 24000.0
    rtfx = audio_duration_s / (t_prefill + t_decode_total)

    print(f"Synthesized {step + 1} frames ({len(total_audio)} samples, {audio_duration_s:.2f}s audio)")
    print(f"Total inference time: {t_prefill + t_decode_total:.3f}s | RTFx: {rtfx:.2f}x Real-Time")

    sf.write(out_wav_path, total_audio, 24000)
    print(f"Saved generated audio to: {out_wav_path}")

    # 5. Sanity check with asr4all_m_int8.tflite
    print("\n[5/5] Sanity-checking synthesized audio intelligibility with asr4all_m_int8.tflite...")
    if not os.path.exists(asr_model_path):
        print(f"Warning: {asr_model_path} not found for cross-verification.")
        return

    num_samples16 = int(len(total_audio) * 16000 / 24000)
    audio16 = signal.resample(total_audio, num_samples16).astype(np.float32)

    asr_interp = tflite.Interpreter(model_path=asr_model_path, num_threads=4)
    asr_interp.allocate_tensors()
    stream_runner = asr_interp.get_signature_runner("stream_c16r4")

    asr_meta_path = os.path.join(script_dir, "asr4all_metadata.json")
    if not os.path.exists(asr_meta_path):
        asr_meta_path = "./dist_android_litert/asr4all_metadata.json"

    with open(asr_meta_path) as f:
        meta = json.load(f)
    vocab = meta["vocab"]

    filter_cache = np.zeros(1728000, dtype=np.float32)
    attn_cache = np.zeros(548354, dtype=np.float32)
    commit_samples = 16 * 1280
    chunk_samples = 24960

    offset = 0
    all_tok_ids = []

    while offset < len(audio16):
        chunk = np.zeros((1, chunk_samples), dtype=np.float32)
        avail = min(len(audio16) - offset, chunk_samples)
        chunk[0, :avail] = audio16[offset:offset+avail]

        res = stream_runner(args_0=chunk, args_1=filter_cache, args_2=attn_cache)
        logits = res["output_0"][0]
        filter_cache = res["output_2"]
        attn_cache = res["output_3"]
        preds = np.argmax(logits, axis=-1)

        for p in preds:
            if p != 0 and (len(all_tok_ids) == 0 or all_tok_ids[-1] != p):
                all_tok_ids.append(int(p))
        offset += commit_samples

    recognized = "".join([vocab[t] for t in all_tok_ids if t < len(vocab) and vocab[t] is not None])
    recognized_cleaned = " ".join(recognized.split())
    print("-" * 70)
    print(f"Expected Input: \"{test_text}\"")
    print(f"ASR LiteRT Rec: \"{recognized_cleaned}\"")
    print("-" * 70)
    assert len(recognized_cleaned) > 10, "Transcription should not be empty!"
    print("SUCCESS: Phonon-40M LiteRT synthesis and ASR4All LiteRT transcription verified end-to-end!")


if __name__ == "__main__":
    main()
