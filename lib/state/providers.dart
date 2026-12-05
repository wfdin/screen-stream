import 'package:flutter_riverpod/flutter_riverpod.dart';

import '../core/stream_config.dart';
import '../data/settings_repository.dart';
import '../services/screen_stream_controller.dart';
import 'stream_state.dart';

final screenStreamControllerProvider = Provider<ScreenStreamController>(
  (ref) => ScreenStreamController(),
);

final settingsRepositoryProvider = Provider<SettingsRepository>(
  (ref) => SettingsRepository(),
);

final settingsProvider =
    AsyncNotifierProvider<SettingsNotifier, StreamConfig>(SettingsNotifier.new);

class SettingsNotifier extends AsyncNotifier<StreamConfig> {
  @override
  Future<StreamConfig> build() async {
    return ref.read(settingsRepositoryProvider).load();
  }

  Future<void> save(StreamConfig config) async {
    state = const AsyncValue.loading();
    state = await AsyncValue.guard(() async {
      await ref.read(settingsRepositoryProvider).save(config);
      return config;
    });
  }
}

final streamStateProvider =
    NotifierProvider<StreamStateNotifier, StreamState>(StreamStateNotifier.new);

class StreamStateNotifier extends Notifier<StreamState> {
  @override
  StreamState build() {
    final subscription = ref
        .read(screenStreamControllerProvider)
        .states
        .listen((state) => this.state = state);
    ref.onDispose(subscription.cancel);
    return const StreamState();
  }

  Future<void> sync() async {
    try {
      state = await ref.read(screenStreamControllerProvider).getState();
    } catch (_) {
      // Platform channel belum tersedia (mis. saat widget test / startup).
    }
  }
}
