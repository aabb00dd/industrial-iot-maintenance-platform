alter table work_order add column support_technician varchar(100);
alter table work_order add constraint work_order_distinct_technicians
    check (support_technician is null or (technician is not null and technician <> support_technician));
create index work_order_support_schedule_idx on work_order (support_technician, scheduled_for, id)
    where support_technician is not null;
