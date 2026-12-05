# 预览、发布与下载

> 何时读：改预览服务、签名令牌、编辑器注入、发布切换、下线或源码下载时。

## 调用链

**预览**

```
平台生成地址 /preview/{appId}/latest/{token}/
  → PreviewServer（8081）校验 HMAC 令牌
  → latest：取应用当前最新版本，读快照（有缓存）
  → ?edit=1：PreviewEditor 给 HTML 注入 /editor.js
  → 其余资源原样返回；页面内资源必须用相对路径，令牌随路径带到子资源
```

`/preview/{appId}/{versionNo}/{token}/` 固定某一版；平台返回的地址一律用 `latest`。编辑脚本通过 `postMessage` 上报选择器上下文，平台校验来源。

**发布**

```
DeployController → DeployService
  → 读版本快照（拒绝已作废版本）
  → 写入 {deployRoot}/{publishKey}/ 临时目录，再整体改名
  → 插入 deploy 记录
  → 一次更新 app.current_deploy_id（首次发布同时生成 app.deploy_key）
  → 切换成功后删除上一版目录
```

**访问**

```
GET /apps/{deploy_key}/
  → 8081 解析 deploy_key → app（进程内缓存 30 秒）
  → app.current_deploy_id 为空：410
  → 否则读当前发布目录；未知标识与路径穿越：404
```

**下载**：`GET /api/apps/{id}/versions/{versionNo}/download` 从版本快照打包，排除 `editor.js`、`.env`、`node_modules/`、`dist/`、`build/`；文件名用 RFC 5987 编码。

## 状态与数据

- `app.deploy_key`：首次发布生成，之后不变；访问地址按它固定
- `app.current_deploy_id`：当前发布的 `deploy.id`；置空即下线
- `app.deployed_at`：最近发布时间
- `deploy`：一行一次发布，`status` 取 `pending` / `active` / `failed`，`path` 指向发布目录
- 稳态只保留当前发布目录；历史 `deploy` 行保留，但旧目录已删除

## 失败边界

- 写目录失败：不更新 `app.current_deploy_id`，地址继续指向旧版
- 切换是一次数据库更新：访问方只会看到完整旧版或完整新版，没有半成品窗口
- 切换成功后才删上一版目录；删除失败不影响访问
- 下线：当前发布置空，地址返回 410；重新发布即可恢复
- 作废版本不可发布；不存在的版本与越界路径返回 404
- 固定地址没有独立的「发布回滚」；切回旧版 = 先在版本列表回滚，再发布

## 改动禁区

- 编辑脚本只在 `PreviewEditor` 注入；快照、下载、部署目录保持纯净
- 发布与预览共用 8081 源、同一套签名与路径规则，不要为其中一个单独加规则
- 发布目录必须先写完整再整体改名，不允许在目标目录里原地改
- 页面内资源使用相对路径；绝对路径会绕过令牌与路径校验
- 发布缓存只在发布或下线时主动失效；多实例部署最多晚 30 秒
- Nginx 只做 TLS 与转发，产物仍由后端 8081 提供，安全头只有一份

## 关键文件

- `PreviewServer` / `PreviewEditor`：令牌校验、latest 解析、脚本注入
- `DeployController` / `DeployService`：发布、下线、当前发布切换
- `VersionArchive`：源码 ZIP 打包与排除规则
- `deploy/nginx/onetoall.conf`：分源与 TLS 示例
