create table equipment (
    id varchar(40) primary key,
    name varchar(100) not null,
    machine_type varchar(24) not null,
    production_line varchar(80) not null,
    location varchar(120) not null,
    installed_on date not null,
    service_mode boolean not null default false,
    revision bigint not null default 0,
    registered_at timestamptz not null default now(),
    last_event_at timestamptz,
    last_event_id uuid,
    condition varchar(16) not null default 'OFFLINE'
        check (condition in ('OPERATIONAL','WARNING','CRITICAL','OFFLINE'))
);
create index equipment_line_name_idx on equipment (production_line, lower(name), id);

create table thresholds (
    machine_type varchar(24) primary key,
    temp_warning double precision not null,
    temp_critical double precision not null,
    vibration_warning double precision not null,
    vibration_critical double precision not null,
    min_utilisation double precision not null,
    stale_seconds int not null,
    check (temp_warning < temp_critical and vibration_warning < vibration_critical),
    check (min_utilisation between 0 and 100 and stale_seconds between 15 and 86400)
);
insert into thresholds values
    ('CNC', 74, 88, 4.5, 7.1, 25, 45),
    ('PRESS', 78, 93, 5.2, 8.0, 20, 45),
    ('PUMP', 67, 82, 4.1, 6.5, 30, 45),
    ('CONVEYOR', 65, 80, 4.0, 6.3, 35, 45),
    ('ROBOT', 72, 86, 4.2, 6.7, 25, 45);

create table telemetry (
    event_id uuid primary key,
    equipment_id varchar(40) not null references equipment(id),
    event_at timestamptz not null,
    received_at timestamptz not null default now(),
    temperature double precision not null,
    vibration double precision not null,
    utilisation double precision not null,
    operating_hours double precision not null,
    rpm integer,
    synthetic boolean not null
);
create index telemetry_equipment_time_idx on telemetry (equipment_id, event_at desc, event_id desc);

create table alert (
    id uuid primary key,
    equipment_id varchar(40) not null references equipment(id),
    rule varchar(30) not null,
    severity varchar(10) not null check (severity in ('WARNING','CRITICAL')),
    detail varchar(240) not null,
    opened_at timestamptz not null,
    updated_at timestamptz not null,
    acknowledged_at timestamptz,
    acknowledged_by varchar(100),
    resolved_at timestamptz,
    resolved_by varchar(100),
    cleared_at timestamptz
);
create unique index alert_active_rule_idx on alert (equipment_id, rule) where resolved_at is null;
create index alert_recent_idx on alert (opened_at desc, id);
create table alert_audit (
    id bigint generated always as identity primary key,
    alert_id uuid not null references alert(id),
    action varchar(24) not null,
    actor varchar(100) not null,
    occurred_at timestamptz not null default now()
);
create index alert_audit_alert_idx on alert_audit(alert_id, id);

create table work_order (
    id uuid primary key,
    equipment_id varchar(40) not null references equipment(id),
    alert_id uuid references alert(id),
    title varchar(140) not null,
    description varchar(3000) not null,
    priority varchar(16) not null,
    status varchar(20) not null check (status in ('OPEN','SCHEDULED','IN_PROGRESS','COMPLETED','CANCELLED')),
    technician varchar(100),
    scheduled_for timestamptz,
    due_at timestamptz,
    created_at timestamptz not null,
    updated_at timestamptz not null,
    version bigint not null,
    check (due_at is null or scheduled_for is null or due_at >= scheduled_for)
);
create unique index work_order_alert_idx on work_order (alert_id) where alert_id is not null;
create index work_order_equipment_recent_idx on work_order (equipment_id, created_at desc, id);
create index work_order_technician_schedule_idx on work_order (technician, scheduled_for, id);

create table work_order_audit (
    id bigint generated always as identity primary key,
    work_order_id uuid not null references work_order(id),
    action varchar(30) not null,
    actor varchar(100) not null,
    note varchar(3000) not null,
    occurred_at timestamptz not null default now()
);
create index work_order_audit_order_idx on work_order_audit(work_order_id, id);
