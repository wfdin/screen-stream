import 'package:flutter/material.dart';
import 'package:flutter_riverpod/flutter_riverpod.dart';
import 'package:flutter_test/flutter_test.dart';

import 'package:screenstream/app.dart';

void main() {
  testWidgets('M4 smoke test: halaman utama menampilkan tombol Mulai/Stop', (
    tester,
  ) async {
    await tester.pumpWidget(const ProviderScope(child: ScreenStreamApp()));
    await tester.pump();

    expect(find.text('Mulai Streaming'), findsOneWidget);
    expect(find.text('Screen Stream'), findsWidgets);
    expect(find.byIcon(Icons.settings), findsOneWidget);
    expect(find.byIcon(Icons.help_outline), findsOneWidget);
  });
}
