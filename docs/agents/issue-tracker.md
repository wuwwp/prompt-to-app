# Issue tracker

在 `wuwwp/prompt-to-app` 的 GitHub Issues 中管理工单和规格，使用 `gh` CLI 操作。

- 创建和读取工单分别用 `gh issue create` 和 `gh issue view`。列出工单用 `gh issue list`，按需筛选状态和标签。
- 使用 GitHub 原生子工单和依赖关系记录父子关系与阻塞。无法使用原生功能时，在正文顶部写 `Part of #<parent>` 或 `Blocked by: #<issue>`。
- 用 `gh issue comment` 添加评论，用 `gh issue edit` 修改标签。关闭工单前先评论说明原因。
- 发布到 issue tracker 时创建 GitHub issue。读取相关 ticket 时用 `gh issue view` 查看正文、标签和评论。

**PRs as a request surface: no.**
