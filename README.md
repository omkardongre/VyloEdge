# 🤖 VyloEdge - On-Device AI Assistant

> **ARM AI Developer Challenge 2025**

Privacy-first Android AI assistant with **on-device LLM**, **ARM-optimized ML models**, and **real-time safety features**. All AI runs locally - no internet required.

[![License](https://img.shields.io/badge/License-Apache%202.0-blue.svg)](LICENSE)
[![Platform](https://img.shields.io/badge/Platform-Android-green.svg)](https://developer.android.com)
[![ARM](https://img.shields.io/badge/Optimized-ARM-red.svg)](https://arm.com)

---

## 🎯 Key Features

| Feature                 | ARM Optimization               |
| ----------------------- | ------------------------------ |
| 🧠 On-Device LLM        | Qwen 2.5 INT8 Quantized        |
| 👁️ Object Detection     | MediaPipe + XNNPACK (ARM NEON) |
| 🎵 Audio Classification | INT8 + CMSIS-NN + Native C++   |
| 🏃 Activity Recognition | INT8 + CMSIS-NN + Native C++   |
| 🏠 Scene Classification | INT8 + CMSIS-NN + Native C++   |
| 👋 Gesture Control      | INT8 + CMSIS-NN + Native C++   |
| 🎤 Voice Commands       | Vosk Offline                   |
| 🚨 Fall Detection       | On-device accelerometer        |
| 💓 Stress Detection     | rPPG + ML Kit                  |
| 📚 RAG System           | Local vector search            |

---

## 📊 ML Models (INT8 Quantized)

| Model        | Accuracy | ARM Optimization |
| ------------ | -------- | ---------------- |
| Audio Events | 90.8%    | INT8 + CMSIS-NN  |
| Activity     | 85.2%    | INT8 + CMSIS-NN  |
| Scene        | 77.1%    | INT8 + CMSIS-NN  |
| Gesture      | 94.4%    | INT8 + CMSIS-NN  |

_Models trained with Edge Impulse, exported with INT8 quantization_

---

## 🛡️ Safety Features

- **Fall Detection** - Accelerometer-based with 30-second emergency countdown
- **Stress Detection** - rPPG heart rate estimation from front camera
- **Emergency Alerts** - "I'm OK" / "Need Help" buttons

---

## ⚡ ARM Optimizations

```
┌─────────────────────────────────────────────────────────┐
│                 ARM Optimization Stack                   │
├─────────────────────────────────────────────────────────┤
│  Edge Impulse Models    →  INT8 + CMSIS-NN + Native C++ │
│  MediaPipe Vision       →  XNNPACK (ARM NEON SIMD)      │
│  On-Device LLM          →  INT8 Quantized               │
│  Speech Recognition     →  Vosk Native ARM Build        │
└─────────────────────────────────────────────────────────┘
```

---

## 🚀 Quick Start

```bash
# Clone
git clone https://github.com/[username]/VyloEdge.git
cd VyloEdge
git checkout arm

# Build
./gradlew assembleDebug

# Install on ARM device
./gradlew installDebug
```

### Requirements

- Android 8.0+ (API 26)
- ARM device (ARM64-v8a recommended)
- 4GB+ RAM

---

## 🧪 Testing Features

| Feature          | How to Test                          |
| ---------------- | ------------------------------------ |
| Audio Detection  | Tap mic → Play doorbell/alarm        |
| Object Detection | Tap camera → Point at objects        |
| Fall Detection   | Menu → Enable → Shake phone          |
| Stress Detection | Menu → Check Stress → Face camera    |
| Voice Commands   | Enable TTS → Say "what do you see"   |
| Performance      | Menu → Performance → See ARM metrics |

---

## 📁 Project Structure

```
app/src/main/
├── cpp/                    # Native C++ (Edge Impulse + ARM NEON)
│   ├── audio-classifier.cpp
│   ├── activity-classifier.cpp
│   ├── acoustic-classifier.cpp
│   ├── gesture-classifier.cpp
│   └── edge-impulse-sdk/   # CMSIS-NN optimized
├── java/.../
│   ├── audio/              # Edge Impulse audio services
│   ├── sensors/            # Edge Impulse activity/gesture
│   ├── vision/             # MediaPipe detection
│   ├── ml/                 # LLM inference
│   ├── health/             # Stress detection
│   └── safety/             # Fall detection
└── assets/
    └── efficientdet-lite0.tflite
```

---

## 🛠️ Tech Stack

- **Languages**: Kotlin, C++
- **ML Framework**: Edge Impulse SDK, MediaPipe, TensorFlow Lite
- **Speech**: Vosk (offline)
- **UI**: Jetpack Compose
- **Database**: ObjectBox (RAG vectors)

---

## 📜 License

Apache 2.0 - See [LICENSE](LICENSE)

---

## 🔗 Links

- [ARM AI Developer Challenge](https://arm-ai-developer-challenge.devpost.com)
- [Edge Impulse](https://edgeimpulse.com)
- [MediaPipe](https://mediapipe.dev)
