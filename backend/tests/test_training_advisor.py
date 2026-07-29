import json
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from backend.app.local_training_advisor import LocalTrainingAdvisor


def sample_payload() -> dict:
    return {
        "sessionScore": 66.0,
        "comparisonPlayer": "Rory McIlroy",
        "phases": [
            {
                "phaseName": "P04",
                "displayName": "Half Backswing",
                "chineseName": "半程上杆",
                "score": 50.0,
                "coachTip": "保持肩臂同步",
            },
            {
                "phaseName": "P07",
                "displayName": "Transition",
                "chineseName": "转换下杆",
                "score": 68.0,
                "coachTip": "下半身先启动",
            },
        ],
        "exercises": [
            {
                "title": "慢速一体化起杆",
                "reason": "半程上杆 50 分，是本轮优先提升项。",
                "instructions": "腋下夹毛巾，以 50% 速度完成 8 次空挥。",
                "durationMinutes": 4,
            }
        ],
        "tempo": {
            "ratio": 2.66,
            "score": 91.0,
            "rating": "节奏稳定",
            "advice": ["继续保持当前节拍"],
        },
    }


class LocalTrainingAdvisorTest(unittest.TestCase):
    def test_prompt_orders_weak_phases_and_forbids_invented_measurements(self) -> None:
        payload = sample_payload()
        payload["phases"].reverse()

        messages = LocalTrainingAdvisor._build_messages(payload)

        self.assertIn("不要编造", messages[0]["content"])
        self.assertLess(
            messages[1]["content"].index("P04"),
            messages[1]["content"].index("P07"),
        )

    def test_parse_response_limits_focus_reasons_to_two(self) -> None:
        content = json.dumps(
            {
                "summary": "先稳定半程上杆，再保持转换节奏。",
                "focusReasons": [f"阶段{i}优先改善" for i in range(5)],
            },
            ensure_ascii=False,
        )

        result = LocalTrainingAdvisor._parse_response(content)

        self.assertEqual(len(result["focusReasons"]), 2)
        self.assertEqual(result["focusReasons"][0], "阶段0优先改善")

    def test_missing_model_returns_rule_based_fallback(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            advisor = LocalTrainingAdvisor(Path(directory) / "missing.gguf")

            result = advisor.advise(sample_payload())

        self.assertEqual(result["generator"], "rule-fallback")
        self.assertEqual(result["recommendations"][0]["title"], "慢速一体化起杆")
        self.assertIn("FileNotFoundError", result["fallbackReason"])

    def test_grounding_replaces_short_numeric_actions_and_prompt_echo(self) -> None:
        parsed = {
            "summary": "输出一句训练重点 summary。",
            "focusReasons": ["半程上杆是最低分阶段"],
        }

        grounded = LocalTrainingAdvisor._ground_response(parsed, sample_payload())

        self.assertIn("半程上杆（50分）", grounded["summary"])
        self.assertIn("8 次", grounded["recommendations"][0]["action"])
        self.assertIn("充分热身", grounded["safetyNote"])

    def test_local_server_response_is_parsed(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            model = Path(directory) / "model.gguf"
            model.touch()
            advisor = LocalTrainingAdvisor(model)
            completion = {
                "choices": [
                    {
                        "message": {
                            "content": json.dumps(
                                {
                                    "summary": "先练半程上杆。",
                                    "focusReasons": ["该阶段分数最低。"],
                                },
                                ensure_ascii=False,
                            )
                        }
                    }
                ]
            }
            with (
                patch.object(advisor, "_ensure_server"),
                patch.object(advisor, "_post_json", return_value=completion),
            ):
                result = advisor.advise(sample_payload())

        self.assertEqual(result["generator"], "local-llm")
        self.assertEqual(result["recommendations"][0]["title"], "慢速一体化起杆")
        self.assertIsNone(result["fallbackReason"])


if __name__ == "__main__":
    unittest.main()
