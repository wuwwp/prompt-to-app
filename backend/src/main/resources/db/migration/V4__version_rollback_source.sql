alter table app_version
    add column source_version_no int null comment '回滚时来源的版本号' after source;
