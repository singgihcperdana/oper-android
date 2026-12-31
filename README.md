# Oper - Local File Sharing (Android)

An offline-first **Android Host** application for **Oper - Local File Sharing**, built with Pure Java Native Android (no WebView or Flutter) and a custom `ServerSocket` HTTP/1.1 server.

## Features
- **Auto-Start on Launch:** Automatically starts the local HTTP server when the app opens, backed by a **Foreground Service** (`OperForegroundService`) and `WifiLock` with a persistent notification (**Open** / **Stop** actions).
- **Scannable QR Code & Local URL:** Built-in pure Java QR code generator ([QrCodeGenerator.java](app/src/main/java/com/oper/lantransfer/QrCodeGenerator.java)) with a **Copy URL** button; guests only need any mobile or desktop browser on the same Wi-Fi/Hotspot.
- **2-Way Offline File Transfer** ([OperHttpServer.java](app/src/main/java/com/oper/lantransfer/OperHttpServer.java)):
  - **Receive (Guest → Host):** Files uploaded from guest browsers are streamed in 64 KB chunks directly into **`Download/Oper`** (via `MediaStore.Downloads` on Android 10+ and `Environment.DIRECTORY_DOWNLOADS` on Android 8–9).
  - **Send (Host → Guest):** Guests can only view and download files you explicitly pick via the collapsible **Shared files → + Pick files to share** panel.
- **Collapsible Activity Feed:** **Recent activity** tracks live transfer progress (`%`), transfer speed (`MB/s`), guest device/IP info, and saved path (`Download/Oper/...`), with tap-to-open for received files and an **Open Downloads** shortcut.
- **Optional 4-Digit PIN:** Toggle PIN protection on public Wi-Fi; QR codes include `?pin=` for instant scan-to-join while manual URL entry prompts for the PIN.
- **2-Way Quick Note & Auto-Sync:** Stacked note/link feed between Host and Guest browsers with sender labels and automatic 3-second file/note sync.
- **100% Offline Guest Web UI:** Served from [app/src/main/assets/web/index.html](app/src/main/assets/web/index.html) with zero external CDN or font dependencies.

## Screenshots

| Android Host | Guest Web |
| :---: | :---: |
| <img src="docs/screenshots/host.png" alt="Android Host" width="280" /> | <img src="docs/screenshots/guest-web.png" alt="Guest Web" width="280" /> |

## Prerequisites
- **JDK 17+** (tested with JDK 21)
- **Gradle** (tested with Gradle 9.9.4)
- **Android SDK** (`platforms;android-35`, `build-tools;35.0.0`, `platform-tools`)

## Build & Run (Without Android Studio)

1. Create `local.properties` in the project root (`oper-android/`) pointing to your Android SDK:
   ```properties
   sdk.dir=C:/Android/sdk
   ```
2. Build the debug APK:
   ```powershell
   gradle assembleDebug
   ```
   The APK will be generated at `app\build\outputs\apk\debug\app-debug.apk`.
3. Install and launch on a connected Android device (or emulator) with USB Debugging enabled:
   ```powershell
   adb install -r app\build\outputs\apk\debug\app-debug.apk
   adb shell am start -n com.oper.lantransfer/.MainActivity
   ```

## Testing on Android Emulator
Because the Android Emulator runs behind an isolated NAT (`10.0.2.15`), forward port `8080` to test the Guest Web UI from your computer's browser:
```powershell
adb forward tcp:8080 tcp:8080
```
Then open `http://localhost:8080` in your browser.
