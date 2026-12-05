# PLAN: Aplikasi Android Screen Streaming (Flutter) via Jaringan Lokal

> Dokumen perancangan. Status: **Draft v1**.
> Target: aplikasi Android yang merekam layar dan menyiarkannya ke browser/pemutar lain di jaringan Wi-Fi yang sama lewat alamat IP lokal (contoh `http://192.168.1.23:8080`). Streaming **tetap berjalan walaupun user berpindah aplikasi**, dan baru berhenti ketika aplikasi benar-benar ditutup / dihentikan.

---

## 1. Tujuan & Ruang Lingkup

### 1.1 Tujuan
1. User menekan tombol **Mulai** → izin rekam layar diminta → layar mulai disiarkan.
2. Aplikasi menampilkan URL akses (IP lokal + port) beserta QR code.
3. Perangkat lain di LAN membuka URL tersebut di browser dan langsung melihat layar secara live.
4. Streaming tetap hidup saat user membuka aplikasi lain, menekan Home, atau membuka recent apps.
5. Streaming berhenti bersih (semua resource dilepas) saat user menekan **Stop**, menekan aksi *Stop* di notifikasi, atau aplikasi benar-benar ditutup.

### 1.2 Di Dalam Lingkup (v1)
- Capture layar penuh (video saja).
- Server HTTP di dalam aplikasi, bind ke semua interface (`0.0.0.0`).
- Viewer web bawaan (HTML statis yang disajikan oleh aplikasi, tanpa CDN/internet).
- Pengaturan: port, resolusi, FPS, kualitas, kode akses.
- Foreground service + notifikasi persisten.
- Penanganan rotasi layar, pergantian jaringan, dan penghentian proyeksi oleh sistem.

### 1.3 Di Luar Lingkup (v1)
- Audio internal/mikrofon (lihat roadmap).
- Akses lewat internet / di luar LAN (tanpa relay/TURN).
- Kontrol jarak jauh (input balik ke perangkat).
- iOS (batasan platform; fokus Android saja).
- Perekaman ke file.

---

## 2. Keputusan Teknis Utama

| # | Topik | Keputusan | Alasan |
|---|-------|-----------|--------|
| D1 | Tempat server & capture berjalan | **Native Kotlin di dalam Foreground Service**, bukan di isolate Dart | Activity/Flutter engine bisa dihancurkan sistem saat di background. Service native tetap hidup selama notifikasi foreground aktif. Ini inti dari syarat "tetap jalan saat pindah aplikasi". |
| D2 | Peran Flutter | **UI + kontrol** lewat `MethodChannel`/`EventChannel` | Flutter tidak mengakses `MediaProjection` langsung; cukup sebagai antarmuka. |
| D3 | Protokol streaming v1 | **MJPEG over HTTP** (`multipart/x-mixed-replace`) | Paling sederhana, bisa dibuka di semua browser dengan `<img>`, juga VLC. Tidak butuh secure context. Latensi rendah-sedang. |
| D4 | Pipeline capture v1 | `MediaProjection` → `VirtualDisplay` → `ImageReader` (RGBA_8888) → JPEG | Mudah di-throttle FPS, mudah di-debug. |
| D5 | HTTP server | **Ktor server (CIO engine)** | Coroutine-native, mendukung streaming response & WebSocket. Alternatif ringan: NanoHTTPD. |
| D6 | Pembagian frame ke banyak client | `SharedFlow` dengan `DROP_OLDEST` | Client lambat tidak menahan client lain dan memori tidak membengkak. |
| D7 | Akses | Kode akses (token) **aktif secara default**, bisa dimatikan | Layar HP berisi data sensitif; siapa pun di LAN bisa membuka URL jika tanpa proteksi. |
| D8 | Perilaku saat di-swipe dari Recents | **Streaming berhenti** (default), opsi untuk melanjutkan | Interpretasi "benar-benar di-close". Lihat bagian 12 (pertanyaan terbuka). |
| D9 | Upgrade jalur lanjut (v2) | H.264 (`MediaCodec`) via WebSocket + JMuxer/MSE di browser, atau WebRTC | Bandwidth lebih hemat dan FPS lebih tinggi. Catatan: WebCodecs butuh secure context (HTTPS), sedangkan LAN umumnya HTTP, jadi MSE/JMuxer atau WebRTC lebih cocok. |

---

## 3. Arsitektur

```
┌───────────────────────── Perangkat Android ─────────────────────────┐
│                                                                     │
│  Flutter UI (Dart)                                                  │
│   ├─ HomePage / SettingsPage / HelpPage                             │
│   └─ ScreenStreamController ──MethodChannel / EventChannel──┐       │
│                                                             │       │
│  MainActivity (Kotlin)  ← bisa hancur kapan saja            │       │
│   ├─ minta izin MediaProjection (consent dialog)            │       │
│   └─ ChannelBridge ◄────────────────────────────────────────┘       │
│            │ start/stop intent            ▲ StateFlow                │
│            ▼                              │                         │
│  ScreenStreamService (Foreground, type = mediaProjection)           │
│   ├─ MediaProjection ─► VirtualDisplay ─► ImageReader               │
│   ├─ FrameEncoder (RGBA → JPEG, throttle FPS, skip jika 0 client)   │
│   ├─ FrameBroadcaster (SharedFlow, DROP_OLDEST)                     │
│   ├─ StreamServer (Ktor CIO, 0.0.0.0:PORT)                          │
│   │    ├─ GET /               → viewer (assets)                     │
│   │    ├─ GET /stream.mjpeg   → multipart MJPEG                     │
│   │    ├─ GET /snapshot.jpg   → frame terakhir                      │
│   │    └─ GET /api/status     → JSON status                         │
│   ├─ NetworkMonitor (IP lokal, perubahan jaringan)                  │
│   ├─ WakeLock (CPU) + WifiLock                                      │
│   └─ StreamingStateHolder (object singleton, StateFlow)             │
└───────────────────────────────┬─────────────────────────────────────┘
                                │ Wi-Fi / Hotspot
              Browser / VLC  →  http://192.168.x.x:8080/?t=KODE
```

**Prinsip penting:** seluruh state yang menentukan hidup-matinya streaming berada di `ScreenStreamService`. UI hanya *mengamati* dan *memerintah*. Jika Activity hancur lalu dibuka lagi, UI cukup memanggil `getState()` untuk sinkron kembali.

---

## 4. Batasan Android yang Wajib Ditangani

| Isu | Penanganan |
|-----|------------|
| Android 10+ : capture layar harus dari foreground service | Service dengan `foregroundServiceType="mediaProjection"`. |
| Android 14+ (API 34): izin `FOREGROUND_SERVICE_MEDIA_PROJECTION` | Deklarasikan di manifest. |
| Android 14+: `startForeground()` dengan tipe `mediaProjection` harus dipanggil **sebelum** `getMediaProjection()` | Urutan di service: `startForeground` → `getMediaProjection`. |
| Android 14+: `MediaProjection.Callback` wajib didaftarkan **sebelum** `createVirtualDisplay()` | `registerCallback()` dulu, baru buat `VirtualDisplay`. |
| Android 14+: token/result consent **sekali pakai** | Setiap start baru = minta consent baru. Jangan simpan `resultData` untuk dipakai ulang. |
| Android 14+: dialog menawarkan "Share one app" vs "Entire screen" | Pakai `createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())` (API 34+) agar hanya layar penuh. Jika user hanya membagikan satu aplikasi, berpindah aplikasi akan menghentikan tampilan, padahal itu syarat utama. |
| Android 13+: izin notifikasi runtime | Minta `POST_NOTIFICATIONS` sebelum start (service tetap jalan tanpa izin, tapi notifikasi tidak terlihat). |
| Android 12+: start foreground service dari background dibatasi | Start service **saat Activity masih di foreground**, tepat setelah consent diterima. |
| Sistem bisa menghentikan proyeksi (user menekan chip/status bar, sesi berakhir, perangkat terkunci pada versi tertentu) | Selalu tangani `MediaProjection.Callback.onStop()`: hentikan server, update state, tutup notifikasi. |
| Layar mati → frame berhenti | Tidak bisa dicegah dari aplikasi. Dokumentasikan; sarankan "Stay awake while charging" di Developer Options atau jaga layar tetap menyala. |
| Aplikasi dengan `FLAG_SECURE` (perbankan, DRM) tampil hitam | Batasan sistem. Tampilkan di halaman bantuan. |
| OEM agresif mematikan proses (Xiaomi, Oppo, Vivo, Samsung, Huawei) | Panduan di Help page + tombol buka pengaturan *battery optimization* / *autostart*. |

---

## 5. Struktur Proyek

```
screen_stream/
├─ pubspec.yaml
├─ plan.md
├─ lib/
│  ├─ main.dart
│  ├─ app.dart
│  ├─ core/
│  │  ├─ channels.dart              # nama channel + parsing event
│  │  └─ stream_config.dart         # model konfigurasi
│  ├─ data/
│  │  └─ settings_repository.dart   # shared_preferences
│  ├─ services/
│  │  └─ screen_stream_controller.dart
│  ├─ state/
│  │  └─ stream_state.dart          # model state + provider
│  └─ ui/
│     ├─ home_page.dart
│     ├─ settings_page.dart
│     ├─ help_page.dart
│     └─ widgets/ (url_card.dart, qr_card.dart, status_chip.dart)
└─ android/app/src/main/
   ├─ AndroidManifest.xml
   ├─ assets/viewer/index.html
   └─ kotlin/com/example/screenstream/
      ├─ MainActivity.kt
      ├─ bridge/ChannelBridge.kt
      ├─ service/ScreenStreamService.kt
      ├─ service/StreamingStateHolder.kt
      ├─ capture/ScreenCapturer.kt
      ├─ capture/FrameEncoder.kt
      ├─ capture/FrameBroadcaster.kt
      ├─ server/StreamServer.kt
      ├─ net/NetworkMonitor.kt
      └─ util/NotificationHelper.kt
```

> Ganti `com.example.screenstream` dengan application ID yang sebenarnya.

---

## 6. Spesifikasi Komponen

### 6.1 Konfigurasi (`StreamConfig`)

| Field | Default | Rentang | Keterangan |
|-------|---------|---------|------------|
| `port` | 8080 | 1024–65535 | Jika bentrok, coba port berikutnya lalu tampilkan port yang dipakai. |
| `maxLongSide` | 1280 | 480 / 720 / 1280 / 1920 / native | Sisi terpanjang setelah di-scale; rasio aspek dipertahankan, dimensi dibulatkan ke genap. |
| `fps` | 15 | 5–30 | Batas atas; frame hanya dikirim jika layar berubah atau keepalive. |
| `jpegQuality` | 65 | 30–90 | Trade-off bandwidth vs ketajaman. |
| `accessCodeEnabled` | true | bool | Jika true, request tanpa token → `401`. |
| `accessCode` | acak 6 digit | string | Dibuat saat pertama install, bisa diganti. |
| `continueAfterTaskRemoved` | false | bool | Lihat D8. |

Preset cepat di UI: **Hemat** (480p/10fps/q50), **Seimbang** (720p/15fps/q65), **Tajam** (1080p/20fps/q75).

### 6.2 Kontrak Platform Channel

**MethodChannel** `com.example.screenstream/control`

| Method | Argumen | Hasil | Keterangan |
|--------|---------|-------|------------|
| `startStreaming` | `Map` config | `{ok: bool, error?: string}` | Memicu consent MediaProjection → start service. Hasil dikirim setelah consent selesai (diterima/ditolak). |
| `stopStreaming` | – | `ok` | Kirim `ACTION_STOP` ke service. |
| `getState` | – | `Map` state | Dipakai saat UI dibuka kembali. |
| `updateConfig` | `Map` config | `ok` | Perubahan yang bisa diterapkan langsung: fps, kualitas, kode akses. Perubahan resolusi/port memerlukan restart stream. |
| `isIgnoringBatteryOptimizations` | – | `bool` | |
| `requestIgnoreBatteryOptimizations` | – | `ok` | Buka dialog sistem / halaman pengaturan. |

**EventChannel** `com.example.screenstream/events` → stream `Map`:

```json
{
  "status": "idle | requesting | starting | streaming | stopping | error",
  "urls": ["http://192.168.1.23:8080/?t=482913"],
  "port": 8080,
  "width": 720, "height": 1600, "fps": 15,
  "clients": 2,
  "startedAtMs": 1733212345000,
  "error": null
}
```

### 6.3 `ScreenStreamService` (Kotlin)

Tanggung jawab: memiliki `MediaProjection`, `VirtualDisplay`, encoder, server, WakeLock/WifiLock, notifikasi.

```kotlin
class ScreenStreamService : Service() {

    companion object {
        const val ACTION_START = "com.example.screenstream.START"
        const val ACTION_STOP  = "com.example.screenstream.STOP"
        const val EXTRA_RESULT_CODE = "resultCode"
        const val EXTRA_RESULT_DATA = "resultData"
        const val EXTRA_CONFIG = "config"
        const val NOTIF_ID = 1001
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startStreaming(intent)
            ACTION_STOP  -> stopStreaming("user_stop")
        }
        // Token MediaProjection sekali pakai, jadi restart otomatis tidak berguna.
        return START_NOT_STICKY
    }

    private fun startStreaming(intent: Intent) {
        val config = StreamConfig.fromBundle(intent.getBundleExtra(EXTRA_CONFIG))
        val notif = NotificationHelper.build(this, urlText = "Menyiapkan…")

        // 1) WAJIB sebelum getMediaProjection() pada Android 14+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        // 2) Ambil projection dari hasil consent
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val resultData: Intent = intent.getParcelableExtra(EXTRA_RESULT_DATA) ?: return fail("no_consent")
        val mpm = getSystemService(MediaProjectionManager::class.java)
        projection = mpm.getMediaProjection(resultCode, resultData)

        // 3) Callback WAJIB didaftarkan sebelum createVirtualDisplay()
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() = stopStreaming("projection_stopped")
        }, handler)

        acquireLocks()
        capturer.start(projection, config, broadcaster)
        server.start(config, broadcaster)
        networkMonitor.start { urls -> updateNotificationAndState(urls) }
        StreamingStateHolder.update { it.copy(status = Status.STREAMING) }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!config.continueAfterTaskRemoved) stopStreaming("task_removed")
        super.onTaskRemoved(rootIntent)
    }

    private fun stopStreaming(reason: String) { /* urutan teardown, lihat 8.3 */ }
}
```

Deklarasi manifest untuk service (lihat bagian 7):
`android:stopWithTask="true"` bila `continueAfterTaskRemoved=false`; atur `false` bila opsi dinyalakan (nilai manifest statis, jadi pertahankan `onTaskRemoved` sebagai kontrol utama dan set `stopWithTask="false"` agar callback selalu dipanggil).

### 6.4 `ScreenCapturer`

- Hitung ukuran target dari `DisplayMetrics` nyata (`WindowManager.currentWindowMetrics` / `getRealMetrics`) dan `maxLongSide`; bulatkan ke bilangan genap.
- `ImageReader.newInstance(w, h, PixelFormat.RGBA_8888, 2)`.
- `createVirtualDisplay("screenstream", w, h, dpi, DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, imageReader.surface, null, handler)`.
- Semua callback berjalan di `HandlerThread` khusus (bukan main thread).
- Listener rotasi (`DisplayManager.DisplayListener`): saat orientasi berubah, hitung ulang ukuran, buat `ImageReader` baru lalu `virtualDisplay.resize(...)` + `setSurface(...)`, tutup reader lama.

```kotlin
imageReader.setOnImageAvailableListener({ reader ->
    val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
    try {
        val now = SystemClock.elapsedRealtime()
        if (broadcaster.clientCount == 0) return@setOnImageAvailableListener   // hemat CPU/baterai
        if (now - lastFrameAt < minIntervalMs) return@setOnImageAvailableListener // throttle FPS
        lastFrameAt = now
        encoder.encode(image)?.let(broadcaster::emit)
    } finally {
        image.close()
    }
}, handler)
```

### 6.5 `FrameEncoder`

- Ambil `planes[0]`; `rowStride` biasanya lebih besar dari `width * 4` (ada padding). Buat `Bitmap` selebar `rowStride / pixelStride`, `copyPixelsFromBuffer`, lalu potong ke `width × height` sebelum kompres.
- **Gunakan ulang** objek `Bitmap` dan `ByteArrayOutputStream` untuk menekan GC pressure.
- `bitmap.compress(JPEG, quality, out)` → `ByteArray`.
- **Keepalive:** `VirtualDisplay` hanya menghasilkan frame saat layar berubah. Kirim ulang frame terakhir tiap ±1 detik agar koneksi MJPEG tidak dianggap mati dan client baru langsung dapat gambar.

### 6.6 `FrameBroadcaster`

```kotlin
class FrameBroadcaster {
    private val flow = MutableSharedFlow<ByteArray>(
        replay = 1, extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val frames = flow.asSharedFlow()
    @Volatile var latest: ByteArray? = null
    val clientCount = AtomicInteger(0)
    fun emit(jpeg: ByteArray) { latest = jpeg; flow.tryEmit(jpeg) }
}
```

### 6.7 `StreamServer` (Ktor CIO)

| Endpoint | Metode | Respons |
|----------|--------|---------|
| `/` | GET | `assets/viewer/index.html` |
| `/stream.mjpeg` | GET | `multipart/x-mixed-replace; boundary=frame`, loop mengirim frame dari `broadcaster.frames` |
| `/snapshot.jpg` | GET | JPEG terakhir (`Cache-Control: no-store`) |
| `/api/status` | GET | JSON: status, resolusi, fps, jumlah client, uptime |

Aturan:
- Bind `0.0.0.0`, port dari config (fallback otomatis jika bentrok).
- Autentikasi: terima token lewat query `?t=` (karena `<img>` tidak bisa kirim header) dan/atau cookie yang di-set oleh `/` setelah token valid. Bandingkan dengan *constant-time compare*. Token salah → `401`.
- Header: `Cache-Control: no-store`, `Connection: close` untuk stream, `Access-Control-Allow-Origin` **tidak** diaktifkan (hindari dibaca situs lain).
- Hitung client: `clientCount++` saat stream dibuka, `--` di `finally`.
- Batasi jumlah client simultan (default 5) agar CPU tidak habis.
- Tulis ke socket dengan timeout; client yang macet diputus.

Format respons stream:

```
HTTP/1.1 200 OK
Content-Type: multipart/x-mixed-replace; boundary=frame

--frame
Content-Type: image/jpeg
Content-Length: 48213

<bytes JPEG>
--frame
...
```

### 6.8 Viewer Web (`assets/viewer/index.html`)

- Satu file HTML + CSS + JS inline, **tanpa dependensi eksternal** (LAN mungkin tanpa internet).
- `<img id="screen" src="/stream.mjpeg?t=...">` dengan tombol: *Fit/Fill*, *Fullscreen*, *Snapshot*.
- Auto-reconnect: `img.onerror` → tunggu 1–2 detik → muat ulang dengan cache-buster.
- Indikator status dari polling `/api/status` tiap 2–3 detik ("Live", "Terputus", "Streaming dihentikan").
- Tampil rapi di desktop dan ponsel.

### 6.9 `NetworkMonitor`

- Enumerasi `NetworkInterface`, ambil IPv4 `isSiteLocalAddress` (192.168.x.x, 10.x.x.x, 172.16–31.x.x). Mendukung `wlan0`, hotspot (`ap0`/`swlan0`), dan Ethernet.
- `ConnectivityManager.registerDefaultNetworkCallback` + `NetworkCallback` untuk deteksi perubahan → perbarui daftar URL di state dan notifikasi tanpa restart server (server sudah bind ke `0.0.0.0`).
- Jika tidak ada IP lokal: status "Tidak terhubung ke jaringan" (stream tetap hidup, menunggu jaringan kembali).

### 6.10 Notifikasi

- Channel: `screen_stream` (importance LOW, tanpa suara).
- Ongoing, tidak bisa di-swipe (`setOngoing(true)`).
- Judul: "Streaming layar aktif". Teks: URL utama + jumlah client.
- Aksi: **Stop** (PendingIntent ke service, `FLAG_IMMUTABLE`), ketuk notifikasi → buka aplikasi.

---

## 7. `AndroidManifest.xml` (inti)

```xml
<uses-permission android:name="android.permission.INTERNET" />
<uses-permission android:name="android.permission.ACCESS_NETWORK_STATE" />
<uses-permission android:name="android.permission.ACCESS_WIFI_STATE" />
<uses-permission android:name="android.permission.WAKE_LOCK" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
<!-- Opsional, hanya jika memakai dialog battery optimization langsung -->
<uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />

<application ...>
    <activity android:name=".MainActivity" ... />

    <service
        android:name=".service.ScreenStreamService"
        android:exported="false"
        android:foregroundServiceType="mediaProjection"
        android:stopWithTask="false" />
</application>
```

Catatan:
- `minSdk` disarankan **24** (Android 7.0); `targetSdk` mengikuti default Flutter stable terbaru (≥ 35).
- Server berada di sisi aplikasi (menerima koneksi), jadi `usesCleartextTraffic` tidak diperlukan kecuali menampilkan pratinjau lewat WebView/HTTP client di dalam aplikasi.
- Jika memakai R8/minify, tambahkan aturan keep untuk Ktor/coroutines; pada tahap awal boleh nonaktifkan minify.
- Izin `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` dibatasi kebijakan Google Play; untuk distribusi pribadi/sideload aman, untuk Play Store sebaiknya hanya arahkan user ke halaman pengaturan.

---

## 8. Siklus Hidup & Mekanisme "Tetap Jalan Saat Pindah Aplikasi"

### 8.1 State Machine

```
IDLE ──start──► REQUESTING ──consent OK──► STARTING ──siap──► STREAMING
  ▲                 │ ditolak                  │ gagal            │
  │                 ▼                          ▼                  │ stop / onStop / task removed
  └────────────── IDLE ◄──────────────── ERROR ◄──────────────────┤
  ▲                                                               ▼
  └────────────────────────── STOPPING ◄──────────────────────────┘
```

### 8.2 Mengapa Streaming Bertahan di Background

1. Proses dilindungi oleh **foreground service bertipe `mediaProjection`** dengan notifikasi aktif, sehingga sistem tidak mematikannya saat Activity pindah ke background.
2. Capture, encoder, dan server **hidup di service**, bukan di Activity/Dart, sehingga hancurnya Activity atau Flutter engine tidak memengaruhi stream.
3. `PARTIAL_WAKE_LOCK` menjaga CPU aktif, `WifiLock` menjaga koneksi Wi-Fi tidak masuk mode hemat daya.
4. State dipegang `StreamingStateHolder` (singleton dalam proses). Saat UI dibuka lagi: `getState()` + subscribe `EventChannel` → tampilan langsung sinkron.
5. Ajakan ke user untuk mengecualikan aplikasi dari *battery optimization* demi ketahanan di OEM agresif.

### 8.3 Urutan Teardown (`stopStreaming`)

1. Set state `STOPPING`.
2. Hentikan listener `ImageReader` → tutup `ImageReader`.
3. `virtualDisplay.release()`.
4. `projection.unregisterCallback(...)` lalu `projection.stop()`.
5. `server.stop(gracePeriod, timeout)` (putuskan semua client).
6. Hentikan `NetworkMonitor`.
7. Lepas `WakeLock` & `WifiLock`.
8. `stopForeground(STOP_FOREGROUND_REMOVE)` → `stopSelf()`.
9. Set state `IDLE` (atau `ERROR` + pesan bila sebab abnormal).

Pastikan teardown **idempoten** (aman dipanggil berulang dari banyak sumber: tombol, notifikasi, `onStop`, `onTaskRemoved`, `onDestroy`).

### 8.4 Pemicu Berhenti

| Pemicu | Hasil |
|--------|-------|
| Tombol Stop di aplikasi | Stop normal |
| Aksi Stop di notifikasi | Stop normal |
| `MediaProjection.Callback.onStop()` (sistem/user menghentikan proyeksi) | Stop + info "Proyeksi dihentikan sistem" |
| Swipe dari Recents | Stop jika `continueAfterTaskRemoved=false` |
| Kesalahan fatal (port gagal, encoder crash) | Stop + state `ERROR` |
| Proses dimatikan OS/OEM | Tidak bisa ditangani; UI berikutnya menampilkan `IDLE` |

---

## 9. Sisi Flutter

### 9.1 Dependensi (`pubspec.yaml`)

| Paket | Fungsi |
|-------|--------|
| `flutter_riverpod` (atau `provider`) | State management ringan |
| `shared_preferences` | Simpan konfigurasi |
| `permission_handler` | Izin notifikasi (Android 13+) |
| `qr_flutter` | QR code URL akses |
| `flutter/services` (bawaan) | Platform channel |

Seluruh logika capture/server **tidak** memakai plugin Flutter pihak ketiga, agar perilaku background sepenuhnya terkontrol.

### 9.2 Kontroler Dart (sketsa)

```dart
class ScreenStreamController {
  static const _method = MethodChannel('com.example.screenstream/control');
  static const _events = EventChannel('com.example.screenstream/events');

  Stream<StreamState> get states =>
      _events.receiveBroadcastStream().map((e) => StreamState.fromMap(Map.from(e)));

  Future<StreamState> getState() async =>
      StreamState.fromMap(Map.from(await _method.invokeMethod('getState')));

  Future<void> start(StreamConfig c) async {
    final res = await _method.invokeMethod<Map>('startStreaming', c.toMap());
    if (res?['ok'] != true) throw StreamException(res?['error'] ?? 'unknown');
  }

  Future<void> stop() => _method.invokeMethod('stopStreaming');
}
```

### 9.3 Halaman & Perilaku

**HomePage**
- Tombol besar **Mulai / Stop**.
- Status chip (Idle / Menyiapkan / Live / Error).
- Kartu URL: daftar URL (jika beberapa interface), tombol *Salin*, *Bagikan*, QR code.
- Info: resolusi, FPS aktual, jumlah client, durasi.
- Saat `resumed` (lifecycle): panggil `getState()` untuk sinkron.
- Saat menekan Mulai: cek izin notifikasi → cek battery optimization (tampilkan saran satu kali) → `startStreaming`.

**SettingsPage**: port, preset kualitas + kontrol manual (resolusi/FPS/kualitas), kode akses (aktif/nonaktif, regenerate), opsi lanjut setelah swipe Recents. Perubahan resolusi/port saat streaming → minta konfirmasi restart.

**HelpPage**: cara membuka dari perangkat lain, memilih **"Entire screen"** di dialog, pengaturan baterai per merek HP, keterbatasan (layar mati, konten `FLAG_SECURE`), pemecahan masalah (tidak satu Wi-Fi, client isolation di router).

---

## 10. Keamanan & Privasi

- Kode akses default aktif; URL di UI/QR sudah menyertakan token.
- Server hanya hidup selama sesi streaming; tidak ada auto-start.
- Tanpa CORS terbuka; tanpa log yang berisi token.
- Batasi jumlah client dan beri indikator jelas di notifikasi jika ada yang menonton.
- Peringatan di UI: "Siapa pun di jaringan yang sama dengan kode akses dapat melihat layar Anda."
- Lalu lintas HTTP tidak terenkripsi; cukup untuk LAN tepercaya. HTTPS (sertifikat self-signed) masuk roadmap, dengan konsekuensi peringatan browser.
- Jangan simpan `resultData` consent di disk.

---

## 11. Performa & Tuning

| Aspek | Strategi |
|-------|----------|
| CPU/baterai | Lewati encode saat 0 client; FPS dibatasi; resolusi default 720p. |
| Memori | Reuse `Bitmap`/buffer; `SharedFlow` `DROP_OLDEST`; `maxImages=2`. |
| Bandwidth | Perkiraan kasar 5–15 Mbps pada 720p/15fps/q65, sangat tergantung konten; tampilkan estimasi di UI. Verifikasi lewat pengukuran. |
| Latensi | Hindari antrean; selalu kirim frame terbaru; `TCP_NODELAY`. |
| Suhu | Pantau di soak test; sediakan preset Hemat. |
| Wi-Fi | Sarankan 5 GHz; `WifiLock` aktif selama streaming. |

Target awal (acuan, perlu divalidasi): latensi end-to-end < 500 ms pada 720p/15fps di Wi-Fi 5 GHz; CPU service < 25 % pada perangkat kelas menengah dengan 1 client.

---

## 12. Edge Case & Pertanyaan Terbuka

### 12.1 Edge Case

| Kasus | Perilaku yang diharapkan |
|-------|--------------------------|
| User menolak dialog consent | State kembali `IDLE`, tampilkan pesan, tidak ada service tersisa. |
| User memilih "Share one app" (jika dialog tidak bisa dibatasi, mis. API < 34 tidak punya opsi ini) | Di API 34+ dibatasi ke layar penuh lewat `MediaProjectionConfig`. |
| Port sudah dipakai | Coba port berikutnya, tampilkan port final. |
| Rotasi layar | `VirtualDisplay` di-resize; viewer menyesuaikan otomatis (gambar berubah rasio). |
| Wi-Fi putus/pindah | Server tetap jalan; URL diperbarui; viewer auto-reconnect. |
| Tidak ada client | Encoder dijeda, server tetap siaga. |
| Layar mati / terkunci | Frame berhenti; viewer menampilkan frame terakhir; status tetap live selama proyeksi belum dihentikan sistem. |
| Notifikasi dinonaktifkan user | Service tetap jalan; tampilkan peringatan di UI. |
| Dua instance Start berturut-turut | Abaikan jika state bukan `IDLE`. |
| Panggilan masuk / aplikasi kamera | Capture tetap jalan; tidak ada penanganan khusus. |

### 12.2 Perlu Konfirmasi

1. **Definisi "benar-benar di-close":** plan ini mengasumsikan *Stop di aplikasi/notifikasi* atau *swipe dari Recents* menghentikan streaming. Jika streaming harus tetap hidup walau di-swipe, aktifkan `continueAfterTaskRemoved` sebagai default (konsekuensi: lebih sulit dihentikan secara tak sengaja, sebaiknya selalu ada notifikasi Stop).
2. **Kode akses default aktif** atau tanpa kode untuk kemudahan akses?
3. **Target distribusi:** sideload/pribadi atau Google Play (memengaruhi izin battery optimization dan kebijakan foreground service)?
4. **Kebutuhan audio** pada v1 atau ditunda?

---

## 13. Rencana Implementasi (Milestone)

> Estimasi kasar untuk satu developer; sesuaikan dengan waktu yang tersedia.

### M0 — Setup & Proof of Concept (±1–2 hari)
- [ ] `flutter create` dengan target Android saja; atur `minSdk`, application ID.
- [ ] Tambah Kotlin dependencies (Ktor server core + CIO, coroutines).
- [ ] `MainActivity` + `ChannelBridge` dengan method `ping` untuk uji jembatan Dart↔Kotlin.
- [ ] Manifest: izin + deklarasi service.
- **Selesai jika:** tombol di Flutter memanggil Kotlin dan menerima balasan.

### M1 — Capture Pipeline (±2–3 hari)
- [ ] Alur consent (`createScreenCaptureIntent`, dengan `MediaProjectionConfig` di API 34+) dan `onActivityResult`.
- [ ] `ScreenStreamService` dasar: `startForeground` (tipe `mediaProjection`) → `getMediaProjection` → `registerCallback` → `VirtualDisplay`.
- [ ] `ImageReader` → `FrameEncoder` → simpan JPEG ke memori; log ukuran & waktu encode.
- [ ] Notifikasi + aksi Stop.
- **Selesai jika:** frame JPEG terbentuk terus-menerus dan tetap berjalan setelah app di-background selama ≥ 5 menit.

### M2 — Server & Viewer (±2–3 hari)
- [ ] `StreamServer` (Ktor CIO): `/`, `/stream.mjpeg`, `/snapshot.jpg`, `/api/status`.
- [ ] `FrameBroadcaster` + penghitung client + skip encode saat 0 client.
- [ ] Viewer HTML dengan auto-reconnect dan Fit/Fill/Fullscreen.
- [ ] `NetworkMonitor` (daftar IP lokal).
- **Selesai jika:** browser di laptop pada Wi-Fi yang sama menampilkan layar HP secara live, termasuk saat HP berpindah aplikasi.

### M3 — Lifecycle & Ketahanan Background (±2–3 hari)
- [ ] `StreamingStateHolder` + `EventChannel` + `getState`.
- [ ] WakeLock & WifiLock; pelepasan di teardown.
- [ ] Teardown idempoten; `onStop`, `onTaskRemoved`, `onDestroy`.
- [ ] Penanganan rotasi (`resize` + reader baru).
- [ ] Penanganan perubahan jaringan dan pembaruan URL/notifikasi.
- **Selesai jika:** semua pemicu berhenti pada 8.4 berperilaku sesuai tabel; tidak ada resource bocor setelah 20× start/stop.

### M4 — UI Flutter (±3–4 hari)
- [ ] HomePage (status, URL, QR, salin/bagikan, statistik).
- [ ] SettingsPage + `settings_repository` + preset.
- [ ] HelpPage (termasuk panduan baterai per merek).
- [ ] Permintaan izin notifikasi & saran battery optimization.
- [ ] Sinkronisasi state pada `AppLifecycleState.resumed`.
- **Selesai jika:** seluruh alur bisa dijalankan murni dari UI tanpa log/debug manual.

### M5 — Hardening & Keamanan (±2–3 hari)
- [ ] Token akses (query + cookie), constant-time compare, respons `401`.
- [ ] Batas client, timeout tulis, pemutusan client macet.
- [ ] Fallback port otomatis.
- [ ] Uji dan perbaiki di OEM yang agresif.
- [ ] Review R8/minify (aturan keep).
- **Selesai jika:** akses tanpa token ditolak; 5 client simultan tidak membuat service crash.

### M6 — Pengujian Akhir & Rilis (±2–3 hari)
- [ ] Jalankan seluruh matriks uji (bagian 14).
- [ ] Soak test 2 jam, ukur baterai/suhu/memori.
- [ ] Perbaiki temuan; finalisasi ikon, nama, ringkasan fitur.
- [ ] Build `release` (APK/AAB bertanda tangan).

---

## 14. Rencana Pengujian

### 14.1 Matriks Perangkat & Versi

| Dimensi | Cakupan minimum |
|---------|-----------------|
| Android | 10, 12, 13, 14, 15 |
| OEM | Pixel/AOSP, Samsung, Xiaomi (MIUI/HyperOS), Oppo/Vivo/Realme |
| Client | Chrome desktop, Firefox, Safari iOS, Chrome Android, VLC (`stream.mjpeg`) |
| Jaringan | Router Wi-Fi 2.4 & 5 GHz, hotspot dari HP itu sendiri |

### 14.2 Skenario Fungsional

| ID | Skenario | Hasil yang diharapkan |
|----|----------|-----------------------|
| T1 | Start → buka URL dari laptop | Layar tampil live |
| T2 | Buka YouTube/Chrome/WhatsApp saat streaming | Stream terus berjalan dan menampilkan aplikasi tersebut |
| T3 | Tekan Home, buka Recents, kembali ke app | State UI sinkron; stream tidak putus |
| T4 | Swipe app dari Recents | Streaming berhenti (default); notifikasi hilang; port tertutup |
| T5 | Stop dari notifikasi | Berhenti bersih; UI (jika dibuka) menampilkan `IDLE` |
| T6 | Rotasi layar | Viewer menyesuaikan ukuran, tanpa crash |
| T7 | Matikan lalu hidupkan Wi-Fi | URL diperbarui; viewer reconnect |
| T8 | 5 client simultan | Semua tampil; client ke-6 ditolak sesuai batas |
| T9 | Token salah / tanpa token | `401` |
| T10 | Tolak consent | Kembali `IDLE`, tanpa service tersisa |
| T11 | Hentikan proyeksi dari sistem (chip/status bar) | `onStop` → teardown bersih |
| T12 | Start/Stop 20× berturut-turut | Tanpa kebocoran thread/memori/port |
| T13 | Layar dikunci lalu dibuka | Perilaku terdokumentasi; stream pulih atau berhenti bersih |
| T14 | Android 14+: pilih "Entire screen" lalu berpindah aplikasi | Layar penuh tetap tertangkap |

### 14.3 Non-Fungsional
- **Soak test:** 2 jam, 1–2 client; catat memori (Android Studio Profiler), suhu, penurunan baterai.
- **Beban:** ukur CPU service pada 480p / 720p / 1080p.
- **Latensi:** ukur kasar dengan stopwatch di layar HP difoto bersamaan dengan viewer.
- **Kebocoran:** `adb shell dumpsys activity services` setelah stop (tidak ada service sisa), `adb shell netstat`/`ss` (port tertutup).

---

## 15. Risiko & Mitigasi

| Risiko | Dampak | Mitigasi |
|--------|--------|----------|
| OEM mematikan service di background | Stream putus tiba-tiba | Panduan battery/autostart, notifikasi foreground, dokumentasi per merek |
| Perubahan kebijakan MediaProjection di Android baru | Perilaku berubah (mis. penghentian sesi) | Tangani `onStop()` secara generik; uji di beta Android |
| Encode JPEG terlalu berat di HP low-end | FPS rendah, panas | Preset Hemat, auto-turun resolusi/FPS saat encode time melebihi anggaran frame |
| Bandwidth MJPEG besar | Lag di Wi-Fi lemah | Kualitas adaptif, rencana H.264 (v2) |
| Router mengaktifkan *client/AP isolation* | Perangkat lain tidak bisa mengakses | Dokumentasikan di Help; tampilkan tips diagnosis |
| Layar mati menghentikan frame | Viewer membeku | Dokumentasi + saran "stay awake" |
| Data sensitif terekspos di LAN | Privasi | Token default aktif, peringatan, server hanya saat streaming |
| Kebijakan Play Store terkait izin/foreground service | Penolakan rilis | Siapkan justifikasi penggunaan; opsi sideload |

---

## 16. Roadmap Pasca v1

1. **H.264 via `MediaCodec`** (surface input) + WebSocket + JMuxer/MSE di viewer → bandwidth jauh lebih kecil, FPS lebih tinggi.
2. **WebRTC** (latensi sangat rendah, adaptive bitrate) dengan signaling lewat server yang sama.
3. **Audio internal** (`AudioPlaybackCapture`, Android 10+, izin `RECORD_AUDIO`; sebagian aplikasi memblokir).
4. **Discovery otomatis** via mDNS/NSD (`http://namaperangkat.local:8080`).
5. **HTTPS self-signed** dan/atau PIN yang diperbarui per sesi.
6. **Quick Settings Tile** untuk Start/Stop cepat.
7. **Pembatasan IP/subnet** dan daftar client terhubung beserta tombol *kick*.
8. **Perekaman ke file** (MP4).

---

## 17. Definition of Done (v1)

- [ ] Start dari UI → consent → URL & QR tampil dalam < 3 detik.
- [ ] Browser di LAN menampilkan layar live; auto-reconnect berfungsi.
- [ ] Streaming bertahan saat berpindah aplikasi selama minimal 30 menit tanpa putus (T2, T3).
- [ ] Berhenti bersih lewat tombol, notifikasi, `onStop`, dan penutupan aplikasi (T4, T5, T11).
- [ ] Tidak ada service/port/thread tersisa setelah stop (T12).
- [ ] Akses tanpa token ditolak bila fitur aktif (T9).
- [ ] Lulus matriks uji pada minimal Android 12, 13, 14 dan dua merek berbeda.
- [ ] Halaman Help mencakup pengaturan baterai dan keterbatasan yang diketahui.

---

## 18. Referensi Dokumentasi yang Perlu Dibaca

- Android: *MediaProjection* (termasuk perubahan Android 14: `MediaProjectionConfig`, callback wajib, token sekali pakai).
- Android: *Foreground service types* → `mediaProjection`, serta batasan start foreground service dari background.
- Android: *ImageReader*, *VirtualDisplay*, *DisplayManager.DisplayListener*.
- Android: *ConnectivityManager.NetworkCallback*, *WifiManager.WifiLock*, *PowerManager.WakeLock*.
- Ktor Server (CIO) — streaming response & WebSocket.
- Flutter: *Platform channels* (MethodChannel/EventChannel) dan *AppLifecycleState*.
