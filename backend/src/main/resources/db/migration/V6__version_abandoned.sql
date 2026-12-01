alter table app_version
    add column abandoned tinyint not null default 0 comment '1=被重试作废，不可回滚' after source_version_no;
