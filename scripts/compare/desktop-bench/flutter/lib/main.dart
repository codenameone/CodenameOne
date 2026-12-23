// Flutter desktop arm of the desktop benchmark: same records, filter and detail pane as the other apps.
import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

void mark(String n) =>
    stdout.writeln('BENCH ${n}_epoch_ms=${DateTime.now().millisecondsSinceEpoch}');

void main() => runApp(const MaterialApp(debugShowCheckedModeBanner: false, home: Home()));

class Home extends StatefulWidget {
  const Home({super.key});
  @override
  State<Home> createState() => _HomeState();
}

class _HomeState extends State<Home> {
  List<Map<String, dynamic>> all = [], shown = [];
  Map<String, dynamic>? sel;
  final q = TextEditingController();

  @override
  void initState() {
    super.initState();
    q.addListener(() => setState(refill));
    rootBundle.loadString('assets/records.json').then((s) {
      all = (jsonDecode(s) as List).cast<Map<String, dynamic>>();
      setState(refill);
      WidgetsBinding.instance.addPostFrameCallback((_) {
        WidgetsBinding.instance.addPostFrameCallback((_) => mark('first_frame'));
        WidgetsBinding.instance.scheduleFrame();
      });
      if (Platform.environment['BENCH'] != null) {
        Timer(const Duration(seconds: 6), () {
          const qs = ['a', 'an', 'ann', 'o', 'or', '', 'ch', 'e', 'el', 'k'];
          // One filter per frame: each result is laid out and painted before the next.
          var i = 0;
          void step(Duration _) {
            q.text = i < 50 ? qs[i % 10] : '';
            WidgetsBinding.instance.addPostFrameCallback(i++ < 50 ? step : (_) => mark('filtered'));
            WidgetsBinding.instance.scheduleFrame();
          }
          step(Duration.zero);
        });
      }
    });
  }

  void refill() {
    final s = q.text.toLowerCase();
    shown = all.where((r) => s.isEmpty || (r['name'] as String).toLowerCase().contains(s)).toList();
  }

  @override
  Widget build(BuildContext c) => Scaffold(
        body: Row(children: [
          SizedBox(
            width: 360,
            child: Column(children: [
              Padding(padding: const EdgeInsets.all(8), child: TextField(controller: q, decoration: const InputDecoration(hintText: 'Filter'))),
              Expanded(
                child: ListView.builder(
                  itemCount: shown.length,
                  itemBuilder: (_, i) => ListTile(
                    dense: true,
                    title: Text(shown[i]['name']),
                    selected: identical(sel, shown[i]),
                    onTap: () => setState(() => sel = shown[i]),
                  ),
                ),
              ),
            ]),
          ),
          Expanded(
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                for (final k in ['name', 'email', 'company', 'city', 'notes'])
                  Padding(padding: const EdgeInsets.symmetric(vertical: 4), child: Text(sel == null ? '' : '${sel![k]}')),
              ]),
            ),
          ),
        ]),
      );
}
