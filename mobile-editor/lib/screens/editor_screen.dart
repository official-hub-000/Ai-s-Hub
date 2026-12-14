import 'dart:async';
import 'dart:io';
import 'dart:ui' as ui;

import 'package:flutter/material.dart';
import 'package:flutter/rendering.dart' show RenderRepaintBoundary;
import 'package:image_picker/image_picker.dart';
import 'package:path_provider/path_provider.dart';
import 'package:share_plus/share_plus.dart';

import '../models.dart';
import '../store.dart';

const _palette = ['#A855F7', '#7C3AED', '#22D3EE', '#F472B6', '#FBBF24', '#34D399'];

/// The editor: live canvas, layer timeline, transport, toolbar, PNG export.
class EditorScreen extends StatefulWidget {
  const EditorScreen({super.key, required this.project, required this.store});

  final Project project;
  final Store store;

  @override
  State<EditorScreen> createState() => _EditorScreenState();
}

class _EditorScreenState extends State<EditorScreen> {
  late final Project _p;
  String? _selectedId;
  double _t = 0;
  bool _playing = false;
  Timer? _timer;
  final _canvasKey = GlobalKey();

  static const double _pxPerSec = 56;

  @override
  void initState() {
    super.initState();
    _p = widget.project;
    _t = 0;
  }

  @override
  void dispose() {
    _timer?.cancel();
    widget.store.save();
    super.dispose();
  }

  // ---------------------------------------------------------------- helpers

  Layer? get _selected =>
      _p.layers.cast<Layer?>().firstWhere((l) => l!.id == _selectedId, orElse: () => null);

  void _touch() {
    _p.updatedAt = DateTime.now().millisecondsSinceEpoch;
    widget.store.save();
    setState(() {});
  }

  void _select(String? id) {
    _selectedId = id;
    setState(() {});
  }

  bool _visible(Layer l) => _t >= l.start - 0.001 && _t <= l.end + 0.001;

  // ---------------------------------------------------------------- transport

  void _togglePlay() {
    if (_playing) {
      _timer?.cancel();
      setState(() => _playing = false);
      return;
    }
    if (_t >= _p.duration - 0.05) _t = 0;
    setState(() => _playing = true);
    _timer = Timer.periodic(const Duration(milliseconds: 50), (timer) {
      setState(() {
        _t += 0.05;
        if (_t >= _p.duration) _t = 0;
      });
    });
  }

  void _seek(double t) {
    setState(() => _t = t.clamp(0.0, _p.duration).toDouble());
  }

  // ---------------------------------------------------------------- layer ops

  void _addText(String text, String color) {
    _p.layers.add(Layer(
      id: 'l${DateTime.now().millisecondsSinceEpoch}',
      type: 'text',
      text: text,
      x: 0.18,
      y: 0.4,
      color: color,
      start: 0,
      end: _p.duration,
    ));
    _select(_p.layers.last.id);
    _touch();
  }

  void _addShape() {
    final color = _palette[_p.layers.length % _palette.length];
    _p.layers.add(Layer(
      id: 'l${DateTime.now().millisecondsSinceEpoch}',
      type: 'shape',
      x: 0.25,
      y: 0.3,
      color: color,
      start: 0,
      end: _p.duration,
    ));
    _select(_p.layers.last.id);
    _touch();
  }

  Future<void> _addImage() async {
    try {
      final picked = await ImagePicker().pickImage(source: ImageSource.gallery, maxWidth: 1600);
      if (picked == null) return;
      _p.layers.add(Layer(
        id: 'l${DateTime.now().millisecondsSinceEpoch}',
        type: 'image',
        x: 0.2,
        y: 0.25,
        imagePath: picked.path,
        start: 0,
        end: _p.duration,
      ));
      _select(_p.layers.last.id);
      _touch();
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text('Could not open the gallery: $e')));
      }
    }
  }

  void _deleteSelected() {
    final l = _selected;
    if (l == null) return;
    _p.layers.removeWhere((e) => e.id == l.id);
    _selectedId = null;
    _touch();
  }

  void _cycleColor() {
    final l = _selected;
    if (l == null) return;
    final i = _palette.indexOf(l.color);
    l.color = _palette[(i + 1) % _palette.length];
    _touch();
  }

  Future<void> _editText() async {
    final l = _selected;
    if (l == null || l.type != 'text') return;
    final ctrl = TextEditingController(text: l.text);
    final out = await showDialog<String>(
      context: context,
      builder: (c) => AlertDialog(
        title: const Text('Edit text'),
        content: TextField(controller: ctrl, autofocus: true),
        actions: [
          TextButton(onPressed: () => Navigator.pop(c), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(c, ctrl.text), child: const Text('OK')),
        ],
      ),
    );
    if (out == null) return;
    l.text = out;
    _touch();
  }

  Future<void> _addTextFlow() async {
    final ctrl = TextEditingController();
    final color = _palette[_p.layers.length % _palette.length];
    final out = await showDialog<String>(
      context: context,
      builder: (c) => AlertDialog(
        title: const Text('Add text'),
        content: TextField(
          controller: ctrl,
          autofocus: true,
          decoration: const InputDecoration(hintText: 'Hello'),
          onSubmitted: (v) => Navigator.pop(c, v),
        ),
        actions: [
          TextButton(onPressed: () => Navigator.pop(c), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(c, ctrl.text), child: const Text('Add')),
        ],
      ),
    );
    if (out == null || out.trim().isEmpty) return;
    _addText(out.trim(), color);
  }

  // ---------------------------------------------------------------- export

  Future<void> _exportFrame() async {
    try {
      final boundary =
          _canvasKey.currentContext?.findRenderObject() as RenderRepaintBoundary?;
      if (boundary == null) {
        throw 'canvas not ready';
      }
      final ui.Image image = await boundary.toImage(pixelRatio: 2);
      final byteData = await image.toByteData(format: ui.ImageByteFormat.png);
      if (byteData == null) throw 'encode failed';
      final dir = await getTemporaryDirectory();
      final f = File(
          '${dir.path}/frame_${DateTime.now().millisecondsSinceEpoch}.png');
      await f.writeAsBytes(byteData.buffer.asUint8List(), flush: true);
      await Share.shareXFiles([XFile(f.path)], text: 'Mobile Editor frame');
    } catch (e) {
      if (mounted) {
        ScaffoldMessenger.of(context)
            .showSnackBar(SnackBar(content: Text('Export failed: $e')));
      }
    }
  }

  // ---------------------------------------------------------------- painting

  Widget _layerContent(Layer l) {
    switch (l.type) {
      case 'text':
        return Text(
          l.text,
          style: TextStyle(
            fontSize: l.fontSize,
            color: hexColor(l.color),
            fontWeight: FontWeight.w700,
            shadows: const [Shadow(color: Colors.black54, blurRadius: 6, offset: Offset(1, 2))],
          ),
        );
      case 'image':
        final path = l.imagePath;
        if (path == null || !File(path).existsSync()) {
          return Container(width: 160, height: 160, color: hexColor(l.color).withOpacity(0.6));
        }
        return Image.file(File(path), width: 200, height: 200, fit: BoxFit.contain);
      case 'shape':
      default:
        return Container(width: 130, height: 130, color: hexColor(l.color));
    }
  }

  Widget _buildCanvas() {
    return LayoutBuilder(builder: (context, constraints) {
      final w = constraints.maxWidth;
      final h = constraints.maxHeight;
      final children = <Widget>[];
      for (final l in _p.layers) {
        if (!_visible(l)) continue;
        final selected = l.id == _selectedId;
        children.add(Positioned(
          left: (l.x * w).clamp(-w, w).toDouble(),
          top: (l.y * h).clamp(-h, h).toDouble(),
          child: GestureDetector(
            onTap: () => _select(l.id),
            onPanUpdate: (d) {
              setState(() {
                l.x = (l.x + d.delta.dx / w).clamp(-0.2, 1.2).toDouble();
                l.y = (l.y + d.delta.dy / h).clamp(-0.2, 1.2).toDouble();
              });
            },
            onPanEnd: (_) => widget.store.save(),
            child: Container(
              decoration: selected
                  ? BoxDecoration(
                      border: Border.all(color: Colors.white, width: 1.5),
                      borderRadius: BorderRadius.circular(4),
                    )
                  : null,
              padding: selected ? const EdgeInsets.all(3) : EdgeInsets.zero,
              child: _layerContent(l),
            ),
          ),
        ));
      }
      return Stack(
        key: _canvasKey,
        fit: StackFit.expand,
        children: [
          const ColoredBox(color: Colors.black),
          ...children,
          if (_p.layers.isEmpty)
            const Center(
              child: Text('Tap + to start', style: TextStyle(color: Colors.white38)),
            ),
        ],
      );
    });
  }

  Widget _timelineBar(Layer l, double width) {
    final selected = l.id == _selectedId;
    final color = hexColor(l.color);
    final left = l.start * _pxPerSec;
    final barW = ((l.end - l.start) * _pxPerSec).clamp(24.0, width).toDouble();
    return GestureDetector(
      onTap: () {
        _select(l.id);
        _seek(l.start);
      },
      onPanUpdate: (d) {
        setState(() {
          final len = l.end - l.start;
          var ns = (l.start + d.delta.dx / _pxPerSec).clamp(0.0, _p.duration - len).toDouble();
          l.start = ns;
          l.end = ns + len;
        });
      },
      onPanEnd: (_) => widget.store.save(),
      child: Container(
        width: barW,
        decoration: BoxDecoration(
          color: color.withOpacity(selected ? 0.95 : 0.75),
          borderRadius: BorderRadius.circular(6),
          border: selected ? Border.all(color: Colors.white, width: 1.5) : null,
        ),
        alignment: Alignment.centerLeft,
        padding: const EdgeInsets.symmetric(horizontal: 8),
        child: Text(
          l.type == 'text' && l.text.isNotEmpty
              ? l.text
              : l.type.toUpperCase(),
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: const TextStyle(color: Colors.white, fontSize: 12, fontWeight: FontWeight.w600),
        ),
      ),
    );
  }

  Widget _buildTimeline() {
    final rows = _p.layers;
    final width = _p.duration * _pxPerSec + 24;
    final rowsH = rows.isEmpty ? 36.0 : rows.length * 38.0 + 8;
    return Container(
      color: const Color(0xFF16161B),
      padding: const EdgeInsets.symmetric(vertical: 8),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          // transport
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 12),
            child: Row(
              children: [
                IconButton(
                  onPressed: _togglePlay,
                  icon: Icon(_playing ? Icons.pause : Icons.play_arrow,
                      color: const Color(0xFFA855F7)),
                ),
                IconButton(
                  onPressed: () => _seek(0),
                  icon: const Icon(Icons.skip_previous, size: 20),
                  tooltip: 'Start',
                ),
                IconButton(
                  onPressed: () => _seek(_p.duration - 0.01),
                  icon: const Icon(Icons.skip_next, size: 20),
                  tooltip: 'End',
                ),
                const SizedBox(width: 8),
                Text(
                  '${_t.toStringAsFixed(1)} / ${_p.duration.toStringAsFixed(1)}s',
                  style: const TextStyle(fontSize: 12.5, color: Colors.white70),
                ),
                const Spacer(),
                if (_selected != null) ...[
                  if (_selected!.type == 'text')
                    _Chip(label: 'Edit', onTap: _editText),
                  const SizedBox(width: 6),
                  _Chip(label: 'Color', onTap: _cycleColor),
                  const SizedBox(width: 6),
                  _Chip(label: 'Delete', danger: true, onTap: _deleteSelected),
                ],
              ],
            ),
          ),
          const SizedBox(height: 4),
          // tracks
          SizedBox(
            height: rowsH,
            child: SingleChildScrollView(
              scrollDirection: Axis.horizontal,
              child: SizedBox(
                width: width,
                child: Stack(
                  children: [
                    Column(
                      children: [
                        for (final l in rows)
                          SizedBox(
                            height: 38,
                            child: Stack(
                              children: [
                                Positioned(
                                  left: l.start * _pxPerSec,
                                  top: 4,
                                  bottom: 4,
                                  child: _timelineBar(l, width),
                                ),
                              ],
                            ),
                          ),
                        if (rows.isEmpty)
                          const SizedBox(
                            height: 36,
                            child: Align(
                              alignment: Alignment.centerLeft,
                              child: Padding(
                                padding: EdgeInsets.only(left: 12),
                                child: Text('No layers yet — add Text, Shape or Image',
                                    style: TextStyle(color: Colors.white38, fontSize: 12.5)),
                              ),
                            ),
                          ),
                      ],
                    ),
                    // playhead, draggable to scrub
                    Positioned(
                      left: (_t * _pxPerSec).clamp(0.0, width - 2).toDouble(),
                      top: 0,
                      bottom: 0,
                      child: GestureDetector(
                        onPanUpdate: (d) => _seek(_t + d.delta.dx / _pxPerSec),
                        child: Container(width: 3, color: const Color(0xFFF43F5E)),
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ],
      ),
    );
  }

  Widget _toolButton(IconData icon, String label, VoidCallback onTap) {
    return Expanded(
      child: InkWell(
        onTap: onTap,
        borderRadius: BorderRadius.circular(8),
        child: Padding(
          padding: const EdgeInsets.symmetric(vertical: 8),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(icon, size: 20, color: Colors.white),
              const SizedBox(height: 2),
              Text(label, style: const TextStyle(fontSize: 10.5, color: Colors.white70)),
            ],
          ),
        ),
      ),
    );
  }

  void _soon(String what) {
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(content: Text('$what arrives in the next build — Text, Image, Shape, play and export work now')),
    );
  }

  // ---------------------------------------------------------------- build

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      backgroundColor: const Color(0xFF101014),
      appBar: AppBar(
        leading: IconButton(
          icon: const Icon(Icons.arrow_back),
          onPressed: () {
            widget.store.save();
            Navigator.pop(context);
          },
        ),
        title: Text(_p.name, style: const TextStyle(fontSize: 17)),
        actions: [
          IconButton(
            tooltip: 'Export current frame',
            icon: const Icon(Icons.ios_share),
            onPressed: _exportFrame,
          ),
        ],
      ),
      body: Column(
        children: [
          // preview
          Expanded(
            child: Center(
              child: AspectRatio(
                aspectRatio: _p.width / _p.height,
                child: Container(
                  margin: const EdgeInsets.all(8),
                  decoration: BoxDecoration(
                    border: Border.all(color: const Color(0xFF2A2A31)),
                    borderRadius: BorderRadius.circular(6),
                  ),
                  clipBehavior: Clip.antiAlias,
                  child: _buildCanvas(),
                ),
              ),
            ),
          ),
          _buildTimeline(),
          // toolbar
          Container(
            color: const Color(0xFF16161B),
            padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
            child: Row(
              children: [
                _toolButton(Icons.text_fields, 'Text', _addTextFlow),
                _toolButton(Icons.image_outlined, 'Image', _addImage),
                _toolButton(Icons.auto_awesome, 'Effects', () => _soon('Effects')),
                _toolButton(Icons.music_note_outlined, 'Audio', () => _soon('Audio')),
                _toolButton(Icons.category_outlined, 'Shape', _addShape),
                _toolButton(Icons.animation, 'Animate', () => _soon('Animate')),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _Chip extends StatelessWidget {
  const _Chip({required this.label, required this.onTap, this.danger = false});

  final String label;
  final VoidCallback onTap;
  final bool danger;

  @override
  Widget build(BuildContext context) {
    final color = danger ? const Color(0xFFF43F5E) : const Color(0xFFA855F7);
    return InkWell(
      onTap: onTap,
      borderRadius: BorderRadius.circular(14),
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 5),
        decoration: BoxDecoration(
          border: Border.all(color: color),
          borderRadius: BorderRadius.circular(14),
        ),
        child: Text(label,
            style: TextStyle(color: color, fontSize: 12, fontWeight: FontWeight.w600)),
      ),
    );
  }
}
