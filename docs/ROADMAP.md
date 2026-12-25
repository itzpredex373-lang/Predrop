# Predrop Roadmap

Android is the first delivery target. Do not build an APK until the complete Android feature set is implemented and the pre-release checks pass. Do not start Windows packaging until the Android APK has been installed and successfully tested by the user.

## Phase 1 — Android foundation
- [x] Confirm protocol, folder structure, and security boundaries.
- [x] Add encrypted Android trusted-device credential storage using Android Keystore AES-GCM.
- [x] Add persistent random installation identity.
- [x] Add native Home, Send, Transfers, Devices, and Settings screens.
- [x] Add a native vector launcher icon and Predrop app label.
- [x] Add an editable Predrop device display name shared by Settings, reciprocal QR pairing, and local discovery advertisement.
- [x] Add Android ACTION_SEND and ACTION_SEND_MULTIPLE intake, copying temporary share grants into private storage on a background worker.
- [x] Add SAF multi-file selection and a persistent send queue.
- [x] Add SAF folder selection packaged as a bounded ZIP archive (never auto-extracted), rejecting case-insensitive duplicate paths for Windows compatibility.
- [x] Add private app storage import for temporary share-sheet grants.

## Phase 2 — Android pairing and authenticated networking
- [x] Add persistent Android Keystore TLS identity and certificate fingerprint.
- [x] Add expiring reciprocal QR tickets with one-time shared secret and certificate pins.
- [x] Add on-device QR generation and camera scanning.
- [x] Add manual local-IP pairing fallback.
- [x] Require a fresh mutual TLS connection and HMAC challenge-response during pairing.
- [x] Require local user approval and remote user approval before saving trust.
- [x] Add QR replay protection and secret zeroization.
- [x] Add pinned TLS 1.2+ client and server primitives.
- [x] Add trusted-peer reconnection without repeating QR pairing.
- [x] Add Android NSD discovery and Predrop service advertisement, with stale-callback guards and identity-based endpoint deduplication.

## Phase 3 — Android transfer engine
- [x] Add bounded-memory file streaming.
- [x] Add incoming file Accept/Reject consent flow.
- [x] Add trusted-only Auto Accept policy, off by default.
- [x] Add SHA-256 verification before final file finalization and reserve temporary destinations before telling the sender to begin.
- [x] Add path traversal checks, temporary sibling files, file-size and free-space quotas.
- [x] Reject Windows reserved device names, including CONIN$/CONOUT$ and superscript COM/LPT aliases, for cross-platform-safe filenames.
- [x] Add Android foreground service and persistent transfer notification.
- [x] Add cooperative pause, resume, and cancel controls.
- [x] Add authenticated remote trust revocation and close active sessions for the revoked peer.
- [x] Add progress, speed, and ETA reporting.
- [x] Allow retry from the persistent send queue after a failed transfer.
- [x] Add safe resume from the receiver's persisted partial-file offset after a connection drop; sender reuses a stable queued transfer ID, hashes the saved prefix, and receiver verifies the final SHA-256 before finalization.
- [x] Add bounded persistent transfer history.
- [x] Detect identical content already received by Predrop using SHA-256 history and acknowledge it as already present without saving a duplicate copy (history-backed detection covers the latest 100 completed entries).
- [x] Add cleanup for stale temporary partials and unqueued private share imports; SAF cleanup matches only Predrop UUID partial names.
- [x] Add user-selected SAF receive-folder support, permission release when changing/resetting the selected folder, and a reset-to-default UI action.
- [x] Add bounded worker queues and global/per-peer concurrent-session limits, plus idle authenticated-session read timeouts.
- [x] Prevent duplicate queued sends to the same peer, release reservations on service-start failure, and refresh the persisted send queue when the Android UI returns from the background.
- [x] Close newly authenticated sockets when the receive-worker queue is saturated; queued outgoing jobs check cancellation before connecting.
- [x] Add bounded per-peer incoming transfer request rate limits.
- [x] Persist explicit receiving-service state so Android sticky restarts restore receiving only when the user had enabled it; send-only restarts do not accidentally start the receive server.
- [x] Show active outgoing file names in Transfers, expose progress descriptions to accessibility services, and refresh the persistent notification with throttled live transfer progress.
- [x] Validate generated ZIP entry paths, case-insensitive duplicates, and file/directory prefix collisions; received ZIP files are never auto-extracted.

## Phase 4 — Android completion and release gate
- [x] Add JUnit coverage for session proof, key derivation, replay guard, incoming request validation, local address filtering, safe destination paths, transfer progress, pause/cancel controls, per-peer rate limits, portable ZIP path collisions, reciprocal pairing-ticket expiry bounds, trusted-only Auto Accept policy gates, and truncated/oversized transfer-frame rejection.
- [x] Run Android unit tests, Android lint, and debug APK build in GitHub Actions (run 51844874730 on 2026-12-25; all passed).
- [ ] Review all third-party dependencies and licenses/security advisories.
- [ ] Test QR pairing, mismatched codes, rejected approvals, replayed tickets, and expiry on real devices.
- [ ] Test trusted reconnection after app restart, IP change, and Wi-Fi change.
- [ ] Test Auto Accept restrictions, remote trust removal, and active-session invalidation.
- [ ] Test large files, multiple files, storage exhaustion, interruption, and SHA-256 mismatch.
- [ ] Benchmark encrypted transfers on representative Android devices.
- [ ] Complete Android UI and accessibility/error handling (navigation/progress accessibility labels and active file names are implemented; full screen-reader, small-screen, and error-state review remains).
- [ ] Only after every Android feature and release gate is complete, build the APK.
- [ ] User installs/tests the APK; fix issues and repeat tests until successful.

## Phase 5 — Windows version (only after Android APK succeeds)
- [ ] Implement the same versioned pairing and transfer protocol in .NET.
- [ ] Windows Credential Manager/DPAPI trusted-device storage.
- [ ] Windows background receive service and tray UI.
- [ ] Send files/folders between Windows and Android.
- [ ] Windows 10/11 tests and Explorer right-click “Send to Predrop”.
- [ ] Build and test the EXE/installer.

## Release rule
Do not mark the MVP complete until Android-to-Windows and Windows-to-Android transfers pass real-device tests on reachable Wi-Fi/hotspot networks. Security and performance claims must be backed by tests, not assumptions.

## Current status
The Android implementation is in progress. GitHub Actions run 51844874730 completed successfully on 2026-12-25 for commit 3624a5a682873f1e16f77c69507294863c6dad56: Android unit tests, Android lint, debug APK build, and artifact upload all passed. The APK was built by CI, but a physical two-device transfer test has not been completed. Safe resume is implemented for retrying the same queued source to the same receiver: stable transfer IDs and receiver-side partial files survive a dropped connection, and final SHA-256 verification covers the saved prefix plus resumed bytes. A process restart does not auto-select a peer or launch a retry; the user can retry the still-persisted queue after reconnecting. Duplicate detection checks the latest 100 Predrop-received hashes, not arbitrary files that existed before Predrop. Receiving-mode intent survives a sticky service restart, and active transfer labels/progress notifications plus navigation/progress accessibility labels have been improved. Automatic network-change reconnection, full in-flight UI restoration, and full UI/accessibility review remain open. Real-device pairing, trust, interruption, performance, and accessibility release gates remain open. Checked boxes indicate implementation or automated checks only; they do not imply physical-device verification. Windows remains a starter shell and is not ready for Android interoperability.
