# T-Scanner Android

Native Android document scanner inspired by the original T-Scanner website (twarvisscanner.vercel.app).

## Current native features
- CameraX live camera and capture
- Import multiple images from the device gallery
- Local image filters (original, black & white, enhanced)
- Multi-page PDF creation saved to Downloads/T-Scanner
- On-device text recognition using the bundled ML Kit Latin recognizer
- No account, upload, or network connection required for core scanning and PDF export

## Build
Run `gradle assembleDebug` with JDK 17 and Android SDK installed. GitHub Actions builds the debug APK on every relevant push and uploads it as an artifact.

Minimum Android version: Android 6.0 (API 23). Camera and OCR availability depend on device hardware and bundled model support.
