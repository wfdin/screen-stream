import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../core/stream_config.dart';
import '../data/settings_repository.dart';
import '../services/screen_stream_controller.dart';
import '../state/providers.dart';
import '../state/stream_state.dart';

class SettingsPage extends ConsumerStatefulWidget {
  const SettingsPage({super.key});

  @override
  ConsumerState<SettingsPage> createState() => _SettingsPageState();
}

class _SettingsPageState extends ConsumerState<SettingsPage> {
  final _portController = TextEditingController();
  final _codeController = TextEditingController();
  int _maxLongSide = 1280;
  int _fps = 15;
  int _quality = 65;
  bool _accessEnabled = true;
  bool _continueAfterTaskRemoved = false;
  bool _audioEnabled = false;
  bool _initialized = false;

  @override
  void dispose() {
    _portController.dispose();
    _codeController.dispose();
    super.dispose();
  }

  void _load(StreamConfig config) {
    _portController.text = config.port.toString();
    _codeController.text = config.accessCode;
    _maxLongSide = config.maxLongSide;
    _fps = config.fps;
    _quality = config.jpegQuality;
    _accessEnabled = config.accessCodeEnabled;
    _continueAfterTaskRemoved = config.continueAfterTaskRemoved;
    _audioEnabled = config.audioEnabled;
  }

  Future<void> _save(StreamConfig current, StreamState state) async {
    final port = int.tryParse(_portController.text)?.clamp(1024, 65535) ??
        current.port;
    final code = _codeController.text.trim();
    if (code.length < 4) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Kode akses minimal 4 karakter')),
      );
      return;
    }

    final next = StreamConfig(
      port: port,
      maxLongSide: _maxLongSide,
      fps: _fps,
      jpegQuality: _quality,
      accessCodeEnabled: _accessEnabled,
      accessCode: code,
      continueAfterTaskRemoved: _continueAfterTaskRemoved,
      audioEnabled: _audioEnabled,
    );

    final needsRestart = port != current.port || _maxLongSide != current.maxLongSide;
    final notifier = ref.read(settingsProvider.notifier);
    final controller = ref.read(screenStreamControllerProvider);

    if (state.isStreaming && needsRestart) {
      final restart = await showDialog<bool>(
        context: context,
        builder: (context) => AlertDialog(
          title: const Text('Perlu mulai ulang'),
          content: const Text(
            'Port dan resolusi hanya berlaku setelah streaming dimulai ulang. '
            'Proyeksi akan meminta izin lagi.',
          ),
          actions: [
            TextButton(
              onPressed: () => Navigator.pop(context, false),
              child: const Text('Batal'),
            ),
            FilledButton(
              onPressed: () => Navigator.pop(context, true),
              child: const Text('Restart sekarang'),
            ),
          ],
        ),
      );
      if (restart != true) return;
      await controller.stop();
      await notifier.save(next);
      try {
        await controller.start(next);
      } on StreamException catch (e) {
        if (mounted) {
          ScaffoldMessenger.of(context).showSnackBar(
            SnackBar(content: Text('Gagal mulai ulang: ${e.message}')),
          );
        }
      }
    } else {
      await notifier.save(next);
      if (state.isStreaming) await controller.updateConfig(next);
    }

    if (mounted) {
      ScaffoldMessenger.of(context).showSnackBar(
        const SnackBar(content: Text('Pengaturan disimpan')),
      );
      Navigator.pop(context);
    }
  }

  @override
  Widget build(BuildContext context) {
    final asyncSettings = ref.watch(settingsProvider);
    final state = ref.watch(streamStateProvider);

    return Scaffold(
      appBar: AppBar(title: const Text('Pengaturan')),
      body: asyncSettings.when(
        loading: () => const Center(child: CircularProgressIndicator()),
        error: (error, _) => Center(child: Text('Gagal memuat: $error')),
        data: (current) {
          if (!_initialized) {
            _load(current);
            _initialized = true;
          }
          return SingleChildScrollView(
            padding: const EdgeInsets.all(16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                const Text('Preset cepat'),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 8,
                  children: [
                    for (final (label, preset) in StreamPresets.values)
                      OutlinedButton(
                        onPressed: () => setState(() {
                          _maxLongSide = preset.maxLongSide;
                          _fps = preset.fps;
                          _quality = preset.jpegQuality;
                        }),
                        child: Text(label),
                      ),
                  ],
                ),
                const SizedBox(height: 20),
                TextField(
                  controller: _portController,
                  keyboardType: TextInputType.number,
                  decoration: const InputDecoration(
                    labelText: 'Port (1024–65535)',
                    border: OutlineInputBorder(),
                  ),
                ),
                const SizedBox(height: 16),
                Text('Resolusi (sisi terpanjang): $_maxLongSide'
                    '${_maxLongSide == 0 ? ' (native)' : ''}'),
                DropdownButton<int>(
                  value: _maxLongSide,
                  onChanged: (value) =>
                      setState(() => _maxLongSide = value ?? 1280),
                  items: const [480, 720, 1280, 1920, 0].map((value) {
                    return DropdownMenuItem<int>(
                      value: value,
                      child: Text(value == 0 ? 'Native' : '$value px'),
                    );
                  }).toList(),
                ),
                const SizedBox(height: 8),
                Text('FPS: $_fps'),
                Slider(
                  value: _fps.toDouble(),
                  min: 5,
                  max: 30,
                  divisions: 25,
                  label: '$_fps',
                  onChanged: (value) => setState(() => _fps = value.round()),
                ),
                Text('Kualitas JPEG: $_quality'),
                Slider(
                  value: _quality.toDouble(),
                  min: 30,
                  max: 90,
                  divisions: 60,
                  label: '$_quality',
                  onChanged: (value) => setState(() => _quality = value.round()),
                ),
                const SizedBox(height: 8),
                SwitchListTile(
                  title: const Text('Kode akses aktif'),
                  subtitle: const Text('Tanpa kode, siapa pun di LAN bisa menonton'),
                  value: _accessEnabled,
                  onChanged: (value) => setState(() => _accessEnabled = value),
                ),
                TextField(
                  controller: _codeController,
                  enabled: _accessEnabled,
                  decoration: InputDecoration(
                    labelText: 'Kode akses',
                    border: const OutlineInputBorder(),
                    suffixIcon: IconButton(
                      tooltip: 'Buat kode baru',
                      icon: const Icon(Icons.refresh),
                      onPressed: _accessEnabled
                          ? () => setState(() {
                                _codeController.text = ref
                                    .read(settingsRepositoryProvider)
                                    .generateAccessCode();
                              })
                          : null,
                    ),
                  ),
                ),
                SwitchListTile(
                  title: const Text('Audio internal (eksperimental)'),
                  subtitle: const Text(
                    'Butuh Android 10+ & izin mikrofon. Audio aplikasi lain '
                    'yang dilindungi DRM mungkin tetap senyap.',
                  ),
                  value: _audioEnabled,
                  onChanged: (value) => setState(() => _audioEnabled = value),
                ),
                SwitchListTile(
                  title: const Text('Lanjut saat di-swipe dari Recents'),
                  subtitle: const Text(
                    'Nonaktif = streaming stopped saat aplikasi ditutup',
                  ),
                  value: _continueAfterTaskRemoved,
                  onChanged: (value) => setState(
                    () => _continueAfterTaskRemoved = value,
                  ),
                ),
                const SizedBox(height: 12),
                FilledButton(
                  onPressed: () => _save(current, state),
                  child: const Text('Simpan'),
                ),
              ],
            ),
          );
        },
      ),
    );
  }
}
