# Predrop Security Notes

- Never accept an incoming transfer silently from an unknown device.
- Pairing must require explicit user approval.
- Use short-lived pairing challenges and scoped session tokens.
- Keep trusted-device credentials in platform secure storage.
- Validate file names and destination paths; prevent path traversal.
- Write incoming data to a temporary location and finalize only after integrity verification.
- Verify completed files with SHA-256.
- Bind transfer services to local interfaces only; do not expose them to the public internet.
- Auto-accept, if enabled, must be limited to explicitly trusted devices and be off by default.
