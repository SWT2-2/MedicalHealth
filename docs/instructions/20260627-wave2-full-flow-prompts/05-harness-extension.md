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
