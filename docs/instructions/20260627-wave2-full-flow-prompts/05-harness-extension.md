# 子 Agent Prompt：Wave2 Harness 扩展

你是 Wave2 harness 扩展 Agent。你的任务是在现有 `agent-harness-v2` 基础上设计或实现 full-flow 静态质量门。

## 必须遵守

- 开始前读取并遵守 `AGENTS.md` 和三份项目必读文档。
- 从最新 `origin/meilingluo-fix` 创建独立 worktree 和 `meilingluo/wave2-full-flow-harness` 分支。
- 先写或更新本任务的 `docs/instructions` 执行记录，再读代码或写文档。
- 不直接动 `main`，不 force push，不删除分支，不删除数据库卷。

## 目标

扩展 harness，但保持边界：

- harness 做静态/半静态质量门。
- full-flow smoke 做真实运行态请求。
- 不把 Docker 启动、造数、HTTP 调用塞进 harness。

建议新增：

- `fullFlow` module / preset
- 或 README 中定义 full-flow preset 设计

## 检查重点

1. 患者 -> 挂号 -> 缴费 -> 队列。
2. 医生接诊 -> 病历 -> 诊断 -> 医嘱。
3. 医嘱缴费 -> 执行端任务。
4. 执行端结果 -> 医生端结果。
5. 处方确认 -> 缴费 -> 发药。
6. 归档 readiness -> 患者可见病历/通知。

## 边界

- 不替代真实 e2e smoke。
- 不把未决产品口径写成 hard fail。
- 不删除已有有效检查。
- 不为了 0 warning 隐藏真实风险。
- 默认不修改业务代码。

## 验收

完成时报告：

- 当前分支和 commit。
- 新增/调整规则。
- `node tools/agent-harness-v2/src/cli.mjs list` 是否能看到新能力，或 README 是否清晰说明设计。
- 对现有 Wave1 模块是否造成回归。
- 建议 full-flow smoke 如何消费 harness 输出。

## 执行记录

### 2026-06-27 13:44

- 操作人：Codex Harness 扩展子 Agent
- 当前 worktree：`/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth-wave2-full-flow-harness`
- 当前分支：`meilingluo/wave2-full-flow-harness`
- 当前状态：进行中
- 已做事项：
  - 已读取 `AGENTS.md`、Docker runbook、instructions 编写规范、Meilingluo 开发管理规范。
  - 已在源仓库执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 已从 `origin/meilingluo-fix` 创建独立 worktree 和分支。
- 下一步：
  - 读取 `tools/agent-harness-v2` 结构，设计或实现 full-flow 静态质量门。
  - 运行 `node tools/agent-harness-v2/src/cli.mjs list` 验证新能力或现有能力展示。
- 注意事项：
  - 不执行 Docker、不造数、不做 HTTP runtime smoke。
  - 不 push、不 merge、不 force push、不碰 `main`、不删除数据库卷。

### 2026-06-27 13:47

- 操作人：Codex Harness 扩展子 Agent
- 当前分支：`meilingluo/wave2-full-flow-harness`
- 当前状态：已完成，待用户集成确认
- 已做事项：
  - 新增 `tools/agent-harness-v2/src/modules/fullFlow.mjs`，覆盖患者挂号缴费候诊、医生接诊病历诊断医嘱、缴费后执行任务、执行结果回流、处方缴费发药、归档与通知可见性 6 个静态质量门能力。
  - 在 `tools/agent-harness-v2/src/presets/roleWorkflow.mjs` 注册 `fullFlow` 与别名 `full-flow`。
  - 在 `tools/agent-harness-v2/README.md` 记录 Wave2 full-flow gate 边界与 smoke 消费方式。
  - 已运行 `node tools/agent-harness-v2/src/cli.mjs list`、`audit --module fullFlow --format markdown`、`verify --module fullFlow --skip-build`。
- 验证结果：
  - `list` 可见 `fullFlow: Wave2 full-flow static quality gate (6 capabilities)`。
  - `verify --module fullFlow --skip-build` 返回 0；输出 0 fail、4 warn、0 info、4 pass；构建按要求跳过。
- 风险：
  - 4 个 warn 来自既有 `PharmacyWorkspace.vue` 发药/退药弱确认证据，保留为真实风险提示，不在 harness 中隐藏。
  - 未执行 Docker、造数或 HTTP runtime smoke。
