import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../state/providers.dart';

class HelpPage extends ConsumerWidget {
  const HelpPage({super.key});

  @override
  Widget build(BuildContext context, WidgetRef ref) {
    return Scaffold(
      appBar: AppBar(title: const Text('Bantuan')),
      body: SingleChildScrollView(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            _section(
              'Cara menonton',
              '1. Hubungkan HP dan perangkat lain ke Wi-Fi / hotspot yang sama.\n'
              '2. Tekan Mulai di halaman utama, lalu pilih “Entire screen” '
              'pada dialog izin Android.\n'
              '3. Buka alamat yang tampil (atau pindai QR) di browser '
              'Chrome/Firefox/Safari, atau di VLC lewat alamat '
              '/stream.mjpeg.\n'
              '4. Jika kode akses aktif, sertakan ?t=KODE seperti pada URL '
              'yang ditampilkan.\n'
              '5. Suara aktif secara default. Jika tidak ingin suara, matikan '
              'toggle "Audio internal" di Pengaturan. Berikan izin '
              'mikrofon/RECORD_AUDIO saat diminta. Di halaman viewer suara '
              'akan aktif otomatis; jika browser memblokir autoplay, klik di '
              'mana pun pada halaman untuk mengaktifkannya.',
            ),
            _section(
              'Agar tetap jalan di background',
              'Streaming berjalan di foreground service, jadi tetap aktif saat '
              'Anda pindah aplikasi, menekan Home, atau membuka Recents. '
              'Tekan Stop di aplikasi / notifikasi untuk menghentikan.\n\n'
              'Beberapa merek HP menghentikan aplikasi secara agresif. '
              'Kecualikan dari optimasi baterai dan aktifkan autostart:\n'
              '• Samsung: Settings → Applications → Battery → '
              'Unrestricted / Never sleeping.\n'
              '• Xiaomi: Settings → Apps → Manage apps → pilih aplikasi → '
              'Battery saver = No restrictions + Auto-start = on.\n'
              '• Oppo / Realme: Settings → Battery → Battery optimization → '
              'jangan optimalkan aplikasi ini.\n'
              '• Vivo: Settings → Battery → More settings → '
              'High performance / Allow background running.\n'
              '• Huawei: Settings → Apps → App launch → '
              'Allow background activity.',
            ),
            const SizedBox(height: 8),
            OutlinedButton.icon(
              onPressed: () => ref
                  .read(screenStreamControllerProvider)
                  .requestIgnoreBatteryOptimizations(),
              icon: const Icon(Icons.battery_saver),
              label: const Text('Buka pengaturan baterai'),
            ),
            _section(
              'Keterbatasan yang diketahui',
              '• Layar mati/terkunci: frame berhenti. Aktifkan “Stay awake '
              'while charging” di Developer Options atau jaga layar tetap menyala.\n'
              '• Aplikasi dengan FLAG_SECURE (perbankan, DRM) tampil hitam — '
              'ini batasan Android.\n'
              '• Audio internal (Android 10+) hanya menangkap aplikasi yang '
              'mengizinkan playback capture; konten DRM/FLAG_SECURE tetap '
              'senyap. Butuh izin RECORD_AUDIO.\n'
              '• Hanya LAN; router yang mengaktifkan client/AP isolation '
              'mencegah perangkat saling mengakses.\n'
              '• HTTP tidak terenkripsi; gunakan hanya di jaringan tepercaya.',
            ),
            _section(
              'Pemecahan masalah',
              '• Tidak bisa dibuka: pastikan satu Wi-Fi, matikan client isolation, '
              'dan gunakan IP yang tercantum (bukan localhost).\n'
              '• Port bentrok: aplikasi otomatis mencoba port berikutnya; '
              'lihat port final di halaman utama.\n'
              '• Viewer beku: halaman akan mencoba reconnect otomatis.\n'
              '• Proyeksi berhenti sendiri: chip “Screen cast” di status bar '
              'bisa dimatikan sistem; tekan Mulai lagi.',
            ),
          ],
        ),
      ),
    );
  }

  Widget _section(String title, String body) {
    return Padding(
      padding: const EdgeInsets.only(bottom: 20),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(title, style: const TextStyle(fontSize: 17, fontWeight: FontWeight.bold)),
          const SizedBox(height: 8),
          Text(body),
        ],
      ),
    );
  }
}
