# Predrop Roadmap

Android is the first delivery target. Do not build an APK until the complete Android feature set is implemented and the pre-release checks pass. Do not start Windows packaging until the Android APK has been installed and successfully tested by the user.

## Phase 1 — Android foundation
- [x] Confirm protocol, folder structure, and security boundaries.
- [x] Add encrypted Android trusted-device credential storage.
- [x] Add HMAC-SHA-256 session proof and HKDF-SHA-256 session-key derivation primitives.
- [x] Disable Android cleartext network traffic.
- [x] Add initial Android navigation and Home, Send, Transfers, Devices, and Settings screens (feature wiring still in progress).
- [x] Add persistent random installation identity.\n- [x] Add expiring QR pairing-ticket payload and human confirmation-code primitives (QR scanning/display and mutual approval flow still pending).

## Phase 2 — Android local transfer engine
- [x] Add Android NSD discovery for Predrop service advertisements and connect it to the nearby-device UI (advertising server and pairing action still pending).
- [ ] Pair with short-lived QR challenge or manual IP rendezvous.
- [ ] Implement authenticated TLS transport and peer identity pinning.
- [ ] Stream files with bounded buffers, adaptive chunks, and progress.
- [ ] Hash during transfer and verify SHA-256 before finalizing files.
- [ ] Add quotas, rate limits, safe paths, temporary writes, and storage checks.
- [ ] Add pause/cancel, retry, and safe resume.

## Phase 3 — Complete Android app
- [ ] Complete Nearby devices, Send, Receive, Transfers, Devices, and Settings screens (initial navigation/screens exist; Receive and operational workflows remain pending).
- [x] Add Android ACTION_SEND and ACTION_SEND_MULTIPLE intake.
- [x] Add Android SAF multi-file selection and persistent pending-file queue (folder selection remains pending).
- [ ] Foreground transfer service and persistent notification.
- [ ] Trusted-device list, remembered reconnection, per-device Auto Accept.
- [ ] Unknown devices always require explicit Accept/Reject.
- [ ] Remove Trust revocation and session invalidation.
- [ ] Security, performance, and real-device tests.

## Phase 4 — Android release gate
- [ ] Complete all Android features before any release build.
- [ ] Run static analysis and dependency vulnerability review.
- [ ] Test trusted reconnection, Auto Accept restrictions, and revocation.
- [ ] Test large files, multiple files, interruption/resume, and SHA-256 failures.
- [ ] Benchmark transfer speed with encryption enabled on representative devices.
- [ ] Only then create the APK; user installs and tests it.
- [ ] Fix issues and repeat tests until the APK works successfully.

## Phase 5 — Windows version (only after Android APK succeeds)
- [ ] Implement the same versioned protocol and security behavior in .NET.
- [ ] Windows Credential Manager/DPAPI trusted-device storage.
- [ ] Background receive service and lightweight tray UI.
- [ ] Send files/folders to paired Android devices.
- [ ] Windows 10/11 tests and Explorer context-menu integration.
- [ ] Build and test the EXE/installer.

## Release rule
Do not mark the MVP complete until Android-to-Windows and Windows-to-Android transfers pass real-device tests on reachable Wi-Fi/hotspot networks. Security and performance claims must be backed by tests, not assumptions.
