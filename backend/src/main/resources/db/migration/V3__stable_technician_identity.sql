alter table work_order add column technician_subject varchar(100);
alter table work_order add column support_subject varchar(100);
create index work_order_primary_subject_schedule_idx on work_order (technician_subject, scheduled_for, id)
    where technician_subject is not null;
create index work_order_support_subject_schedule_idx on work_order (support_subject, scheduled_for, id)
    where support_subject is not null;
drop index work_order_technician_schedule_idx;
drop index work_order_support_schedule_idx;
