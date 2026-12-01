import unittest
from app.main import assess_pair_risk, score_market_pair

class MarketRiskTests(unittest.TestCase):
    def test_low_liquidity_is_elevated_risk(self):
        result = assess_pair_risk({"liquidity": {"usd": 1200}})
        self.assertGreaterEqual(result["market_risk_score"], 35)
        self.assertEqual(result["market_risk_level"], "ELEVATED")
        self.assertIn("Liquidity critically low (<$5k)", result["risk_flags"])

    def test_security_fields_are_unknown_not_safe(self):
        result = assess_pair_risk({"liquidity": {"usd": 80000}})
        checks = result["security_checks"]
        self.assertEqual(checks["mint_authority"], "UNKNOWN")
        self.assertEqual(checks["freeze_authority"], "UNKNOWN")
        self.assertEqual(checks["honeypot_or_sellability"], "UNKNOWN")

    def test_extreme_recent_momentum_increases_risk(self):
        baseline = assess_pair_risk({"liquidity": {"usd": 80000}})
        volatile = assess_pair_risk({
            "liquidity": {"usd": 80000},
            "priceChange": {"h1": 70, "m5": 25}
        })
        self.assertGreater(volatile["market_risk_score"], baseline["market_risk_score"])

    def test_low_liquidity_rejected_by_scanner(self):
        pair = {
            "liquidity": {"usd": 2500},
            "volume": {"h24": 100000},
            "priceChange": {"h1": 8, "m5": 2},
            "txns": {"h1": {"buys": 15, "sells": 5}},
        }
        self.assertEqual(score_market_pair(pair)["scanner_status"], "REJECT_LOW_LIQUIDITY")

if __name__ == "__main__":
    unittest.main()
