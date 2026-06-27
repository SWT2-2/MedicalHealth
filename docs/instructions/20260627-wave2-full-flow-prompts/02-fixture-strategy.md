# 子 Agent Prompt：Seed / Fixture 策略

你是测试数据与 fixture 策略 Agent。你的任务是解决“功能做了但缺少可测数据”的问题。

## 必须遵守

- 开始前读取并遵守 `AGENTS.md` 和三份项目必读文档。
- 从最新 `origin/meilingluo-fix` 创建独立 worktree 和 `meilingluo/wave2-fixture-strategy` 分支。
- 先写或更新本任务的 `docs/instructions` 执行记录，再读代码或写文档。
- 不直接动 `main`，不 force push，不删除分支，不删除数据库卷。

## 目标

新增一份 seed / fixture 策略文档，建议路径：

- `docs/instructions/20260627-wave2-full-flow/fixture-strategy.md`

请盘点：

- 当前 Flyway seed / demo data 中已有的数据。
- 全流程需要但不稳定或缺失的数据：
  - 科室
  - 医生
  - 排班
  - 患者账号
  - 药品
  - 医疗项目
  - 角色账号
  - 权限
  - 通知模板或通道占位
- 哪些适合做长期基础 seed。
- 哪些适合由 full-flow smoke 每轮临时创建。
- 哪些适合用测试注入 / fixture 创建入口状态。

## 必须输出

- 基础 seed 清单。
- 每轮测试数据命名规范，例如 `E2E_<runId>_*`。
- 清理策略。
- 不建议直接 SQL 硬改的状态。
- 可以提供 fixture 的模块入口：
  - 已缴费挂号单
  - 已接诊 visitCase
  - 已确认医嘱
  - 已缴费检查任务
  - 待执行处置任务
  - 待发药处方
  - 可归档病案材料

## 边界

- 默认只写文档和建议，不直接改 migration。
- 不删除数据库卷。
- 不伪造最终成功状态。
- 不执行 Docker。

## 验收

完成时报告：

- 当前分支和 commit。
- 文档路径。
- 需要长期 seed 的清单。
- 需要临时 fixture 的清单。
- 哪些 fixture 必须走业务 API。
- 哪些可以用 test-only internal API。
