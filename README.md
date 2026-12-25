# Predrop

**Simple, free file sharing between Android and Windows.**

Predrop is designed for direct transfers over a reachable local network. No account, cloud storage, or internet connection is needed when both devices can reach each other.

## Simple user experience

1. Open Predrop on both devices.
2. Pick the nearby device, scan its QR code, or enter its local IP.
3. Select files or share them to Predrop from another app.
4. The receiving device chooses **Accept** or **Reject**.
5. Watch transfer progress and verify the completed files.

The interface should stay minimal: nearby devices, send/receive, transfer progress, and settings. Avoid clutter and unnecessary dashboards.

## Core features

- Android ↔ Windows two-way transfers.
- Multiple files and folders.
- Wi-Fi and Android hotspot support when peer-to-peer connectivity is available.
- QR pairing and manual IP fallback.
- Receiver consent, with optional auto-accept for trusted paired devices.
- Transfer progress, retry/resume, and SHA-256 integrity checks.
- Android share-sheet integration.
- Windows system-tray experience and, in a later milestone, File Explorer context-menu integration.

## Platform plan

- **Android:** Kotlin app, native share intents, and a foreground transfer service.
- **Windows:** .NET background service and a lightweight tray app.
- **Shared protocol:** local device discovery, secure pairing, and chunked file transfer.

## Network limitations

Both devices need a working network path to each other. Some routers and hotspots enable client isolation, which blocks device-to-device connections. USB tethering is usable only when the operating systems expose a reachable local network interface.

## MVP roadmap

1. Define the transfer protocol and security model.
2. Build the local transfer engine with pairing, progress, and checksum verification.
3. Build the Android sender/receiver and share-sheet flow.
4. Build the Windows sender/receiver and tray app.
5. Test real transfers, then add resume/retry and native Explorer integration.

**First release target:** reliable two-way Android ↔ Windows file transfer over the same reachable Wi-Fi or hotspot, with a clean and simple UI.
