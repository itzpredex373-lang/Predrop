# Predrop Roadmap

Android is the first delivery target. Do not build an APK until the complete Android feature set is implemented and the pre-release checks pass. Do not start Windows packaging until the Android APK has been installed and successfully tested by the user.

## Phase 1 — Android foundation
- [x] Confirm protocol, folder structure, and security boundaries.
- [x] Add encrypted Android trusted-device credential storage.
- [x] Add HMAC-SHA-256 session proof and HKDF-SHA-256 session-key derivation primitives.
- [x] Disable Android cleartext network traffic.
- [ ] Replace the starter screen with the complete Android navigation and screens.
- [ ] Add installation identity and secure pairing flow.

## Phase 2 — Android local transfer engine
- [ ] Discover Predrop peers on the local network.
- [ ] Pair with short-lived QR challenge or manual IP rendezvous.
- [ ] Implement authenticated TLS transport and peer identity pinning.
- [ ] Stream files with bounded buffers, adaptive chunks, and progress.
- [ ] Hash during transfer and verify SHA-256 before finalizing files.
- [ ] Add quotas, rate limits, safe paths, temporary writes, and storage checks.
- [ ] Add pause/cancel, retry, and safe resume.

## Phase 3 — Complete Android app
- [ ] Nearby devices, Send, Receive, Transfers, Devices, and Settings screens.
- [ ] Android ACTION_SEND and ACTION_SEND_MULTIPLE support.
- [ ] Android SAF file and folder selection.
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
