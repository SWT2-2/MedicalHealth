# Wave2 Full Flow Prompt Set

本目录用于 Wave2 全流程打通前期准备。使用方式是：主 Agent 先读取 `00-main-agent-dispatch.md`，再把 `01` 到 `06` 的文档路径分发给对应子 Agent。子 Agent 应主动读取对应文档和项目必读文档，再开始工作。

## 文件列表

- `00-main-agent-dispatch.md`：主 Agent 调度与汇总。
- `01-flow-contract.md`：全流程契约表。
- `02-fixture-strategy.md`：seed / fixture 策略。
- `03-full-flow-smoke-design.md`：full-flow smoke 脚本设计。
- `04-fixture-api-audit.md`：fixture / internal API 可行性只读审查。
- `05-harness-extension.md`：full-flow harness 扩展。
- `06-evidence-report.md`：运行态证据报告格式。
- `99-ignition-prompt.md`：可直接复制给主 Agent 的点火 prompt。

## 总原则

- 本阶段先沉淀规则、脚本方案、数据策略和报告格式，不直接大改业务。
- 每个子任务使用独立 worktree 和 `meilingluo/<task>` 分支。
- 未经用户确认，不合并回 `meilingluo-fix`。
- 不触碰 `main`。
- 不 force push。
- 不删除数据库卷。
- 现有未提交用户改动必须保留，不得回退。
