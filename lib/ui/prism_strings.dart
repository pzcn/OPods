import 'package:flutter/foundation.dart';
import 'package:flutter/widgets.dart';
import 'package:prism_ui/prism_ui.dart' as p;

class PrismStringsDelegate extends LocalizationsDelegate<p.UiLocalizations> {
  const PrismStringsDelegate();

  @override
  bool isSupported(Locale locale) =>
      const ['zh', 'en'].contains(locale.languageCode);

  @override
  Future<p.UiLocalizations> load(Locale locale) =>
      SynchronousFuture(_Strings(locale.languageCode == 'en'));

  @override
  bool shouldReload(PrismStringsDelegate old) => false;
}

class _Strings implements p.UiLocalizations {
  const _Strings(this.en);
  final bool en;

  @override
  String get back => en ? 'Back' : '返回';
  @override
  String get cancel => en ? 'Cancel' : '取消';
  @override
  String get clearSearch => en ? 'Clear search' : '清空搜索';
  @override
  String get close => en ? 'Close' : '关闭';
  @override
  String get copy => en ? 'Copy' : '复制';
  @override
  String get cut => en ? 'Cut' : '剪切';
  @override
  String get dialog => en ? 'Dialog' : '对话框';
  @override
  String get hidePassword => en ? 'Hide password' : '隐藏密码';
  @override
  String get more => en ? 'More' : '更多';
  @override
  String get noSearchResults => en ? 'No search results' : '无搜索结果';
  @override
  String get paste => en ? 'Paste' : '粘贴';
  @override
  String get reset => en ? 'Reset' : '重置';
  @override
  String get select => en ? 'Select' : '选择';
  @override
  String get search => en ? 'Search' : '搜索';
  @override
  String get selectAll => en ? 'Select all' : '全选';
  @override
  String get showLess => en ? 'Show less' : '收起';
  @override
  String get showMore => en ? 'Show more' : '展开';
  @override
  String get showPassword => en ? 'Show password' : '显示密码';
  @override
  String get sort => en ? 'Sort' : '排序';
  @override
  String get submit => en ? 'Submit' : '提交';
}
