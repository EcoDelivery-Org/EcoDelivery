import unittest
from datetime import datetime, timezone

from simulator import configuration, payload


class SimulatorTest(unittest.TestCase):
    def test_payload_and_configuration(self):
        config = configuration({"TELEMETRY_BIKE_IDS": "1,2", "TELEMETRY_BATTERY_LEVEL": "10",
                                "TELEMETRY_HUB_ID": "3", "TELEMETRY_LOCKED": "false",
                                "TELEMETRY_FAULT": "true"})
        self.assertEqual(config["ids"], [1, 2])
        self.assertEqual(payload(1, config, datetime(2026, 11, 26, 14, tzinfo=timezone.utc)),
                         {"bikeId": 1, "batteryLevel": 10, "hubId": 3, "locked": False,
                          "fault": True, "timestamp": "2026-11-26T14:00:00Z"})

    def test_invalid_configuration(self):
        for env in ({"TELEMETRY_BATTERY_LEVEL": "101"}, {"TELEMETRY_BIKE_IDS": "0"},
                    {"TELEMETRY_FAULT": "maybe"}, {"TELEMETRY_INTERVAL_SECONDS": "0"}):
            with self.assertRaises(ValueError):
                configuration(env)


if __name__ == "__main__":
    unittest.main()
