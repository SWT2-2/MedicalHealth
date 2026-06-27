# Wave2 点火 Prompt

将下面内容复制给新的主 Agent：

```text
请先读取并遵守：
- AGENTS.md
- docs/docker-build-runbook-for-agents.md
- docs/instructions-writing-standard.md
- docs/meilingluo-development-management.md

本轮是 Wave2 全流程打通准备阶段，不是直接大范围修业务。

请先执行：
- git status --short --branch
- git branch --show-current
- git fetch origin

然后读取：

docs/instructions/20260627-wave2-full-flow-prompts/00-main-agent-dispatch.md

你是主 Agent。请按该文档分发并管理以下子任务：

- docs/instructions/20260627-wave2-full-flow-prompts/01-flow-contract.md
- docs/instructions/20260627-wave2-full-flow-prompts/02-fixture-strategy.md
- docs/instructions/20260627-wave2-full-flow-prompts/03-full-flow-smoke-design.md
- docs/instructions/20260627-wave2-full-flow-prompts/04-fixture-api-audit.md
- docs/instructions/20260627-wave2-full-flow-prompts/05-harness-extension.md
- docs/instructions/20260627-wave2-full-flow-prompts/06-evidence-report.md

要求：
- 每个子 Agent 使用独立 worktree 和 `meilingluo/<task>` 分支。
- 所有子任务从最新 `origin/meilingluo-fix` 创建。
- 未确认前不要合并回 `meilingluo-fix`。
- 不要触碰 `main`。
- 不要 force push。
- 不要删除数据库卷。
- 如果主 worktree 有用户未提交改动，必须保留，不得回退；必要时使用干净临时 worktree。

开始后先给出：
- 分工表
- 计划创建的 worktree/branch
- 各子任务 prompt 文件路径
- 第一轮验收命令
- 哪些产物是文档，哪些可以是脚手架代码
```
