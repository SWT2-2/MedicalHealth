# 远程分支清理

## 元信息

- 创建时间：2026-06-27 15:03
- 创建者：Codex
- 当前 worktree：/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth
- 当前分支：meilingluo-fix
- 目标集成分支：meilingluo-fix
- 禁止触碰分支：main
- 关联任务：查看远程仓库分支，清理老旧且稳定不再需要的分支；只能操作 meilingluo 前缀分支。

## 任务目标

- 拉取最新远程分支信息。
- 仅审计 `meilingluo/` 前缀远程分支。
- 判断候选分支是否已经合入 `origin/meilingluo-fix`。
- 删除确认已合入且不再需要保留的远程个人功能分支。
- 汇报删除分支、合并状态、恢复方式和未处理分支。

## 开发边界

- 允许修改：
  - `docs/instructions/20260627-1503-remote-branch-cleanup.md`
  - 远程 `meilingluo/` 前缀个人功能分支
- 禁止修改：
  - 业务代码
  - `main`
  - 非 `meilingluo/` 前缀分支
  - `meilingluo-fix` 集成分支
- 不确定时先记录，不擅自扩大范围。

## Git 规则

- 不 push `main`。
- 不 merge 到 `main`。
- 不 merge 回 `meilingluo-fix`。
- 禁止 force push。
- 删除远程分支前必须确认分支名和合并状态。

## Docker / 测试规则

- 本任务不执行 Docker 构建或运行。
- 本次预期验证命令：
  - `git branch -r --merged origin/meilingluo-fix`
  - `git branch -r --no-merged origin/meilingluo-fix`
  - `git ls-remote --heads origin`

## Agent 分工提示词

无。

## 执行记录

### 2026-06-27 15:03

- 操作人：Codex
- 当前分支：meilingluo-fix
- 当前状态：进行中
- 已做事项：
  - 已读取项目必读文档。
  - 已执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 已确认本地 `meilingluo-fix` 落后 `origin/meilingluo-fix` 4 个提交，本任务不做本地合并。
- 下一步：
  - 审计远程 `meilingluo/` 前缀分支合并状态。
- 注意事项：
  - 只允许删除已合入稳定线且属于 `meilingluo/` 前缀的远程功能分支。

### 2026-06-27 15:05

- 操作人：Codex
- 当前分支：meilingluo-fix
- 当前状态：已完成
- 已做事项：
  - 已删除远程分支：
    - `meilingluo/admin-connection-anti-fake-closure`
    - `meilingluo/admin-workspace-repair`
    - `meilingluo/global-notification-center`
    - `meilingluo/login-captcha`
    - `meilingluo/pharmacy-closed-loop`
    - `meilingluo/wave1-integration`
  - 删除前确认这些分支相对 `origin/meilingluo-fix` 的独立提交数为 0。
  - 已执行 `git fetch origin --prune` 并复查远端分支。
- 保留事项：
  - 保留 `meilingluo/cleanup-harness-skills`，因为它相对 `origin/meilingluo-fix` 还有 1 个未合入提交。
- 恢复方式：
  - 如需恢复已删除远程分支，可用删除前记录的提交重新推送，例如 `git push origin <commit>:refs/heads/<branch>`。
- 注意事项：
  - 本任务未删除本地分支或 worktree。
  - 本任务未修改业务代码、未触碰 `main`、未合并 `meilingluo-fix`。
  - 最终复查 `meilingluo-fix` 已与 `origin/meilingluo-fix` 对齐，工作区仅新增本 instructions 文件。

### 2026-06-27 15:08

- 操作人：Codex
- 当前分支：meilingluo-fix
- 当前状态：已更正
- 已做事项：
  - 按用户要求删除远程分支 `meilingluo/cleanup-harness-skills`。
  - 撤回上一轮对近期分支的删除操作，已恢复：
    - `meilingluo/admin-connection-anti-fake-closure` -> `7af386c`
    - `meilingluo/admin-workspace-repair` -> `37dca39`
    - `meilingluo/global-notification-center` -> `18943c5`
    - `meilingluo/login-captcha` -> `d89da47`
    - `meilingluo/pharmacy-closed-loop` -> `09393f9`
    - `meilingluo/wave1-integration` -> `be8b2db`
  - 已执行 `git fetch origin --prune` 并用 `git ls-remote --heads origin 'refs/heads/meilingluo*'` 复查。
- 最终远端状态：
  - 保留 `meilingluo-fix`。
  - 保留上述已恢复的 6 个 `meilingluo/` 功能分支。
  - 删除 `meilingluo/cleanup-harness-skills`。
- 注意事项：
  - 本次更正未删除本地分支或 worktree。
  - 本次更正未触碰 `main`、未 force push。
