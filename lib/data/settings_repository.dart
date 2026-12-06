import 'dart:math';

import 'package:shared_preferences/shared_preferences.dart';

import '../core/stream_config.dart';

class StreamPresets {
  const StreamPresets._();

  static const hemat = StreamConfig(maxLongSide: 480, fps: 10, jpegQuality: 50);
  static const seimbang = StreamConfig(maxLongSide: 720, fps: 15, jpegQuality: 65);
  static const tajam = StreamConfig(maxLongSide: 1920, fps: 20, jpegQuality: 75);

  static const List<(String, StreamConfig)> values = [
    ('Hemat', hemat),
    ('Seimbang', seimbang),
    ('Tajam', tajam),
  ];
}

class SettingsRepository {
  SharedPreferences? _prefs;

  static const _port = 'port';
  static const _maxLongSide = 'maxLongSide';
  static const _fps = 'fps';
  static const _quality = 'jpegQuality';
  static const _accessEnabled = 'accessCodeEnabled';
  static const _accessCode = 'accessCode';
  static const _continueAfterTaskRemoved = 'continueAfterTaskRemoved';
  static const _batteryHintShown = 'batteryHintShown';
  // Kunci baru: versi sebelumnya menyimpan `false` sebagai default.
  // Dengan kunci ini, install lama otomatis ikut default aktif.
  static const _audioEnabled = 'audioEnabledV2';

  Future<SharedPreferences> get _store async =>
      _prefs ??= await SharedPreferences.getInstance();

  Future<StreamConfig> load() async {
    final prefs = await _store;
    var code = prefs.getString(_accessCode);
    if (code == null || code.isEmpty) {
      code = generateAccessCode();
      await prefs.setString(_accessCode, code);
    }
    return StreamConfig(
      port: prefs.getInt(_port) ?? 8080,
      maxLongSide: prefs.getInt(_maxLongSide) ?? 1280,
      fps: prefs.getInt(_fps) ?? 15,
      jpegQuality: prefs.getInt(_quality) ?? 65,
      accessCodeEnabled: prefs.getBool(_accessEnabled) ?? true,
      accessCode: code,
      continueAfterTaskRemoved:
          prefs.getBool(_continueAfterTaskRemoved) ?? false,
      audioEnabled: prefs.getBool(_audioEnabled) ?? true,
    );
  }

  Future<void> save(StreamConfig config) async {
    final prefs = await _store;
    await prefs.setInt(_port, config.port);
    await prefs.setInt(_maxLongSide, config.maxLongSide);
    await prefs.setInt(_fps, config.fps);
    await prefs.setInt(_quality, config.jpegQuality);
    await prefs.setBool(_accessEnabled, config.accessCodeEnabled);
    await prefs.setString(_accessCode, config.accessCode);
    await prefs.setBool(
      _continueAfterTaskRemoved,
      config.continueAfterTaskRemoved,
    );
    await prefs.setBool(_audioEnabled, config.audioEnabled);
  }

  String generateAccessCode() =>
      (Random.secure().nextInt(900000) + 100000).toString();

  Future<bool> shouldShowBatteryHint() async {
    final prefs = await _store;
    return prefs.getBool(_batteryHintShown) ?? true;
  }

  Future<void> markBatteryHintShown() async {
    final prefs = await _store;
    await prefs.setBool(_batteryHintShown, true);
  }
}
