# Predrop Local Transfer Protocol — Android implementation draft

Status: Android source modules are implemented for pairing, trusted TLS sessions, and one-file transfer. The protocol still requires interoperability tests and Windows implementation before release.

## Installation identity
- Each installation creates a random stable installation ID.
- Display names and IP addresses are labels/routing hints only, never identity.
- Device IDs are included in pairing and authenticated session transcripts.

## Reciprocal QR pairing
1. The first device creates a short-lived ticket containing its installation ID, display name, TLS certificate fingerprint, a fresh 256-bit pairing secret, and a fresh 256-bit nonce.
2. The second device scans the QR locally and creates a reciprocal ticket. It reuses the same one-time secret/nonce but includes its own installation ID and TLS certificate fingerprint.
3. The first device scans the reciprocal QR. Both devices now know the other device's certificate fingerprint and share the same one-time secret.
4. Both devices display the same short confirmation code. The code is for human comparison only; it is not an authentication secret.
5. Devices establish a mutually certificate-pinned TLS connection, then verify fresh HMAC-SHA-256 challenge-response proofs bound to both installation IDs, both nonces, protocol version, and role.
6. Each user must explicitly approve the matching code. Approval messages are exchanged over the authenticated session. Only after both users approve is the peer credential saved.
7. QR tickets expire quickly, are single-use per installation, and their in-memory secret material is cleared after pairing.

A QR ticket temporarily carries a one-time pairing secret. It is not a permanent credential and must never be reused after its short expiry. A scanned QR alone does not create a trusted device.

## Trusted reconnection
- Trusted devices store a peer secret and exact certificate fingerprint in encrypted Android Keystore-backed storage.
- Reconnection uses TLS 1.2+ with the stored peer certificate pin and a fresh HMAC challenge-response.
- Both peers verify the expected installation ID and fresh nonce.
- The peer secret is never sent over the network.
- A replay guard rejects repeated nonces. Session setup is authenticated once per connection, not once per file chunk.
- If certificate pinning or HMAC verification fails, close the connection. Never downgrade to cleartext or unauthenticated transport.

## Transfer session
- Every transfer control envelope carries protocol version `1`; peers reject missing or unsupported versions.
- Each transfer begins with a bounded metadata offer containing a random transfer ID, safe filename, and declared byte size.
- The receiver validates the metadata, available storage, and configured quota before prompting for approval.
- Auto Accept is consulted only after the peer has authenticated and is present in the trusted-device store with Auto Accept explicitly enabled.
- Unknown/untrusted devices cannot use Auto Accept. All non-auto-accepted requests require explicit receiver approval.
- File bytes are streamed in bounded chunks over the authenticated TLS connection.
- SHA-256 is calculated while receiving. The receiver writes to a temporary sibling file, verifies the declared size and final digest, and only then finalizes the file.
- Truncated, oversized, malformed, or hash-mismatched transfers must not be finalized.
- Authenticated data sessions enforce a bounded idle-read timeout; a stalled connection fails and the sender can retry from the beginning.
- Pause/resume/cancel controls are cooperative at chunk boundaries. Resume after connection loss is not yet implemented; retry currently restarts the file from byte zero.

## Discovery and local networking
- Android advertises the Predrop service type _predrop._tcp. through local network service discovery.
- The server binds to active local interface addresses, not a wildcard public listener.
- Manual IP is available for the temporary pairing handshake.
- Devices must have peer-to-peer reachability. Guest Wi-Fi/AP isolation can prevent discovery or transfer.

## Compatibility
- Protocol messages are versioned.
- Android and Windows must share canonical encodings, handshake vectors, and test fixtures before release.
- Unknown mandatory fields or unsupported security versions fail closed.
