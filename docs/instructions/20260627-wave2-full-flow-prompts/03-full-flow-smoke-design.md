# 子 Agent Prompt：Full-flow Smoke 脚本设计

你是全流程 smoke 脚本设计 Agent。你的任务是设计可重复执行的 runtime smoke 脚本，先输出设计和最小脚手架建议，不要求一次性打通全部业务。

## 必须遵守

- 开始前读取并遵守 `AGENTS.md` 和三份项目必读文档。
- 从最新 `origin/meilingluo-fix` 创建独立 worktree 和 `meilingluo/wave2-full-flow-smoke-design` 分支。
- 先写或更新本任务的 `docs/instructions` 执行记录，再读代码或写文档。
- 不直接动 `main`，不 force push，不删除分支，不删除数据库卷。

## 目标

新增一份 full-flow smoke 设计文档，建议路径：

- `docs/instructions/20260627-wave2-full-flow/full-flow-smoke-design.md`

可选提出脚手架建议路径：

- `tools/full-flow-smoke/`
- 或 `tools/agent-harness-v2/src/modules/fullFlow.mjs`

脚本最终应支持：

1. 读取 gateway base URL，例如 `http://localhost:18080`。
2. 创建唯一 runId。
3. 创建/复用测试患者。
4. 调用预问诊/分诊。
5. 查询排班。
6. 创建挂号。
7. 支付账单。
8. 医生叫号/接诊。
9. 保存病历首页和诊断。
10. 创建检查/检验/处置医嘱。
11. 支付医嘱费用。
12. 执行检查/检验/处置。
13. 开处方、AI 审核、医生确认。
14. 支付处方。
15. 药房发药。
16. 病案归档。
17. 查询患者端病历和通知。
18. 输出 markdown/json 证据报告。

## 必须设计

- 每一步请求和响应如何记录。
- 失败时如何归因到模块。
- 如何跳过尚未实现的 fixture。
- 如何清理测试数据或标记测试数据。
- 如何避免把 mock / 本地状态当成功。
- 第一版 MVP 应该跑到哪一步。

## 边界

- 不改业务代码。
- 不写大而全的不可维护半成品脚本。
- 不删除数据库卷。
- 不执行破坏性 Docker 操作。

## 验收

完成时报告：

- 当前分支和 commit。
- 设计文档路径。
- 推荐脚手架路径。
- 第一版 MVP 范围。
- 后续需要哪些 fixture / internal API 支持。
