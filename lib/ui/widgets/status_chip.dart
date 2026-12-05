import 'package:flutter/material.dart';

import '../../state/stream_state.dart';

class StatusChip extends StatelessWidget {
  const StatusChip({super.key, required this.state});

  final StreamState state;

  @override
  Widget build(BuildContext context) {
    final (label, color) = switch (state.status) {
      StreamStatus.idle => ('Idle', Colors.grey),
      StreamStatus.requesting => ('Menunggu izin', Colors.orange),
      StreamStatus.starting => ('Menyiapkan', Colors.orange),
      StreamStatus.streaming => ('Live', Colors.green),
      StreamStatus.stopping => ('Menghentikan', Colors.orange),
      StreamStatus.error => ('Error', Colors.red),
    };

    return Chip(
      avatar: CircleAvatar(radius: 5, backgroundColor: color),
      label: Text(label),
      side: BorderSide(color: color.withValues(alpha: 0.5)),
    );
  }
}
