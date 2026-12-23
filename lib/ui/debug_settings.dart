import 'package:flutter/foundation.dart' show kDebugMode;
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../i18n.dart';
import '../device.dart';
import '../turntable.dart';
import 'hidden_features.dart';
import 'onboarding.dart';
import 'shared.dart';
import 'turntable_view.dart';

class _LocalModelPreview extends StatefulWidget {
  const _LocalModelPreview(this.d);

  final Devices d;

  @override
  State<_LocalModelPreview> createState() => _LocalModelPreviewState();
}

class _LocalModelPreviewState extends State<_LocalModelPreview> {
  late final _model = _load();

  Future<Turntable?> _load() async {
    final ByteData data;
    try {
      data = await rootBundle.load('preview/clip2.webp');
    } on FlutterError {
      // The optional debug sample is deliberately absent from source control.
      return null;
    }
    return Turntable.parse(Uint8List.sublistView(data));
  }

  @override
  Widget build(BuildContext context) => FutureBuilder<Turntable?>(
    future: _model,
    builder: (context, snapshot) {
      if (snapshot.hasError) {
        return hint(context, tr('无法读取本地模型', 'Unable to load local model'));
      }
      final model = snapshot.data;
      if (model == null) return const SizedBox.shrink();
      return row(
        context,
        Icons.threesixty_rounded,
        tr('Clip2 360° 预览', 'Clip2 360° preview'),
        tap: () => sheet(
          context,
          widget.d,
          'OPPO Enco Clip2',
          (ctx) => [
            Center(
              child: ConstrainedBox(
                constraints: BoxConstraints(
                  maxWidth: MediaQuery.sizeOf(ctx).height * .46,
                ),
                child: TurntableView(model: model),
              ),
            ),
          ],
          bound: false,
          maxHeightFactor: .95,
        ),
      );
    },
  );
}

class DebugSettingsPage extends StatelessWidget {
  const DebugSettingsPage({super.key, required this.d});

  final Devices d;

  Future<String?> _editSetting(
    BuildContext context, {
    required String title,
    required String current,
    required String hint,
    required String helper,
    required FormFieldValidator<String> validator,
    TextInputType? keyboardType,
  }) => Navigator.of(context).push<String>(
    MaterialPageRoute<String>(
      builder: (_) => _SettingEditorPage(
        title: title,
        current: current,
        hint: hint,
        helper: helper,
        validator: validator,
        keyboardType: keyboardType,
      ),
    ),
  );

  Future<void> _editSource(BuildContext context) async {
    final source = await _editSetting(
      context,
      title: tr('图片来源', 'Image source'),
      current: d.artworkSource,
      hint: 'https://…/artwork.json',
      helper: tr(
        '留空使用欢律云端，未收录时回退官网',
        'Leave blank to use HeyMelody and fall back to the official site',
      ),
      keyboardType: TextInputType.url,
      validator: (raw) {
        final text = raw?.trim() ?? '';
        if (text.isEmpty) return null;
        final uri = Uri.tryParse(text);
        if (text.length > 1024 ||
            uri == null ||
            uri.scheme != 'https' ||
            uri.host.isEmpty ||
            uri.userInfo.isNotEmpty ||
            uri.hasFragment ||
            RegExp(r'\s').hasMatch(text)) {
          return tr('请输入有效的 HTTPS 清单地址', 'Enter a valid HTTPS manifest URL');
        }
        return null;
      },
    );
    if (source != null && context.mounted) {
      await d.configureArtwork(source: source);
    }
  }

  Future<void> _editKey(BuildContext context) async {
    final key = await _editSetting(
      context,
      title: tr('欢律接口密钥', 'HeyMelody API key'),
      current: d.artworkKey,
      hint: tr('自定义签名密钥', 'Custom signing key'),
      helper: tr('留空使用内置默认密钥', 'Leave blank to use the built-in key'),
      validator: (raw) =>
          (raw?.trim().length ?? 0) > 256 ? tr('密钥过长', 'Key too long') : null,
    );
    if (key != null && context.mounted) {
      await d.configureArtwork(key: key);
    }
  }

  Future<void> _clear(BuildContext context) async {
    final confirm = await confirmAction(
      context,
      title: tr('清除图片缓存？', 'Clear image cache?'),
      message: tr(
        '将删除所有耳机的图片、模型和下载记录，保留配对信息和设备设置。',
        'Deletes images, models and download history for all earbuds. Pairings and device settings are kept.',
      ),
      action: tr('清除', 'Clear'),
      destructive: true,
    );
    if (confirm == true && context.mounted) await d.request('artworkClear');
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (context, _) {
      final product = d.displayProduct;
      final known = product != null && product.isNotEmpty;
      final art = d.currentArtwork;
      final loading = art?['status'] == 'loading';
      final hasImage = art?['path'] != null;
      final attempts = (art?['attempts'] as List? ?? const [])
          .whereType<Data>();
      final color = d.displayColor;
      final choices = d.artworkChoicesFor(product, color);
      final snippet = d.artworkMappingSnippet();
      final time = art?['updatedAt'] as int?;
      final source = d.artworkSource;
      final customKey = d.artworkKey.isNotEmpty;
      final status = switch (art?['status']) {
        'loading' =>
          hasImage
              ? tr('正在更新，沿用已缓存的图片', 'Updating. Showing cached image.')
              : tr('正在下载或等待自动重试', 'Downloading or waiting to retry'),
        'choose' =>
          (isEnglish
              ? 'Choose from ${choices.length} official colors'
              : '已找到 ${choices.length} 个官方配色，等待选择'),
        'ready' when art?['keptCache'] == true => tr(
          '更新失败，已保留缓存',
          'Update failed. Using cached image.',
        ),
        'ready' when art?['source'] == 'heymelody' =>
          art?['defaultImage'] == true
              ? tr('欢律默认图已缓存', 'Default HeyMelody image cached')
              : tr('欢律官方图已缓存', 'Official HeyMelody image cached'),
        'ready' =>
          art?['defaultImage'] == true
              ? tr('使用该型号的默认图', 'Default image for this model')
              : tr('图片已缓存', 'Image cached'),
        'error' when art?['localError'] != null => art!['localError'] as String,
        'error' => tr(
          '下载失败，当前显示占位图',
          'Download failed. Showing a placeholder.',
        ),
        'missing' => tr(
          '图源未收录该型号或配色',
          'Model or color missing from this source',
        ),
        _ =>
          !known
              ? tr('等待识别耳机', 'Identifying earbuds')
              : color == null
              ? tr('等待识别配色', 'Identifying color')
              : tr('尚未下载', 'Not yet downloaded'),
      };
      return SettingsScaffold(
        title: tr('调试设置', 'Debug settings'),
        children: [
          Panel([
            row(
              context,
              Icons.manage_search_rounded,
              tr('隐藏功能', 'Hidden features'),
              detail: discoverySummary(d.discovery),
              tap: () => Navigator.of(context).push(
                MaterialPageRoute<void>(
                  builder: (_) => HiddenFeaturesPage(d: d),
                ),
              ),
            ),
            row(
              context,
              Icons.auto_awesome_rounded,
              tr('首次使用引导', 'First-run setup'),
              tap: () => Navigator.of(
                context,
              ).push(MaterialPageRoute<void>(builder: (_) => Onboarding(d: d))),
            ),
          ]),
          SectionHeader(tr('当前耳机', 'Current earbuds')),
          Panel([
            row(
              context,
              Icons.earbuds_outlined,
              d.hasCurrentDevice
                  ? d.displayModel
                  : tr('未选择耳机', 'No earbuds selected'),
              detail: [
                if (d.mock)
                  tr('模拟预览', 'Demo')
                else if (d.isCurrentDeviceOnline)
                  tr('已连接', 'Connected')
                else
                  tr('未连接', 'Disconnected'),
                (isEnglish
                    ? 'Product ID ${known ? product : "—"}'
                    : '产品 ID ${known ? product : "—"}'),
                (isEnglish
                    ? 'Color ID ${color ?? "—"}'
                    : '配色 ID ${color ?? "—"}'),
                if (art?['colorName'] != null) art!['colorName'] as String,
              ].join(' · '),
            ),
            row(
              context,
              Icons.image_outlined,
              status,
              end: loading
                  ? const SizedBox.square(
                      dimension: 20,
                      child: p.ActivityIndicator(size: 18),
                    )
                  : art?['status'] == 'choose' && choices.isNotEmpty
                  ? p.TextButton(
                      onPressed: () => openArtworkColorSheet(context, d),
                      child: Text(tr('选择配色', 'Choose color')),
                    )
                  : known
                  ? p.TextButton(
                      onPressed: d.retryArtwork,
                      child: Text(tr('重新下载', 'Download again')),
                    )
                  : null,
            ),
            if (choices.isNotEmpty)
              row(
                context,
                Icons.palette_outlined,
                tr('选择或切换配色', 'Change color'),
                detail:
                    art?['colorName'] as String? ??
                    (isEnglish
                        ? '${choices.length} official colors'
                        : '共 ${choices.length} 个官方配色'),
                tap: () => openArtworkColorSheet(context, d),
              ),
            if (snippet != null && art?['verifiedColor'] != true)
              row(
                context,
                Icons.copy_rounded,
                tr('复制配色映射', 'Copy color mapping'),
                detail: tr(
                  '包含产品 ID、配色 ID 与选中图片，不含隐私信息',
                  'Includes product ID, color ID and image. No personal information.',
                ),
                tap: () {
                  Clipboard.setData(ClipboardData(text: snippet));
                  ScaffoldMessenger.maybeOf(context)?.showSnackBar(
                    SnackBar(
                      content: Text(
                        tr(
                          '已复制配色映射，可粘贴反馈收录',
                          'Color mapping copied for feedback',
                        ),
                      ),
                    ),
                  );
                },
              ),
          ]),
          SectionHeader(tr('设备图片', 'Device images')),
          Panel([
            if (kDebugMode) _LocalModelPreview(d),
            row(
              context,
              Icons.cloud_download_outlined,
              tr('自动下载图片', 'Download images automatically'),
              end: p.Switch(
                semanticLabel: tr('自动下载图片', 'Download images automatically'),
                value: d.artworkAuto,
                onChanged: (value) => d.configureArtwork(auto: value),
              ),
            ),
            row(
              context,
              Icons.link_rounded,
              tr('图片来源', 'Image source'),
              detail: source.isEmpty
                  ? tr('欢律云端（官网兜底）', 'HeyMelody with official fallback')
                  : (isEnglish
                        ? 'Custom manifest · ${Uri.tryParse(source)?.host}'
                        : '自定义清单 · ${Uri.tryParse(source)?.host}'),
              tap: () => _editSource(context),
            ),
            row(
              context,
              Icons.key_rounded,
              tr('欢律接口密钥', 'HeyMelody API key'),
              detail: customKey
                  ? tr('自定义密钥', 'Custom key')
                  : tr('默认内置', 'Built-in key'),
              tap: () => _editKey(context),
            ),
            row(
              context,
              Icons.delete_outline_rounded,
              tr('清除图片缓存', 'Clear image cache'),
              detail: (isEnglish
                  ? 'Cached images: ${d.cachedImageCount}'
                  : '已缓存 ${d.cachedImageCount} 张图片'),
              tap: () => _clear(context),
            ),
          ]),
          SectionHeader(tr('机型白名单', 'Model whitelist')),
          _WhitelistPanel(d),
          SectionHeader(tr('最近一次下载', 'Last download')),
          if (time != null)
            hint(
              context,
              (isEnglish
                  ? '${DateTime.fromMillisecondsSinceEpoch(time).toString().split(".").first} · Attempt ${art?["round"] ?? 1}'
                  : '${DateTime.fromMillisecondsSinceEpoch(time).toString().split(".").first} · 第 ${art?["round"] ?? 1} 次尝试'),
            ),
          if (attempts.isEmpty)
            hint(
              context,
              loading
                  ? tr('正在请求图片…', 'Requesting image…')
                  : tr('暂无网络请求记录', 'No requests yet'),
            )
          else
            Panel([
              for (final attempt in attempts)
                row(
                  context,
                  Icons.public_rounded,
                  '${attempt["kind"]} · ${attempt["result"]}',
                  detail: attempt['url'] as String?,
                ),
            ]),
          _DisplayDiagnostics(d),
          if (d.endurance != null) ...[
            SectionHeader(tr('续航预测（实验性）', 'Battery estimates (experimental)')),
            Panel([
              for (var i = 0; i < 2; i++)
                row(
                  context,
                  Icons.battery_saver_outlined,
                  i == 0 ? tr('左耳', 'Left') : tr('右耳', 'Right'),
                  detail: _powerDetails(i),
                ),
            ]),
            hint(
              context,
              tr(
                '间隔取最近两次有效电量回报。误差按历史预测与实际掉电量的平均绝对差计算。',
                'The interval is between the last two valid readings. Error is the mean absolute difference between predicted and measured discharge.',
              ),
            ),
          ],
        ],
      );
    },
  );
  String _powerDetails(int i) {
    final estimate = d.endurance!;
    int? metric(String key) => (estimate.diagnostics[key] as List?)?[i] as int?;
    final interval = metric('intervals');
    final error = estimate.errors[i];
    final step = estimate.steps[i];
    return [
      (isEnglish
          ? 'Pushes ${metric('pushes') ?? 0} · Queries ${metric('queries') ?? 0}'
          : '本次推送 ${metric('pushes') ?? 0} 次 · 查询 ${metric('queries') ?? 0} 次'),
      if (interval != null)
        (isEnglish
            ? 'Last interval ${(interval / 1000).round()} s'
            : '最近间隔 ${(interval / 1000).round()} 秒'),
      if (step != null) (isEnglish ? 'Observed step $step%' : '观测步进 $step%'),
      (isEnglish
          ? 'Learned segments in this mode: ${estimate.samples[i]}'
          : '当前模式已学习 ${estimate.samples[i]} 段'),
      if (error != null)
        (isEnglish
            ? 'Mean error ${error.toStringAsFixed(1)} percentage points'
            : '平均误差 ${error.toStringAsFixed(1)} 个百分点'),
    ].join(' · ');
  }
}

class _DisplayDiagnostics extends StatelessWidget {
  const _DisplayDiagnostics(this.d);

  final Devices d;

  @override
  Widget build(BuildContext context) {
    final data = d.displaySettings;
    String reading(String key) =>
        data[key]?.toString() ?? tr('未提供', 'Unavailable');
    final bold = MediaQuery.boldTextOf(context);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (data['backLayoutRefreshed'] == true) ...[
          SectionHeader(tr('返回手势', 'Back gesture')),
          Panel([
            row(
              context,
              Icons.phone_android_rounded,
              tr('荣耀窗口适配', 'HONOR compatibility'),
              detail: tr('已重新提交窗口属性', 'Window attributes refreshed'),
            ),
          ]),
        ],
        SectionHeader(
          tr('系统字重', 'System font weight'),
          trailing: p.IconButton(
            tooltip: tr('刷新字重读数', 'Refresh font readings'),
            icon: const Icon(Icons.refresh_rounded),
            onPressed: () => d.request('status'),
          ),
        ),
        Panel([
          row(
            context,
            Icons.format_size_rounded,
            tr('厂商字重缩放', 'Vendor font weight scale'),
            detail: 'fontWeightScale',
            end: Text(reading('fontWeightScale')),
          ),
          row(
            context,
            Icons.tune_rounded,
            tr('Android 字重调整', 'Android font weight adjustment'),
            detail: 'fontWeightAdjustment',
            end: Text(reading('fontWeightAdjustment')),
          ),
          row(
            context,
            Icons.format_bold_rounded,
            tr('Flutter 粗体', 'Flutter bold text'),
            detail: 'boldText',
            end: Text(bold ? tr('开启', 'On') : tr('关闭', 'Off')),
          ),
        ]),
      ],
    );
  }
}

class _SettingEditorPage extends StatefulWidget {
  const _SettingEditorPage({
    required this.title,
    required this.current,
    required this.hint,
    required this.helper,
    required this.validator,
    this.keyboardType,
  });

  final String title;
  final String current;
  final String hint;
  final String helper;
  final FormFieldValidator<String> validator;
  final TextInputType? keyboardType;

  @override
  State<_SettingEditorPage> createState() => _SettingEditorPageState();
}

class _SettingEditorPageState extends State<_SettingEditorPage> {
  final _form = GlobalKey<FormState>();
  late String _value = widget.current;

  void _save() {
    if (_form.currentState!.validate()) Navigator.pop(context, _value.trim());
  }

  @override
  Widget build(BuildContext context) => SettingsScaffold(
    title: widget.title,
    children: [
      Form(
        key: _form,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            Panel([
              p.TextFormField(
                initialValue: widget.current,
                onChanged: (value) => _value = value,
                onFieldSubmitted: (_) => _save(),
                autocorrect: false,
                keyboardType: widget.keyboardType,
                textInputAction: TextInputAction.done,
                decoration: p.InputDecoration(
                  hintText: widget.hint,
                  errorMaxLines: 3,
                ),
                validator: widget.validator,
              ),
              p.ListFooter(text: widget.helper, last: true),
            ], inset: 16),
            const SizedBox(height: 16),
            p.FilledButton(onPressed: _save, child: Text(tr('保存', 'Save'))),
            if (widget.current.isNotEmpty) ...[
              const SizedBox(height: 8),
              p.TextButton(
                onPressed: () => Navigator.pop(context, ''),
                child: Text(tr('恢复默认', 'Reset')),
              ),
            ],
            const SizedBox(height: 8),
            p.TextButton(
              onPressed: () => Navigator.pop(context),
              child: Text(tr('取消', 'Cancel')),
            ),
          ],
        ),
      ),
    ],
  );
}

class _WhitelistPanel extends StatelessWidget {
  const _WhitelistPanel(this.d);
  final Devices d;

  @override
  Widget build(BuildContext context) {
    final wl = d.whitelist;
    final source = wl['source'] as String? ?? 'builtin';
    final cloud = source == 'heymelody';
    final loading = wl['loading'] == true;
    final version = wl['version'] as int? ?? 0;
    final total = wl['modelCount'] as int? ?? 0;
    final cloudCount = wl['cloudCount'] as int? ?? 0;
    final cloudOnly = wl['cloudOnlyCount'] as int? ?? 0;
    final syncedAt = wl['syncedAt'] as int?;
    final error = wl['error'] as String?;

    final sourceLabel = cloud
        ? (version > 0
              ? tr('欢律云端 · v$version', 'HeyMelody cloud · v$version')
              : tr('欢律云端', 'HeyMelody cloud'))
        : (version > 0
              ? tr('内置离线 · v$version', 'Built-in offline · v$version')
              : tr('内置离线', 'Built-in offline'));

    final details = <String>[
      if (total > 0) isEnglish ? '$total models' : '共 $total 款机型',
      if (cloud && cloudCount > 0)
        isEnglish
            ? 'cloud $cloudCount${cloudOnly > 0 ? " (+$cloudOnly new)" : ""}'
            : '云端 $cloudCount 款${cloudOnly > 0 ? "（新增 $cloudOnly）" : ""}',
      if (syncedAt != null && syncedAt > 0)
        DateTime.fromMillisecondsSinceEpoch(syncedAt)
            .toString()
            .split('.')
            .first,
      if (error != null && error.isNotEmpty) error,
    ];

    return Panel([
      row(
        context,
        Icons.sync_rounded,
        tr('自动同步欢律白名单', 'Sync HeyMelody whitelist automatically'),
        end: p.Switch(
          semanticLabel: tr(
            '自动同步欢律白名单',
            'Sync HeyMelody whitelist automatically',
          ),
          value: d.whitelistAuto,
          onChanged: (value) => d.configureWhitelist(auto: value),
        ),
      ),
      row(
        context,
        cloud ? Icons.cloud_done_outlined : Icons.inventory_2_outlined,
        sourceLabel,
        detail: details.isEmpty
            ? tr(
                '与内置基线合并，按产品 ID 匹配机型能力',
                'Merged with built-in baseline by product ID',
              )
            : details.join(' · '),
        end: loading
            ? const SizedBox.square(
                dimension: 20,
                child: p.ActivityIndicator(size: 18),
              )
            : p.TextButton(
                onPressed: d.syncWhitelist,
                child: Text(tr('立即同步', 'Sync now')),
              ),
      ),
      if (cloud)
        row(
          context,
          Icons.restore_rounded,
          tr('重置为内置白名单', 'Reset to built-in whitelist'),
          detail: tr('清除已缓存的欢律云端快照', 'Clear cached HeyMelody cloud snapshot'),
          tap: loading ? null : d.resetWhitelist,
        ),
    ]);
  }
}
