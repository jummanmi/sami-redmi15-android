# SAMI (সামি) — Android Personal AI Assistant

Target Device: Xiaomi Redmi 15 (6 GB RAM / 128 GB / Android 16 / HyperOS 3)
Language: Bengali (Bangladesh) + Mixed Bengali-English

## Setup & APK Build
1. Open this folder (`android-sami/`) in Android Studio (SDK 36 installed).
2. Sync Gradle and run `./gradlew testDebugUnitTest`.
3. Build Debug APK: `./gradlew assembleDebug` -> `app/build/outputs/apk/debug/app-debug.apk`.
4. Install on Redmi 15 via USB Debugging: `adb install -r app/build/outputs/apk/debug/app-debug.apk`.
5. Grant Microphone + Notifications, enable HyperOS Autostart & Battery = No restrictions, and enter your free-tier Gemini API key inside **API Settings**.
