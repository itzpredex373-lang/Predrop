# Building Predrop

## Important release gate

**Do not build or package the APK yet.** Android implementation is still in progress and has not been built or tested on a physical device. The project owner explicitly wants every Android feature completed and reviewed before the first APK build.

Windows packaging must wait until the Android APK has been installed and successfully tested by the project owner.

## GitHub Actions

The workflow at .github/workflows/build.yml is manual-only (workflow_dispatch). It currently contains an Android APK job; it does not run on pushes and it does not build a Windows EXE.

Do not manually dispatch the workflow until the Android release gate in docs/ROADMAP.md is complete.

## Android build environment

The current Android project uses:
- JDK 17
- Android Gradle Plugin 8.6.1
- Gradle 8.7
- Android compile SDK 35
- Android minimum SDK 23

Once the release gate is approved, run unit tests and lint first, then build the Android debug APK from the android directory:

```sh
gradle testDebugUnitTest lintDebug assembleDebug
```

Expected output: android/app/build/outputs/apk/debug/app-debug.apk

This command is intentionally not being run during feature implementation.

## Windows

The Windows directory currently contains only an early desktop shell. A functional Windows transfer service, tray workflow, Credential Manager integration, and Explorer context-menu integration are not complete. Do not package a Windows EXE before the Android APK has passed user testing.

## Verification

A successful Gradle build alone is not release approval. The manual workflow runs unit tests and Android lint before packaging. The Android release gate also requires dependency/license and vulnerability review, security checks, transfer benchmarks, and real-device testing for pairing, reconnect, file transfer, cancellation, Auto Accept, and trust revocation. No Gradle wrapper is committed yet; the documented local command requires Gradle 8.7 installed, or use the manual GitHub Actions workflow after the release gate.
