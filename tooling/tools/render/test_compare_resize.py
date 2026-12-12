import unittest

from compare_resize import Geometry, transitions


def opened():
    return 'INFO  Window - window "Showcase" opened: 4.0x4.0 logical at 100% -> 4x4 px'


def resized(logical, physical):
    return f"TRACE Window - window resized to {logical} logical -> {physical} px"


def painted(size, total=1000):
    return f"TRACE Window - frame {size} px in {total}us: buffer 100, paint 700 (begin 50, draw 600, end 50), present 200"


class ResizeComparisonTest(unittest.TestCase):
    def test_counts_first_acknowledged_paint_of_each_direction(self):
        self.assertEqual(
            {
                (Geometry("4.0x4.0", "4x4"), Geometry("5.0x5.0", "5x5")): (1000, 700, 200),
                (Geometry("5.0x5.0", "5x5"), Geometry("4.0x4.0", "4x4")): (1000, 700, 200),
            },
            transitions([
                opened(),
                painted("4x4"),
                resized("5.0x5.0", "5x5"),
                "INFO  Showcase - resized to 5.0x5.0 logical",
                painted("5x5"),
                painted("5x5", total=2000),
                resized("4.0x4.0", "4x4"),
                painted("4x4"),
                resized("5.0x5.0", "5x5"),
                painted("5x5", total=3000),
            ]),
        )

    def test_does_not_skip_over_an_unacknowledged_paint(self):
        self.assertEqual(
            {},
            transitions([
                opened(),
                painted("4x4"),
                painted("5x5"),
                resized("6.0x6.0", "6x6"),
                painted("6x6"),
            ]),
        )

    def test_geometry_includes_logical_size(self):
        first = transitions([opened(), painted("4x4"), resized("5.0x5.0", "5x5"), painted("5x5")])
        second = transitions([opened(), painted("4x4"), resized("4.9x4.9", "5x5"), painted("5x5")])
        start = Geometry("4.0x4.0", "4x4")
        self.assertEqual({(start, Geometry("5.0x5.0", "5x5"))}, first.keys())
        self.assertEqual({(start, Geometry("4.9x4.9", "5x5"))}, second.keys())

    def test_rejects_multiple_windows_and_scale_changes(self):
        with self.assertRaisesRegex(ValueError, "multiple windows"):
            transitions([opened(), opened()])
        with self.assertRaisesRegex(ValueError, "changed display scale"):
            transitions([opened(), "INFO  Window - window moved to a 200% display -> 8x8 px"])


if __name__ == "__main__":
    unittest.main()
