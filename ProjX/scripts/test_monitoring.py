"""Check provisioned panels and run their actual expressions with promtool."""
import json
import re
import subprocess
from textwrap import dedent
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1] / "monitoring" / "grafana"
HTTP = 'http_server_requests_seconds'
TELEMETRY = 'ecodelivery_telemetry_processing_seconds'
POST = 'method="POST",uri="/api/reservations",status="201"'
UP = 'up{job="ecodelivery-backend"}'


def expressions():
    dashboard = json.loads((ROOT / "dashboards/infrastructure.json").read_text(encoding="utf-8"))
    panels = {p["id"]: p for p in dashboard["panels"]}
    rules = (ROOT / "provisioning/alerting/availability.yml").read_text(encoding="utf-8")
    slos = rules.split("name: EcoDelivery SLOs", 1)[1]
    for panel in panels.values():
        for target in panel.get("targets", []):
            assert 'environment="$environment"' in target["expr"]
    assert rules.count("labels: {environment: staging,") == 7
    database = panels[3]["targets"][0]["expr"].replace("$environment", "staging")
    assert f"expr: '{database}'" in rules
    assert 'job=~"blackbox-http|blackbox-tcp"' in database and 'service="database"' in database
    queries = []
    for i, limit in enumerate([0.5, 5, 0.01, None], 7):
        stat = panels[i]
        target = stat["targets"][0]
        assert target["instant"] and not target["range"]
        assert stat["options"]["reduceOptions"]["calcs"] == ["last"]
        assert stat["options"]["colorMode"] == "value"
        defaults = stat["fieldConfig"]["defaults"]
        assert defaults["noValue"] == "No data"
        assert {m["options"]["match"] for m in defaults["mappings"]} == {"null", "nan"}
        queries.append(target["expr"].replace("$environment", "staging"))
        if limit is None:
            continue
        trend = panels[i + 4]
        assert trend["targets"][0]["expr"] == target["expr"]
        for panel in [stat, trend]:
            field = panel["fieldConfig"]["defaults"]
            assert field["thresholds"]["steps"][-1]["value"] == limit
            if i == 9:
                assert (field["unit"], field["min"], field["max"]) == ("percentunit", 0, 1)
    alert_queries = re.findall(r"expr: (?:'([^']+)'|\|-\n((?: {16}[^\n]+\n)+))", slos)
    assert [inline or dedent(block).rstrip() for inline, block in alert_queries] == queries[:3]
    assert re.findall(r"evaluator: {type: gte, params: \[([\d.]+)\]}", slos) == ["0.5", "5", "0.01"]
    assert rules.count("noDataState: NoData") == rules.count("execErrState: Error") == 7
    return queries


def histogram(metric, labels, values):
    # All observations are in the first bucket, giving p95 = 0.95 * 0.5.
    return {
        f'{metric}_count{{{labels}}}': values,
        f'{metric}_bucket{{{labels},le="0.5"}}': values,
        f'{metric}_bucket{{{labels},le="+Inf"}}': values,
    }


def scenario(queries, name, series, expected):
    return {
        "name": name,
        "interval": "30s",
        "input_series": [{"series": key.replace('{', '{environment="staging",', 1), "values": value} for key, value in series.items()],
        "promql_expr_test": [
            {"expr": query, "eval_time": "5m",
             "exp_samples": [] if value is None else [{"labels": "{}", "value": value}]}
            for query, value in zip(queries, expected, strict=True)
        ],
    }


if __name__ == "__main__":
    queries = expressions()
    empty = [None] * 4
    up = {UP: "1+0x10"}
    error = HTTP + '_count{method="GET",uri="/api/bikes",status="500"}'
    traffic = {**histogram(HTTP, POST, "0+3x10"),
               **histogram(TELEMETRY, 'outcome="success"', "0+3x10")}
    valid = [0.475, 0.475, 0, 0.1]
    tests = [
        scenario(queries, "healthy traffic", {**traffic, **up}, valid),
        scenario(queries, "missing target", traffic, empty),
        scenario(queries, "failed latest scrape", {**traffic, UP: "1+0x9 0"}, empty),
        scenario(queries, "no traffic", up, empty),
        scenario(queries, "one scrape", {**up, **dict.fromkeys(traffic, "_ _ _ _ _ _ _ _ _ _ 1")}, empty),
        scenario(queries, "first request already counted", {**up, **dict.fromkeys(traffic, "1+0x10")}, empty),
        scenario(queries, "low volume", {**up, **dict.fromkeys(traffic, "0+1x10")}, [None, None, 0, 1/30]),
        scenario(queries, "19 increments", {**up, **dict.fromkeys(traffic, "0+0x9 19")},
                 [None, None, 0, 19/300]),
        scenario(queries, "20 increments", {**up, **dict.fromkeys(traffic, "0+0x9 20")},
                 [0.475, 0.475, 0, 20/300]),
        scenario(queries, "missing buckets", {**up, **{k: v for k, v in traffic.items() if "_count" in k}},
                 [None, None, 0, 0.1]),
        scenario(queries, "empty histogram", {**up, **{k: "0+0x10" if "_bucket" in k else v
                                              for k, v in traffic.items()}}, [None, None, 0, 0.1]),
        scenario(queries, "first error has no baseline", {**up, **traffic, error: "_ _ _ _ _ _ _ _ _ _ 1"},
                 [0.475, 0.475, None, 0.1]),
        scenario(queries, "25 percent errors", {**up, **traffic, error: "0+1x10"}, [0.475, 0.475, 0.25, 0.1]),
    ]
    # Production traffic must never supply a missing staging scrape or baseline.
    mixed = scenario(queries, "production only", {**traffic, **up, error: "0+1x10"}, empty)
    for series in mixed["input_series"]:
        series["series"] = series["series"].replace('environment="staging"', 'environment="production"')
    tests.append(mixed)
    tests[0]["input_series"].extend(mixed["input_series"])
    reset = "100 100 105 110 110 0 2 4 6 8 10"
    first = "0 0 5 10 10 10 10 10 10 10 10"
    retired = "0 0 5 10 10 stale _ _ _ _ _"
    second = "0 0 0 0 0 0 2 4 6 8 10"
    success = 'outcome="success"'
    tests += [
        scenario(queries, "reservation reset", {**up, **histogram(HTTP, POST, reset)},
                 [0.475, None, 0, None]),
        scenario(queries, "telemetry reset", {**up, **histogram(TELEMETRY, success, reset)},
                 [None, 0.475, None, 20/270]),
    ]
    # With a positive starting count, promtool extrapolates 19 increments over
    # 270 seconds to 21.11 over 300 seconds. Both display gates should open.
    tests.append(scenario(queries, "estimated increase exceeds observed increments",
                          {**up, **dict.fromkeys(traffic, "100+0x9 119")},
                          [0.475, 0.475, 0, 19/270]))
    for label, values in [("active", first), ("retired", retired)]:
        # A retired series receives half a scrape interval of extrapolation
        # after its 90 seconds of observed samples.
        first_increase = 10 if label == "active" else 10 * 105 / 90
        tests += [
            scenario(queries, f"{label} HTTP status", {
                **up, **histogram(HTTP, POST, values),
                **histogram(HTTP, POST.replace("201", "409"), second),
            }, [0.475, None, 0, None]),
            scenario(queries, f"{label} telemetry outcome", {
                **up, **histogram(TELEMETRY, success, values),
                **histogram(TELEMETRY, 'outcome="error"', second),
            }, [None, 0.475, None, (10 + first_increase)/300]),
        ]

    requests = HTTP + '_count{' + POST + '}'
    unavailable = error.replace("500", "503")
    new_errors = "_ _ _ _ _ _ _ _ _ _ 50"

    def api(name, errors, expected, successes="0+1x10"):
        return scenario(queries, name, {**up, requests: successes, **errors},
                        [None, None, expected, None])

    tests += [
        api("healthy API without errors", {}, 0),
        api("idle API", {error: "1+0x10"}, None, "20+0x10"),
        api("old flat error counter", {error: "3+0x10"}, 0),
        api("first positive after window boundary", {error: "0 1+0x9"}, None),
        api("new positive flat error counter", {error: "_ _ _ _ _ _ _ _ _ 1 1"}, None),
        api("new label with observed zero baseline", {error: "_ _ _ _ _ _ _ _ _ 0 1"},
            1/1001, "0+100x10"),
        api("same label returns after stale", {error: "3 stale _ _ _ _ _ _ _ 1 1"}, None),
        api("restart with measurable breach", {UP: "1 1 1 0 1+0x6", error: "3 3 3 stale 1+0x6"}, 0.1),
        api("restart with uncertain low rate", {UP: "1 1 1 0 1+0x6", error: "3 3 3 stale 1+0x6"},
            None, "0+100x10"),
        api("measured retired errors", {error: "0 0 1 2 3 stale _ _ _ _ _"}, 7/27),
        api("observable error reset", {error: "10 10 10 10 10 1 1 1 1 1 1"}, 0.1),
        api("measured below threshold", {error: "0+1x10"}, 1/101, "0+100x10"),
        api("new 503 masks apparent pass", {error: "0+1x10", unavailable: new_errors},
            None, "0+100x10"),
        api("new 503 preserves measured breach", {error: "0+1x10", unavailable: new_errors}, 0.5),
        api("exact threshold is a breach", {error: "0+1x10", unavailable: new_errors},
            0.01, "0+99x10"),
        api("all responses failed", {error: "0+1x10"}, 1, "0+0x10"),
    ]
    # A reset and recovery to the same value between two scrapes is indistinguishable
    # from the flat counter above. No counter-only test can prove absence of such errors.
    subprocess.run(
        ["docker", "run", "--rm", "-i", "--network", "none", "--entrypoint", "/bin/promtool",
         "prom/prometheus:v3.8.1", "test", "rules", "/dev/stdin"],
        input=json.dumps({"fuzzy_compare": True, "tests": tests}), text=True, check=True, timeout=120,
    )
    print(f"Validated {len(tests)} scenarios across {len(queries)} dashboard queries")
