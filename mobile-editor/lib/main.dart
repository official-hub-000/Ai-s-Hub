import 'package:flutter/material.dart';

import 'screens/projects_screen.dart';

void main() => runApp(const MobileEditorApp());

class MobileEditorApp extends StatelessWidget {
  const MobileEditorApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Mobile Editor',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        useMaterial3: true,
        brightness: Brightness.dark,
        colorScheme: ColorScheme.fromSeed(
          seedColor: const Color(0xFFA855F7),
          brightness: Brightness.dark,
        ),
        scaffoldBackgroundColor: const Color(0xFF101014),
        appBarTheme: const AppBarTheme(
          backgroundColor: Color(0xFF16161B),
          elevation: 0,
        ),
      ),
      home: const ProjectsScreen(),
    );
  }
}
