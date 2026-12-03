alter table app
    add column current_deploy_id bigint unsigned null comment '当前发布的 deploy.id' after deployed_at;

update app a
    join (select app_id, max(id) as deploy_id from deploy group by app_id) d
    on d.app_id = a.id
set a.current_deploy_id = d.deploy_id;
