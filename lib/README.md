# PKTerm On-Device Speech AI Library (`PKTerm/lib`)

Production-ready, Int8-quantized, multi-signature LiteRT (`.tflite`) neural speech models, standalone Android AAR library, pre-computed voice conditioning assets, reproducible conversion scripts, and verification test harnesses.

All models are completely self-contained, offline-capable, and optimized for ultra-fast streaming inference on ARM64 Android devices via LiteRT and XNNPACK.

---

## 1. Directory Contents & Artifact Inventory

```
PKTerm/lib/
├── asr4all_m_int8.tflite        # Speech-to-Text Multi-Sig LiteRT Model (61.58 MB)
├── phonon_40m_en_int8.tflite     # Text-to-Speech Multi-Sig LiteRT Model (51.91 MB)
├── speech-debug.aar              # Pre-compiled standalone Android Library AAR (100.95 MB)
├── asr4all_metadata.json         # BPE-256 vocabulary, PCEC IDs, cache shapes (110 KB)
├── phonon_assets/                # Voice conditioning & tokenizer assets:
│   ├── default_voice.bin         # Little-endian float32 voice conditioning tensor [125, 512] (250 KB)
│   ├── default_voice.json        # JSON representation of voice conditioning latents (1.3 MB)
│   ├── tokenizer.json            # Hugging Face SentencePiece Unigram tokenizer definition (272 KB)
│   ├── tokenizer.model           # Binary SentencePiece model file (64 KB)
│   └── tokenizer_config.json     # Tokenizer configuration & special token metadata (575 B)
├── convert_asr4all.py            # Reproducible PyTorch -> LiteRT Int8 conversion for Asr4All
├── convert_phonon.py             # Reproducible PyTorch -> LiteRT Int8 conversion for Phonon-40M
├── verify_asr4all.py             # Standalone Python verification & RTFx benchmark for STT
├── verify_phonon.py              # Standalone Python verification & audio synthesis for TTS
├── test_speech_16k.wav           # 16 kHz reference speech sample for STT testing (133 KB)
├── test_phonon_out.wav           # Synthesized 24 kHz audio sample from LiteRT Phonon-40M (199 KB)
├── ANDROID_INTEGRATION.md        # Technical tensor & signature specifications for Android developers
└── README.md                     # Master documentation (this file)
```

---

## 2. Model Specifications & Signatures

### 2.1 Model 1: `asr4all_m_int8.tflite` (Speech-to-Text)

* **Architecture**: Streaming Acoustic Conformer Trunk + NEON DFT VAD + 5.3M-parameter PCEC Head
* **Audio Input**: 16,000 Hz mono PCM float32, normalized to range `[-1.0, 1.0]`
* **Quantization**: Symmetric dynamic Int8 per-channel weights with Int8 activations
* **Signatures**:

| Signature Name | Inputs | Outputs | Description & Usage |
|:---|:---|:---|:---|
| `vad_dft` | `args_0`: `float32[1, 16000]` | `output_0`: `float32[1, 21]` | **Voice Activity Detector**: In-graph ARM64 NEON DFT filter bank analyzing 1.0s window. Returns 21 speech probabilities at 40ms intervals (`0.0` = silence, `1.0` = speech). |
| `stream_c16r4` | `args_0`: `float32[1, 24960]`<br>`args_1`: `float32[1728000]`<br>`args_2`: `float32[548354]` | `output_0`: `float32[1, 16, 257]`<br>`output_1`: `float32[1, 16, 512]`<br>`output_2`: `float32[1728000]`<br>`output_3`: `float32[548354]` | **Low-Latency Streaming Trunk**: Takes 19.5 frames (24,960 samples @ 16 kHz), commits 16 frames (20,480 samples / 1.28s) with 4 lookahead frames. Advances `filter_cache` and `attn_cache` forward. Returns CTC logits for greedy argmax decoding. |
| `stream_c256r32`| `args_0`: `float32[1, 268160]`<br>`args_1`: `float32[1728000]`<br>`args_2`: `float32[548354]` | `output_0`: `float32[1, 256, 257]`<br>`output_1`: `float32[1, 256, 512]`<br>`output_2`: `float32[1728000]`<br>`output_3`: `float32[548354]` | **High-Accuracy Streaming Trunk**: Commits 256 frames (20.48s) with 32 lookahead frames for batch or high-accuracy processing. |
| `pcec` | `pcec_c16_acoustic`: `float32[1, 512, 16]`<br>`pcec_c16_hyp_ids`: `int64[1, 16]`<br>`pcec_c16_keep`: `float32[1, 16]`<br>`pcec_c16_pause`: `int64[1, 16]`<br>`pcec_c16_seen`: `int64[1]`<br>`pcec_c16_state`: `float32[1, 166976]` | `pcec_c16_seen_out`: `int32[1]`<br>`pcec_c16_slots`: `int64[1, 32]`<br>`pcec_c16_state_out`: `float32[1, 166976]` | **PCEC Head**: Token-space second-pass model predicting punctuation marks, casing, and word boundary settle flags. |
| `pcec_flush` | `flush_pcec_c16_acoustic`: `float32[1, 512, 16]`<br>`flush_pcec_c16_hyp_ids`: `int64[1, 16]`<br>`flush_pcec_c16_keep`: `float32[1, 16]`<br>`flush_pcec_c16_n_real`: `int64[1]`<br>`flush_pcec_c16_pause`: `int64[1, 16]`<br>`flush_pcec_c16_seen`: `int64[1]`<br>`flush_pcec_c16_state`: `float32[1, 166976]` | `flush_pcec_c16_tail_slots`: `int64[1, 65]` | **Flush PCEC Head**: Settles the final tail of punctuated speech when microphone stream finishes. |

---

### 2.2 Model 2: `phonon_40m_en_int8.tflite` (Text-to-Speech)

* **Architecture**: Causal Flow-Matching LM Backbone (18 transformer layers, 8 heads, 512 hidden) + Mimi Neural Audio Codec Decoder
* **Audio Output**: 24,000 Hz mono PCM float32, normalized to range `[-1.0, 1.0]`
* **Quantization**: Dynamic Int8 transformer weights; FP32 audio synthesis heads & Mimi conv layers
* **Signatures**:

| Signature Name | Inputs | Outputs | Description & Usage |
|:---|:---|:---|:---|
| `prefill` | `args_0`: `int32[1, 192]`<br>`args_1`: `int32[1]`<br>`args_2`: `float32[1, 125, 512]` | `output_0`: `float32[1, 1, 32]`<br>`output_1`: `float32[1, 1]`<br>`output_2`: `float32[18, 1, 8, 512, 64]`<br>`output_3`: `int32[1]` | **Prompt Prefill**: Ingests padded prompt token IDs, prompt length, and voice conditioning latents. Populates KV-cache and outputs first 32-dim audio latent frame. |
| `decode_step` | `args_0`: `float32[1, 1, 32]`<br>`args_1`: `int32[1]`<br>`args_2`: `float32[18, 1, 8, 512, 64]`<br>`args_3`: `float32[1, 32]` | `output_0`: `float32[1, 1, 32]`<br>`output_1`: `float32[1, 1]`<br>`output_2`: `float32[18, 1, 8, 512, 64]`<br>`output_3`: `int32[1]` | **Autoregressive Flow Step**: Generates next 32-dim audio latent and updates KV-cache. `output_1` is the EOS logit (`> 0.0` signals end of speech). |
| `mimi_decode` | `args_0`: `float32[1, 1, 32]` | `output_0`: `float32[1, 1920]` | **Neural Audio Decompressor**: Converts a single 32-dim latent into 1,920 float32 PCM audio samples (80 ms @ 24,000 Hz). |

---

## 3. Configuration & Parameter Guidelines (`SpeechEngineConfig`)

The library is configured via `SpeechEngineConfig`:

```kotlin
data class SpeechEngineConfig(
    val accelerationMode: AccelerationMode = AccelerationMode.AUTO,
    val corePreference: CpuCorePreference = CpuCorePreference.AUTO,
    val enablePcecPunctuation: Boolean = true,
    val streamingCommitFrames: Int = 16
)
```

### 3.1 Acceleration Modes (`AccelerationMode`)

1. **`AUTO` (Default & Recommended)**:
   * Selects ARM64 vectorized XNNPACK CPU execution.
   * **Why**: Dynamic Int8 quantization with stateful KV-caches achieves instantaneous zero-shader initialization, lowest cache thrashing, and bit-exact reproducibility across all Android chipsets.
2. **`CPU_XNNPACK`**:
   * Explicitly locks to ARM64 NEON FP16/Int8 microkernels.
3. **`GPU`**:
   * Attempts OpenCL/Vulkan GPU acceleration delegate via `GpuDelegate()`.
   * Automatically falls back to XNNPACK if any dynamic shape or multi-signature op is unsupported.
4. **`NPU_NNAPI`**:
   * Routes operators to Android Neural Networks API (NNAPI) targeting Qualcomm Hexagon or Google Tensor TPU.
   * Falls back to XNNPACK if NNAPI driver rejects dynamic tensors.

### 3.2 CPU Core Allocation & Thread Pool (`CpuCorePreference`)

| Option | Thread Count | Use Case |
|:---|:---:|:---|
| `AUTO` | $\min(4, \text{cores} / 2)$ | Balanced dynamic allocation (default: 4 on octa-core). |
| `SINGLE` | 1 | Background transcription, low battery power saver mode. |
| `DUAL` | 2 | Efficient continuous dictation on mid-range devices. |
| `QUAD` | 4 | **Maximum Performance** (Recommended for Google Pixel 8 Pro & flagship SoCs). |

---

## 4. Hardware Acceleration Deep Dive: Google Pixel 8 Pro (Tensor G3)

### Why 4 Cores is the Optimal Scaling Ceiling

The Google Tensor G3 SoC inside the Pixel 8 Pro has a 9-core tri-cluster CPU architecture:
* **1x Cortex-X3 (Prime)** @ 2.91 GHz (1024 KB L2)
* **4x Cortex-A715 (Mid/Performance)** @ 2.37 GHz (512 KB L2 each)
* **4x Cortex-A510 (Little/Efficiency)** @ 1.70 GHz (shared L2)

#### 1. The Straggler Thread Barrier Penalty ($\ge 6$ Cores)
LiteRT and XNNPACK use a fork-join parallel thread pool to divide GEMM matrix multiplication tiles and 1D convolution rows. At the completion of each layer, **all threads must reach a barrier** before the graph can proceed to the next layer.
* When 4 threads are configured, all 4 run on the Cortex-X3 and Cortex-A715 performance cores, finishing in lockstep.
* When 6 to 9 threads are configured, tasks are dispatched to the Cortex-A510 in-order little cores. The fast cores finish their work in ~2 ms and are forced to idle waiting for the little cores to catch up, **increasing overall inference latency**.

#### 2. Thermal Throttling
Saturating all 9 CPU cores simultaneously triggers aggressive thermal protection on the Pixel 8 Pro package, quickly down-clocking the Cortex-X3 core from 2.91 GHz to ~1.4 GHz.

#### Summary Benchmark on Pixel 8 Pro
* **1 Core**: ~1.0x baseline (11.78x RTFx for STT, 0.98x RTFx for TTS)
* **2 Cores**: ~1.65x speedup
* **4 Cores (Optimal)**: **~2.2x speedup** (26.0x RTFx for STT, 1.81x RTFx for TTS)
* **8 Cores**: ~1.3x slowdown relative to 4 cores due to little-core barrier wait states.

---

## 5. How to Use in Android (Kotlin)

### Method A: Using the High-Level `:speech` Module / `speech-debug.aar`

Add the library to your `app/build.gradle.kts`:
```kotlin
dependencies {
    implementation(project(":speech"))
    // Or if using standalone AAR:
    // implementation(files("libs/speech-debug.aar"))
    implementation("com.google.ai.edge.litert:litert:1.0.1")
    implementation("com.google.ai.edge.litert:litert-gpu:1.0.1")
}

android {
    androidResources {
        noCompress += listOf("tflite", "bin", "json")
    }
}
```

#### 1. Streaming Real-Time STT (Text Streams While User Speaks)

```kotlin
import com.example.speech.Asr4AllRecognizer
import com.example.speech.MicrophoneStreamRecorder
import com.example.speech.SpeechEngineConfig
import com.example.speech.CpuCorePreference
import kotlinx.coroutines.launch

// 1. Initialize recognizer with 4-core XNNPACK acceleration
val config = SpeechEngineConfig(corePreference = CpuCorePreference.QUAD)
val recognizer = Asr4AllRecognizer(context, config)
val recorder = MicrophoneStreamRecorder(sampleRate = 16000, chunkSamples = 1600)

// 2. Stream audio directly from microphone -> text deltas emit in real-time
coroutineScope.launch {
    recognizer.startStreamingRecognition(recorder.recordStream())
        .collect { textDelta ->
            // textDelta arrives continuously as the user speaks!
            terminalDraftInput.append(textDelta)
        }
}

// 3. Stop recording when finished
recorder.stop()
```

#### 2. Streaming Real-Time TTS (Audio Streams Directly to Speaker)

```kotlin
import com.example.speech.PhononSynthesizer
import com.example.speech.AudioStreamPlayer
import kotlinx.coroutines.launch

val synthesizer = PhononSynthesizer(context)
val audioPlayer = AudioStreamPlayer(sampleRate = 24000)

coroutineScope.launch {
    val textToSpeak = "System build completed successfully in 12 seconds."
    // Audio begins playing through speaker within ~150 ms of starting
    synthesizer.speakStream(textToSpeak, audioPlayer)
}
```

---

## 6. How to Run Python Conversion & Verification Scripts

### 6.1 Prerequisites & Virtual Environment

```bash
# Activate virtual environment with torch, litert, and transformers
source /root/safetensorToLiteRT/.venv/bin/activate

# Install required dependencies if needed
pip install -U soundfile numpy torch ai-edge-litert transformers safetensors
```

### 6.2 Standalone Verification

```bash
cd /root/docker/New/intel/services/PKTerm/lib

# Verify Speech-to-Text (VAD, streaming trunk c16r4, CTC decode)
python3 verify_asr4all.py

# Verify Text-to-Speech (prefill, decode loop, Mimi decode -> test_phonon_out.wav)
python3 verify_phonon.py
```

### 6.3 Re-Converting Models from Source

```bash
# Convert futo-org/asr4all-m to Int8 LiteRT
python3 convert_asr4all.py

# Convert gradium/phonon-40m-en to Int8 LiteRT
python3 convert_phonon.py
```
