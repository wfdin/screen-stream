import '../core/channels.dart';
import '../core/stream_config.dart';
import '../state/stream_state.dart';

class StreamException implements Exception {
  StreamException(this.message);

  final String message;

  @override
  String toString() => 'StreamException: $message';
}

class ScreenStreamController {
  Stream<StreamState> get states => AppChannels.events
      .receiveBroadcastStream()
      .map((event) => StreamState.fromMap(Map<dynamic, dynamic>.from(event as Map)));

  Future<StreamState> getState() async {
    final result = await AppChannels.control.invokeMethod('getState');
    return StreamState.fromMap(Map<dynamic, dynamic>.from(result as Map));
  }

  Future<void> start(StreamConfig config) async {
    final result = await AppChannels.control.invokeMethod(
      'startStreaming',
      config.toMap(),
    );
    final map = Map<dynamic, dynamic>.from(result as Map);
    if (map['ok'] != true) {
      throw StreamException(map['error'] as String? ?? 'unknown');
    }
  }

  Future<void> stop() => AppChannels.control.invokeMethod('stopStreaming');

  Future<void> updateConfig(StreamConfig config) =>
      AppChannels.control.invokeMethod('updateConfig', config.toMap());

  Future<bool> isIgnoringBatteryOptimizations() async {
    final value = await AppChannels.control
        .invokeMethod('isIgnoringBatteryOptimizations');
    return value == true;
  }

  Future<void> requestIgnoreBatteryOptimizations() =>
      AppChannels.control.invokeMethod('requestIgnoreBatteryOptimizations');
}
