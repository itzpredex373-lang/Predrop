# Predrop

**Simple, free local-network file sharing for Android and Windows.**

Predrop is designed for direct transfers over a reachable local network. No account, cloud storage, subscription, or internet connection is required when both devices can reach each other.

## Current development status

Android source implementation is in progress. Pairing, pinned TLS sessions, local discovery, file streaming, receive approval, SHA-256 verification, progress reporting, a persistent queue, and SAF receive folders have source modules committed. The Android app has not yet been built or tested on a physical device. Windows implementation has not started.

Do not treat this repository as a release-ready APK or EXE.

## Android features implemented in source

- Native Android screens: Home, Send, Transfers, Devices, and Settings.
- Android share-sheet intake for single and multiple files.
- SAF multi-file selection and persistent send queue.
- SAF folder selection packaged as a ZIP archive with case-insensitive duplicate and file/directory collision checks; received archives are never auto-extracted.
- Reciprocal QR pairing with short-lived, single-use tickets and two-sided user approval.
- Mutual certificate-pinned TLS and authenticated trusted-device reconnection.
- Predrop-only local network discovery, plus manual private-IP fallback.
- Trusted-device list, per-device Auto Accept (off by default), and best-effort remote trust revocation.
- Incoming Accept/Reject notifications and receiver consent.
- Bounded streaming, SHA-256 verification, temporary-file finalization, progress/speed/ETA, pause/resume/cancel during a live session.
- User-selected SAF receive folder and persistent transfer history.
- Bounded worker queues, per-peer request rate limits, idle-session read timeouts, and cleanup of stale Predrop temporary files.

## Still pending before Android release

- Safe resume from the last verified offset after a connection drops (retry currently restarts from the beginning).
- Runtime verification of pairing, reconnect, transfer, cancellation, Auto Accept, and remote revocation.
- Unit-test execution, static analysis, dependency/license review, and real-device performance tests.
- Further UI, error-state, accessibility, and resource-limit review.

## Android release test plan

The real-device test matrix and release acceptance checklist are in [docs/ANDROID_TEST_PLAN.md](docs/ANDROID_TEST_PLAN.md).

## Windows plan

Windows development starts only after the Android APK is complete, built, installed, and successfully tested by the user. The planned Windows client uses .NET, Windows Credential Manager/DPAPI, a background receive service, a tray UI, and Explorer “Send to Predrop” integration.

## Network limitations

Both devices need a working network path to each other. Some routers and hotspots enable client isolation, which blocks device-to-device connections. USB tethering is usable only when the operating systems expose a reachable private local interface.

## Build policy

- Do not build an APK while Android features or release gates are incomplete.
- Do not start Windows packaging before the Android APK has passed user testing.
- The current GitHub Actions workflow is manual-only; no automatic build is triggered by pushes.
