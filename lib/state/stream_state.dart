enum StreamStatus {
  idle('idle'),
  requesting('requesting'),
  starting('starting'),
  streaming('streaming'),
  stopping('stopping'),
  error('error');

  const StreamStatus(this.value);

  final String value;

  static StreamStatus from(String? value) {
    return StreamStatus.values.firstWhere(
      (s) => s.value == value,
      orElse: () => StreamStatus.idle,
    );
  }
}

class StreamState {
  const StreamState({
    this.status = StreamStatus.idle,
    this.urls = const [],
    this.port = 8080,
    this.width = 0,
    this.height = 0,
    this.fps = 0,
    this.clients = 0,
    this.startedAtMs,
    this.error,
    this.audioEnabled = false,
    this.audioClients = 0,
  });

  final StreamStatus status;
  final List<String> urls;
  final int port;
  final int width;
  final int height;
  final int fps;
  final int clients;
  final int? startedAtMs;
  final String? error;
  final bool audioEnabled;
  final int audioClients;

  bool get isStreaming => status == StreamStatus.streaming;

  static StreamState fromMap(Map<dynamic, dynamic> map) {
    return StreamState(
      status: StreamStatus.from(map['status'] as String?),
      urls: (map['urls'] as List<dynamic>? ?? const [])
          .map((e) => e.toString())
          .toList(),
      port: (map['port'] as num?)?.toInt() ?? 8080,
      width: (map['width'] as num?)?.toInt() ?? 0,
      height: (map['height'] as num?)?.toInt() ?? 0,
      fps: (map['fps'] as num?)?.toInt() ?? 0,
      clients: (map['clients'] as num?)?.toInt() ?? 0,
      startedAtMs: (map['startedAtMs'] as num?)?.toInt(),
      error: map['error'] as String?,
      audioEnabled: map['audioEnabled'] == true,
      audioClients: (map['audioClients'] as num?)?.toInt() ?? 0,
    );
  }
}
