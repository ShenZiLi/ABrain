import unittest
from copy import deepcopy

from fastapi.testclient import TestClient

from gateway.bailian import Settings, create_app
from gateway.memory import CriteriaDraft, Extracted


class MemoryGatewayTest(unittest.TestCase):
    def setUp(self):
        self.received = []

        async def extract(_, request):
            self.received.append(request)
            return Extracted(summary="## 精简\n用户先做小范围试验。", rules="## 规则\n在试错可逆时先小范围验证。")

        async def suggest(_, request):
            self.received.append(request)
            return CriteriaDraft(criteria="记下情境、做法、结果和适用条件。")

        settings = Settings("upstream-test-key", "test", "cn-beijing", "a" * 32, "Tina")
        self.client = TestClient(create_app(settings, memory_extractor=extract, criteria_generator=suggest))
        self.headers = {"Authorization": f"Bearer {settings.token}"}
        self.payload = {
            "profile": "user",
            "dimension": "项目决策",
            "mode": "document",
            "rules_mode": "daily",
            "day": "2026-11-28",
            "criteria": "整理可撤回的实验",
            "previous_summary": "# 已确认\n用试验减小不确定性",
            "previous_rules": "",
            "sources": [
                {"ref": "d:abc", "day": "2026-11-28", "title": "复盘.md", "raw": "  第一行\r\n第二行  \n"},
            ],
        }

    def test_extracts_two_distinct_documents_and_preserves_raw_request(self):
        response = self.client.post("/v1/memory/extract", headers=self.headers, json=self.payload)
        self.assertEqual(200, response.status_code)
        self.assertTrue(response.json()["summary"].startswith("## 精简"))
        self.assertTrue(response.json()["rules"].startswith("## 规则"))
        self.assertEqual(self.payload["sources"][0]["raw"], self.received[0].sources[0].raw)
        self.assertEqual("document", self.received[0].mode)
        self.assertEqual("daily", self.received[0].rules_mode)

    def test_daily_layer_rejects_other_days_and_no_model_is_called(self):
        payload = deepcopy(self.payload)
        payload["sources"][0]["day"] = "2026-11-27"
        response = self.client.post("/v1/memory/extract", headers=self.headers, json=payload)
        self.assertEqual(422, response.status_code)
        self.assertEqual([], self.received)

    def test_configuration_draft_only_receives_user_intent(self):
        payload = {key: self.payload[key] for key in ("profile", "dimension", "mode", "rules_mode")}
        payload["intent"] = "想记住我遇到不确定时怎样推进工作"
        response = self.client.post("/v1/memory/criteria", headers=self.headers, json=payload)
        self.assertEqual({"criteria": "记下情境、做法、结果和适用条件。"}, response.json())
        self.assertEqual(payload, self.received[0].model_dump())
        payload["sources"] = self.payload["sources"]
        self.assertEqual(422, self.client.post("/v1/memory/criteria", headers=self.headers, json=payload).status_code)
        self.assertEqual(1, len(self.received))

    def test_rejects_unauthorized_requests_before_parsing(self):
        self.assertEqual(401, self.client.post("/v1/memory/extract", content="garbage").status_code)
        self.assertEqual(401, self.client.post("/v1/memory/criteria", content="garbage").status_code)
        self.assertEqual([], self.received)
