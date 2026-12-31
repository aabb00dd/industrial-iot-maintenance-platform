#!/usr/bin/env python3
"""Exercise the local development stack using signed Keycloak tokens and real Kafka records."""
import concurrent.futures
import json
import os
import pathlib
import signal
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from datetime import datetime, timedelta, timezone

BASE = os.environ.get("FORGEWATCH_URL", "http://localhost:3000")
TOPIC = "telemetry.v1"
ENV_FILE = pathlib.Path(__file__).resolve().parents[1] / ".env"
SETTINGS = dict(line.split("=", 1) for line in ENV_FILE.read_text().splitlines() if "=" in line)
HTTP = urllib.request.build_opener(urllib.request.ProxyHandler({}))


def request(path, token=None, body=None, method=None, status=200):
    headers = {"Authorization": "Bearer " + token} if token else {}
    if body is not None:
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(BASE + path, json.dumps(body).encode() if body is not None else None,
                                 headers, method=method)
    try:
        with HTTP.open(req, timeout=10) as response:
            code, data = response.status, response.read()
    except urllib.error.HTTPError as error:
        code, data = error.code, error.read()
    value = json.loads(data) if data else None
    if status is not None:
        assert code == status, (path, code, value)
        return value
    return code, value


def token(username, key):
    body = urllib.parse.urlencode({"client_id": "forgewatch-dev-verification", "grant_type": "password",
        "client_secret": SETTINGS["DIRECTORY_CLIENT_SECRET"], "username": username, "password": SETTINGS[key]})
    with HTTP.open(BASE + "/auth/realms/forgewatch/protocol/openid-connect/token", body.encode(), timeout=12) as res:
        return json.load(res)["access_token"]


def wait_for(predicate, description, timeout=35):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        try:
            if predicate():
                print("PASS " + description, flush=True)
                return
        except (urllib.error.URLError, AssertionError, TimeoutError):
            pass
        time.sleep(0.7)
    raise AssertionError("Timed out: " + description)


def kafka_command(script):
    local = os.environ.get("KAFKA_SCRIPTS")
    if local:
        return [str(pathlib.Path(local) / script), "--bootstrap-server", "localhost:29092"]
    return ["docker", "compose", "exec", "-T", "kafka", "/opt/kafka/bin/" + script,
            "--bootstrap-server", "localhost:9092"]


def send(machine, *records):
    stdin = "".join(machine + "|" + (json.dumps(event) if isinstance(event, dict) else event) + "\n"
                    for event in records)
    subprocess.run(kafka_command("kafka-console-producer.sh") + [
        "--topic", TOPIC, "--property", "parse.key=true", "--property", "key.separator=|",
        "--producer-property", "acks=all"], input=stdin, text=True, check=True, timeout=35)


def event(machine, temperature, timestamp=None):
    return {"machineId": machine, "eventId": str(uuid.uuid4()),
            "timestamp": (timestamp or datetime.now(timezone.utc)).isoformat(), "temperature": temperature,
            "vibration": 2.7, "utilisation": 80, "operatingHours": 800, "rpm": 1900,
            "synthetic": True, "schemaVersion": 1}


def availability(service, running):
    if os.environ.get("KAFKA_SCRIPTS"):
        if service == "processor":
            pid = int(pathlib.Path(os.environ["PROCESSOR_PID_FILE"]).read_text())
            os.kill(pid, signal.SIGCONT if running else signal.SIGSTOP)
            return
        command = ["docker", "start" if running else "stop", "forgewatch-verify-" +
                   ("pg" if service == "postgres" else service)]
    else:
        command = ["docker", "compose", "start" if running else "stop", service]
    subprocess.run(command, check=True, timeout=45, stdout=subprocess.DEVNULL)


def metric(query):
    url = "http://127.0.0.1:9090/api/v1/query?" + urllib.parse.urlencode({"query": query})
    with HTTP.open(url, timeout=10) as response:
        values = json.load(response)["data"]["result"]
    return sum(float(row["value"][1]) for row in values)


def run():
    admin = token("admin", "DEMO_ADMIN_PASSWORD")
    operator = token("operator", "DEMO_OPERATOR_PASSWORD")
    tech = token("technician", "DEMO_TECH_PASSWORD")
    support = token("support", "DEMO_SUPPORT_PASSWORD")
    request("/api/equipment", status=401)
    for auth, role in [(admin, "administrator"), (operator, "operator"), (tech, "technician")]:
        assert role in request("/api/me", auth)["roles"]
    request("/api/work-orders", operator, status=403)
    print("PASS real signed tokens, unauthenticated 401 and role-based 403", flush=True)

    machine = "VERIFY-" + uuid.uuid4().hex[:8].upper()
    route = "/api/equipment/" + machine
    equipment = {"id": machine, "name": "Verification spindle", "machineType": "CNC", "productionLine": "Verification",
                 "location": "Test bay", "installedOn": "2023-02-05"}
    request("/api/equipment", operator, equipment, status=403)
    request("/api/equipment", admin, equipment, status=201)
    request(route, admin)
    request(route, admin)
    wait_for(lambda: metric('sum(forgewatch_cache_requests_total{result="hit"})') > 0, "Redis cache hit visible in Prometheus")
    alerts = "/api/alerts?equipmentId=" + machine
    critical = event(machine, 96)
    old = event(machine, 54, datetime.now(timezone.utc) - timedelta(seconds=12))
    malformed = '{"verificationId":"' + machine + '"}'
    send(machine, critical, critical, old, malformed)
    wait_for(lambda: len(request(route + "/telemetry", operator)) == 2, "duplicate inserts only one telemetry row")
    assert request(route, operator)["temperature"] == 96
    incident = request(alerts, operator)["items"]
    assert len(incident) == 1 and incident[0]["rule"] == "TEMPERATURE"
    print("PASS late event preserved the latest critical state and a single alert episode", flush=True)
    wait_for(lambda: metric("sum(forgewatch_telemetry_deadletter_total)") > 0, "invalid Kafka record routed to DLT")
    # Inspect the actual development DLT without printing its payloads.
    dlt = subprocess.run(kafka_command("kafka-console-consumer.sh") + [
        "--topic", TOPIC + ".dlt", "--from-beginning", "--timeout-ms", "5000",
    ], capture_output=True, text=True, timeout=18)
    assert malformed in dlt.stdout, "Verification record absent from DLT"
    incident_id = incident[0]["id"]
    alert_path = "/api/alerts/" + incident_id
    assert request(alert_path + "/acknowledge", operator, method="POST")["acknowledgedBy"] == "operator"
    request(alert_path + "/resolve", tech, method="POST", status=409)
    send(machine, event(machine, 54))
    wait_for(lambda: request(alert_path, operator)["clearedAt"], "normal telemetry cleared the condition")
    assert request(alert_path + "/resolve", tech, method="POST")["resolvedBy"] == "technician"

    order = request("/api/work-orders", admin, {"equipmentId": machine, "alertId": incident_id,
        "title": "Inspect verification spindle", "description": "Check the bearing and record the service outcome",
        "priority": "HIGH", "technician": "technician", "supportTechnician": "support",
        "scheduledFor": datetime.now(timezone.utc).isoformat(),
        "dueAt": (datetime.now(timezone.utc) + timedelta(days=1)).isoformat()}, status=201)
    order_path = "/api/work-orders/" + order["id"]
    request(order_path, operator, status=403)
    change = {field: order[field] for field in ("version", "priority", "technician", "supportTechnician",
                                                "scheduledFor", "dueAt")}
    request(order_path, tech, dict(change, status="COMPLETED", note="Cannot skip in progress"), "PUT", 409)
    with concurrent.futures.ThreadPoolExecutor(max_workers=2) as pool:
        results = list(pool.map(lambda auth: request(order_path, auth, dict(change, status="IN_PROGRESS", note="Started inspection"),
                                                     "PUT", None), (tech, support)))
    assert sorted(code for code, _ in results) == [200, 409], results
    changed = request(order_path, tech)
    complete = request(order_path, support, dict(change, version=changed["version"], status="COMPLETED",
                                                note="Bearing inspected and lubricated."), "PUT")
    assert complete["status"] == "COMPLETED"
    assert len(request(order_path + "/history", tech)) == 3
    assert request(route + "/maintenance-history", operator)[0]["id"] == order["id"]
    print("PASS two assigned technicians raced; one update committed, one returned 409, service audit persisted", flush=True)

    availability("processor", False)
    try:
        send(machine, event(machine, 57))
        time.sleep(2)
        assert request(route, operator)["temperature"] == 54
    finally:
        availability("processor", True)
    wait_for(lambda: request(route, operator)["temperature"] == 57, "consumer resumed and drained queued telemetry", 70)

    availability("postgres", False)
    try:
        request(route, operator, status=503)
        send(machine, event(machine, 58))
        time.sleep(7)
    finally:
        availability("postgres", True)
    wait_for(lambda: request(route, operator)["temperature"] == 58, "database restored and uncommitted Kafka record retried", 105)
    wait_for(lambda: metric('sum(forgewatch_telemetry_failures_total{reason="processing"})') > 0,
             "transient database-processing failure observed")

    availability("redis", False)
    try:
        assert request(route, operator)["metadata"]["id"] == machine
        equipment["name"] = "Updated during cache outage"
        assert request(route, admin, dict(equipment, revision=0), "PUT")["metadata"]["revision"] == 1
        assert request(route, operator)["metadata"]["name"] == equipment["name"]
        print("PASS Redis offline: database read, metadata update and revision-aware read", flush=True)
    finally:
        availability("redis", True)
    wait_for(lambda: request(route, operator)["status"] == "OFFLINE"
             and any(item["rule"] == "MISSING_TELEMETRY" for item in request(alerts, operator)["items"]),
             "missing telemetry marked equipment offline and opened an incident", 85)


if __name__ == "__main__":
    run()
