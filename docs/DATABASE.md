# 数据库设计

MySQL 8.4，字符集 `utf8mb4`，排序规则 `utf8mb4_0900_ai_ci`，时区 `+08:00`。主键统一 `bigint unsigned auto_increment`，列名 snake_case。

## 表一览

| 表 | 用途 |
|---|---|
| `user` | 账号、角色、状态 |
| `app` | 应用信息、生成类型、部署信息 |
| `app_file` | 当前文件树 |
| `app_version` | 全量版本快照 |
| `generation_task` | 生成 / 修改 / 构建 / 部署任务 |
| `chat_message` | 对话记录 |
| `quota_account` | 配额余额与每日用量 |
| `quota_log` | 配额变动流水 |
| `outbox_message` | 本地消息表：待发送 / 已发送的任务消息 |
| `deploy` | 部署记录 |

## DDL

```sql
create table `user`
(
    id            bigint unsigned not null auto_increment,
    account       varchar(64)     not null comment '登录账号',
    password_hash varchar(100)    not null comment 'BCrypt 哈希',
    nickname      varchar(64)     not null default '' comment '昵称',
    avatar_url    varchar(512)    not null default '' comment '头像',
    role          varchar(16)     not null default 'user' comment 'user / admin',
    status        tinyint         not null default 0 comment '0 正常，1 禁用',
    created_at    datetime(3)     not null default current_timestamp(3),
    updated_at    datetime(3)     not null default current_timestamp(3) on update current_timestamp(3),
    primary key (id),
    unique key uk_account (account)
) engine = innodb;

create table app
(
    id          bigint unsigned not null auto_increment,
    user_id     bigint unsigned not null comment '所属用户',
    name        varchar(64)     not null comment '应用名',
    description varchar(512)    not null default '' comment '简介',
    init_prompt text            not null comment '初始需求',
    requirement_brief text      null comment '对话确认后的需求总结，生成时优先使用',
    gen_type    varchar(32)     not null default 'multi_file' comment 'multi_file / vue_project',
    status      varchar(32)     not null default 'draft' comment 'draft / generating / ready / failed',
    cover_url   varchar(512)    not null default '' comment '封面',
    deploy_key  varchar(32)     null comment '应用固定发布标识，首次发布生成',
    deployed_at datetime(3)     null comment '最近发布时间',
    current_deploy_id bigint unsigned null comment '当前发布的 deploy.id',
    deleted     tinyint         not null default 0 comment '软删除',
    created_at  datetime(3)     not null default current_timestamp(3),
    updated_at  datetime(3)     not null default current_timestamp(3) on update current_timestamp(3),
    primary key (id),
    unique key uk_deploy_key (deploy_key),
    key idx_user_created (user_id, id)
) engine = innodb;

create table app_file
(
    id         bigint unsigned not null auto_increment,
    app_id     bigint unsigned not null,
    path       varchar(512)    not null comment '相对路径，如 index.html',
    content    mediumtext      not null comment '文件内容',
    hash       char(64)        not null default '' comment '内容 SHA-256，用于变更判断',
    updated_at datetime(3)     not null default current_timestamp(3) on update current_timestamp(3),
    primary key (id),
    unique key uk_app_path (app_id, path)
) engine = innodb;

create table app_version
(
    id          bigint unsigned not null auto_increment,
    app_id      bigint unsigned not null,
    version_no  int             not null comment '应用内递增',
    source      varchar(16)     not null comment 'generate / edit / rollback',
    source_version_no int       null comment '回滚时来源的版本号',
    abandoned   tinyint         not null default 0 comment '1=被重试作废，不可回滚',
    task_id     bigint unsigned null comment '产出该版本的任务',
    snapshot    longtext        not null comment 'JSON：{path: content}',
    file_count  int             not null default 0,
    size_bytes  int             not null default 0,
    created_by  bigint unsigned not null,
    created_at  datetime(3)     not null default current_timestamp(3),
    primary key (id),
    unique key uk_app_version (app_id, version_no),
    key idx_app_id (app_id, id)
) engine = innodb;

create table generation_task
(
    id              bigint unsigned not null auto_increment,
    app_id          bigint unsigned not null,
    user_id         bigint unsigned not null,
    type            varchar(16)     not null comment 'generate / edit / build / deploy',
    payload         varchar(1024)   not null default '' comment '任务参数 JSON，如点选修改的选择器上下文',
    status          varchar(16)     not null comment 'queued / running / succeeded / failed / canceled',
    progress        tinyint         not null default 0 comment '0-100',
    model           varchar(64)     not null default '',
    prompt_tokens   int             not null default 0,
    completion_tokens int           not null default 0,
    reserved_points int             not null default 0 comment '预扣积分，用于结算与退还',
    quota_settled   tinyint         not null default 0 comment '配额是否已结算，防重复退还',
    cost            decimal(12, 6)  not null default 0 comment '元',
    error_message   varchar(1024)   not null default '',
    agent_steps     int             not null default 0 comment '工具循环累计步数',
    repair_rounds   int             not null default 0 comment '构建/运行失败后的修复轮数',
    idempotency_key varchar(64)     null comment '防重复提交',
    started_at      datetime(3)     null,
    finished_at     datetime(3)     null,
    created_at      datetime(3)     not null default current_timestamp(3),
    updated_at      datetime(3)     not null default current_timestamp(3) on update current_timestamp(3),
    primary key (id),
    unique key uk_idempotency (idempotency_key),
    key idx_app_created (app_id, id),
    key idx_status_created (status, created_at),
    key idx_created_at (created_at)
) engine = innodb;

create table outbox_message
(
    id              bigint       not null auto_increment comment '主键，同时作为消息 id',
    type            varchar(64)  not null comment '消息类型，决定发送目标，目前只有 task.run',
    payload         text         not null comment '消息体 JSON',
    status          varchar(16)  not null default 'pending' comment 'pending / sent',
    attempts        int          not null default 0 comment '已尝试发送次数',
    next_attempt_at datetime     not null comment '下一次允许发送的时间，失败后按指数退避',
    last_error      varchar(500) not null default '' comment '最近一次发送失败的原因',
    sent_at         datetime     null comment '确认发送成功的时间',
    created_at      datetime     not null default current_timestamp,
    primary key (id),
    key idx_outbox_due (status, next_attempt_at)
) engine = innodb;

create table chat_message
(
    id         bigint unsigned not null auto_increment,
    app_id     bigint unsigned not null,
    user_id    bigint unsigned not null,
    role       varchar(16)     not null comment 'user / assistant / system',
    content    mediumtext      not null,
    task_id    bigint unsigned null,
    version_no int             null comment '该消息产出的版本号',
    prompt_tokens     int           not null default 0 comment '讨论回合输入 token',
    completion_tokens int           not null default 0 comment '讨论回合输出 token',
    cost              decimal(12,6) not null default 0 comment '讨论回合成本估算（元）',
    model             varchar(64)   not null default '' comment '讨论回合实际模型',
    action            varchar(16)   not null default '' comment 'discuss / generate',
    created_at datetime(3)     not null default current_timestamp(3),
    primary key (id),
    key idx_app_id (app_id, id),
    key idx_task_id (task_id),
    key idx_app_version (app_id, version_no)
) engine = innodb;

create table quota_account
(
    id             bigint unsigned not null auto_increment,
    user_id        bigint unsigned not null,
    balance        bigint          not null default 0 comment '积分余额',
    daily_limit    int             not null default 20 comment '每日生成次数上限',
    daily_used     int             not null default 0,
    daily_reset_on date            not null comment '用量归属日期',
    updated_at     datetime(3)     not null default current_timestamp(3) on update current_timestamp(3),
    primary key (id),
    unique key uk_user (user_id)
) engine = innodb;

create table quota_log
(
    id            bigint unsigned not null auto_increment,
    user_id       bigint unsigned not null,
    task_id       bigint unsigned null,
    change_amount bigint          not null comment '正数入账，负数扣减',
    balance_after bigint          not null,
    reason        varchar(32)     not null comment 'generate / refund / admin',
    created_at    datetime(3)     not null default current_timestamp(3),
    primary key (id),
    key idx_user_id (user_id, id),
    key idx_task_id (task_id)
) engine = innodb;

create table deploy
(
    id         bigint unsigned not null auto_increment,
    app_id     bigint unsigned not null,
    version_id bigint unsigned not null,
    deploy_key varchar(32)     not null,
    path       varchar(512)    not null comment '部署目录',
    status     varchar(16)     not null comment 'pending / active / failed',
    created_by bigint unsigned not null,
    created_at datetime(3)     not null default current_timestamp(3),
    primary key (id),
    unique key uk_deploy_key (deploy_key),
    key idx_app_created (app_id, id)
) engine = innodb;
```

## 约定

- 对话分页游标使用自增 `id`，索引 `(app_id, id)`；`id` 单调递增，比时间戳更稳定
- 版本快照保存完整文件树 JSON，单次几 KB 到几十 KB；回滚生成新版本，不覆盖历史
- 回滚版本用 `source_version_no` 记录来源版本，`source=rollback`；历史中可以直接看出「v11 回滚自 v2」
- 被重试放弃的版本置 `abandoned=1`：内容保留、可对比，但不参与回滚；重试的起点会跳过作废版本
- `app_file` 只保存当前状态；历史在 `app_version`
- `generation_task.payload` 存任务参数 JSON（点选修改的 `{"selector":"...","tag":"h2","text":"林知远","pagePath":"/index.html"}`、重试的 `{"baseVersionNo":2}`），避免为每种任务加大段字段；`type` 区分 `generate` / `edit`
- `generation_task.agent_steps` / `repair_rounds` 记录工具循环消耗，`model` 记录实际使用的模型
- `chat_message.version_no` 记录这条消息产出的版本；回滚时删除目标版本之后的对话，重试时按它定位「回到哪一版」
- 讨论消息的 `prompt_tokens` / `completion_tokens` / `cost` / `model` / `action` 用于按轮记账；`app.requirement_brief` 保存用户确认过的需求总结
- 保存时按 `(app_id, path)` 与 `hash` 比对：新增插入、内容变化更新、消失删除，未改动文件的数据库行与自增 id 不动；整次操作在应用行锁内完成
- `deploy` 一行一次发布：`deploy_key` 唯一、`path` 指向发布目录；`app.deploy_key` 是应用固定标识，首次发布生成后不变；`app.current_deploy_id` 指向当前发布的 `deploy` 行
- 访问地址按 `app.deploy_key` 固定，内容跟随 `current_deploy_id`；切换是一次数据库更新，稳态只保留当前目录，发布记录全留；下线把 `current_deploy_id` 置空
- 金额与成本使用 `decimal(12,6)`，单位为元
- 关键路径校验一律在应用层完成，数据库约束作为兜底
