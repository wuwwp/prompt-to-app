# 器材应用验收定位修复复跑方法

## 目标

确认自动验收不会把页面上的视觉提示文字误当成真实 `placeholder` 属性，也不会在多个表单控件之间盲目猜测。器材题的真实需求来自 `scripts/eval/holdout.json`，不要改写题目文字。

## 第一层，快速回归

在仓库根目录执行：

```powershell
mvn -o -f backend/pom.xml "-Dtest=BrowserAcceptanceTest,AcceptanceServiceTest" test
```

预期结果是 7 项测试全部通过。随后执行完整后端测试：

```powershell
mvn -o -f backend/pom.xml test
```

## 第二层，单控件最小复现

临时测试页面只放一个可见输入框和一个登记按钮。输入框有可访问标签和稳定 ID，但故意没有 `placeholder` 属性：

```html
<label for="equipment-input">器材名称</label>
<input id="equipment-input">
<button id="btn-register" type="button">登记借出</button>
<div id="result"></div>
```

用下面的验收计划调用真实 `BrowserAcceptance.run`，不要只在测试里复制一段 Playwright 选择器：

```json
{
  "checks": [
    {
      "requirement": "点「登记借出」新增一行，显示完整器材名。",
      "steps": [
        {"action":"fill","by":"placeholder","target":"请输入器材名称","value":"测试相机"},
        {"action":"click","by":"text","target":"登记借出"},
        {"action":"expect_visible","by":"text","target":"测试相机"}
      ]
    }
  ]
}
```

预期结果是填写步骤回退到唯一可见输入框，登记后能看到“测试相机”。再增加第二个可见输入框，重复同一计划，预期结果应为定位失败或未验证，不能把任意一个输入框当作目标。

## 第三层，真实器材留出题

启动本地后端、预览服务和浏览器运行检查。评测账号使用专用账号，密码通过环境变量传入，不要写进命令历史或文档。

```powershell
mvn -f backend/pom.xml dependency:build-classpath '-Dmdep.outputFile=target/eval-classpath.txt'
$env:EVAL_JAVA_CP = (Get-Content -Raw backend/target/eval-classpath.txt).Trim()
$env:EVAL_BROWSER_CHANNEL = 'msedge'
node scripts/eval/run.mjs --suite holdout --only equipment --timeout 1200 --out scripts/eval/.eval/holdout-equipment-locator-fixed.jsonl
```

检查输出 JSONL：

- 任务 185 的自动验收不应再出现“填写「请输入器材名称」”的失败步骤。
- “新增两种器材并刷新保留”应为 `PASSED`。
- “归还一条只移除目标且刷新后仍移除”应为 `PASSED`。
- 任务 186 的旧记录、数量变化、归还和刷新检查应为 `PASSED`。
- 器材阶段不应出现 `FALSE_PASS` 或 `FALSE_FAIL`。
- 报告中若出现定位失败，必须明确写出控件不唯一或快照中不存在，不能归因成生成物功能失败。

保留 JSONL、截图和浏览器状态文件。将新结果与 `holdout-equipment-retest-2026-12-09.corrected.jsonl` 对照，确认差异来自定位修复而不是重新生成了不同作品。

## 失败排查顺序

1. 先看任务的 `acceptanceChecks`，确认首个失败步骤和 `by`、`target`。
2. 查看生成草稿的 HTML，确认输入框是否有真实 `placeholder`、关联 `label` 和稳定 `id`。
3. 确认页面只有一个可见输入控件时才允许回退。
4. 若任务 185 仍失败，保存 `browser.inspect` 的 ARIA 快照与控件清单，检查模型是否继续引用不存在的 placeholder。
5. 修复后重新跑同一版本和同一题目，再决定是否需要新的模型调用。
