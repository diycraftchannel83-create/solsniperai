import tempfile
import unittest
from pathlib import Path
from app import paper_engine

class PaperEngineTests(unittest.TestCase):
    def setUp(self):
        self.temp_dir = tempfile.TemporaryDirectory()
        paper_engine.DB_PATH = Path(self.temp_dir.name) / "test_paper.sqlite3"

    def tearDown(self):
        self.temp_dir.cleanup()

    def test_create_and_close_position_persists_and_calculates_pnl(self):
        opened = paper_engine.create_position("token-address-test-123456789", "TEST", 0.005, 2.0, 20, 75)
        self.assertEqual(opened["status"], "OPEN")\n        self.assertAlmostEqual(opened["current_price"], 2.0)\n        refreshed = paper_engine.update_price(opened["id"], 2.2)\n        self.assertAlmostEqual(refreshed["current_price"], 2.2)
        self.assertAlmostEqual(opened["stop_loss_price"], 1.6)
        self.assertAlmostEqual(opened["take_profit_price"], 3.5)
        closed = paper_engine.close_position(opened["id"], 2.5, "test close")
        self.assertEqual(closed["status"], "CLOSED")
        self.assertAlmostEqual(closed["pnl_sol"], 0.00125)
        self.assertEqual(paper_engine.stats()["closed_trades"], 1)

    def test_position_limit_three(self):
        for index in range(3):
            paper_engine.create_position(f"token-test-address-{index}-long", "T", 0.001, 1.0, 20, 75)
        with self.assertRaises(ValueError):
            paper_engine.create_position("token-test-address-4-long", "T", 0.001, 1.0, 20, 75)

    def test_size_cap_and_positive_price(self):
        with self.assertRaises(ValueError):
            paper_engine.create_position("token-test-address-long", "T", 0.011, 1.0, 20, 75)
        with self.assertRaises(ValueError):
            paper_engine.create_position("token-test-address-long", "T", 0.001, 0.0, 20, 75)

if __name__ == "__main__":
    unittest.main()
