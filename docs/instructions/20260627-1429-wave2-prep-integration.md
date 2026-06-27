# Wave2 Prep 集成收口

## 元信息

- 创建时间：2026-06-27 14:29
- 创建者：Codex
- 当前 worktree：`/mnt/e/Dev/Projects/MedicalHealth/swt2-2-medicalhealth-wave2-prep-integration`
- 当前分支：`meilingluo/wave2-prep-integration`
- 目标集成分支：`meilingluo-fix`
- 禁止触碰分支：`main`
- 关联任务：收口 Wave2 prep 阶段，把 6 个准备任务分支的成果合并成一个干净的 prep 集成分支，验证后等待确认合入 `meilingluo-fix`

## 任务目标

- 从最新 `origin/meilingluo-fix` 创建干净集成 worktree。
- 合并 6 个 Wave2 prep 子任务分支。
- 只解决 prep 文档/脚手架层面的冲突。
- 生成 `docs/instructions/20260627-wave2-full-flow/prep-integration-summary.md`。
- 完成指定 harness 和静态验证。

## 开发边界

- 允许修改：
  - `docs/instructions/**`
  - `tools/agent-harness-v2/**`
- 禁止修改：
  - 业务后端实现
  - 业务前端实现
  - 数据库 migration
  - Docker/Compose 运行态配置
- 不确定时只记录，不扩大到业务修复。

## Git 规则

- 当前分支从 `origin/meilingluo-fix` 创建。
- 不 push `main`。
- 不 merge 到 `main`。
- 未经用户确认，不 merge 回 `meilingluo-fix`。
- 禁止 force push。

## Docker / 测试规则

- 本阶段默认不跑 Docker。
- 不删除数据库卷。
- 不执行 `docker compose down -v`。
- 本次预期验证命令：
  - `git diff --check`
  - `node tools/agent-harness-v2/src/cli.mjs list`
  - `node tools/agent-harness-v2/src/cli.mjs verify --module patient --skip-build`
  - `node tools/agent-harness-v2/src/cli.mjs verify --module billing --skip-build`
  - `node tools/agent-harness-v2/src/cli.mjs verify --module doctor --skip-build`
  - `node tools/agent-harness-v2/src/cli.mjs verify --module execution --skip-build`
  - `node tools/agent-harness-v2/src/cli.mjs verify --module medicalRecordArchive --skip-build`
  - `for f in tools/agent-harness-v2/src/**/*.mjs; do node --check "$f" || exit 1; done`

## Agent 分工提示词

无。

## 执行记录

### 2026-06-27 14:29

- 操作人：Codex
- 当前分支：`meilingluo/wave2-prep-integration`
- 当前状态：进行中
- 已做事项：
  - 已读取 AGENTS 和三份项目必读文档。
  - 已执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 已读取 Wave2 主调度和 6 个子任务 prompt。
  - 已创建干净集成 worktree。
- 下一步：
  - 合并 6 个 Wave2 prep 子任务分支。
  - 处理 prep 文档/脚手架冲突。
- 注意事项：
  - 不开始正式 Wave2 业务修复。
  - 不 push、不 merge 回 `meilingluo-fix`。

### 2026-06-27 14:29

- 操作人：Codex
- 当前分支：`meilingluo/wave2-prep-integration`
- 当前状态：集成完成，等待验证
- 已做事项：
  - 已无冲突合并 6 个 Wave2 prep 子任务分支。
  - 已新增 `docs/instructions/20260627-wave2-full-flow/prep-integration-summary.md`。
  - 已确认合并范围只包含 prep 文档和 `agent-harness-v2` 静态质量门。
- 下一步：
  - 运行 `git diff --check`。
  - 运行 harness list 和 Wave1 模块回归。
  - 对 `tools/agent-harness-v2/src/**/*.mjs` 执行 `node --check`。
- 注意事项：
  - 本阶段未执行 Docker。
  - 本阶段未改 backend/frontend 业务实现。
