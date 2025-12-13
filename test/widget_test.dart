// Basic widget test for Mahjong Match Two

import 'package:flutter_test/flutter_test.dart';

import 'package:mahjong_match_two/main.dart';

void main() {
  testWidgets('App loads without crashing', (WidgetTester tester) async {
    await tester.pumpWidget(const MahjongApp());
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 100));

    // Verify main menu elements are present
    expect(find.text('MAHJONG'), findsOneWidget);
    expect(find.text('NEW GAME'), findsOneWidget);
  });
}
