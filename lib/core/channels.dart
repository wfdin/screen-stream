import 'package:flutter/services.dart';

class AppChannels {
  const AppChannels();

  static const MethodChannel control =
      MethodChannel('com.example.screenstream/control');
  static const EventChannel events =
      EventChannel('com.example.screenstream/events');
}
