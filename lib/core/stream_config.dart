class StreamConfig {
  const StreamConfig({
    this.port = 8080,
    this.maxLongSide = 1280,
    this.fps = 15,
    this.jpegQuality = 65,
    this.accessCodeEnabled = true,
    this.accessCode = '482913',
    this.continueAfterTaskRemoved = false,
    this.audioEnabled = false,
  });

  final int port;
  final int maxLongSide;
  final int fps;
  final int jpegQuality;
  final bool accessCodeEnabled;
  final String accessCode;
  final bool continueAfterTaskRemoved;
  final bool audioEnabled;

  Map<String, Object> toMap() => {
        'port': port,
        'maxLongSide': maxLongSide,
        'fps': fps,
        'jpegQuality': jpegQuality,
        'accessCodeEnabled': accessCodeEnabled,
        'accessCode': accessCode,
        'continueAfterTaskRemoved': continueAfterTaskRemoved,
        'audioEnabled': audioEnabled,
      };

  StreamConfig copyWith({
    int? port,
    int? maxLongSide,
    int? fps,
    int? jpegQuality,
    bool? accessCodeEnabled,
    String? accessCode,
    bool? continueAfterTaskRemoved,
    bool? audioEnabled,
  }) {
    return StreamConfig(
      port: port ?? this.port,
      maxLongSide: maxLongSide ?? this.maxLongSide,
      fps: fps ?? this.fps,
      jpegQuality: jpegQuality ?? this.jpegQuality,
      accessCodeEnabled: accessCodeEnabled ?? this.accessCodeEnabled,
      accessCode: accessCode ?? this.accessCode,
      continueAfterTaskRemoved:
          continueAfterTaskRemoved ?? this.continueAfterTaskRemoved,
      audioEnabled: audioEnabled ?? this.audioEnabled,
    );
  }
}
