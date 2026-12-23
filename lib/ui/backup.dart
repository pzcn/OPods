import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../device.dart';
import '../i18n.dart';
import 'shared.dart';

class BackupPage extends StatelessWidget {
  const BackupPage(this.d, {super.key});

  final Devices d;

  @override
  Widget build(BuildContext context) => SettingsScaffold(
    title: tr('备份与恢复', 'Backup and restore'),
    children: [
      BackupActions(d: d),
      hint(
        context,
        tr(
          '包含主题、语言、通知、实时通知、后台自动感知和补充电量读数设置。不含设备信息、续航记录、密钥和调试设置。',
          'Includes appearance, language, notifications, Live Updates, auto-connect and extra battery readings. Device data, battery history, keys and debug settings stay on this phone.',
        ),
      ),
    ],
  );
}

class BackupActions extends StatefulWidget {
  const BackupActions({super.key, required this.d, this.onRestored});

  final Devices d;
  final VoidCallback? onRestored;

  @override
  State<BackupActions> createState() => _BackupActionsState();
}

class _BackupActionsState extends State<BackupActions> {
  bool _busy = false;

  void _feedback(String message) {
    if (!mounted || ModalRoute.isCurrentOf(context) != true) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  Future<bool> _invoke(String method) async =>
      await Devices.endpoint.invokeMethod<bool>(method) ?? false;

  String get _reopen =>
      tr('设置已恢复，重新打开应用后生效', 'Settings restored. Reopen OPods to apply them.');

  Future<void> _restore() async {
    if (!await _invoke('backupInspect')) return;
    // A validated snapshot exists only until the dialog is dismissed or accepted.
    var confirmed = false;
    try {
      if (!mounted || ModalRoute.isCurrentOf(context) != true) return;
      final answer = await confirmAction(
        context,
        title: tr('恢复设置？', 'Restore settings?'),
        message: tr(
          '备份中的设置将覆盖当前设置。已配对的耳机和续航记录会保留。',
          'This backup will replace your current settings. Paired earbuds and battery history will be kept.',
        ),
        action: tr('恢复', 'Restore'),
        destructive: true,
      );
      confirmed = answer == true && mounted;
    } finally {
      if (!confirmed) await _invoke('backupCancel');
    }
    if (!confirmed) return;
    final devices = widget.d;
    if (!await _invoke('backupRestore')) return;
    await devices.request('status');
    // Rebuild in the restored app language before resolving the message.
    await WidgetsBinding.instance.endOfFrame;
    _feedback(
      devices.problem == null ? tr('已恢复设置', 'Settings restored') : _reopen,
    );
    if (mounted && devices.problem == null) widget.onRestored?.call();
  }

  Future<void> _run({required bool restore}) async {
    if (_busy) return;
    _busy = true;
    ScaffoldMessenger.of(context).hideCurrentSnackBar();
    try {
      if (restore) {
        await _restore();
      } else if (await _invoke('backupExport')) {
        _feedback(tr('已保存备份', 'Backup saved'));
      }
    } on PlatformException catch (error) {
      _feedback(switch (error.code) {
        'backupRefresh' => _reopen,
        'backupInvalid' => tr(
          '请选择有效的 OPods 备份文件',
          'Choose a valid OPods backup file',
        ),
        'backupVersion' => tr('不支持此备份版本', 'Unsupported backup version'),
        'backupTooLarge' => tr('备份文件不能超过 64 KB', 'Backups cannot exceed 64 KB'),
        'busy' => tr('请等待上次操作完成', 'Wait for the previous operation to finish'),
        _ =>
          restore
              ? tr('恢复失败，请检查备份文件', 'Restore failed. Check the backup file.')
              : tr('备份失败，请检查保存位置', 'Backup failed. Check the save location.'),
      });
    } on MissingPluginException {
      _feedback(tr('当前环境不支持备份与恢复', 'Backup and restore are unavailable here'));
    } finally {
      _busy = false;
    }
  }

  @override
  Widget build(BuildContext context) {
    // A restore may change the language while this route remains open.
    Localizations.localeOf(context);
    if (widget.onRestored != null) {
      return p.TextButton(
        style: p.ButtonStyle.from(foregroundColor: context.faint),
        onPressed: () => _run(restore: true),
        child: Text(tr('恢复备份', 'Restore backup')),
      );
    }
    return Panel([
      row(
        context,
        Icons.save_alt_rounded,
        tr('备份设置', 'Back up settings'),
        detail: tr('保存为 JSON 文件', 'Save as JSON'),
        tap: () => _run(restore: false),
      ),
      row(
        context,
        Icons.restore_rounded,
        tr('恢复设置', 'Restore settings'),
        detail: tr('选择备份文件', 'Choose a file'),
        tap: () => _run(restore: true),
      ),
    ]);
  }
}
