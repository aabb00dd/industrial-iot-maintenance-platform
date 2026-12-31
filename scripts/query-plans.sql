\set ON_ERROR_STOP on
analyze telemetry;
select count(*) as telemetry_rows from telemetry;
select count(*) as machine_rows from telemetry where equipment_id='BENCH-CNC-1';

begin;
set local statement_timeout = '10s';
set local enable_indexscan = off;
set local enable_indexonlyscan = off;
set local enable_bitmapscan = off;
select 'Sequential comparison (index paths disabled)' as plan;
explain (analyze, buffers) select event_at, temperature, vibration, utilisation, operating_hours, rpm, synthetic
from telemetry where equipment_id='BENCH-CNC-1' and event_at >= now() - interval '24 hours'
order by event_at desc,event_id desc limit 120;
explain (analyze, buffers) select event_at, temperature, vibration, utilisation, operating_hours, rpm, synthetic
from telemetry where equipment_id='BENCH-CNC-1' and event_at >= now() - interval '24 hours'
order by event_at desc,event_id desc limit 120;
rollback;

select 'Normal planner (production index available)' as plan;
explain (analyze, buffers) select event_at, temperature, vibration, utilisation, operating_hours, rpm, synthetic
from telemetry where equipment_id='BENCH-CNC-1' and event_at >= now() - interval '24 hours'
order by event_at desc,event_id desc limit 120;
explain (analyze, buffers) select event_at, temperature, vibration, utilisation, operating_hours, rpm, synthetic
from telemetry where equipment_id='BENCH-CNC-1' and event_at >= now() - interval '24 hours'
order by event_at desc,event_id desc limit 120;
