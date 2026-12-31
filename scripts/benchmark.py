#!/usr/bin/env python3
"""Pace synthetic Kafka records and authenticated HTTP reads at reproducible rates."""
import argparse
import concurrent.futures
import json
import math
import os
import platform
import statistics
import subprocess
import time
from datetime import datetime, timezone

from verify import event, kafka_command, metric, request, token


def percentile(values, percentile_value):
    return round(sorted(values)[max(0, math.ceil(len(values) * percentile_value) - 1)], 2) if values else None


def read_once(auth):
    start = time.perf_counter()
    try:
        code, _ = request("/api/equipment?size=20", token=auth, status=None)
    except (OSError, ValueError):
        code = 0
    return (time.perf_counter() - start) * 1000, code == 200


def publish(machines, count, rate, deadline):
    with subprocess.Popen(kafka_command("kafka-console-producer.sh") + [
        "--topic", "telemetry.v1", "--property", "parse.key=true", "--property", "key.separator=|",
        "--producer-property", "acks=all", "--producer-property", "linger.ms=5",
    ], stdin=subprocess.PIPE, text=True, bufsize=1) as process:
        for i in range(count):
            time.sleep(max(0, deadline + i / rate - time.monotonic()))
            machine = machines[i % len(machines)]
            record = event(machine, 54 + (i % 22) / 10)
            process.stdin.write(machine + "|" + json.dumps(record, separators=(",", ":")) + "\n")
        process.stdin.close()
        if process.wait(timeout=45) != 0:
            raise RuntimeError("Kafka console producer exited unsuccessfully")


def lag():
    return metric('max(kafka_consumer_fetch_manager_records_lag_max{job="processor"})')


def run_stage(machines, seconds, event_rate, http_rate):
    auth = token("operator", "DEMO_OPERATOR_PASSWORD")
    before = metric('sum(forgewatch_telemetry_events_total{outcome="processed"})')
    initial = datetime.now(timezone.utc).isoformat()
    first_send = time.monotonic() + 1
    max_lag = 0.0
    max_api_cpu = 0.0
    max_processor_cpu = 0.0
    max_heap = 0.0
    records = seconds * event_rate
    with concurrent.futures.ThreadPoolExecutor(max_workers=24) as pool:
        publisher = pool.submit(publish, machines, records, event_rate, first_send)
        reads = []
        next_poll = 0
        for i in range(seconds * http_rate):
            time.sleep(max(0, first_send + i / http_rate - time.monotonic()))
            reads.append(pool.submit(read_once, auth))
            if time.monotonic() >= next_poll:
                max_lag = max(max_lag, lag())
                max_api_cpu = max(max_api_cpu, metric('max(process_cpu_usage{job="api"})'))
                max_processor_cpu = max(max_processor_cpu, metric('max(process_cpu_usage{job="processor"})'))
                max_heap = max(max_heap, metric('sum(jvm_memory_used_bytes{job="processor",area="heap"})'))
                next_poll = time.monotonic() + 2
        publisher.result()
        finished = time.monotonic()
        results = [future.result() for future in reads]
    for _ in range(12):
        after = metric('sum(forgewatch_telemetry_events_total{outcome="processed"})')
        max_lag = max(max_lag, lag())
        if after - before >= records and lag() <= 2:
            break
        time.sleep(2)
    latencies = [ms for ms, ok in results if ok]
    return {"start_utc": initial, "seconds": seconds, "target_events_per_second": event_rate,
            "records_submitted": records, "producer_wall_seconds": round(finished - first_send, 2),
            "processor_counter_delta_including_background": int(after - before),
            "target_requests_per_second": http_rate, "http_requests": len(results),
            "http_error_count": len(results) - len(latencies), "p50_ms": percentile(latencies, .50),
            "p95_ms": percentile(latencies, .95), "p99_ms": percentile(latencies, .99),
            "max_sampled_kafka_lag_records_per_partition": round(max_lag, 2),
            "sampled_peak_api_cpu_percent": round(100 * max_api_cpu, 2),
            "sampled_peak_processor_cpu_percent": round(100 * max_processor_cpu, 2),
            "sampled_peak_processor_heap_mib": round(max_heap / 1024**2, 1),
            "mean_ms": round(statistics.mean(latencies), 2) if latencies else None}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--seconds", type=int, default=20)
    parser.add_argument("--event-rates", default="25,100,250")
    parser.add_argument("--http-rates", default="10,35,75")
    args = parser.parse_args()
    stages = list(zip(map(int, args.event_rates.split(",")), map(int, args.http_rates.split(",")), strict=True))
    if args.seconds < 5 or any(events <= 0 or http <= 0 for events, http in stages):
        parser.error("Use positive rates and at least five seconds per stage")
    admin = token("admin", "DEMO_ADMIN_PASSWORD")
    machines = ["BENCH-CNC-" + str(i) for i in range(1, 5)]
    for machine in machines:
        code, _ = request("/api/equipment/" + machine, admin, status=None)
        if code == 404:
            request("/api/equipment", admin, {"id": machine, "name": "Benchmark spindle " + machine[-1],
                "machineType": "CNC", "productionLine": "Benchmark", "location": "Synthetic load generator",
                "installedOn": "2024-01-03"}, status=201)
        else:
            assert code == 200
    print(json.dumps({"environment": {"os": platform.platform(), "logical_cpus": os.cpu_count(),
          "data": "synthetic", "duration_per_stage_seconds": args.seconds},
          "stages": [run_stage(machines, args.seconds, *stage) for stage in stages]}, indent=2))


if __name__ == "__main__":
    main()
