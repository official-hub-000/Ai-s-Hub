import 'package:flutter/material.dart';

import '../models.dart';
import '../store.dart';
import 'editor_screen.dart';

/// The launcher: New Project, the saved list, Templates (demo project).
class ProjectsScreen extends StatefulWidget {
  const ProjectsScreen({super.key});

  @override
  State<ProjectsScreen> createState() => _ProjectsScreenState();
}

class _ProjectsScreenState extends State<ProjectsScreen> {
  Store? _store;
  Object? _error;

  @override
  void initState() {
    super.initState();
    _load();
  }

  Future<void> _load() async {
    try {
      final s = await Store.open();
      if (mounted) setState(() => _store = s);
    } catch (e) {
      if (mounted) setState(() => _error = e);
    }
  }

  Future<void> _refresh() async {
    await _store?.save();
    if (mounted) setState(() {});
  }

  Future<void> _newProject() async {
    final name = await _askName(initial: '');
    if (name == null || !mounted) return;
    final p = _store!.store.create(name);
    await _store!.save();
    if (!mounted) return;
    await Navigator.of(context).push(
      MaterialPageRoute(builder: (_) => EditorScreen(project: p, store: _store!)),
    );
    await _refresh();
  }

  Future<void> _open(Project p) async {
    await Navigator.of(context).push(
      MaterialPageRoute(builder: (_) => EditorScreen(project: p, store: _store!)),
    );
    await _refresh();
  }

  Future<void> _delete(Project p) async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (c) => AlertDialog(
        title: Text('Delete "${p.name}"?'),
        content: const Text('This removes the project from this phone.'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(c, false), child: const Text('Cancel')),
          FilledButton(
            style: FilledButton.styleFrom(backgroundColor: const Color(0xFFF43F5E)),
            onPressed: () => Navigator.pop(c, true),
            child: const Text('Delete'),
          ),
        ],
      ),
    );
    if (ok != true || _store == null) return;
    _store!.store.remove(p);
    await _store!.save();
    if (mounted) setState(() {});
  }

  Future<String?> _askName({required String initial}) async {
    final ctrl = TextEditingController(text: initial);
    final out = await showDialog<String>(
      context: context,
      builder: (c) => AlertDialog(
        title: const Text('Project name'),
        content: TextField(
          controller: ctrl,
          autofocus: true,
          decoration: const InputDecoration(hintText: 'My animation'),
          onSubmitted: (v) => Navigator.pop(c, v),
        ),
        actions: [
          TextButton(onPressed: () => Navigator.pop(c), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(c, ctrl.text), child: const Text('Create')),
        ],
      ),
    );
    return out;
  }

  Future<void> _template() async {
    if (_store == null) return;
    final p = _store!.store.create('Template demo');
    // A ready-made three-layer scene so Templates is never empty.
    p.layers
      ..clear()
      ..addAll([
        Layer(id: '${p.id}a', type: 'shape', x: 0.1, y: 0.15, color: '#7C3AED', start: 0, end: p.duration),
        Layer(id: '${p.id}b', type: 'text', text: 'Your text here', x: 0.2, y: 0.45, fontSize: 28, color: '#F472B6', start: 0, end: p.duration),
        Layer(id: '${p.id}c', type: 'shape', x: 0.55, y: 0.62, color: '#22D3EE', start: 1, end: p.duration),
      ]);
    await _store!.save();
    if (!mounted) return;
    await _open(p);
  }

  @override
  Widget build(BuildContext context) {
    final store = _store;
    return Scaffold(
      appBar: AppBar(
        title: const Text('Projects', style: TextStyle(fontWeight: FontWeight.w600)),
        actions: [
          IconButton(
            icon: const Icon(Icons.settings_outlined),
            onPressed: () => ScaffoldMessenger.of(context).showSnackBar(
              const SnackBar(content: Text('Settings arrive in the next build'))),
          ),
        ],
      ),
      body: store == null
          ? Center(child: _error == null ? const CircularProgressIndicator() : Text('$_error'))
          : ListView(
              padding: const EdgeInsets.only(bottom: 96),
              children: [
                _Tile(
                  icon: Icons.add_circle_outline,
                  iconColor: const Color(0xFFA855F7),
                  title: 'New Project',
                  subtitle: 'Create a new animation',
                  onTap: _newProject,
                ),
                const Divider(height: 1, indent: 16, endIndent: 16),
                _Tile(
                  icon: Icons.folder,
                  iconColor: const Color(0xFFFBBF24),
                  title: 'My Projects',
                  subtitle: '${store.store.projects.length} project${store.store.projects.length == 1 ? '' : 's'}',
                  onTap: () {},
                ),
                for (final p in store.store.projects)
                  Card(
                    margin: const EdgeInsets.symmetric(horizontal: 12, vertical: 4),
                    color: const Color(0xFF1B1B21),
                    child: ListTile(
                      leading: const Icon(Icons.movie_creation_outlined, color: Color(0xFFA855F7)),
                      title: Text(p.name),
                      subtitle: Text('${p.layers.length} layers · ${p.duration.toStringAsFixed(0)}s'),
                      trailing: const Icon(Icons.chevron_right),
                      onTap: () => _open(p),
                      onLongPress: () => _delete(p),
                    ),
                  ),
                _Tile(
                  icon: Icons.smart_display,
                  iconColor: const Color(0xFF38BDF8),
                  title: 'Templates',
                  subtitle: 'Browse templates',
                  onTap: _template,
                ),
              ],
            ),
      floatingActionButton: FloatingActionButton(
        backgroundColor: const Color(0xFFA855F7),
        foregroundColor: Colors.white,
        onPressed: _newProject,
        child: const Icon(Icons.add),
      ),
    );
  }
}

class _Tile extends StatelessWidget {
  const _Tile({required this.icon, required this.iconColor, required this.title, required this.subtitle, required this.onTap});

  final IconData icon;
  final Color iconColor;
  final String title;
  final String subtitle;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    return ListTile(
      leading: Icon(icon, color: iconColor, size: 30),
      title: Text(title, style: const TextStyle(fontWeight: FontWeight.w600)),
      subtitle: Text(subtitle, style: const TextStyle(fontSize: 12.5)),
      onTap: onTap,
    );
  }
}
