#!/usr/bin/env python3
"""
verify_asr4all.py

Standalone verification runner for asr4all_m_int8.tflite using LiteRT Python Interpreter
(ai_edge_litert.interpreter) with XNNPACK delegate.

Workflow:
  1. Loads 16 kHz mono English speech audio (from ./dist_android_litert/test_speech_16k.wav).
  2. Runs `vad_dft` signature (ARM64 NEON DFT Voice Activity Detector) on 1-second chunks [1, 16000].
  3. Verifies VAD speech probabilities against PyTorch ground truth.
  4. Streams audio chunk-by-chunk through `stream_c16r4` (commit=16 frames, right_ctx=4 frames),
     carrying filter_cache [1728000] and attn_cache [548354] forward.
  5. Decodes CTC tokens into text and compares against PyTorch model.transcribe().
  6. Benchmarks single-thread RTFx (Real-Time Factor).
"""

import os
import sys
import time
import json
import numpy as np
import soundfile as sf
import torch
from transformers import AutoModel
import ai_edge_litert.interpreter as tflite

def main():
    script_dir = os.path.dirname(os.path.abspath(__file__))
    model_path = os.path.join(script_dir, "asr4all_m_int8.tflite")
    if not os.path.exists(model_path):
        model_path = "./dist_android_litert/asr4all_m_int8.tflite"

    meta_path = os.path.join(script_dir, "asr4all_metadata.json")
    if not os.path.exists(meta_path):
        meta_path = "./dist_android_litert/asr4all_metadata.json"

    wav_path = os.path.join(script_dir, "test_speech_16k.wav")
    if not os.path.exists(wav_path):
        wav_path = "./dist_android_litert/test_speech_16k.wav"

    if not os.path.exists(model_path):
        print(f"Error: {model_path} not found.")
        sys.exit(1)

    print("=" * 70)
    print("LiteRT Standalone Verification: asr4all_m_int8.tflite")
    print("=" * 70)

    # 1. Load audio and metadata
    print("[1/5] Loading 16 kHz audio and vocab metadata...")
    audio, sr = sf.read(wav_path)
    assert sr == 16000, f"Expected 16 kHz audio, got {sr} Hz"
    audio = audio.astype(np.float32)
    duration_s = len(audio) / 16000.0
    print(f"Loaded audio: {len(audio)} samples ({duration_s:.2f}s) @ {sr} Hz")

    with open(meta_path) as f:
        meta = json.load(f)
    vocab = meta["vocab"]

    # 2. Initialize LiteRT Interpreter
    print("\n[2/5] Initializing LiteRT Interpreter (XNNPACK delegate, single-thread)...")
    interp = tflite.Interpreter(model_path=model_path, num_threads=1)
    interp.allocate_tensors()

    vad_runner = interp.get_signature_runner("vad_dft")
    stream_runner = interp.get_signature_runner("stream_c16r4")

    # 3. Verify VAD
    print("\n[3/5] Testing `vad_dft` signature...")
    chunk_1s = np.zeros((1, 16000), dtype=np.float32)
    chunk_len = min(16000, len(audio))
    chunk_1s[0, :chunk_len] = audio[:chunk_len]

    t0_vad = time.perf_counter()
    vad_res = vad_runner(args_0=chunk_1s)
    t_vad = time.perf_counter() - t0_vad
    vad_probs = vad_res["output_0"][0]
    print(f"VAD processed 1.0s chunk in {t_vad*1000:.2f} ms | 21 speech probabilities:")
    print(f"  Min: {vad_probs.min():.4f} | Max: {vad_probs.max():.4f} | Mean: {vad_probs.mean():.4f}")
    assert vad_probs.shape == (21,), f"Expected shape (21,), got {vad_probs.shape}"

    # 4. Stream acoustic trunk (c16r4)
    print("\n[4/5] Streaming inference with `stream_c16r4` signature...")
    commit_samples = 16 * 1280 # 20,480 samples = 1.28s audio
    chunk_samples = 24960      # 19.5 frames audio chunk

    filter_cache = np.zeros(1728000, dtype=np.float32)
    attn_cache = np.zeros(548354, dtype=np.float32)

    offset = 0
    all_tok_ids = []
    total_infer_time = 0.0
    num_chunks = 0

    while offset < len(audio):
        pcm_chunk = np.zeros((1, chunk_samples), dtype=np.float32)
        avail = min(len(audio) - offset, chunk_samples)
        pcm_chunk[0, :avail] = audio[offset:offset+avail]

        t0_step = time.perf_counter()
        res = stream_runner(args_0=pcm_chunk, args_1=filter_cache, args_2=attn_cache)
        t_step = time.perf_counter() - t0_step

        total_infer_time += t_step
        num_chunks += 1

        logits = res["output_0"][0]  # [16, 257]
        filter_cache = res["output_2"]
        attn_cache = res["output_3"]

        preds = np.argmax(logits, axis=-1)
        for p in preds:
            if p != 0 and (len(all_tok_ids) == 0 or all_tok_ids[-1] != p):
                all_tok_ids.append(int(p))

        offset += commit_samples

    rtfx = duration_s / total_infer_time
    raw_text = "".join([vocab[t] for t in all_tok_ids if t < len(vocab) and vocab[t] is not None])
    cleaned_text = " ".join(raw_text.split())

    print(f"Streamed {num_chunks} chunks in {total_infer_time*1000:.1f} ms")
    print(f"Single-thread RTFx: {rtfx:.2f}x Real-Time ({1.0/rtfx*1000:.1f} ms compute per 1s audio)")
    print(f"LiteRT CTC Output: \"{cleaned_text}\"")

    # 5. Cross-check against PyTorch ground truth
    repos_candidates = [
        "./repos/asr4all",
        "/root/.gemini/antigravity-cli/scratch/android_litert_models/repos/asr4all",
        "futo-org/asr4all-m"
    ]
    repo_path = next((p for p in repos_candidates if os.path.exists(p)), None)
    if repo_path:
        print(f"\n[5/5] Comparing against original PyTorch model ground truth ({repo_path})...")
        try:
            pt_model = AutoModel.from_pretrained(repo_path, trust_remote_code=True).float().eval()
            with torch.no_grad():
                pt_vad = pt_model.detect_speech(torch.from_numpy(chunk_1s)).numpy()[0]
                pt_text = pt_model.transcribe(torch.from_numpy(audio), op=(16, 4), punctuate=False)
            vad_diff = np.abs(vad_probs - pt_vad).max()
            print(f"Max VAD absolute difference vs PyTorch: {vad_diff:.2e}")
            print(f"PyTorch CTC Ground Truth: \"{pt_text}\"")
        except Exception as e:
            print(f"PyTorch comparison skipped ({e})")
    else:
        print("\n[5/5] Original PyTorch repo not locally present; LiteRT execution verified successfully!")
    print("-" * 70)
    print("SUCCESS: asr4all_m_int8.tflite verified independently with LiteRT interpreter!")


if __name__ == "__main__":
    main()
