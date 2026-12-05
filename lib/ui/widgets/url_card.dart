import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:share_plus/share_plus.dart';

class UrlCard extends StatelessWidget {
  const UrlCard({super.key, required this.urls});

  final List<String> urls;

  @override
  Widget build(BuildContext context) {
    if (urls.isEmpty) {
      return const Card(
        child: Padding(
          padding: EdgeInsets.all(16),
          child: Text(
            'Menunggu alamat IP lokal dari jaringan aktif… '
            'Jika tetap kosong, periksa Wi-Fi / hotspot.',
          ),
        ),
      );
    }

    return Card(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          const Padding(
            padding: EdgeInsets.fromLTRB(16, 12, 16, 0),
            child: Text('Buka alamat ini di browser perangkat lain:'),
          ),
          for (final url in urls)
            ListTile(
              title: SelectableText(url, style: const TextStyle(fontSize: 13)),
              trailing: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  IconButton(
                    tooltip: 'Salin',
                    icon: const Icon(Icons.copy),
                    onPressed: () async {
                      await Clipboard.setData(ClipboardData(text: url));
                      if (context.mounted) {
                        ScaffoldMessenger.of(context).showSnackBar(
                          const SnackBar(content: Text('URL disalin')),
                        );
                      }
                    },
                  ),
                  IconButton(
                    tooltip: 'Bagikan',
                    icon: const Icon(Icons.share),
                    onPressed: () => SharePlus.instance.share(
                      ShareParams(text: url),
                    ),
                  ),
                ],
              ),
            ),
        ],
      ),
    );
  }
}
