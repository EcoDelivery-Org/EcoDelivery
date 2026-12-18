"""Deterministic, replaceable HTTP telemetry producer."""

import json
import logging
import os
import time
from datetime import datetime, timezone
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen


def boolean(value):
    if value.lower() not in ("true", "false"):
        raise ValueError("Boolean settings must be true or false")
    return value.lower() == "true"


def configuration(env=os.environ):
    ids = [int(part.strip()) for part in env.get("TELEMETRY_BIKE_IDS", "").split(",") if part.strip()]
    battery = int(env.get("TELEMETRY_BATTERY_LEVEL", "75"))
    interval = float(env.get("TELEMETRY_INTERVAL_SECONDS", "30"))
    raw_hub = env.get("TELEMETRY_HUB_ID", "").strip()
    hub = int(raw_hub) if raw_hub else None
    if any(i <= 0 for i in ids) or not 0 <= battery <= 100 or interval <= 0 or (hub is not None and hub <= 0):
        raise ValueError("IDs must be positive, battery 0..100 and interval positive")
    return {
        "url": env.get("TELEMETRY_BACKEND_URL", "http://backend:8080/api/telemetry"),
        "ids": ids, "battery": battery, "interval": interval, "hub": hub,
        "api_key": env.get("TELEMETRY_API_KEY", "").strip(),
        "locked": boolean(env.get("TELEMETRY_LOCKED", "true")),
        "fault": boolean(env.get("TELEMETRY_FAULT", "false")),
    }


def payload(bike_id, config, timestamp=None):
    return {
        "bikeId": bike_id,
        "batteryLevel": config["battery"],
        "hubId": config["hub"],
        "locked": config["locked"],
        "fault": config["fault"],
        "timestamp": (timestamp or datetime.now(timezone.utc)).isoformat().replace("+00:00", "Z"),
    }


def run(config):
    if not config["ids"]:
        logging.warning("No bike IDs configured; set TELEMETRY_BIKE_IDS to registered IDs")
    while True:
        for bike_id in config["ids"]:
            reading = payload(bike_id, config)
            headers = {"Content-Type": "application/json"}
            if config.get("api_key"):
                headers["X-Telemetry-Key"] = config["api_key"]
            request = Request(config["url"], data=json.dumps(reading).encode("utf-8"),
                              headers=headers, method="POST")
            try:
                with urlopen(request, timeout=10) as response:
                    logging.info("Sent bike %s telemetry: HTTP %s", bike_id, response.status)
            except (HTTPError, URLError, TimeoutError, OSError) as error:
                logging.warning("Could not send bike %s telemetry: %s", bike_id, error)
        time.sleep(config["interval"])


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    run(configuration())
