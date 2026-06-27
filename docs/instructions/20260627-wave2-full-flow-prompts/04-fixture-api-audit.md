# 子 Agent Prompt：Fixture / Internal API 可行性审查

你是 fixture / 内部测试接口可行性 Agent。你的任务是只读审查当前后端是否已有适合测试注入的内部接口、事件注入点或服务方法。

## 必须遵守

- 开始前读取并遵守 `AGENTS.md` 和三份项目必读文档。
- 从最新 `origin/meilingluo-fix` 创建独立 worktree 和 `meilingluo/wave2-fixture-api-audit` 分支。
- 先写或更新本任务的 `docs/instructions` 执行记录，再读代码或写文档。
- 不直接动 `main`，不 force push，不删除分支，不删除数据库卷。

## 目标

新增一份 fixture API 可行性报告，建议路径：

- `docs/instructions/20260627-wave2-full-flow/fixture-api-audit.md`

重点模块：

- registration-service
- billing-service
- outpatient-service
- medical-tech-service
- treatment-service
- prescription-service
- pharmacy-service
- medical-record-service
- notification-service

## 必须回答

- 哪些状态可以通过现有公开 API 准备。
- 哪些状态必须跨多个角色才能准备。
- 哪些状态适合新增 test-only internal endpoint。
- 哪些状态绝不能直接 SQL 修改。
- 哪些事件已有 outbox / inbox 机制可复用。
- 需要新增哪些最小 fixture 能力。

## 边界

- 本任务只读，不改业务代码。
- 不新增接口。
- 不执行 Docker。
- 不 merge / push `main`。

## 验收

完成时报告：

- 当前分支和 commit。
- 报告路径。
- 每个模块的建议：
  - 复用现有 API
  - 新增 test-only internal API
  - 需要产品/架构决策
  - 暂不建议 fixture
- 最高优先级的 3-5 个 fixture 能力。
