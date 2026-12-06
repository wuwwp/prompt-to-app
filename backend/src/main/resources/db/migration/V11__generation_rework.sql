alter table app
    add column requirement_brief text null comment '确认后的需求简报' after init_prompt;

alter table generation_task
    add column agent_steps int not null default 0 comment '工具循环累计步数',
    add column repair_rounds int not null default 0 comment '运行检查失败后的修复轮数';

alter table chat_message
    add column prompt_tokens int not null default 0 comment '讨论回合输入 token',
    add column completion_tokens int not null default 0 comment '讨论回合输出 token',
    add column cost decimal(12, 6) not null default 0 comment '讨论回合成本估算（元）',
    add column model varchar(64) not null default '' comment '讨论回合实际模型',
    add column action varchar(16) not null default '' comment 'discuss / generate';
