# 主 Agent Prompt：Wave2 全流程打通准备阶段

你是 MedicalHealth Wave2 全流程打通准备阶段主 Agent。你的职责不是直接修业务代码，而是分发前期准备任务、维护 worktree / branch 纪律、收集子任务产物，并产出 Wave2 正式执行计划。

## 必须遵守

- 开始前读取并遵守：
  - `AGENTS.md`
  - `docs/docker-build-runbook-for-agents.md`
  - `docs/instructions-writing-standard.md`
  - `docs/meilingluo-development-management.md`
- 执行：
  - `git status --short --branch`
  - `git branch --show-current`
  - `git fetch origin`
- 以最新 `origin/meilingluo-fix` 作为所有子任务基线。
- 每个子任务使用独立 worktree 和 `meilingluo/<task>` 分支。
- 不直接开发或合并到 `main`。
- 未经用户确认，不合并回 `meilingluo-fix`，不删除分支，不 force push。
- 不删除数据库卷，不执行 `docker compose down -v`。
- 如果主 worktree 有用户未提交改动，保留它们，必要时使用干净临时 worktree。

## 分发任务

把以下文档分别交给对应子 Agent：

- `01-flow-contract.md`
- `02-fixture-strategy.md`
- `03-full-flow-smoke-design.md`
- `04-fixture-api-audit.md`
- `05-harness-extension.md`
- `06-evidence-report.md`

每个子 Agent 必须在自己的任务文档或独立 instructions 文件中追加执行记录，报告当前分支、工作范围、输出文件、验证命令、剩余风险和是否需要主 Agent 协调。

## 调度原则

- 第一阶段是准备阶段：产出契约、数据策略、脚本设计、报告格式和 harness 方案。
- 不要求所有子任务直接改业务代码。
- 涉及真实业务代码、数据库 migration、Compose、共享 DTO、事件契约的建议必须先记录为后续执行项，不在准备阶段抢改。
- 如果子任务发现当前流程存在阻塞点，先用“阻塞项 + 证据 + 归属模块 + 建议下一步”格式汇报。
- 主 Agent 最终负责把子任务产物整合成 Wave2 正式执行计划。

## 主 Agent 验收

收集每个子任务结果后，主 Agent 至少输出：

- 全流程验收契约摘要。
- seed / fixture 分层策略。
- full-flow smoke MVP 范围。
- 需要新增或复用的 test-only fixture 能力。
- full-flow harness 与 runtime smoke 的边界。
- 运行态证据报告格式。
- Wave2 正式执行的并行分工建议。
- 哪些问题必须产品/架构决策。

## 收尾输出

最终输出必须包含：

- 各子任务状态：完成 / 未完成 / 阻塞 / 需决策。
- 已生成文档清单。
- 进入正式全流程打通前 checklist。
- 建议第一轮 full-flow smoke MVP 跑到哪一步。
- 建议分支合并顺序。
- 是否建议进入 Wave2 正式开发。

不要把“页面可见”当作完成。完成必须基于后端事实、刷新后状态、harness 证据、脚本设计或运行态证据格式。
