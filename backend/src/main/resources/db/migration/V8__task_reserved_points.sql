alter table generation_task
    add column reserved_points int     not null default 0 comment '预扣积分，用于结算与退还' after completion_tokens,
    add column quota_settled  tinyint   not null default 0 comment '配额是否已结算，防止重复退还' after reserved_points;
