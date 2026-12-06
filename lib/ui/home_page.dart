import 'dart:io';

import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:permission_handler/permission_handler.dart';

import '../core/stream_config.dart';
import '../services/screen_stream_controller.dart';
import '../state/providers.dart';
import '../state/stream_state.dart';
import 'help_page.dart';
import 'settings_page.dart';
import 'widgets/qr_card.dart';
import 'widgets/status_chip.dart';
import 'widgets/url_card.dart';

class HomePage extends ConsumerStatefulWidget {
  const HomePage({super.key});

  @override
  ConsumerState<HomePage> createState() => _HomePageState();
}

class _HomePageState extends ConsumerState<HomePage> with WidgetsBindingObserver {
  bool _busy = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      ref.read(streamStateProvider.notifier).sync();
    });
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState lifecycle) {
    if (lifecycle == AppLifecycleState.resumed) {
      ref.read(streamStateProvider.notifier).sync();
    }
  }

  Future<bool> _ensureNotificationPermission() async {
    if (!Platform.isAndroid) return true;
    final status = await Permission.notification.status;
    if (status.isGranted) return true;
    if (status.isPermanentlyDenied) return false;
    return (await Permission.notification.request()).isGranted;
  }

  Future<void> _maybeBatteryHint(ScreenStreamController controller) async {
    final repo = ref.read(settingsRepositoryProvider);
    if (!await repo.shouldShowBatteryHint()) return;
    final ignoring = await controller.isIgnoringBatteryOptimizations();
    if (!ignoring && mounted) {
      final openSettings = await showDialog<bool>(
        context: context,
        builder: (context) => AlertDialog(
          title: const Text('Hemat baterai'),
          content: const Text(
            'Agar streaming tidak terputus saat pindah aplikasi, '
            'kecualikan aplikasi ini dari optimasi baterai.',
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context, false),
              child: const Text('Nanti'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(context, true),
              child: const Text('Buka pengaturan'),
            ),
          ],
        ),
      );
      if (openSettings == true) {
        await controller.requestIgnoreBatteryOptimizations();
      }
    }
    await repo.markBatteryHintShown();
  }

  Future<void> _start(StreamConfig config) async {
    setState(() => _busy = true);
    final controller = ref.read(screenStreamControllerProvider);
    final notificationGranted = await _ensureNotificationPermission();
    await _maybeBatteryHint(controller);

    var effectiveConfig = config;
    if (config.audioEnabled) {
      final mic = await Permission.microphone.status;
      if (!mic.isGranted) {
        final requested = await Permission.microphone.request();
        if (!requested.isGranted) {
          effectiveConfig = config.copyWith(audioEnabled: false);
          if (mounted) {
            ScaffoldMessenger.of(context).showSnackBar(
              const SnackBar(
                content: Text('Izin mikrofon ditolak; streaming video saja.'),
              ),
            );
          }
        }
      }
    }

    try {
      await controller.start(effectiveConfig);
    } on StreamException catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(
          SnackBar(content: Text('Gagal mulai: ${e.message}')),
        );
      }
    } finally {
      if (mounted) setState(() => _busy = false);
    }
    if (!notificationGranted && mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(
          content: Text('Izin notifikasi ditolak; notifikasi Stop tidak tampil.'),
        ),
      );
    }
  }

  Future<void> _stop() async {
    setState(() => _busy = true);
    try {
      await ref.read(screenStreamControllerProvider).stop();
      await ref.read(streamStateProvider.notifier).sync();
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final state = ref.watch(streamStateProvider);
    final settings = ref.watch(settingsProvider);
    final config = settings.value ?? const StreamConfig();

    final active = state.status == StreamStatus.requesting ||
        state.status == StreamStatus.starting ||
        state.status == StreamStatus.streaming;
    final canStart = state.status == StreamStatus.idle ||
        state.status == StreamStatus.error;

    final uptime = state.startedAtMs == null
        ? '—'
        : Duration(
            milliseconds: DateTime.now().millisecondsSinceEpoch -
                state.startedAtMs!,
          ).toString().split('.').first;

    return Scaffold(
      appBar: AppBar(
        title: const Text('Screen Stream'),
        actions: [
          IconButton(
            tooltip: 'Pengaturan',
            icon: const Icon(Icons.settings),
            onPressed: () => Navigator.push(
              context,
              MaterialPageRoute(builder: (_) => const SettingsPage()),
            ),
          ),
          IconButton(
            tooltip: 'Bantuan',
            icon: const Icon(Icons.help_outline),
            onPressed: () => Navigator.push(
              context,
              MaterialPageRoute(builder: (_) => const HelpPage()),
            ),
          ),
        ],
      ),
      body: SingleChildScrollView(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Row(
              children: [
                StatusChip(state: state),
                const SizedBox(width: 8),
                Text(
                  state.width > 0
                      ? '${state.width}×${state.height} · ${state.fps} fps'
                      : '${state.clients} client',
                ),
              ],
            ),
            const SizedBox(height: 8),
            Text(
              'Client: ${state.clients}   Durasi: $uptime   Port: ${state.port}'
              '${state.audioEnabled ? '   · Audio aktif' : ''}',
              style: Theme.of(context).textTheme.bodySmall,
            ),
            if (state.error != null) ...[
              const SizedBox(height: 8),
              Text(
                'Error: ${state.error}',
                style: TextStyle(color: Theme.of(context).colorScheme.error),
              ),
            ],
            const SizedBox(height: 20),
            SizedBox(
              height: 56,
              child: active
                  ? OutlinedButton.icon(
                      onPressed: _busy ? null : _stop,
                      icon: const Icon(Icons.stop),
                      label: const Text('Stop Streaming'),
                    )
                  : FilledButton.icon(
                      onPressed: _busy || !canStart ? null : () => _start(config),
                      icon: const Icon(Icons.play_arrow),
                      label: const Text('Mulai Streaming'),
                    ),
            ),
            const SizedBox(height: 16),
            const Card(
              child: Padding(
                padding: EdgeInsets.all(12),
                child: Text(
                  'Siapa pun di jaringan yang sama yang mengetahui kode akses '
                  'dapat melihat layar Anda. Lalu lintas tidak terenkripsi.',
                ),
              ),
            ),
            if (active) ...[
              const SizedBox(height: 8),
              UrlCard(urls: state.urls),
              if (state.urls.isNotEmpty) ...[
                const SizedBox(height: 8),
                QrCard(data: state.urls.first),
              ],
            ] else ...[
              const SizedBox(height: 8),
              const Card(
                child: Padding(
                  padding: EdgeInsets.all(16),
                  child: Text(
                    'Tekan Mulai Streaming untuk menampilkan alamat akses '
                    'dan QR code.',
                  ),
                ),
              ),
            ],
          ],
        ),
      ),
    );
  }
}
