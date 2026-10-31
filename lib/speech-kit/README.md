# Speech Kit

`speech-kit` is an Android library containing the bundled Asr4All-M speech recognizer and Phonon-40M text-to-speech engine. Models and tokenizer/voice assets are packaged in the AAR, so consumers do not need a separate model download.

## Add the module

For a composite Gradle build:

```kotlin
// settings.gradle.kts
include(":lib:speech-kit")
project(":lib:speech-kit").projectDir = file("lib/speech-kit")

// app/build.gradle.kts
dependencies {
    implementation(project(":lib:speech-kit"))
}
```

For a published artifact:

```kotlin
implementation("com.pkterm.speech:speech-kit:0.1.0")
```

The library declares `RECORD_AUDIO` and `MODIFY_AUDIO_SETTINGS`. The application must still request `RECORD_AUDIO` at runtime before starting microphone capture.

## Basic usage

```kotlin
val kit = SpeechKit.create(context)
val recognizer = kit.createRecognizer()
val synthesizer = kit.createSynthesizer()
val recorder = kit.createMicrophoneRecorder()
val player = kit.createAudioPlayer()

// Feed recorder.recordStream() into recognizer.startStreamingRecognition(...).
// Collect synthesizer.synthesizeStream(text) into player.writeChunk(...).

kit.close()
```

`SpeechKit` creates model interpreters lazily and reuses them until `close()`. Use `SpeechEngineConfig` to select `AUTO`, XNNPACK CPU, GPU, or NNAPI execution and to set CPU core preference. GPU and NNAPI initialization fall back to XNNPACK CPU when unavailable.

## Build and publish locally

```bash
./gradlew :lib:speech-kit:testDebugUnitTest
./gradlew :lib:speech-kit:assembleRelease
./gradlew :lib:speech-kit:publishReleasePublicationToSpeechKitRepository
```

The local Maven repository is written to `lib/speech-kit/build/repo`. For a remote Maven repository, set `SPEECH_KIT_MAVEN_URL`, `SPEECH_KIT_MAVEN_USERNAME`, and `SPEECH_KIT_MAVEN_PASSWORD` in the environment. Credentials are not stored in Gradle files.
