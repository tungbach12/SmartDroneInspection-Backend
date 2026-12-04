# SmartDroneHub Windows Companion Bridge

Zero-setup Windows System Tray bridge (`SmartDroneHubBridge.exe`) that reads read-only MAVLink telemetry locally and streams it over authenticated WebSocket (`wss://.../api/v1/ws/telemetry`) to SmartDroneInspection.

## What it does on launch

1. Installs itself into `%LocalAppData%\SmartDroneHubBridge\SmartDroneHubBridge.exe` (no admin/UAC required).
2. Registers the `smartdronehub://` URL protocol in `HKCU\Software\Classes\smartdronehub` and Windows startup in `HKCU\Software\Microsoft\Windows\CurrentVersion\Run`.
3. Listens locally for MAVLink v1/v2 on:
   - UDP `127.0.0.1:14551` (Mission Planner `Ctrl+F -> MAVLink` forwarding)
   - TCP `127.0.0.1:5762` / `5763` (ArduPilot SITL secondary serial ports)
   - Optional USB/COM Serial port selectable from the tray icon menu
4. Exposes a strictly origin-checked loopback status/pairing endpoint on `http://127.0.0.1:18551/` and handles `smartdronehub://connect?ticket=...&wsUrl=...` deep-links.

## Build & Self-Test (Windows)

```powershell
.\build.ps1 -SyncFrontend
```
