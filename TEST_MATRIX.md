# Matriks Pengujian v1

Status awal: **belum diuji di perangkat**. Tandai hasil di kolom terakhir saat
menguji dengan HP Android nyata + laptop di Wi-Fi yang sama.

## 1. Lingkungan uji

| Item | Nilai |
|------|-------|
| Perangkat utama | ________________ |
| Android | 10 / 12 / 13 / 14 / 15: ________________ |
| OEM | Pixel/AOSP / Samsung / Xiaomi / Oppo/Vivo/Realme: ________________ |
| Client | Chrome desktop / Firefox / Safari iOS / Chrome Android / VLC: ________________ |
| Jaringan | Wi-Fi 2.4 GHz / 5 GHz / hotspot HP: ________________ |

## 2. Skenario fungsional (§14.2)

| ID | Skenario | Hasil diharapkan | Hasil |
|----|----------|------------------|-------|
| T1 | Start → buka URL dari laptop | Layar tampil live | ☐ |
| T2 | Buka YouTube/Chrome/WhatsApp saat streaming | Stream terus menampilkan aplikasi tersebut | ☐ |
| T3 | Home → Recents → kembali ke app | State UI sinkron, stream tidak putus | ☐ |
| T4 | Swipe app dari Recents | Streaming berhenti, notifikasi hilang, port tertutup | ☐ |
| T5 | Stop dari notifikasi | Berhenti bersih, UI menampilkan `idle` | ☐ |
| T6 | Rotasi layar | Viewer menyesuaikan, tanpa crash | ☐ |
| T7 | Matikan/hidupkan Wi-Fi | URL diperbarui, viewer reconnect | ☐ |
| T8 | 5 client simultan | Semua tampil; client ke-6 ditolak (`503`) | ☐ |
| T9 | Token salah / tanpa token | `401` di `/`, `/stream.mjpeg`, `/snapshot.jpg`, `/api/status` | ☐ |
| T10 | Tolak consent | Kembali `idle`, tanpa service tersisa | ☐ |
| T11 | Hentikan proyeksi dari status bar | Teardown bersih | ☐ |
| T12 | Start/Stop 20× | Tanpa kebocoran thread/memori/port | ☐ |
| T13 | Layar dikunci lalu dibuka | Perilaku terdokumentasi, pulih atau berhenti bersih | ☐ |
| T14 | Android 14+: pilih *Entire screen*, pindah aplikasi | Layar penuh tetap tertangkap | ☐ |
| A1 | Aktifkan audio internal + buka viewer + tekan *Aktifkan Suara* | Suara aplikasi lain terdengar di browser | ✅ V2207 (v1.1.0+4) |
| A2 | Audio aktif, tanpa token | WebSocket `/audio` ditutup (`policy violation`) | ☐ |
| A3 | Audio dimatikan dari Pengaturan saat streaming | Suara berhenti, video tetap live | ☐ |

## 3. Non-fungsional (§14.3)

| Uji | Target | Hasil |
|-----|--------|-------|
| Soak 2 jam, 1–2 client | Tidak putus; memori stabil | ☐ |
| CPU service pada 480p/720p/1080p | < 25% di perangkat kelas menengah | ☐ |
| Latensi end-to-end | < 500 ms pada 720p/15fps, Wi-Fi 5 GHz | ☐ |
| Cek service sisa | `adb shell dumpsys activity services` kosong setelah stop | ☐ |
| Cek port tertutup | `adb shell netstat` / `ss` tidak menampilkan port | ☐ |

## 4. Verifikasi yang sudah dijalankan di workspace

| Pemeriksaan | Hasil |
|-------------|-------|
| `flutter analyze` | Lulus (0 issue) |
| `flutter test` | Lulus (smoke test UI) |
| `flutter build apk --debug` | Lulus |
| `flutter build apk --release` | Lulus — `app-release.apk` (55,0 MB), tanda tangan self-signed terverifikasi |
| `flutter build appbundle --release` | Lulus — `app-release.aab` (53,4 MB) |

> Runtime capture/server, background survival, dan matriks OEM **tidak dapat**
> diverifikasi tanpa perangkat Android; gunakan checklist di atas.
