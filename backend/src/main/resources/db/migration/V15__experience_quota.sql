alter table quota_account
    add column experience_balance int not null default 5 comment '可执行生成或修改任务次数' after balance;

alter table generation_task
    add column experience_charged tinyint not null default 0 comment '任务开始执行时是否扣除体验次数' after quota_settled;
