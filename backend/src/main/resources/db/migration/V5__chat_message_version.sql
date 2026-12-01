alter table chat_message
    add column version_no int null comment '该消息产出的版本号' after task_id;

create index idx_app_version on chat_message (app_id, version_no);
