# Screen Stream

Aplikasi Android (Flutter) untuk menyiarkan layar HP ke browser/pemutar lain di
jaringan Wi-Fi yang sama melalui MJPEG over HTTP. Streaming berjalan di
**foreground service native Kotlin**, sehingga tetap hidup saat user pindah
aplikasi, menekan Home, atau membuka Recents.

## Fitur v1

- Tombol **Mulai** → consent *MediaProjection* (layar penuh di Android 14+) →
  URL akses + QR code langsung tampil.
- Viewer web bawaan (tanpa CDN/internet): auto-reconnect, Fit/Fill, Fullscreen,
  Snapshot, indikator status.
- Endpoint: `/`, `/stream.mjpeg`, `/snapshot.jpg`, `/api/status`.
- Token akses aktif default (6 digit), dikirim lewat `?t=` atau cookie;
  tanpa token → `401`.
- Pengaturan: port (fallback otomatis jika bentrok), preset Hemat/Seimbang/Tajam,
  resolusi, FPS, kualitas JPEG, kode akses, opsi lanjut setelah swipe Recents.
- Foreground service + notifikasi persisten dengan aksi **Stop**; WakeLock &
  WifiLock; penanganan rotasi, pergantian jaringan, dan penghentian proyeksi
  oleh sistem.
- **Audio internal (default aktif, bisa dimatikan):** `AudioPlaybackCapture` (Android 10+)
  direkam lewat consent yang sama dan dikirim sebagai PCM 24 kHz mono ke browser
  lewat WebSocket `/audio`; viewer memakai Web Audio API. Viewer mencoba
  autoplay saat dibuka; jika browser memblokirnya, suara langsung aktif pada
  klik pertama di mana pun di halaman (tombol *Aktifkan Suara* tetap ada
  sebagai fallback).
- Halaman bantuan: panduan baterai per merek HP dan keterbatasan yang diketahui.

## Arsitektur singkat

- `lib/` — UI Flutter (Riverpod), kontrol lewat MethodChannel
  `com.example.screenstream/control` dan EventChannel
  `com.example.screenstream/events`.
- `android/app/src/main/kotlin/com/example/screenstream/` — service,
  ScreenCapturer, FrameEncoder, FrameBroadcaster, StreamServer (Ktor CIO),
  NetworkMonitor, NotificationHelper.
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
Ganti password/keystore sebelum distribusi publik.

> Catatan lingkungan: `compileSdk = 37` diperlukan `permission_handler_android`,
> dan `kotlin.incremental=false` mengatasi konflik path cache plugin (C:) dengan
> project (F:).

## Pengujian

Matriks uji fungsional dan non-fungsional ada di [`TEST_MATRIX.md`](TEST_MATRIX.md).
Sebagian besar skenario memerlukan perangkat Android nyata dan jaringan LAN;
tidak bisa diverifikasi dari emulator/web.

## Keterbatasan v1

- Video saja (audio ditunda ke roadmap).
- Hanya LAN, HTTP tidak terenkripsi.
- Audio internal hanya untuk aplikasi yang mengizinkan *playback capture*;
  konten DRM/FLAG_SECURE tetap senyap. Perlu izin `RECORD_AUDIO`.
- Layar mati menghentikan frame; konten `FLAG_SECURE` tampil hitam.
- OEM agresif mungkin mematikan proses; aktifkan pengecualian baterai/autostart.
