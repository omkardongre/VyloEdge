# VyloEdge - On-Device AI Assistant

> **Edge AI Contest by Edge Impulse - Submission**

An Android AI assistant that combines **4 Edge Impulse ML models** with on-device LLM for context-aware, privacy-first assistance. All processing happens locally - no cloud required.

## Problem Statement

- People with **hearing impairments** miss critical audio cues (doorbells, alarms, baby cries)
- **Elderly individuals** living alone face safety risks from falls and emergencies
- **Health monitoring** often requires expensive dedicated devices
- Existing AI assistants require **constant internet** and send data to cloud servers

## Solution

VyloEdge addresses these challenges with:

1. **4 Edge Impulse models** for audio, activity, environment, and gesture recognition
2. **On-device LLM** for intelligent, context-aware responses
3. **100% offline operation** - no cloud, no data collection
4. **Safety features** - fall detection, emergency alerts, cough tracking

## Features

### Edge Impulse Models (4 Custom-Trained)

| Model                    | Classes | Accuracy | Purpose                    |
| ------------------------ | ------- | -------- | -------------------------- |
| **Audio Events**         | 7       | 84.79%   | Sound detection            |
| **Activity Recognition** | 4       | ~80%     | Motion detection           |
| **Acoustic Scenes**      | 5       | ~75%     | Environment classification |
| **Gesture Control**      | 6       | ~85%     | Hands-free control         |

### Audio Classification (7 Classes)

- **Safety**: alarm, glass_breaking, siren
- **Accessibility**: doorbell, baby_cry, speech
- **Health**: cough

### Core Features

- **On-device LLM** (Qwen 2.5 via MediaPipe) - conversational AI
- **Object Detection** (MediaPipe EfficientDet) - visual context
- **Speech Recognition** (Vosk) - offline voice input
- **Text-to-Speech** - voice responses
- **RAG System** - document Q&A with vector search
- **Function Calling** - device control (apps, calls, alarms)

### Safety & Accessibility

- **Emergency Detection** - fall detection + distress sounds
- **Hearing Accessibility** - visual/vibration alerts for sounds
- **Health Monitoring** - cough tracking

## Technical Stack

| Component    | Technology                            |
| ------------ | ------------------------------------- |
| Platform     | Android (Min SDK 29)                  |
| Language     | Kotlin                                |
| UI           | Jetpack Compose + Material 3          |
| ML Inference | Edge Impulse C++ SDK, TensorFlow Lite |
| LLM          | Qwen 2.5 (0.5B/1.5B) via MediaPipe    |
| Vision       | MediaPipe Object Detection            |
| Speech       | Vosk (offline STT)                    |
| Vector DB    | ObjectBox with HNSW                   |
| Embeddings   | MiniLM-L6-v2 (ONNX)                   |

## Edge Impulse Projects

| Project                         | Link                                                                                 |
| ------------------------------- | ------------------------------------------------------------------------------------ |
| VyloEdge-AudioEvents-Production | [studio.edgeimpulse.com/studio/841401](https://studio.edgeimpulse.com/studio/841401) |
| VyloEdge-Activities             | [studio.edgeimpulse.com/studio/838716](https://studio.edgeimpulse.com/studio/838716) |
| VyloEdge-AcousticScenes-v2      | [studio.edgeimpulse.com/studio/840375](https://studio.edgeimpulse.com/studio/840375) |
| VyloEdge-Gesture-Control        | [studio.edgeimpulse.com/studio/841140](https://studio.edgeimpulse.com/studio/841140) |

## Datasets

| Dataset      | Classes                                   | License      |
| ------------ | ----------------------------------------- | ------------ |
| ESC-50       | alarm, baby_cry, doorbell, glass_breaking | CC-BY-NC 3.0 |
| UrbanSound8K | siren                                     | CC-BY-NC 3.0 |
| LibriSpeech  | speech                                    | CC-BY 4.0    |
| COUGHVID     | cough                                     | CC-BY 4.0    |

## Project Structure

```
app/src/main/
├── java/com/vyloedge/app/
│   ├── audio/          # Audio classification services
│   ├── sensors/        # IMU for activity recognition
│   ├── gesture/        # Gesture recognition
│   ├── ml/             # LLM inference (Qwen)
│   ├── vision/         # Object detection
│   ├── speech/         # Vosk STT
│   ├── tts/            # Text-to-speech
│   ├── rag/            # Document Q&A
│   ├── functions/      # Device control
│   ├── safety/         # Emergency detection
│   ├── accessibility/  # Hearing/visual aids
│   ├── health/         # Cough monitoring
│   └── ui/             # Jetpack Compose UI
└── cpp/
    ├── audio-classifier.cpp      # Audio model JNI
    ├── activity-classifier.cpp   # Activity model JNI
    ├── acoustic-classifier.cpp   # Scene model JNI
    ├── gesture-classifier.cpp    # Gesture model JNI
    └── edge-impulse-sdk/         # EI SDK
```

## Development Process

### Dataset Preparation

1. **Audio Model**: Combined ESC-50, UrbanSound8K, LibriSpeech, COUGHVID datasets
2. **Activity Model**: Self-collected IMU data for walking, running, sitting, standing
3. **Acoustic Model**: Environmental audio recordings
4. **Gesture Model**: Self-collected accelerometer patterns

### Model Training (Edge Impulse Studio)

- **Processing**: MFE for audio, Spectral Analysis for IMU
- **Architecture**: 1D CNN classifiers
- **Optimization**: INT8 quantization for mobile deployment

### Application Development

- Native C++ integration via JNI for Edge Impulse SDK
- Kotlin/Jetpack Compose for Android UI
- MediaPipe for LLM and vision inference

## Build & Run

```bash
# Clone repository
git clone https://github.com/omkardongre/VyloEdge.git

# Build debug APK
./gradlew assembleDebug

# Install on device
adb install app/build/outputs/apk/debug/app-debug.apk
```

**Requirements**: Android Studio, NDK 25+, Min SDK 29

## Demo

[Demo Video - Coming Soon]

## Links

- **GitHub**: https://github.com/omkardongre/VyloEdge
- **Edge Impulse Projects**:
  - [Audio Events (841401)](https://studio.edgeimpulse.com/studio/841401)
  - [Activity Recognition (838716)](https://studio.edgeimpulse.com/studio/838716)
  - [Acoustic Scenes (840375)](https://studio.edgeimpulse.com/studio/840375)
  - [Gesture Control (841140)](https://studio.edgeimpulse.com/studio/841140)

## Credits

**Datasets**: ESC-50, UrbanSound8K (CC-BY-NC 3.0), LibriSpeech, COUGHVID (CC-BY 4.0)

**Libraries**: Edge Impulse, MediaPipe, TensorFlow Lite, Vosk (Alpha Cephei), ObjectBox

**LLM**: Qwen 2.5 (Alibaba) via MediaPipe LiteRT

## License

Created for Edge AI Contest by Edge Impulse (2025). MIT License.
