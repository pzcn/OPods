import 'dart:ui' show Locale;

/// The app has a single language, including labels built outside the widget tree.
const supportedLocales = [Locale('zh', 'CN'), Locale('en')];
const languageChoices = ['system', 'zh', 'en'];
Locale _locale = supportedLocales.first;

Locale resolveLanguage(String preference, Locale system) {
  final code = preference == 'system' ? system.languageCode : preference;
  _locale = code == 'zh' ? supportedLocales.first : supportedLocales.last;
  return _locale;
}

bool get isEnglish => _locale.languageCode == 'en';
String tr(String zh, String en) => isEnglish ? en : zh;
