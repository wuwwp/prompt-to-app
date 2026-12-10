create table model_budget_bucket (
    bucket_key varchar(80) primary key,
    used_nano bigint not null default 0
);

create table model_call (
    id char(36) primary key,
    budget_day date not null,
    workflow_key varchar(80) not null,
    task_id bigint null,
    model varchar(64) not null,
    stage varchar(24) not null,
    input_bound int not null,
    output_limit int not null,
    reserved_nano bigint not null,
    cost_nano bigint null,
    prompt_tokens int null,
    completion_tokens int null,
    created_at timestamp(3) not null default current_timestamp(3),
    index idx_model_call_workflow (workflow_key),
    index idx_model_call_day (budget_day)
);
