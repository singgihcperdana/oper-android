# Oper — LAN File Transfer (Android APK)

Aplikasi Android Host untuk **Oper — LAN File Transfer** (Pure Java Native Android, tanpa WebView/Flutter).

## Fitur Utama
- **Auto-Start** saat aplikasi dibuka, lengkap dengan **Foreground Service** & `WifiLock` (serta tombol **Stop** cepat di notifikasi).
- **Auto-Stop** jika idle (`5m`, `15m`, `30m`, `Off`) yang otomatis berhenti menghitung mundur saat ada transfer aktif.
- **QR Code** terintegrasi ([QrCodeGenerator.java](app/src/main/java/com/oper/lantransfer/QrCodeGenerator.java)) + tombol **Copy URL**.
- **2-Way Offline Web Server** ([OperHttpServer.java](app/src/main/java/com/oper/lantransfer/OperHttpServer.java)):
  - Upload dari tamu otomatis tersimpan ke folder **`Download/Oper`** (streaming 64 KB).
  - Tamu hanya bisa mengunduh file yang dipilih Host lewat **Shared files → Pick files to share**.
  - **Recent activity** menampilkan progress `%`, kecepatan `MB/s`, serta IP & info perangkat tamu (`User-Agent`).

## Cara Build APK Tanpa Android Studio

1. Pastikan **Android SDK** sudah terpasang (misal di `C:\Android\Sdk`) dengan paket:
   ```powershell
   sdkmanager "platforms;android-35" "build-tools;35.0.0" "platform-tools"
   ```
2. Buat file `android/local.properties` berisi lokasi SDK Anda:
   ```properties
   sdk.dir=C:\\Android\\Sdk
   ```
3. Build APK dari folder `android/`:
   ```powershell
   cd android
   gradle assembleDebug
   ```
   *(Catatan: Jika Gradle global Anda versi 9.x tidak cocok dengan AGP 8.7.3, gunakan Gradle 8.9–8.11 atau jalankan build via GitHub Actions di `.github/workflows/build-apk.yml`).*
4. Install ke HP Android (USB Debugging aktif):
   ```powershell
   adb install -r app\build\outputs\apk\debug\app-debug.apk
   ```
