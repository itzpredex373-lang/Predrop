# Predrop Local Transfer Protocol — Draft

Status: design contract; implementation and interoperability tests are pending.

## Identity and pairing

- Each installation creates a random stable installation ID. Display names and IP addresses are labels/routing hints only, never identity.
- Pairing uses a short-lived, one-time challenge and explicit approval on both devices.
- The pairing exchange must authenticate both endpoints and establish a fresh 256-bit peer secret. Do not transmit a reusable secret in a QR code or in plaintext over the LAN.
- A QR code may carry a short-lived pairing rendezvous payload, not a permanent credential.
- The user separately opts into “Trust this device”. Without that action, the pairing is temporary.

## Trusted reconnection

- Discover peers over the local network, then authenticate the peer using a fresh random challenge and HMAC-SHA-256 challenge response derived from the saved peer secret.
- Bind the handshake to both installation IDs, protocol version, and both nonces to prevent cross-device and replay attacks.
- Derive fresh session keys using HKDF-SHA-256 from the peer secret and handshake transcript.
- Never send the peer secret itself.
- Enforce nonce uniqueness and reject expired/reused challenges.
- Use the authenticated handshake to verify the TLS peer identity. Use TLS 1.2+ and pin the peer certificate/public key established at pairing.
- If identity verification fails, stop; do not fall back to plain HTTP or unauthenticated mode.

## Transfer session

- Authenticate once per connection/session, not once per chunk.
- Each transfer request includes a random transfer ID, safe metadata, declared size, and a content hash.
- Enforce per-file and per-session quotas before accepting data.
- Stream bounded chunks over the authenticated TLS connection. Chunk indexes and offsets must be validated.
- Calculate SHA-256 incrementally while receiving.
- Resume only after re-authentication and verification of the existing partial file's identity, size, and completed chunk map.
- Finalize by atomic move only after expected size and final SHA-256 match.

## Auto Accept

- The receiver checks that the authenticated installation ID is in its trusted-device store.
- Auto Accept is consulted only after successful authentication and only for that exact trusted device.
- Unknown/untrusted peers always receive a manual Accept/Reject prompt.
- Auto Accept never bypasses quotas, file/path validation, integrity verification, or safe storage rules.

## Compatibility

- Protocol messages are versioned.
- Unknown mandatory fields or unsupported security versions fail closed.
- Android and Windows must share the same canonical encoding, handshake vectors, and test fixtures before release.
