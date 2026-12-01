alter table generation_task
    add column payload varchar(1024) not null default '' comment '任务参数 JSON，如点选修改的 oid' after type;
