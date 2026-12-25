# Predrop Android Release Test Plan

This plan is a release gate, not a statement that tests have already passed. Record the Android version, device model, network type, result, and relevant logs for every run. Never include pairing secrets, session keys, file contents, or private user paths in logs.

## Build and installation
- [ ] Run `testDebugUnitTest` and confirm all JUnit tests pass.
- [ ] Run `lintDebug` and resolve release-blocking findings.
- [ ] Build the debug APK and verify its SHA-256.
- [ ] Install, launch, upgrade, and uninstall/reinstall on supported Android versions.
- [ ] Verify first launch, notification permission, camera permission, and storage picker flows.

## Pairing and trust
- [ ] Pair two fresh installations by reciprocal QR and verify matching confirmation codes.
- [ ] Reject on either device and confirm neither side saves trust.
- [ ] Enter an incorrect code and confirm pairing fails closed.
- [ ] Reuse an expired or replayed QR and confirm it is rejected.
- [ ] Confirm the device is not trusted until both explicit approvals complete.
- [ ] Restart both apps and reconnect without QR pairing.
- [ ] Change IP address and Wi-Fi network, then reconnect using fresh authenticated sessions.
- [ ] Change display names and confirm identity remains tied to installation IDs and pinned credentials.
- [ ] Remove trust while the peer is reachable and confirm remote revocation and active-session closure.
- [ ] Remove trust while the peer is offline and confirm local removal, with no claim of remote confirmation.

## Auto Accept and consent
- [ ] Confirm Auto Accept is OFF by default.
- [ ] Confirm an unknown device cannot enable Auto Accept.
- [ ] Confirm an untrusted device cannot establish a transfer session.
- [ ] Confirm trusted devices still require consent when Auto Accept is OFF.
- [ ] Confirm Auto Accept is per trusted device and is disabled after trust removal.
- [ ] Confirm size, free-space/quota, filename, rate-limit, and integrity checks still apply to Auto Accept.
- [ ] Test Accept, Reject, timeout, notification actions, app backgrounding, and stale notifications after process restart.
- [ ] Revoke notification permission while receiving is active; confirm approval notification failure does not crash the service and requests fail closed on timeout.
- [ ] Test Android foreground-service restrictions and long-running transfer behavior on Android 14 and 15+.

## Transfers and storage
- [ ] Send one small file and multiple files in both directions.
- [ ] Test images, videos, documents, archives, APK files, and files with Unicode names.
- [ ] Test a large file near the configured limit and a file larger than the limit.
- [ ] Test SAF-selected files, SAF folder-to-ZIP, Android share-sheet single/multiple file intake, and custom receive folders.
- [ ] Test pause, resume, cancel, retry after disconnect, and screen-off transfer behavior.
- [ ] Disconnect during transfer and confirm no partial file is finalized; retry currently starts from byte zero.
- [ ] Simulate destination full, revoked SAF permission, read-only destination, and destination name collision.
- [ ] Verify the received SHA-256 independently against the sender's source.
- [ ] Confirm received ZIP files are not auto-extracted and generated archives reject traversal, duplicate, and file/directory path collisions.
- [ ] Confirm temporary files are removed after failed transfers and stale cleanup touches only Predrop-owned names.
- [ ] Confirm a successful transfer is not reported as failed if local queue cleanup fails.


## UI responsiveness and file intake
- [ ] Share a multi-gigabyte file from another app and confirm Predrop remains responsive while importing in the background.
- [ ] Recreate the Activity during share import and confirm the same share intent is not imported twice.
- [ ] Deny or revoke a SAF persistable grant and confirm the file is not queued as sendable.
- [ ] Fill the private inbox / run out of storage during share import and confirm partial imports are deleted and the user sees an actionable error.
- [ ] Verify truncated frame headers, truncated payloads, negative lengths, oversized lengths, and clean EOF are handled distinctly by the transfer framing tests.

## Network and security
- [ ] Test reachable same-Wi-Fi, phone hotspot, and USB-tethering networks where the OS exposes a peer-reachable interface.
- [ ] Confirm client/AP isolation is reported as a connectivity limitation rather than bypassed.
- [ ] Confirm public IPs and hostnames are rejected by manual-IP validation.
- [ ] Confirm TLS certificate mismatch, wrong peer identity, wrong secret, replayed nonce, malformed metadata, oversized chunks, and truncated transfers fail closed.
- [ ] Confirm unknown devices cannot trigger Auto Accept or bypass manual consent.
- [ ] Confirm request rate limits, bounded queues, and concurrent-session limits under load.
- [ ] Review Android logs for accidental disclosure of secrets, pairing codes, session tokens, or private paths.

## Performance and release decision
- [ ] Measure throughput, CPU, memory, battery use, and screen-off behavior on representative low-, mid-, and high-range devices.
- [ ] Repeat transfers to detect memory growth, leaked sockets, stuck foreground notifications, and wake-lock leaks.
- [ ] Review third-party dependency versions, licenses, and current security advisories.
- [ ] Do not call the Android MVP release-ready until all blocking checks pass and the project owner confirms real-device transfer tests.
