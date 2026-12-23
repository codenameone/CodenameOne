import 'dart:convert';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart' show rootBundle;

void main() => runApp(const MaterialApp(home: Records()));

class Records extends StatefulWidget {
  const Records({super.key});
  @override
  State<Records> createState() => _RecordsState();
}

class _RecordsState extends State<Records> {
  List<Map<String, dynamic>> all = [];
  String q = '';
  Map<String, dynamic>? sel;

  @override
  void initState() {
    super.initState();
    rootBundle.loadString('assets/records.json').then((s) {
      setState(() => all = (jsonDecode(s) as List).cast<Map<String, dynamic>>());
    });
  }

  @override
  Widget build(BuildContext context) {
    if (sel != null) {
      final r = sel!;
      return Scaffold(
        appBar: AppBar(title: Text(r['name']), leading: BackButton(onPressed: () => setState(() => sel = null))),
        body: Padding(
          padding: const EdgeInsets.all(16),
          child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Text(r['email']), Text(r['company']), Text(r['city']), Text(r['notes']),
          ]),
        ),
      );
    }
    final shown = all.where((r) => q.isEmpty || (r['name'] as String).toLowerCase().contains(q)).toList();
    return Scaffold(
      body: SafeArea(
        child: Column(children: [
          Padding(
            padding: const EdgeInsets.all(8),
            child: TextField(
              decoration: const InputDecoration(hintText: 'Filter'),
              onChanged: (v) => setState(() => q = v.toLowerCase()),
            ),
          ),
          Expanded(
            child: ListView.builder(
              itemCount: shown.length,
              itemBuilder: (c, i) => ListTile(
                title: Text(shown[i]['name']),
                onTap: () => setState(() => sel = shown[i]),
              ),
            ),
          ),
        ]),
      ),
    );
  }
}
