# 清理旧 Harness 与过期 Evidence

## 元信息

- 创建时间：2026-06-28 10:52
- 创建者：Codex
- 当前 worktree：/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth
- 当前分支：meilingluo-fix
- 目标集成分支：meilingluo-fix
- 禁止触碰分支：main
- 关联任务：删除旧版 harness 和明显不会再用到的 smoke evidence 记录，保留仍有查看价值的记录；用户明确要求不用新建分支，直接在本地当前分支修改、提交并推送。

## 任务目标

- 删除旧版 `tools/agent-harness`。
- 删除旧版 `medicalhealth-frontend-reconnector` 与 `medicalhealth-frontend-reconnector-anti-fake-success` skill。
- 将仍有查看价值的 anti-fake / role closure / failure pattern 参考资料保留到 v2 skill。
- 清理已被完整报告覆盖的中间 smoke evidence，保留 MVP 通过报告和最新完整 Extended-E 运行态报告。
- 提交并推送到 `meilingluo-fix`。

## 开发边界

- 允许修改：
  - `tools/agent-harness`
  - `tools/agent-skills`
  - `reports/full-flow-smoke`
  - `docs/instructions`
- 禁止修改：
  - 业务代码
  - `main` 分支
- 不确定时先记录，不擅自扩大范围。

## Git 规则

- 用户本次明确覆盖默认分支规则：不新建功能分支，直接在当前 `meilingluo-fix` 修改、提交并推送。
- 不 push `main`。
- 不 merge 到 `main`。
- 禁止 force push。
- 保留无关未跟踪文件，不纳入提交。

## 预期提交拆分

- `chore(agent-tools): remove legacy harness and stale evidence`：旧 harness/skill 清理、v2 references 保留、过期 evidence 删除。

## Docker / 测试规则

- 不执行 Docker 构建。
- 不删除数据库卷。
- 不执行 `docker compose down -v`。
- 本次预期验证命令：
  - `npm --prefix tools/full-flow-smoke run check`
  - `node tools/agent-harness-v2/src/cli.mjs list`
  - `python3 /home/meilingluo/.codex-pinai/skills/.system/skill-creator/scripts/quick_validate.py tools/agent-skills/medicalhealth-frontend-reconnector-v2`

## Agent 分工提示词

无。

## 执行记录

### 2026-06-28 10:52

- 操作人：Codex
- 当前分支：meilingluo-fix
- 当前状态：进行中
- 已做事项：
  - 已执行 `git status --short --branch`，当前分支与 `origin/meilingluo-fix` 同步。
  - 已执行 `git branch --show-current`，当前为 `meilingluo-fix`。
  - 已执行 `git fetch origin`。
  - 已确认当前旧版 harness/skill 为 tracked 文件。
  - 已确认 `reports/full-flow-smoke/` 中 runtime evidence 也为 tracked 文件。
- 下一步：
  - 迁移仍有价值的 references 到 v2 skill。
  - 删除旧 harness/skill 和被完整报告覆盖的中间 evidence。

### 2026-06-28 10:58

- 操作人：Codex
- 当前分支：meilingluo-fix
- 当前状态：验证完成，准备提交
- 已做事项：
  - 已将旧 anti-fake skill 中仍有查看价值的 `anti-fake-success-checklist.md`、`failure-patterns.md`、`role-closure-checklist.md` 迁移到 `tools/agent-skills/medicalhealth-frontend-reconnector-v2/references/`。
  - 已删除旧 `tools/agent-harness`。
  - 已删除旧 `tools/agent-skills/medicalhealth-frontend-reconnector` 和 `tools/agent-skills/medicalhealth-frontend-reconnector-anti-fake-success`。
  - 已删除 dry-run 与中间 Extended-A 到 Extended-D evidence。
  - 已保留 MVP 通过 evidence：`reports/full-flow-smoke/wave2-full-flow-20260627-155848-fd3d8e.evidence.json` 和 `.md`。
  - 已保留最新完整 runtime evidence：`reports/full-flow-smoke/wave2-full-flow-20260627-230846-7c2c1a.evidence.json` 和 `.md`。
  - 已更新 v2 README 和 v2 skill，明确 v2 是当前入口。
- 验证结果：
  - `npm --prefix tools/full-flow-smoke run check` 通过。
  - `node tools/agent-harness-v2/src/cli.mjs list` 通过。
  - `python3 /home/meilingluo/.codex-pinai/skills/.system/skill-creator/scripts/quick_validate.py tools/agent-skills/medicalhealth-frontend-reconnector-v2` 通过。
- 注意事项：
  - `docs/instructions/20260628-1035-docker-latest-local-rebuild.md` 是无关未跟踪文件，本次不纳入提交。
