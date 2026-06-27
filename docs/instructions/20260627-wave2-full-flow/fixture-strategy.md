# Wave2 Seed / Fixture 策略

## 目标

本策略解决 full-flow smoke “功能存在但缺少稳定可测数据”的问题。当前结论是：长期 seed 只承载低风险、可复用的基础目录和演示账号；每轮 full-flow smoke 必须创建自己的业务单据，并通过业务 API 或现有内部事件消费入口推进状态。不要把已支付、已接诊、已完成、已归档等终态直接写入 SQL 来伪造成功。

## 已有 seed 现状

当前 Flyway 中已有三类数据：

- 基础目录：`catalog-service` 已有科室、员工/医生、医生 profile、排班、药品、检查/检验/处置项目、处方模板和 AI 排班建议草稿。
- 账号与患者：`auth-service` 已有医生、医技、药房、收费、处置、患者账号；`patient-service` 已有患者档案、预问诊、分诊结果和绑定关系。
- 历史业务演示数据：registration、outpatient、billing、medical-tech、treatment、pharmacy、medical-record、notification 等服务曾有大量 `initial_data_expansion` / `large_initial_data_expansion` 数据，但多个服务已存在 `V9_0_0__purge_demo_business_seed_data.sql` 删除预置业务单据、outbox/inbox、幂等和审计记录。

因此 full-flow smoke 不应依赖固定业务单据 ID，例如旧的 registration、charge_bill、visit_case、task、dispense、archive 记录。可以依赖基础目录和演示账号，也可以先查询确认它们存在；若缺失，再按本策略创建或提示缺口。

## 长期基础 seed 清单

建议进入长期 seed 的数据必须满足：跨运行复用、不会因状态推进污染下一轮、不是业务终态证据。

- 科室：临床科室至少包括呼吸内科、心血管内科、消化内科、儿科、皮肤科、耳鼻喉科；执行科室至少包括影像科、检验中心、门诊药房、收费处、门诊处置室。
- 医生与员工：每个临床科室至少 1 名可挂号医生；医技、检验、药房、收费、处置、管理员各至少 1 个 ACTIVE 员工，并绑定 auth 账号。
- 排班：每个临床科室至少未来 7 天、上午/下午各 1 个 OPEN schedule；seed 不应只覆盖固定历史日期。
- 患者账号：保留少量可登录的静态患者账号，用于手工演示；自动 smoke 不复用它们的业务单据。
- 药品：覆盖普通处方、儿科处方、高风险/需 AI 审核提示的药品；药品目录和药房库存都要有对应项。
- 医疗项目：至少覆盖一个检查、一个检验、一个处置项目，并指向正确执行科室。
- 角色账号与权限：ADMIN、DOCTOR、PATIENT、CASHIER、EXAM_DOCTOR、LAB_DOCTOR、PHARMACY、TREATMENT 等角色和权限定义保持长期 seed；权限变更测试使用临时演示角色或临时账号。
- AI 基础：prompt template、知识库/向量索引的最小可用版本、RAG 查询示例可以作为长期 seed，但不要预置“AI 已完成业务结果”当作 full-flow 通过证据。
- 通知基础：通知类型、通道占位、模板或默认路由可长期 seed；具体通知记录必须由事件或动作触发。

## 每轮临时 fixture 清单

full-flow smoke 每轮生成独立 runId，建议格式：

```text
runId = YYYYMMDDHHmmss_<6位随机串>
E2E_<runId>_<domain>_<purpose>
```

示例：

- `E2E_20260627143000_a1b2c3_patient`
- `E2E_20260627143000_a1b2c3_triage`
- `E2E_20260627143000_a1b2c3_registration`
- `E2E_20260627143000_a1b2c3_bill`
- `E2E_20260627143000_a1b2c3_rx`

每轮应创建或推进：

- 患者：注册一个新患者账号，身份证号、手机号、用户名带 runId。
- 预问诊与分诊：创建 session、追加症状消息、触发 triage，保留 AI 降级时的明确证据。
- 挂号单：按实时查询到的 OPEN schedule 创建，避免固定 scheduleId。
- 挂号收费单与支付：由挂号创建和 billing 支付接口产生，不直接插入 paid 状态。
- visitCase：由 registration paid 事实消费或内部 apply 入口创建，不直接插入。
- 初诊记录、诊断、医嘱：医生业务 API 创建或确认，分别覆盖检查/检验、处置、处方。
- 医嘱收费单与支付：由业务服务创建收费单、billing 支付推进；检查/检验、处置、处方分别验证派生任务。
- 医技任务：由支付成功事件创建，随后用医技业务 API 采样/接收/开始/完成并生成结果。
- 处置任务：由支付成功事件创建，随后用处置业务 API 接收/开始/完成并写执行记录。
- 处方与药房：医生创建、AI 审核、确认、支付处方；由 prescription paid 事实创建待发药单，再走药房业务 API 备药/发药。
- 病历与归档：生成 AI 病历草稿、医生保存正式病历、触发归档检查，满足 READY 后调用归档业务 API。
- 通知：由 AI 高风险、归档 READY 或归档完成等真实事件/动作触发，不直接插入已读/未读记录。
- 权限变更：创建临时角色或临时账号并通过 admin API 改权限，验证 permissionsVersion 和旧 token 行为。

## 清理策略

- 优先使用业务 API 撤销或关闭：未支付挂号取消、未支付账单取消、退款申请/审核、处方撤回、任务取消或终止。
- 对没有撤销 API 的临时业务数据，full-flow smoke 应记录 runId 到 evidence report，并输出可审计 cleanup SQL 建议；默认不自动执行破坏性清理。
- 清理必须按依赖倒序：通知/审计证据只标记 runId，不先删；业务终态若已经形成 outbox/inbox 证据，不为“清爽数据库”删除事件事实。
- 不执行 `docker compose down -v`，不删除数据库卷。
- 临时账号和患者建议保留 7 天或按 runId 批量禁用，避免和审计证据断链。

## 不建议直接 SQL 硬改的状态

以下状态是链路通过证据，必须由业务 API、内部事件消费入口或 test-only fixture API 推进：

- `PAID` / `SUCCEEDED` 支付事实、`PaymentSucceededEvent`、派生的 `RegistrationPaidEvent` / `PrescriptionPaidEvent`。
- registration 的 `WAITING` queue ticket、visitCase 创建与接诊状态。
- medical order 的确认状态、收费单绑定、医技/处置/处方任务创建。
- medical-tech / treatment task 的接收、开始、完成和结果。
- prescription 的 AI 审核 `READY_FOR_CONFIRM`、确认、支付、退费终态。
- pharmacy dispense order 的待发药、备药、发药、退药退款状态。
- medical-record draft final 写回、正式病历确认、archive readiness、case archive。
- notification record/delivery/cursor。
- auth permissionsVersion、role permission 替换、旧 token 失效。
- outbox/inbox/dead-letter/idempotency/audit 记录。

## Fixture 入口分级

### 必须走业务 API

这些 fixture 是用户可感知流程或权限边界，应走网关公开业务 API：

- 患者注册、登录、患者资料补全。
- 预问诊创建、追加消息、触发 triage。
- 查询科室、医生、可用排班。
- 挂号创建、取消、患者/医生查询。
- 支付公开入口：患者或收费员对 charge bill 支付、退款申请、发票/结算查询。
- 医生端初诊记录、诊断、医嘱确认、处方创建、AI 审核、处方确认、病历保存。
- 医技任务采样/接收/开始/完成、AI 初步报告审核、最终结果提交。
- 处置任务接收/开始/完成、执行记录、人工复核。
- 药房备药、发药、退药申请。
- 病案归档检查与归档。
- admin 权限变更：角色权限替换、账号角色绑定。

### 可用现有 internal API

这些入口已有服务间语义，可由 smoke harness 在具备 service token 时作为“事件消费补偿”使用，但不能跳过前置业务事实：

- `POST /api/internal/billing/charge-bills`
- `POST /api/internal/billing/charge-bills/{chargeBillId}/pay`
- `POST /api/internal/billing/charge-bills/{chargeBillId}/cancel-unpaid`
- `POST /api/internal/billing/charge-bills/{chargeBillId}/refunds`
- `POST /api/internal/registration/payments/succeeded`
- `POST /api/internal/outpatient/registration-paid-events`
- `POST /api/internal/medical-tech/payment-succeeded-events`
- `POST /api/internal/treatment/payment-succeeded-events`
- `POST /api/internal/prescription/payment-succeeded-events`
- `POST /api/internal/pharmacy/prescription-paid-events`
- `POST /api/internal/medical-record/ai-final`
- `POST /api/internal/medical-record/ai-stream-completed`
- `POST /api/internal/medical-record/archive-readiness`
- `POST /api/internal/notifications/events/notification-requested`
- `POST /api/internal/*/ops/{stream}/{eventId}/replay`

### 建议新增 test-only internal API

如果 full-flow smoke 需要稳定构造“入口状态”，可以新增 test-only fixture API，但必须满足：仅在 test/profile 或显式 `fixtures.enabled=true` 开启；需要 service token scope；所有数据带 runId；返回清理计划；不直接伪造最终成功。

- 已缴费挂号单：可用 fixture 封装“创建患者、查 schedule、创建挂号、创建/支付挂号账单、触发 registration paid、触发 outpatient visitCase”的完整组合，内部仍调用业务应用服务。
- 已接诊 visitCase：可用 fixture 在已缴费挂号单基础上调用 queue accept 或 outpatient 接诊业务动作，只产出可继续录入初诊和医嘱的状态。
- 已确认医嘱：可用 fixture 调用 outpatient 的初诊、诊断、医嘱确认逻辑，返回 medicalOrderId 与 chargeBillId；不直接写 `medical_order`。
- 已缴费检查任务：可用 fixture 调用 billing 支付并触发 medical-tech payment succeeded，返回 taskId。
- 待执行处置任务：可用 fixture 调用 billing 支付并触发 treatment payment succeeded，返回 taskId。
- 待发药处方：可用 fixture 创建处方、AI 审核、医生确认、支付并触发 prescription paid / pharmacy apply，返回 prescriptionId、chargeBillId、dispenseOrderId。
- 可归档病案材料：可用 fixture 完成支付、检查结果、处置结果、处方发药和正式病历确认，再调用 archive readiness；只允许返回 `READY` 或明确 blocking 列表，不允许直接插入 archive 成功。

## 验证命令

本任务只新增文档，不执行 Docker。建议本分支验证：

```bash
git status --short --branch
git diff -- docs/instructions/20260627-wave2-full-flow/fixture-strategy.md
git diff --check -- docs/instructions/20260627-wave2-full-flow/fixture-strategy.md
```

后续实现 fixture API 或 smoke 脚本时再补充：

```bash
node tools/agent-harness-v2/src/cli.mjs list
node tools/agent-harness-v2/src/cli.mjs guard --task wave2-full-flow --mode parallel
node tools/full-flow-smoke/src/cli.mjs --base-url <actual-gateway-url> --run-id <runId>
```
