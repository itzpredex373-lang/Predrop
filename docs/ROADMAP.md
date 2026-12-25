# Predrop Roadmap

## Phase 1 — Foundation
- Confirm protocol, folder structure, and security boundaries.
- Keep the UI minimal and consistent across platforms.

## Phase 2 — Local transfer engine
- Discover Predrop peers on the local network.
- Pair with QR code or manual IP.
- Stream files in chunks with progress reporting.
- Verify SHA-256 after transfer.

## Phase 3 — Android MVP
- Nearby devices and send/receive screens.
- Android ACTION_SEND and ACTION_SEND_MULTIPLE support.
- Foreground service and persistent transfer notification.

## Phase 4 — Windows MVP
- Lightweight desktop/tray UI.
- Background receive service.
- Send files and folders to paired Android devices.

## Phase 5 — Reliability and integration
- Accept/reject incoming transfers.
- Retry and resume interrupted transfers.
- Trusted devices and optional auto-accept.
- Windows Explorer context-menu integration.

## Release gate
Do not call the MVP complete until Android-to-Windows and Windows-to-Android transfers both pass real-device tests on Wi-Fi and hotspot networks.
