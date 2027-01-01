# Performance and load verification

The run used three logical CPUs in Codex Cloud, Java 21, Apache Kafka 4.1.1 and PostgreSQL 17.12. The three 18-second stages published synthetic events across four machine IDs while issuing authenticated equipment-list requests. The simulator continued to run. The HTTP generator uses Python's standard HTTP client and measures end-to-end response latency, including connection setup. Prometheus sampled resource use and lag, so transient peaks between observations may be higher.

| Target Kafka events/s | Target HTTP req/s | Kafka rows persisted | Verified rows/s | HTTP P50 ms | P95 ms | P99 ms | HTTP errors | Peak sampled lag |
|---:|---:|---:|---:|---:|---:|---:|---:|---:|
| 25 | 10 | 450 / 450 | 25.05 | 14.83 | 43.83 | 65.49 | 0 / 180 | 0 |
| 100 | 35 | 1,800 / 1,800 | 95.11 | 14.65 | 59.61 | 154.60 | 0 / 630 | 11 |
| 250 | 75 | 4,500 / 4,500 | 128.72 | 14.62 | 122.93 | 240.88 | 0 / 1,350 | 640 |

Verified rows per second uses the window from the first source timestamp to the last PostgreSQL receipt, including drain time. The 250 events/s stage submitted 4,500 records in 18.43 seconds and took 34.96 seconds to persist them. Kafka lag peaked at 640 records for the worst observed partition. On this three-CPU topology, the observed bottleneck was draining Kafka into PostgreSQL while the API and simulator were also active. The measurements combine partition skew, database round trips and host contention. Processor heap peaked at 89.5 MiB. The highest sampled CPU values for the API and processor across all stages were 31.9% and 22.7% respectively. These observations describe this workload and topology.

[Raw benchmark output](evidence/benchmark.json)

## PostgreSQL history query

The benchmark database held 9,408 telemetry rows, including 1,688 for the selected machine. The query fetched its latest 120 readings. With index paths disabled, the second run took 1.256 ms and touched 136 cached buffers. With the composite equipment, timestamp and event-ID index available, the second run took 0.059 ms and touched 5 cached buffers. PostgreSQL used the index to return the first 120 rows in order. The timings are single-host warm-cache observations.

[EXPLAIN ANALYZE output](evidence/query-plans.txt)

## Reproduce

~~~bash
python3 scripts/benchmark.py --seconds 18 --event-rates 25,100,250 --http-rates 10,35,75
docker compose exec -T postgres psql -U forgewatch -d forgewatch < scripts/query-plans.sql
~~~

## Repeat after the Spring Boot and Kafka client upgrade

A second run on Spring Boot 4.2.1 and Kafka client 4.4.0 used the same target rates. Dependency verification was also active on this Cloud host. The producer took 18.87, 23.61 and 21.74 seconds to submit the three batches, so the configured rates are targets. During the bounded observation period PostgreSQL held 450, 1,668 and 3,059 benchmark rows respectively, with sampled lag peaks of 67, 386 and 1,015 records per partition. A later source-time count confirmed all 450, 1,800 and 4,500 rows persisted. All 2,160 API requests succeeded, with P95 of 1,016, 1,593 and 1,141 ms at the three stages. The repeat recorded higher tail latency and backlog under shared-host contention. Because the producer durations and host workload differed, the comparison does not isolate the performance effect of the dependency upgrade.

[Raw second run](evidence/benchmark-patched.json)
