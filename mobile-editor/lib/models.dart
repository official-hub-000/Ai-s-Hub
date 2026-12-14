import 'dart:convert';

import 'package:flutter/material.dart';

/// One timeline layer. Positions are fractions of the canvas (0..1, top-left
/// of the layer's box). [start] / [end] are seconds on the timeline.
class Layer {
  Layer({
    required this.id,
    required this.type,
    this.text = '',
    this.x = 0.3,
    this.y = 0.3,
    this.fontSize = 22,
    this.color = '#A855F7',
    this.imagePath,
    this.start = 0,
    this.end = 8,
  });

  final String id;
  /// "text" | "shape" | "image"
  final String type;
  String text;
  double x;
  double y;
  double fontSize;
  String color;
  String? imagePath;
  double start;
  double end;

  Map<String, dynamic> toJson() => {
        'id': id,
        'type': type,
        'text': text,
        'x': x,
        'y': y,
        'fontSize': fontSize,
        'color': color,
        'imagePath': imagePath,
        'start': start,
        'end': end,
      };

  factory Layer.fromJson(Map<String, dynamic> j) => Layer(
        id: j['id'] as String,
        type: j['type'] as String,
        text: (j['text'] as String?) ?? '',
        x: (j['x'] as num?)?.toDouble() ?? 0.3,
        y: (j['y'] as num?)?.toDouble() ?? 0.3,
        fontSize: (j['fontSize'] as num?)?.toDouble() ?? 22,
        color: (j['color'] as String?) ?? '#A855F7',
        imagePath: j['imagePath'] as String?,
        start: (j['start'] as num?)?.toDouble() ?? 0,
        end: (j['end'] as num?)?.toDouble() ?? 8,
      );
}

/// A project: a canvas, a duration and its layers.
class Project {
  Project({
    required this.id,
    required this.name,
    this.width = 1080,
    this.height = 1920,
    this.duration = 8,
    List<Layer>? layers,
    int? updatedAt,
  })  : layers = layers ?? <Layer>[],
        updatedAt = updatedAt ?? DateTime.now().millisecondsSinceEpoch;

  final String id;
  String name;
  double width;
  double height;
  double duration;
  final List<Layer> layers;
  int updatedAt;

  Map<String, dynamic> toJson() => {
        'id': id,
        'name': name,
        'width': width,
        'height': height,
        'duration': duration,
        'updatedAt': updatedAt,
        'layers': layers.map((l) => l.toJson()).toList(),
      };

  factory Project.fromJson(Map<String, dynamic> j) => Project(
        id: j['id'] as String,
        name: (j['name'] as String?) ?? 'Untitled',
        width: (j['width'] as num?)?.toDouble() ?? 1080,
        height: (j['height'] as num?)?.toDouble() ?? 1920,
        duration: (j['duration'] as num?)?.toDouble() ?? 8,
        updatedAt: j['updatedAt'] as int?,
        layers: ((j['layers'] as List?) ?? const [])
            .map((e) => Layer.fromJson(e as Map<String, dynamic>))
            .toList(),
      );
}

/// The whole on-disk store: one JSON file with every project.
class ProjectStore {
  ProjectStore._(this.projects);

  final List<Project> projects;

  static ProjectStore decode(String raw) {
    final list = (jsonDecode(raw) as List)
        .map((e) => Project.fromJson(e as Map<String, dynamic>))
        .toList();
    return ProjectStore._(list);
  }

  String encode() =>
      jsonEncode(projects.map((p) => p.toJson()).toList());

  Project create(String name) {
    final p = Project(
      id: DateTime.now().millisecondsSinceEpoch.toString(),
      name: name.trim().isEmpty ? 'Untitled' : name.trim(),
    );
    // A first layer so a new project is never an empty canvas.
    p.layers.add(Layer(
      id: 'l${p.id}',
      type: 'shape',
      text: '',
      x: 0.25,
      y: 0.3,
      color: '#7C3AED',
      start: 0,
      end: p.duration,
    ));
    projects.insert(0, p);
    return p;
  }

  void remove(Project p) => projects.removeWhere((e) => e.id == p.id);
}

Color hexColor(String hex) {
  var h = hex.replaceAll('#', '').trim();
  if (h.length == 6) h = 'FF$h';
  final v = int.tryParse(h, radix: 16);
  return v == null ? const Color(0xFFA855F7) : Color(v);
}
