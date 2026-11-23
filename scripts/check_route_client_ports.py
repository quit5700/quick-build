"""Check the client render entry points and the numbered help wiring in each maintained version."""
from pathlib import Path
import re
import unittest

ROOT = Path(__file__).resolve().parents[1]


class RouteClientPortTests(unittest.TestCase):
    def test_render_entry_points_submit_node_columns_and_alternative_strokes(self):
        renderers = sorted((ROOT / 'versions/1.1.9').glob('mc*/src/client/java/**/BeamRenderer.java'))
        self.assertEqual(10, len(renderers))
        for renderer in renderers:
            with self.subTest(version=renderer.relative_to(ROOT).parts[2]):
                source = renderer.read_text(encoding='utf-8')
                render = source.split('private static void render(', 1)[1].split('private static void addGuide(', 1)[0]
                self.assertIn('ClientRouteState.nodeColumns().forEach', render)
                self.assertRegex(render, r'addGuide\(buffer,\s*matrix,')

    def test_station_guide_inserts_the_selected_number_in_the_command(self):
        screens = sorted((ROOT / 'versions/1.1.9').glob('mc*/src/client/java/**/WandSettingsScreen.java'))
        self.assertEqual(10, len(screens))
        for screen in screens:
            with self.subTest(version=screen.relative_to(ROOT).parts[2]):
                source = screen.read_text(encoding='utf-8')
                self.assertIn('guideText(page, key)', source)
                self.assertIn('"/pfcancel " + route.number()', source)


if __name__ == '__main__':
    unittest.main()
