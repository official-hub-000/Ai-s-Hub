import 'dart:io';

import 'package:path_provider/path_provider.dart';

import 'models.dart';

/// Loads and saves every project as one JSON file in the app documents dir.
class Store {
  Store._(this.file, this.store);

  final File file;
  ProjectStore store;

  static Future<Store> open() async {
    final dir = await getApplicationDocumentsDirectory();
    final file = File('${dir.path}/editor_projects.json');
    ProjectStore store;
    if (await file.exists()) {
      try {
        store = ProjectStore.decode(await file.readAsString());
      } catch (_) {
        store = ProjectStore.decode('[]');
      }
    } else {
      store = ProjectStore.decode('[]');
    }
    return Store._(file, store);
  }

  Future<void> save() async {
    await file.writeAsString(store.encode(), flush: true);
  }
}
