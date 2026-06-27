# Wave2 Full Flow Prompt Documents

## 元信息

- 创建时间：2026-06-27 13:22
- 创建者：Codex
- 当前 worktree：/mnt/e/dev/projects/medicalhealth/swt2-2-medicalhealth
- 当前分支：meilingluo-fix
- 目标集成分支：meilingluo-fix
- 禁止触碰分支：main
- 关联任务：为 Wave2 全流程打通前期准备生成主 Agent 与子任务 prompt 文档，并提供新的点火 prompt。

## 任务目标

- 生成 Wave2 全流程打通准备阶段的任务文档。
- 每个子任务文档明确角色、输入、输出、边界、禁止事项和验收标准。
- 让后续 Agent 通过读取文档启动任务，而不是依赖一次性 CLI prompt。
- 提供一个可复制给主 Agent 的点火 prompt。

## 开发边界

- 允许修改：
  - `docs/instructions/20260627-1322-wave2-full-flow-prompts.md`
  - `docs/instructions/20260627-wave2-full-flow-prompts/`
- 禁止修改：
  - 业务代码、测试代码、Docker 配置、数据库脚本。
  - 当前工作区已有的 patient-service 未提交修复。
- 不确定时先记录，不扩大范围。

## Git 规则

- 本次仅编写任务提示文档。
- 不 push `main`。
- 不 merge 到 `main`。
- 未经用户确认，不 merge 回 `meilingluo-fix`。
- 禁止 force push。

## Docker / 测试规则

- 本次不执行 Docker 操作。
- 不删除数据库卷。
- 不执行 `docker compose down -v`。
- 本次预期验证命令：
  - `git status --short --branch`
  - `git branch --show-current`
  - `git fetch origin`
  - 只读检查生成文档路径。

## Agent 分工提示词

见 `docs/instructions/20260627-wave2-full-flow-prompts/`。

## 执行记录

### 2026-06-27 13:22

- 操作人：Codex
- 当前分支：meilingluo-fix
- 当前状态：进行中
- 已做事项：
  - 已读取 `AGENTS.md` 和三份项目必读文档。
  - 已执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 已确认当前 worktree 存在用户正在修复的 patient-service 未提交改动，本任务不触碰。
- 下一步：
  - 写入 Wave2 主调度、子任务和点火 prompt 文档。
- 注意事项：
  - 本阶段只准备任务文档，不直接进入全流程开发或验证。
