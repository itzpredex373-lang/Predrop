# Predrop Security Architecture

This is the implementation contract for the Android-first release. A feature is not complete merely because it is described here; it must be implemented and tested on real devices.

## Security goals

- Only devices that complete reciprocal QR pairing and two-sided approval can create authenticated sessions.
- A device marked Trusted remains saved across app restarts and network/IP changes.
- Trusted-device reconnection must not require repeating QR pairing, but must perform a fresh cryptographic session handshake.
- Auto Accept is available only for a device that is currently Trusted. It is off by default and configured per trusted device.
- Unknown devices cannot start a transfer session before pairing. Trusted devices require receiver approval unless Auto Accept is explicitly enabled for that device.
- File data is encrypted in transit, validated, written to temporary storage, and finalized only after integrity checks.

## Trusted-device lifecycle

1. Reciprocal, short-lived QR tickets exchange a one-time 256-bit pairing secret and both certificate fingerprints. The QR ticket expires and is replay-checked; it is not a persistent credential.
2. Both devices establish mutually pinned TLS and verify fresh HMAC challenge-response proofs. Both users must approve the matching confirmation code before trust is saved.
3. The user must separately choose “Trust this device” before the credential is persisted.
4. Android stores the credential encrypted using AES-256-GCM with a non-exportable Android Keystore key. Windows will use Windows Credential Manager/DPAPI.
5. Reconnection uses the saved peer identity and a fresh challenge-response handshake. The peer secret is never sent over the network.
6. Each connection gets a new session key/token with limited scope and lifetime. IP address and display name are not identity.
7. Removing trust deletes the local credential, disables Auto Accept, closes local sessions, and sends an authenticated remote revocation request when the peer is reachable. Offline peers cannot be updated until a later successful connection.
8. If local secure storage is invalidated or cannot be decrypted, fail closed and require pairing again. Never silently downgrade to unauthenticated transfer.

## Auto Accept policy

- Default: OFF.
- UI/API must not offer an enabled state for an unknown or untrusted device.
- Enabling is a per-device action after the device is trusted.
- Every incoming request must authenticate the peer before the Auto Accept policy is consulted.
- Auto Accept must still enforce file-size limits, storage limits, path validation, rate limits, and safe handling. It does not mean accepting arbitrary paths or bypassing validation.
- Removing trust, credential failure, or device reset immediately disables Auto Accept.

## Transfer performance policy

- Perform device authentication at connection/session setup, not for every data chunk.
- Reuse a live authenticated TLS connection for a transfer session.
- Use TLS 1.2+ (TLS 1.3 where supported) with exact certificate fingerprint pinning exchanged during reciprocal QR pairing. Never disable certificate validation to make local TLS work.
- Stream data with bounded buffers and adaptive chunk sizes. Avoid loading whole files into memory.
- Hash while streaming; compare the final SHA-256 before finalizing the temporary file (use atomic rename where the destination provider supports it).
- Do not recompress already-compressed formats by default.
- Benchmark encryption, hashing, storage, and network separately. Do not claim a speed target until tested on representative devices.

## Network boundaries

- Bind listeners only to intended local network interfaces.
- Do not expose a public-internet listener or ask users to open router ports.
- Treat every LAN peer as untrusted until authenticated.
- Use explicit firewall/network permissions and close listeners when not receiving.
- Android manifest must not enable cleartext traffic. Local transfer must use authenticated TLS.

## File and resource safety

- Canonicalize and validate every destination path; reject traversal, absolute paths, reserved names, and symlink escapes.
- Use platform file pickers/SAF and user-selected destinations.
- Write to an app-controlled temporary file, enforce quotas and free-space checks, verify size and SHA-256, then atomically finalize where supported.
- Validate generated archive entry paths, reject case-insensitive duplicates and file/directory prefix collisions, and never auto-extract received archives.
- Authenticated transfer sessions apply a bounded idle-read timeout so stalled trusted peers cannot occupy receive workers indefinitely.
- Apply per-peer request rate limits, bounded worker queues, maximum concurrent sessions, file-size limits, and bounded memory buffers.
- Never log file contents, secrets, pairing codes, session tokens, or private paths.

## Android implementation notes

- Trusted-device data uses the Android TrustedDeviceStore and Android Keystore AES-GCM.
- allowBackup=false prevents trusted credentials from being copied through Android backup.
- Cleartext network traffic is disabled in the manifest.
- Secret bytes returned for a handshake must be cleared by the caller as soon as practical.
- Android Keystore key loss/invalidation must fail closed and require re-pairing.

## Release security gates

- Pairing approval and trust are separate user actions.
- Unknown device cannot enable Auto Accept.
- Trusted reconnect succeeds without QR pairing and rejects wrong secrets/replayed challenges.
- Revoking trust disables Auto Accept and rejects subsequent sessions.
- TLS certificate validation and peer identity pinning are enforced.
- Tampered, truncated, oversized, traversal-path, and malformed archive inputs are rejected safely.
- SHA-256 mismatch never finalizes the file.
- Rate-limit, storage-quota, and concurrent-session tests pass.
- Static analysis, dependency vulnerability review, and real-device security tests pass.

## Current implementation status

Implemented Android source modules include encrypted trusted-device storage, installation identity, reciprocal QR pairing, on-device QR generation/scanning, one-time ticket replay protection, mutual certificate-pinned TLS pairing, HMAC challenge-response, trusted-peer TLS reconnection, private-interface-only local service discovery/advertisement, a foreground transfer service with screen-off wake-lock handling, receiver consent notifications, bounded file streaming, idle-read timeouts, temporary-file reservation before acceptance, SHA-256 verification, temporary-file finalization, handshake-secret zeroization, cooperative pause/resume/cancel controls, live progress/speed/ETA, persistent transfer history, SAF receive-folder support, bounded folder-to-ZIP packaging with portable path-collision validation, per-peer request limits, idle-read timeouts, stale-file cleanup, and best-effort remote trust revocation with active-session closure.

Important remaining gaps:
- Source has not yet been built or run on a real Android device. Unit tests have been added but have not been executed.
- Remote revocation is an authenticated best-effort request; an offline peer cannot be updated until it reconnects.
- Safe resume from the last verified offset after a connection drop remains pending. Queue retry currently restarts the file from the beginning.
- The current implementation has not undergone a dependency audit, static analysis, interoperability testing, or independent security review.

Do not describe Predrop as audited, vulnerability-free, or release-ready until the release gates pass.
