# Screen Stream

Aplikasi Android (Flutter) untuk menyiarkan layar HP ke browser/pemutar lain di
jaringan Wi-Fi yang sama lewat **MJPEG over HTTP** (dan audio internal lewat
WebSocket). Streaming berjalan di **foreground service native Kotlin**, sehingga
tetap hidup saat user pindah aplikasi, menekan Home, atau membuka Recents.

Versi saat ini: **1.1.3+7**.

## Fitur

- **Mulai / Stop** dengan consent *MediaProjection* (layar penuh di Android 14+).
- URL akses (IP lokal + port) dan **QR code** langsung tampil setelah mulai.
- Viewer web bawaan, tanpa CDN/internet: auto-reconnect, Fit/Fill, Fullscreen,
  Snapshot, indikator status Live/Terputus.
- **Audio internal aktif secara default** (Android 10+): `AudioPlaybackCapture`
  memakai consent yang sama; PCM 24 kHz mono dikirim lewat WebSocket `/audio`
  dan diputar dengan Web Audio API. Bisa dimatikan di Pengaturan.
  - Viewer mencoba autoplay saat dibuka; jika browser memblokir, suara aktif
    pada klik/tekan pertama di mana pun di halaman. Tombol *Aktifkan/Matikan
    Suara* tetap tersedia sebagai fallback.
- Endpoint HTTP:
  - `GET /` — viewer
  - `GET /stream.mjpeg` — video `multipart/x-mixed-replace`
  - `GET /audio` — WebSocket PCM 16-bit mono 24 kHz
  - `GET /snapshot.jpg` — frame terakhir
  - `GET /api/status` — JSON status (status, resolusi, fps, client, uptime, audio)
- **Token akses 6 digit aktif default**, dikirim via `?t=KODE` atau cookie.
  Tanpa/kode salah → `401`.
- Pengaturan: port (fallback otomatis jika bentrok), preset Hemat/Seimbang/Tajam,
  resolusi, FPS, kualitas JPEG, kode akses (regenerate), audio internal, opsi
  lanjut setelah swipe Recents.
- Foreground service + notifikasi persisten dengan aksi **Stop**; PARTIAL_WAKE_LOCK
  + WifiLock; penanganan rotasi, pergantian jaringan, dan penghentian proyeksi
  oleh sistem.
- Halaman bantuan: panduan baterai per merek HP, keterbatasan, dan troubleshooting.

## Pemakaian singkat

1. Install APK release di HP Android.
2. Buka aplikasi → **Mulai Streaming** → pilih **Entire screen** pada dialog Android.
3. Berikan izin notifikasi dan (untuk audio) `RECORD_AUDIO` saat diminta.
4. Perangkat lain di Wi-Fi yang sama membuka URL yang tampil, atau memindai QR.
5. Klik di halaman viewer jika suara belum langsung keluar (kebijakan autoplay browser).

## Arsitektur singkat

- `lib/` — UI Flutter (Riverpod) + `ScreenStreamController`.
  - MethodChannel: `com.example.screenstream/control`
  - EventChannel: `com.example.screenstream/events`
- `android/app/src/main/kotlin/com/example/screenstream/`:
  - `service/ScreenStreamService.kt` — foreground service & orkestrasi resource.
  - `capture/` — `ScreenCapturer`, `FrameEncoder`, `FrameBroadcaster`,
    `AudioCapturer`, `AudioBroadcaster`.
  - `server/StreamServer.kt` — Ktor CIO + WebSocket, binding `0.0.0.0`.
  - `net/NetworkMonitor.kt` — IP lokal via `ConnectivityManager` + fallback
    `NetworkInterface`.
  - `util/NotificationHelper.kt`, `bridge/ChannelBridge.kt`.
- Viewer statis: `android/app/src/main/assets/viewer/index.html`.
- Rincian desain dan milestone ada di [`plan.md`](plan.md).

## Build

```powershell
$env:GRADLE_USER_HOME='F:\gradle-home'   # hanya jika cache Gradle dipindah ke F:
flutter pub get
flutter analyze
flutter test
flutter build apk --debug
flutter build apk --release
flutter build appbundle --release
```

APK release ditandatangani dengan keystore self-signed
`android/app/screenstream-release.jks` (kredensial di `android/key.properties`).
Keduanya **tidak** masuk git. Jika tidak ada keystore lokal, build release
fallback ke debug key agar tetap bisa dijalankan.

> Catatan lingkungan: `compileSdk = 37` diperlukan `permission_handler_android`,
> dan `kotlin.incremental=false` mengatasi konflik path cache plugin (C:) dengan
> project (F:).

## Pengujian

Matriks uji fungsional dan non-fungsional ada di [`TEST_MATRIX.md`](TEST_MATRIX.md).
Skenario yang memerlukan perangkat nyata + LAN tidak bisa diverifikasi dari
emulator/web. Yang sudah lolos di workspace: `flutter analyze`, `flutter test`,
build debug/release/AAB. Start/stop, tampilan URL/QR, dan audio internal sudah
dicoba di perangkat V2207.

## Keterbatasan v1

- Hanya LAN; HTTP tidak terenkripsi.
- Audio internal hanya merekam aplikasi yang mengizinkan *playback capture*
  (butuh Android 10+ dan izin `RECORD_AUDIO`). Konten DRM/`FLAG_SECURE` tetap
  senyap.
- Video dari konten ber-DRM/`FLAG_SECURE` tampil hitam — batasan Android.
- Autoplay audio bergantung kebijakan browser; klik pertama diperlukan pada
  browser yang memblokir autoplay.
- Layar mati menghentikan frame; aktifkan *Stay awake while charging* atau jaga
  layar tetap menyala.
- OEM agresif mungkin mematikan proses; aktifkan pengecualian baterai/autostart.
- Di luar lingkup v1: audio mikrofon, perekaman ke file, akses internet/relay,
  kontrol jarak jauh, iOS.
