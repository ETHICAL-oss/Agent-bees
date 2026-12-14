# AGENT BEE — Native Android AI Personal Assistant

A complete Android Studio (Kotlin + Jetpack Compose + NDK/CMake) project targeting **Android 10+ (minSdk 29)** up to **Android 15 (targetSdk 35)**.

## Architecture & File Map

- `settings.gradle.kts`, `build.gradle.kts`, `app/build.gradle.kts`: Gradle Kotlin DSL project configuration with Jetpack Compose Material 3, Room (`ksp`), WorkManager, OkHttp, Security Crypto, DataStore, and CMake NDK integration.
- `app/src/main/AndroidManifest.xml`: Declares `RECORD_AUDIO`, `CAMERA`, `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE_MICROPHONE`, `FOREGROUND_SERVICE_DATA_SYNC`, `BIND_NOTIFICATION_LISTENER_SERVICE`, `<queries>` for Android 11+ app launching.
- `app/src/main/cpp/CMakeLists.txt` & `agentbee_jni.cpp`: Native C++ JNI bridge for `llama.cpp` (GGUF local LLM inference) and `whisper.cpp` (offline speech recognition).
- `app/src/main/java/com/agentbee/app/data/`: Room database (`ChatDatabase.kt`) and encrypted DataStore/EncryptedSharedPreferences (`SettingsRepository.kt`).
- `app/src/main/java/com/agentbee/app/ai/`:
  - `local/LlamaBridge.kt`: GGUF magic/metadata parser, RAM safety guard, JNI model lifecycle & streaming token callback.
  - `online/OnlineAiClient.kt`: Optional OpenAI-compatible & Gemini SSE client with connectivity verification.
  - `manager/ModelCatalog.kt`, `ModelDownloadWorker.kt`, `ModelStorageManager.kt`: Real HTTP Range-resumable downloads, SHA-256 verification, SAF local import, companion file checks (`.onnx` + `.onnx.json`), and private app storage management.
- `app/src/main/java/com/agentbee/app/voice/`: `SpeechRecognitionManager.kt` (Android STT + Whisper JNI), `TextToSpeechManager.kt` (Android TTS + Piper voice engine interface), `WakeWordForegroundService.kt` ("Hey Bee" always-listening foreground service).
- `app/src/main/java/com/agentbee/app/device/`: `DeviceControlManager.kt` (torch, app launcher, alarms, camera, websites, settings panels, notifications), `BeeNotificationListenerService.kt`, `IntentToolRouter.kt`.
- `app/src/main/java/com/agentbee/app/overlay/`: `FloatingAssistantService.kt` (draggable `TYPE_APPLICATION_OVERLAY` floating button & compact chat popup).
- `app/src/main/java/com/agentbee/app/ui/`: Compose theme (`Theme.kt`), animated Bee vector (`BeeLogo.kt`), `SplashScreen.kt`, `ChatScreen.kt`, `VoiceAssistantScreen.kt`, `ModelVoiceManagerScreen.kt`, `HistoryScreen.kt`, and 12-section `SettingsScreen.kt`.

## Building the APK in Android Studio

1. Open the `android-app` folder in **Android Studio Ladybug (2024.2+)** or newer with **Android NDK r26+** and **CMake 3.22.1** installed via SDK Manager.
2. Gradle Sync will fetch `llama.cpp` and `whisper.cpp` via CMake `FetchContent` (requires internet on first native build), or place local checkouts in `app/src/main/cpp/third_party/`.
3. Build Debug APK: `./gradlew assembleDebug`
4. Build Release APK (configured with R8 minification & resource shrinking): `./gradlew assembleRelease`
5. Output APK path: `app/build/outputs/apk/release/app-release.apk`
