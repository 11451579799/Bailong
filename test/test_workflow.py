import contextlib
from io import StringIO
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

from tools.check_plan import ROOT, plan
from tools.preview import check_shader
from tools.timing_report import report


class CheckPlanTest(unittest.TestCase):
    def test_scope(self):
        for paths, expected in [
            ([], "No changes"),
            (["README.md", "PROJECT_MAP.md"], "dev.py docs"),
            (["src/main/java/dev/jixue/network/CombatSync.java"], "dev.py full"),
            (["src/client/java/dev/jixue/client/JixueClient.java"], "dev.py full"),
            (["src/main/java/dev/jixue/flight/Flight.java",
              "src/main/java/dev/jixue/combat/Battle.java"], "dev.py full"),
            (["release.py"], "dev.py full"),
            (["unknown"], "dev.py full"),
        ]:
            with self.subTest(paths=paths):
                self.assertIn(expected, plan(paths, "")[0])

    def test_current_index_and_exact_match(self):
        index = (ROOT / "PROJECT_MAP.md").read_text("utf8")
        result = plan(["src/client/java/dev/jixue/client/DragonRenderer.java"], index)
        self.assertTrue(result[0].endswith("tools/dev.py"))
        self.assertIn("RenderingTest", result[1])
        self.assertIn("effects.txt", result[2])
        result = plan(["src/main/java/dev/jixue/flight/FlightSol.java"], index)
        self.assertNotIn("FlightTest", "\n".join(result))


class ShaderTest(unittest.TestCase):
    def test_final_pack_must_match_exactly(self):
        log = "[12:00:00] [Render thread/INFO]: Using shaderpack: Winter Sky.zip\n"
        with contextlib.redirect_stdout(StringIO()):
            check_shader(log * 2, "Winter Sky.zip")
        for output in ("", log.rstrip() + ".old", log + "Using shaderpack: Other.zip"):
            with self.subTest(output=output), self.assertRaises(SystemExit):
                check_shader(output, "Winter Sky.zip")


class TimingTest(unittest.TestCase):
    def setUp(self):
        temp = TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.folder = Path(temp.name)
        self.duel = self.folder / "sample-timing.csv"

    def test_frame_rank_budget_and_server_separation(self):
        self.duel.write_text("tick,frame_ns,server_ns,present_ns\n" + "7,10000000,,1000000\n" * 198
                             + "8,20000000,,0\n9,30000000,,0\n9,,5000000,\n", encoding="utf8")
        (self.folder / "sample-motion.csv").write_text("tick,cast\n8,-\n9,HAIL\n", encoding="utf8")
        result = report(self.duel, 100)
        self.assertIn("frames n=200 mean=10.150ms P99.5=20.000ms max=30.000ms", result)
        self.assertIn("tick=9 cast=HAIL", result)
        self.assertIn("1% low=40.00fps over budget (100fps)=2", result)
        self.assertIn("server n=1 mean=5.000ms", result)

    def test_older_format_and_rounding_up(self):
        self.duel.write_text("tick,frame_ns,server_ns\n" + "1,10000000,\n" * 100 + "2,30000000,\n",
                             encoding="utf8")
        self.assertIn("1% low=50.00fps", report(self.duel))

    def test_ascent(self):
        path = self.folder / "descent.csv"
        path.write_text("elapsed_ms,frame_ms\n8,8\n20,12\n", encoding="utf8")
        self.assertIn("elapsed=20.0ms", report(path))
        self.assertIn("server unavailable", report(path))
        (self.folder / "descent-server.csv").write_text("elapsed_ms,tick_ms\n16,3.5\n", encoding="utf8")
        self.assertIn("server n=1 mean=3.500ms", report(path))

    def test_reject_incomplete_or_misidentified_data(self):
        for data in ("tick,frame_ns,server_ns\n1,,500\n", "tick,frame_ns,server_ns\n1,0,\n",
                     "tick,frame_ns,server_ns\n1,500\n", "seconds,health,frame_ms\n1,20,16\n"):
            self.duel.write_text(data, encoding="utf8")
            with self.subTest(data=data), self.assertRaises(ValueError):
                report(self.duel)
        for fps in (0, -1, float("nan")):
            with self.subTest(fps=fps), self.assertRaisesRegex(ValueError, "FPS"):
                report(self.duel, fps)
