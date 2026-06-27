# Wave2 Prep 集成收口总结

## 元信息

- 创建时间：2026-06-27 14:29
- 创建者：Codex
- 当前 worktree：`/mnt/e/Dev/Projects/MedicalHealth/swt2-2-medicalhealth-wave2-prep-integration`
- 当前分支：`meilingluo/wave2-prep-integration`
- 目标集成分支：`meilingluo-fix`
- 禁止触碰分支：`main`
- 范围：只集成 Wave2 prep 文档和 harness 静态质量门，不开始正式业务修复

## 已合并分支和 Commit

| 分支 | 子任务 commit | 集成 merge commit | 内容 |
| --- | --- | --- | --- |
| `meilingluo/wave2-flow-contract` | `6ba74f3 docs(flow): define wave2 full-flow contract` | `6e8a5cb merge: wave2 flow contract prep` | 17 步全流程契约 |
| `meilingluo/wave2-fixture-strategy` | `8534b96 docs(wave2): define fixture strategy` | `928adca merge: wave2 fixture strategy prep` | seed / fixture 分层策略 |
| `meilingluo/wave2-full-flow-smoke-design` | `c7a830f docs(wave2): design full-flow smoke` | `54629bb merge: wave2 full-flow smoke design prep` | runtime smoke 设计和 MVP 范围 |
| `meilingluo/wave2-fixture-api-audit` | `ff7de4f docs(wave2): audit fixture api options` | `da7ab3d merge: wave2 fixture api audit prep` | fixture/internal API 可行性审查 |
| `meilingluo/wave2-full-flow-harness` | `558b3ae feat(harness): add wave2 full-flow gate` | `7dcabae merge: wave2 full-flow harness prep` | `agent-harness-v2` 的 `fullFlow` 静态质量门 |
| `meilingluo/wave2-evidence-report` | `111a310 docs(wave2): define evidence report format` | `40cbf74 merge: wave2 evidence report prep` | markdown/json 运行态证据报告格式 |

冲突处理情况：6 个子任务分支均由 `ort` 策略无冲突合并。未做业务代码修复，未改 backend/frontend 业务实现，未改 migration，未执行 Docker。

## 产物清单

- `docs/instructions/20260627-wave2-full-flow/flow-contract.md`
- `docs/instructions/20260627-wave2-full-flow/fixture-strategy.md`
- `docs/instructions/20260627-wave2-full-flow/full-flow-smoke-design.md`
- `docs/instructions/20260627-wave2-full-flow/fixture-api-audit.md`
- `docs/instructions/20260627-wave2-full-flow/evidence-report-format.md`
- `docs/instructions/20260627-wave2-full-flow/prep-integration-summary.md`
- `docs/instructions/20260627-wave2-full-flow/02-fixture-strategy-agent-record.md`
- `tools/agent-harness-v2/src/modules/fullFlow.mjs`
- `tools/agent-harness-v2/src/presets/roleWorkflow.mjs`
- `tools/agent-harness-v2/README.md`

## 全流程契约摘要

Wave2 “全流程打通”定义为同一个患者、同一次挂号、同一个 `visitCaseId` 从患者端进入，经过挂号收费、队列接诊、医生诊疗、医嘱收费、执行结果、处方收费、药房发药、正式病历和病案归档后，患者端能读取归档后电子病历和通知。

主链路分为 17 步：

1. 患者注册/登录
2. AI 预问诊/分诊
3. 排班推荐
4. 挂号
5. 挂号缴费
6. 候诊/叫号/接诊
7. 病历首页
8. 诊断
9. 检查/检验/处置医嘱
10. 医嘱缴费
11. 检查/检验/处置执行
12. 结果回流医生端
13. 处方开立、AI 审核、医生确认
14. 处方缴费
15. 药房发药
16. 病案归档
17. 患者端可见电子病历和通知

验收必须基于后端命令返回、刷新后的读模型、Outbox/Inbox 事件结果或可查询业务事实。页面可见、HTTP 200、本地 store 状态、静态 mock、未刷新成功提示都不能单独作为完成证据。

## Fixture / Seed 决策摘要

长期 seed 只承载低风险、可复用、不会被流程推进污染的数据：

- 科室、医生/员工、未来 OPEN 排班。
- 演示患者账号、医生/收费/医技/检验/处置/药房/管理员角色账号和权限。
- 药品目录与库存、检查/检验/处置项目、处方模板。
- AI prompt / 知识库最小可用数据。
- 通知类型、模板或通道占位。

每轮 full-flow smoke 必须创建自己的 `E2E_<runId>_*` 临时业务数据，包括患者、预问诊、挂号、账单、支付记录、候诊票、`visitCase`、诊断、医嘱、执行任务、处方、发药单、病历、归档和通知。

禁止直接 SQL 硬改以下终态或核心事实：

- `PAID` / `SUCCEEDED` 支付事实。
- 候诊票、`VisitCase`、接诊状态。
- 医嘱确认、收费单绑定、执行任务创建。
- 医技/处置任务完成和结果。
- 处方 AI 审核、确认、支付。
- 药房备药、发药、退药退款和库存事实。
- 正式病历、归档 readiness、case archive、通知投递。
- outbox/inbox/dead-letter/idempotency/audit 记录。

优先复用现有公开 API 和 internal event 入口。若新增 test-only fixture API，必须默认关闭，仅 test/profile 或显式 `fixtures.enabled=true` 开启，要求 service token scope，所有数据带 runId，并返回清理计划。

最高优先级 fixture 能力：

1. `createPaidRegistrationVisitCase`
2. `createPaidMedicalOrderTarget`
3. `createPaidPrescriptionDispenseOrder`
4. `completeExecutionDomainTask`
5. `seedArchiveReadinessScenario`

## Full-flow Smoke MVP 建议

第一轮 MVP 只跑到“挂号缴费后完成叫号/接诊，并能按 registration 查询到 `visitCaseId`”：

1. 解析并记录真实 gateway/frontend 端口。
2. 检查 gateway 可达。
3. 创建或复用测试患者并真实登录。
4. 执行预问诊/triage；如果能力不稳定，只能标记 `skipped` 或 `needs-decision`。
5. 查询可用排班。
6. 创建挂号。
7. 查询并支付挂号账单。
8. 查询队列、叫号、接诊。
9. 通过 `registrationId` 查询 `visitCaseId`。
10. 输出 markdown/json 证据报告。

MVP 覆盖 `patient`、`catalog`、`registration`、`billing`、`outpatient` 的真实后端事实闭环。医嘱、执行、处方、药房、归档放到 extended/full 阶段，避免一次性脚本过大。

## Harness 与 Runtime Smoke 边界

`tools/agent-harness-v2` 新增 `fullFlow` / `full-flow` 静态质量门，用于检查全流程各段的后端 controller、前端 API、workflow store 和页面控件证据。

Harness 负责：

- 静态/半静态能力扫描。
- 输出 full-flow segment manifest。
- 保留 `backend missing / needs decision`、P1 warning 和 product decision 风险。
- 为 runtime smoke 提供预检矩阵。

Runtime smoke 负责：

- Docker/Compose 运行态端口。
- 可逆造数和 fixture 编排。
- 认证 HTTP 请求。
- 异步事件轮询和下游事实查询。
- markdown/json evidence report。
- 清理或残留数据风险记录。

Harness 不启动 Docker、不造数、不发 HTTP 请求、不替代真实 e2e smoke。

## Evidence Report 格式位置

运行态证据报告格式位于：

- `docs/instructions/20260627-wave2-full-flow/evidence-report-format.md`

建议每次 smoke 生成：

- `reports/full-flow-smoke/<runId>.evidence.json`
- `reports/full-flow-smoke/<runId>.evidence.md`

步骤状态只允许：

- `pending`
- `passed`
- `failed`
- `skipped`
- `needs-decision`

失败归因必须落到明确领域：`patient`、`registration`、`billing`、`outpatient`、`medical-tech`、`treatment`、`prescription`、`pharmacy`、`medical-record`、`notification`、`gateway/auth`、`fixture/data`。

## 进入正式 Wave2 开发的 Checklist

- [ ] 确认是否将 `meilingluo/wave2-prep-integration` 合入 `meilingluo-fix`。
- [ ] 确认第一轮 runtime smoke MVP 只到 `visitCaseId`，不扩到医嘱/处方/归档。
- [ ] 确认 `tools/full-flow-smoke/` 是否作为正式 runtime smoke 脚手架路径。
- [ ] 确认是否新增 test-only fixture API 及其启用边界。
- [ ] 确认基础 seed 中未来 OPEN 排班、医生账号、收费/医生权限是否稳定。
- [ ] 确认 evidence report 输出目录是否使用 `reports/full-flow-smoke/`。
- [ ] 确认 Docker 运行态验证由正式开发分支执行，本 prep 集成阶段不跑 Docker。

## 需要产品/架构决策的问题

- 患者端是否必须具备只读候诊队列位置/叫号状态；若需要，应新增患者可访问只读 API，不能复用医生队列权限。
- 已支付退号退款终态推进是否纳入 Wave2 正向 smoke，还是单列退款/负向链路。
- `notification-service` 是否直接消费通用 `CaseArchivedEvent`，还是由 medical-record 通过现有通知请求形成闭环。
- pharmacy 发药/退药确认风险是否阻塞 MVP，还是保留到 full 阶段处理。
- test-only fixture API 是否允许新增；若允许，需要明确 profile/config/scope/cleanup。
- 终态业务数据是否默认保留审计证据，还是提供受限 cleanup API 做 runId 清理。

## 建议下一批正式开发任务

1. `meilingluo/wave2-full-flow-smoke-mvp`：实现 `tools/full-flow-smoke/` MVP，覆盖患者登录、排班、挂号、挂号缴费、队列接诊、`visitCaseId` 查询和 evidence report。
2. `meilingluo/wave2-registration-fixture`：实现或补齐 `createPaidRegistrationVisitCase` test-only 编排能力，严格封装业务服务和事件入口。
3. `meilingluo/wave2-seed-readiness`：做基础 seed readiness 检查，覆盖未来 OPEN 排班、医生/收费/医技/处置/药房账号、目录项和药品库存。
4. `meilingluo/wave2-harness-smoke-bridge`：让 runtime smoke 消费 `connection-audit --module fullFlow --format json`，把静态 gap 和 runtime failure 分开报告。
5. `meilingluo/wave2-execution-prescription-extended`：在 MVP 稳定后扩展医嘱支付、执行任务、处方支付和药房待发药。
6. `meilingluo/wave2-archive-notification-full`：最后补病案归档 readiness、归档命令、患者病历和通知可见性。

## 当前建议

建议合入 `meilingluo-fix`，但只作为 Wave2 prep 集成结果。正式业务修复应另开新分支，从 `origin/meilingluo-fix` 或合并后的 `meilingluo-fix` 派生。

6 个 prep 子任务 worktree 可以在确认 `meilingluo/wave2-prep-integration` 已保留全部产物后回收；建议只回收 worktree，保留分支，直到 prep 集成分支合入并完成一次远端同步确认。
