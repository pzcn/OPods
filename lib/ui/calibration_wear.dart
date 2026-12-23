import 'package:material_ui/material_ui.dart';

import '../device.dart';
import '../i18n.dart';
import 'shared.dart';

enum _Wear { unknown, out, worn }

_Wear _wear(Devices d, int side) {
  final part = d.part(side);
  final value = part['wear'] as int?;
  if (part['charging'] == true) return _Wear.out;
  if (value == null) return _Wear.unknown;
  return value & 2 != 0 ? _Wear.worn : _Wear.out;
}

bool bothWorn(Devices d) =>
    _wear(d, 0) == _Wear.worn && _wear(d, 1) == _Wear.worn;

class CalibrationWear extends StatelessWidget {
  const CalibrationWear(this.d, {super.key});
  final Devices d;

  @override
  Widget build(BuildContext context) {
    Widget side(int index, String label) {
      final state = _wear(d, index);
      final color = switch (state) {
        _Wear.worn => context.colors.primary,
        _Wear.out => context.colors.error,
        _Wear.unknown => context.faint,
      };
      final status = switch (state) {
        _Wear.worn => tr('已佩戴', 'In ear'),
        _Wear.out => tr('未佩戴', 'Not in ear'),
        _Wear.unknown => tr('未确认', 'Unknown'),
      };
      return Expanded(
        child: Container(
          decoration: BoxDecoration(
            color: color.withValues(alpha: .08),
            borderRadius: BorderRadius.circular(15),
          ),
          padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 10),
          child: Wrap(
            alignment: WrapAlignment.center,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: 6,
            runSpacing: 3,
            children: [
              Icon(
                state == _Wear.worn
                    ? Icons.check_circle_outline_rounded
                    : Icons.info_outline_rounded,
                size: 18,
                color: color,
              ),
              Text(
                '$label · $status',
                style: context.txt(13, color: color, weight: FontWeight.w600),
                textAlign: TextAlign.center,
              ),
            ],
          ),
        ),
      );
    }

    return Padding(
      padding: const EdgeInsets.only(top: 14),
      child: Row(
        children: [
          side(0, tr('左耳', 'Left')),
          const SizedBox(width: 8),
          side(1, tr('右耳', 'Right')),
        ],
      ),
    );
  }
}
