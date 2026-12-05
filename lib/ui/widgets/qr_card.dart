import 'package:flutter/material.dart';
import 'package:qr_flutter/qr_flutter.dart';

class QrCard extends StatelessWidget {
  const QrCard({super.key, required this.data});

  final String data;

  @override
  Widget build(BuildContext context) {
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          children: [
            const Text('Pindai dari perangkat lain'),
            const SizedBox(height: 12),
            QrImageView(
              data: data,
              version: QrVersions.auto,
              size: 180,
              backgroundColor: Colors.white,
            ),
          ],
        ),
      ),
    );
  }
}
