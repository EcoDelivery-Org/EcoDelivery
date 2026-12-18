#!/usr/bin/env python3
"""Reports a Cucumber JSON file to Xray Cloud (project given by JIRA_PROJECT_KEY).

Why not Xray's own Cucumber import: in this team-managed Jira space it answers "There are no valid tests
imported", even for an existing Test. The GraphQL API and the Xray JSON import do work, so this script

  1. groups the scenarios of the report (one Test per scenario; a Scenario Outline is one Test),
  2. reuses the oldest matching Test by summary or creates a Cucumber Test through GraphQL,
     linking each new Test to the stories named by its @REQ_<key> tags (requirement coverage),
  3. creates one Test Execution with the PASSED/FAILED result of every Test (Xray JSON import).

Usage: xray_report.py REPORT.json [--dry-run]
Environment: XRAY_CLIENT_ID, XRAY_CLIENT_SECRET, JIRA_PROJECT_KEY, GITHUB_RUN_NUMBER, GITHUB_SHA.
"""
import json
import os
import re
import sys
import urllib.error
import urllib.request

BASE = "https://xray.cloud.getxray.app/api/v2"
REQ_TAG = re.compile(r"^@REQ_(.+)$")


def group_scenarios(features):
    """One entry per Test: summary, gherkin, requirement keys and PASSED/FAILED."""
    groups = {}
    for feature in features:
        for element in feature.get("elements", []):
            if element.get("type") != "scenario":
                continue
            # ids look like feature;scenario;examples;row - the rows of an outline share the first two parts
            key = ";".join(element["id"].split(";")[:2])
            group = groups.setdefault(key, {
                "summary": f"{feature['name']}: {element['name']}"[:250],
                "gherkin": render_gherkin(feature, element),
                "requirements": sorted(requirements(element, feature)),
                "status": "PASSED",
                "runs": 0,
            })
            group["runs"] += 1
            if not passed(element):
                group["status"] = "FAILED"
    return list(groups.values())


def requirements(element, feature):
    tags = {t["name"] for t in element.get("tags", [])} | {t["name"] for t in feature.get("tags", [])}
    return {m.group(1) for m in map(REQ_TAG.match, tags) if m}


def passed(element):
    results = [s.get("result", {}).get("status") for s in element.get("steps", [])]
    for hook in ("before", "after"):
        results += [h.get("result", {}).get("status") for h in element.get(hook, [])]
    return all(status == "passed" for status in results)


def render_gherkin(feature, element):
    lines = [f"Feature: {feature['name']}", f"  Scenario: {element['name']}"]
    lines += [f"    {step['keyword'].strip()} {step['name']}" for step in element.get("steps", [])]
    return "\n".join(lines)


def request(path, body, token=None):
    headers = {"Content-Type": "application/json"}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    req = urllib.request.Request(BASE + path, json.dumps(body).encode(), headers)
    try:
        with urllib.request.urlopen(req, timeout=60) as response:
            return response.status, json.loads(response.read() or b"null")
    except urllib.error.HTTPError as error:
        return error.code, error.read().decode(errors="replace")


def graphql(token, query, variables):
    status, body = request("/graphql", {"query": query, "variables": variables}, token)
    if status != 200 or (isinstance(body, dict) and body.get("errors")):
        raise RuntimeError(f"GraphQL failed (HTTP {status})")
    return body["data"]


def existing_tests(token, project):
    """Map summaries to matching Test keys, oldest first."""
    query = """query($jql: String!, $start: Int!) { getTests(jql: $jql, limit: 100, start: $start) {
        total results { jira(fields: ["key", "summary"]) } } }"""
    found, start = {}, 0
    while True:
        page = graphql(token, query, {"jql": f"project = {project} AND issuetype = Test", "start": start})["getTests"]
        for test in page["results"]:
            found.setdefault(test["jira"]["summary"], []).append(test["jira"]["key"])
        start += 100
        if start >= page["total"]:
            break
    for tests in found.values():
        tests.sort(key=lambda key: int(key.rsplit("-", 1)[1]))
    return found


def create_test(token, project, group):
    mutation = """mutation($g: String!, $j: JSON!) { createTest(testType: {name: "Cucumber"}, gherkin: $g, jira: $j) {
        test { jira(fields: ["key"]) } warnings } }"""
    fields = {"summary": group["summary"], "project": {"key": project}}
    links = [{"add": {"type": {"name": "Test"}, "outwardIssue": {"key": key}}} for key in group["requirements"]]
    attempts = [{"fields": fields, "update": {"issuelinks": links}}] if links else []
    attempts.append({"fields": fields})  # without links, if Jira refuses them
    for jira in attempts:
        try:
            created = graphql(token, mutation, {"g": group["gherkin"], "j": jira})["createTest"]
            key = created["test"]["jira"]["key"]
            if created.get("warnings"):
                print(f"::warning::Xray returned warnings when creating {key}")
            if "update" not in jira and links:
                print(f"::warning::{key} created without requirement links")
            return key
        except RuntimeError as error:
            print(f"  createTest failed: {error}")
    raise RuntimeError(f"could not create a Test for '{group['summary']}'")


def main():
    path = sys.argv[1]
    dry_run = "--dry-run" in sys.argv
    project = os.environ.get("JIRA_PROJECT_KEY", "ECO")
    with open(path, encoding="utf-8") as report:
        groups = group_scenarios(json.load(report))
    print(f"{len(groups)} Tests from {sum(g['runs'] for g in groups)} scenario runs")
    if dry_run:
        for group in groups:
            print(f"{group['status']:7} {group['requirements']} {group['summary']} ({group['runs']} run(s))")
        return 0

    if not groups:
        print("No Cucumber scenarios to import")
        return 1
    status, token = request("/authenticate", {"client_id": os.environ["XRAY_CLIENT_ID"],
                                              "client_secret": os.environ["XRAY_CLIENT_SECRET"]})
    if status != 200:
        print(f"Xray authentication failed (HTTP {status})")
        return 1

    known = existing_tests(token, project)
    results = []
    for group in groups:
        tests = known.get(group["summary"])
        if tests:
            key = tests[0]
            if len(tests) > 1:
                print(f"::warning::Multiple Xray Tests share a title. Using {key}, leaving all matches intact.")
        else:
            key = create_test(token, project, group)
            print(f"created {key}: {group['summary']}")
        results.append({"testKey": key, "status": group["status"]})

    run = os.environ.get("GITHUB_RUN_NUMBER", "local")
    sha = os.environ.get("GITHUB_SHA", "")[:7]
    status, _ = request("/import/execution", {
        "info": {"project": project, "summary": f"Cucumber run #{run} ({sha})"},
        "tests": results}, token)
    print(f"Xray execution import: HTTP {status}")
    failed = sum(r["status"] == "FAILED" for r in results)
    print(f"{len(results)} Tests reported, {failed} failed")
    return 0 if status == 200 else 1


if __name__ == "__main__":
    sys.exit(main())
