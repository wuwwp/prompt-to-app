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
    gen_type    varchar(32)     not null default 'multi_file' comment 'multi_file / vue_project',
    status      varchar(32)     not null default 'draft' comment 'draft / generating / ready / failed',
    cover_url   varchar(512)    not null default '' comment '封面',
    deploy_key  varchar(32)     null comment '最近一次部署标识',
    deployed_at datetime(3)     null comment '最近部署时间',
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
    hash       char(64)        not null default '' comment '内容 SHA-256',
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
    id                bigint unsigned not null auto_increment,
    app_id            bigint unsigned not null,
    user_id           bigint unsigned not null,
    type              varchar(16)     not null comment 'generate / edit / build / deploy',
    status            varchar(16)     not null comment 'queued / running / succeeded / failed / canceled',
    progress          tinyint         not null default 0 comment '0-100',
    model             varchar(64)     not null default '',
    prompt_tokens     int             not null default 0,
    completion_tokens int             not null default 0,
    cost              decimal(12, 6)  not null default 0 comment '元',
    error_message     varchar(1024)   not null default '',
    idempotency_key   varchar(64)     null comment '防重复提交',
    started_at        datetime(3)     null,
    finished_at       datetime(3)     null,
    created_at        datetime(3)     not null default current_timestamp(3),
    updated_at        datetime(3)     not null default current_timestamp(3) on update current_timestamp(3),
    primary key (id),
    unique key uk_idempotency (idempotency_key),
    key idx_app_created (app_id, id),
    key idx_status_created (status, created_at)
) engine = innodb;

create table chat_message
(
    id         bigint unsigned not null auto_increment,
    app_id     bigint unsigned not null,
    user_id    bigint unsigned not null,
    role       varchar(16)     not null comment 'user / assistant / system',
    content    mediumtext      not null,
    task_id    bigint unsigned null,
    created_at datetime(3)     not null default current_timestamp(3),
    primary key (id),
    key idx_app_id (app_id, id)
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
