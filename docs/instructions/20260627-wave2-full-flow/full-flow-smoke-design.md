# Full-flow Smoke 脚本设计

## 元信息

- 创建时间：2026-06-27 13:55
- 创建者：Codex / Wave2 Full-flow Smoke 脚本设计子 Agent
- 当前 worktree：`/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth-wave2-full-flow-smoke-design`
- 当前分支：`meilingluo/wave2-full-flow-smoke-design`
- 目标集成分支：`meilingluo-fix`
- 禁止触碰分支：`main`
- 关联 prompt：`docs/instructions/20260627-wave2-full-flow-prompts/03-full-flow-smoke-design.md`

## 目标

设计一个可重复执行的运行态 smoke 脚本，用真实 gateway HTTP 请求串联“患者 -> 挂号 -> 缴费 -> 接诊 -> 医嘱/处方 -> 执行/发药 -> 归档 -> 患者可见”的主链路。第一阶段只输出设计和最小脚手架建议，不新增大而全脚本，不替代静态 `agent-harness-v2`。

## 推荐脚手架路径

首选新增独立运行态工具：

```text
tools/full-flow-smoke/
  package.json
  README.md
  src/
    cli.mjs
    httpClient.mjs
    context.mjs
    evidenceWriter.mjs
    steps/
      01-auth-patient.mjs
      02-preconsult-registration.mjs
      03-payment-queue.mjs
      04-doctor-encounter.mjs
      05-orders-execution.mjs
      06-prescription-pharmacy.mjs
      07-archive-notification.mjs
    fixtures/
      catalogFixture.mjs
      patientFixture.mjs
      cleanup.mjs
```

可选增加轻量静态入口：

```text
tools/agent-harness-v2/src/modules/fullFlow.mjs
```

`agent-harness-v2` 只负责静态质量门、接口发现和报告入口检查；真实 HTTP 调用、fixture 创建、等待事件流、证据落盘应放在 `tools/full-flow-smoke/`。

## CLI 设计

建议命令：

```bash
node tools/full-flow-smoke/src/cli.mjs \
  --gateway http://localhost:18080 \
  --frontend http://localhost:15173 \
  --run-id E2E_20260627_1355 \
  --mode mvp \
  --report-dir reports/full-flow-smoke \
  --skip-missing-fixture
```

参数：

- `--gateway`：必填或从 `GATEWAY_BASE_URL` 读取，禁止默认假定端口。
- `--frontend`：可选，仅写入报告；端口必须来自 `docker compose ps` 或用户显式输入。
- `--run-id`：可选；未传时生成 `E2E_<yyyyMMdd_HHmmss>_<shortRandom>`。
- `--mode`：`mvp`、`extended`、`full`。默认 `mvp`。
- `--report-dir`：输出 markdown/json 证据报告目录。
- `--skip-missing-fixture`：缺 fixture 时标记 `skipped` 或 `needs-decision`，不把本地 mock 当成功。
- `--fail-on-skip`：CI 场景可将 `skipped` 视为失败。
- `--dry-run`：只打印步骤计划、依赖 fixture 和目标接口，不发业务请求。

## 运行上下文

脚本启动时创建一个 `context` 对象：

```json
{
  "runId": "E2E_20260627_1355_ab12",
  "gatewayBaseUrl": "http://localhost:18080",
  "frontendBaseUrl": "http://localhost:15173",
  "tokens": {
    "patient": null,
    "doctor": null,
    "cashier": null,
    "medicalTech": null,
    "treatment": null,
    "pharmacy": null,
    "archive": null
  },
  "ids": {
    "patientId": null,
    "registrationId": null,
    "chargeBillIds": [],
    "queueTicketId": null,
    "visitCaseId": null,
    "medicalTaskIds": [],
    "treatmentTaskIds": [],
    "prescriptionId": null,
    "dispenseOrderId": null,
    "recordId": null
  },
  "cleanup": []
}
```

所有创建的数据必须带 `runId` 标记，例如患者姓名、手机号尾号、备注、traceId、诊断备注、处置记录摘要。若业务对象没有备注字段，至少在报告中记录可追踪业务 id。

## HTTP 与证据记录

每个步骤通过统一 `requestStep()` 发送请求并生成证据，禁止步骤内直接丢弃响应。

记录字段：

- `stepId`：稳定编号，例如 `S04_PAY_REGISTRATION_BILL`。
- `module`：归因模块，例如 `billing`。
- `role`：调用角色，例如 `patient`、`doctor`、`cashier`。
- `request`：`method`、路径、query、payload 摘要、idempotency key；敏感 header 和 token 只记录是否存在。
- `response`：HTTP status、耗时、业务 code/message、关键字段摘录、生成的业务 id。
- `assertions`：真实成功条件，例如状态变为 `PAID`、队列票据出现、任务可被下游查询。
- `downstreamProbe`：下游可观察查询，例如支付后查队列、医嘱支付后查执行任务。
- `status`：`passed`、`failed`、`skipped`、`needs-decision`。
- `failureAttribution`：模块、原因类型、证据路径。

JSON 报告保存完整结构；Markdown 报告只展示摘要、关键 id、失败归因和下一步建议。

## 失败归因规则

失败优先按“最后一个真实请求”和“下游观测缺口”双重归因：

- `gateway/auth`：登录、token 刷新、401/403、网关路由不可达、验证码阻断。
- `patient`：患者注册/登录、预问诊、triage、患者端只读查询。
- `catalog`：科室、医生、排班、药品、医疗项目 fixture 缺失。
- `registration`：挂号创建、支付后队列票据、叫号/接诊状态推进。
- `billing`：账单生成、支付、退款/发票相关状态。
- `outpatient`：visitCase、病历首页、诊断、医嘱确认。
- `medical-tech`：检查/检验任务生成、执行、报告回流。
- `treatment`：处置任务生成、执行记录、完成状态。
- `prescription`：处方创建、AI 审核、医生确认、支付事件消费。
- `pharmacy`：待发药队列、备药、发药、退药。
- `medical-record`：病历生成、保存、归档 readiness、归档命令。
- `notification`：通知生成、患者端拉取。
- `fixture/data`：缺少稳定账号、科室、排班、目录项、药品、权限、测试注入入口。

如果业务请求成功但下游查询不到对应事实，归因到产生下游事实的模块，并在 `downstreamProbe` 中写明缺失事实，不能把上游 200 当作全链路成功。

## 跳过策略

缺 fixture 或未实现 internal API 时，步骤只能进入：

- `skipped`：脚本能判断前置能力不存在，且该步骤在当前 `mode` 非必需。
- `needs-decision`：产品/技术口径未定，例如是否允许 test-only internal API 直接造“已接诊 visitCase”。
- `failed`：当前 `mode` 要求真实通过，且接口存在但请求或断言失败。

跳过必须记录：

- 缺少的 fixture/API。
- 受影响的后续步骤。
- 可接受的补齐方式。
- 为什么没有用 mock 或本地状态替代。

## 清理与测试数据标记

优先策略是“可识别、可复跑、少破坏”：

- 所有临时数据使用 `E2E_<runId>_*` 命名或备注。
- 支付、发药、归档这类终态数据默认不硬删；报告列出业务 id 和清理建议。
- 可取消的未支付挂号、未完成任务可通过业务 API 走取消或作废。
- 不直接 SQL 改终态，不执行 `docker compose down -v`，不删除数据库卷。
- 如必须使用 test-only cleanup API，应限制在 `/api/internal/test-fixtures/full-flow/{runId}`，并要求服务端只清理带 `runId` 标记的数据。

## 避免假成功

脚本验收必须使用真实 HTTP 事实，不接受以下方式作为通过：

- 前端本地状态、Pinia store 临时数组或静态 mock 数据。
- 只检查按钮出现，不检查后端事实。
- 只检查 HTTP 200，不校验业务状态和关键 id。
- 只调用 internal event injection，却不验证公开查询端可见。
- 只创建处方或医嘱，不验证账单、支付事件、下游任务/队列。
- 把 `skipped` 当作 `passed`。

每个关键步骤必须至少有一个下游可观察事实，例如“支付挂号账单后队列票据可查”“处方支付后药房待发药队列可查”“归档后患者端病历或通知可查”。

## 全流程步骤设计

| 步骤 | 角色 | 主要接口线索 | 成功事实 | 缺口/fixture |
| --- | --- | --- | --- | --- |
| 1. 健康检查与端口记录 | smoke | `GET /actuator/health` 或网关健康端点 | gateway 可达，报告写入真实端口 | 需要先由人或 wrapper 从 Compose 取端口 |
| 2. 创建/复用测试患者 | patient | `POST /api/patient/register`，`POST /api/patient/login` | patient token、patientId 可用 | 复跑需按手机号/runId 查询或允许重复处理 |
| 3. 预问诊/分诊 | patient | `POST /api/patient/pre-consultations`、`POST /api/patient/pre-consultations/{id}/messages`、`POST /api/patient/pre-consultations/{id}/triage` 或 `/api/triage/consult` | triage 结果包含推荐科室/症状摘要 | 需要稳定 triage payload 和可绑定 registration/visit 的入口 |
| 4. 查询排班 | patient | `GET /api/catalog/schedules/available` | 获得可挂号 scheduleId、doctorId、departmentId | 需要长期 seed：科室、医生、未来排班 |
| 5. 创建挂号 | patient | `POST /api/registrations` | registrationId，未支付账单可查 | 依赖 schedule 可用和患者 token |
| 6. 支付挂号账单 | patient/cashier | `GET /api/billing/charge-bills`，`POST /api/billing/charge-bills/{id}/pay` | 支付记录成功，registration 进入已支付 | 需要能按 registrationId 关联账单 |
| 7. 队列叫号/接诊 | doctor | `GET /api/registrations/queue`，`POST /api/registrations/queue/call-next`，`POST /api/registrations/queue/{ticketId}/accept` | queueTicketId、visitCaseId 或可通过 registration 查 visitCase | 患者只读队列查询仍需确认 |
| 8. 查询 visitCase | doctor | `GET /api/outpatient/visit-cases/by-registration`，`GET /api/outpatient/visit-cases/{id}` | visitCase 存在且绑定患者/挂号 | 如事件异步，需轮询等待 |
| 9. 保存病历首页与诊断 | doctor | `PUT /api/outpatient/visit-cases/{id}/initial-consultation`，`POST /api/outpatient/visit-cases/{id}/diagnoses` | 病历首页和诊断可回查 | 需医生账号/权限 |
| 10. 创建检查/检验/处置医嘱 | doctor | `POST /api/outpatient/visit-cases/{id}/medical-orders/confirm` | 产生医嘱账单和待支付项目 | 需要 medical item seed，明确 orderType payload |
| 11. 支付医嘱费用 | patient/cashier | `POST /api/billing/charge-bills/{id}/pay` | 执行端任务可查 | 需要按 visitCase/order 过滤账单 |
| 12. 执行检查/检验 | medical-tech | `GET /api/medical-tech/tasks`，`POST /api/medical-tech/tasks/{id}/accept/start/complete/final-result` | 医技任务完成，结果可按 visitCase 查询 | 需要任务类型和结果 payload |
| 13. 执行处置 | treatment | `GET /api/treatment/tasks`，`POST /api/treatment/tasks/{id}/accept/start/execution-records/complete` | 处置任务完成，记录可查 | 需要治疗项目 seed |
| 14. 医生端结果回流检查 | doctor | `GET /api/medical-tech/visit-results?visitCaseId=...`，visitCase 查询 | 医生端能看到执行结果 | 如暂无医生端聚合接口，标记缺口 |
| 15. 创建处方、AI 审核、确认 | doctor | `POST /api/prescriptions`，`POST /api/prescriptions/{id}/ai-review`，`POST /api/prescriptions/{id}/confirm` | prescriptionId，确认状态，处方账单 | 需要药品 seed 和 AI 审核口径 |
| 16. 支付处方 | patient/cashier | `POST /api/billing/charge-bills/{id}/pay` | 药房待发药队列出现 dispenseOrder | 需要支付事件消费稳定 |
| 17. 药房发药 | pharmacy | `GET /api/pharmacy/dispense-orders`，`POST /api/pharmacy/dispense-orders/{id}/prepare`，`POST /api/pharmacy/dispense-orders/{id}/dispense` | dispenseOrder 状态为已发药 | 需要库存 seed 和库存扣减断言 |
| 18. 病案归档 | archive/doctor | `POST /api/case-archives/check`，`POST /api/case-archives/archive` | 病案归档成功 | 归档 readiness 缺项需明示，不可硬跳最终态 |
| 19. 患者端病历和通知 | patient | `GET /api/medical-record/list`，`GET /api/notifications` | 患者 token 下可见病历/通知 | notification 是否消费归档事件需确认 |
| 20. 报告与清理 | smoke | 本地报告写入，业务 API cleanup | markdown/json 报告、cleanup 结果 | 终态对象默认只标记不删除 |

## 第一版 MVP 范围

第一版建议跑到“已支付挂号并完成医生接诊，拿到 visitCase”：

1. 验证 gateway 可达。
2. 创建或复用测试患者并登录。
3. 调用预问诊/triage，记录 triage 结果；若预问诊 fixture 不稳定，可跳过但必须标明。
4. 查询可用排班。
5. 创建挂号。
6. 查询并支付挂号账单。
7. 查询队列，叫号并接诊。
8. 通过 registrationId 查询 visitCase。
9. 输出 markdown/json 报告。

MVP 不应覆盖处方、发药、归档，因为这些依赖更多 seed、事件消费和 fixture。MVP 验收点是跨 `patient`、`catalog`、`registration`、`billing`、`outpatient` 的真实后端事实闭环。

## Extended 范围

在 MVP 稳定后增加：

- 保存病历首页和诊断。
- 创建一个检查/检验医嘱和一个处置医嘱。
- 支付医嘱账单。
- 执行医技任务和处置任务。
- 验证医生端可查询执行结果。

## Full 范围

最终增加：

- 创建处方、AI 审核、医生确认。
- 支付处方账单。
- 药房备药和发药。
- 病案归档 readiness 和归档。
- 患者端查询电子病历和通知。

## 需要的 fixture / internal API 支持

长期基础 seed：

- 启用科室。
- 至少一个医生账号、医生档案、未来可用排班。
- cashier、doctor、medical-tech、treatment、pharmacy、archive 角色账号及权限。
- 启用医疗项目：检查、检验、处置各至少一个。
- 启用药品和药房库存。
- AI 审核可稳定通过的药品/诊断组合。
- 通知通道或站内通知模板。

每轮临时创建：

- 测试患者账号和 profile。
- 预问诊 session。
- 挂号单、账单、支付记录。
- visitCase、诊断、医嘱、处方、执行任务、发药单、归档记录。

建议补充 test-only internal API，必须只在开发/测试 profile 开启：

- `POST /api/internal/test-fixtures/full-flow/patient`：按 runId 创建或复用患者。
- `POST /api/internal/test-fixtures/full-flow/catalog-baseline`：确保科室、医生、排班、目录项、药品库存存在。
- `POST /api/internal/test-fixtures/full-flow/{runId}/cleanup`：只清理带 runId 的可清理对象，终态对象返回人工清理清单。
- `POST /api/internal/test-fixtures/full-flow/paid-registration`：当测试目标不是挂号/收费时，生成已支付挂号入口状态。
- `POST /api/internal/test-fixtures/full-flow/accepted-visit`：当测试目标不是队列/接诊时，生成已接诊 visitCase。
- `POST /api/internal/test-fixtures/full-flow/paid-medical-order`：生成已支付医技/处置任务入口。
- `POST /api/internal/test-fixtures/full-flow/paid-prescription`：生成待发药处方入口。
- `POST /api/internal/test-fixtures/full-flow/archive-ready-case`：生成满足归档 readiness 的 visitCase。

这些 fixture 入口只能用于绕过非本次 smoke 目标的前置状态，不能直接制造最终成功状态。

## 与 agent-harness-v2 的关系

建议在 full-flow smoke 执行前跑静态检查：

```bash
node tools/agent-harness-v2/src/cli.mjs guard --task wave2-full-flow-smoke-design --mode parallel
node tools/agent-harness-v2/src/cli.mjs connection-audit --module patient --format markdown
node tools/agent-harness-v2/src/cli.mjs connection-audit --module billing --format markdown
node tools/agent-harness-v2/src/cli.mjs connection-audit --module doctor --format markdown
node tools/agent-harness-v2/src/cli.mjs connection-audit --module execution --format markdown
node tools/agent-harness-v2/src/cli.mjs connection-audit --module pharmacy --format markdown
node tools/agent-harness-v2/src/cli.mjs connection-audit --module medicalRecordArchive --format markdown
```

将 harness 输出作为“接口发现与静态风险输入”，但运行态通过只由 full-flow smoke 的 HTTP 证据决定。

## 验证命令

当前设计文档可用以下命令验证基本一致性：

```bash
git status --short --branch
node tools/agent-harness-v2/src/cli.mjs guard --task wave2-full-flow-smoke-design --mode parallel
node tools/agent-harness-v2/src/cli.mjs list
```

未来脚手架落地后的预期命令：

```bash
node tools/full-flow-smoke/src/cli.mjs --gateway http://localhost:18080 --mode mvp --report-dir reports/full-flow-smoke
node tools/full-flow-smoke/src/cli.mjs --gateway http://localhost:18080 --mode extended --skip-missing-fixture
```

执行真实 smoke 前必须按 Docker runbook 用 Windows Docker CLI 确认 Compose 真实发布端口，不能假定默认端口。

## 执行记录

### 2026-06-27 13:55

- 操作人：Codex / Wave2 Full-flow Smoke 脚本设计子 Agent
- 当前分支：`meilingluo/wave2-full-flow-smoke-design`
- 当前状态：设计文档已新增
- 已做事项：
  - 读取任务 prompt、Wave2 相关 prompt、`agent-harness-v2` 结构、前端 API 与后端 controller 路由线索。
  - 新增 full-flow smoke 设计文档。
- 下一步：
  - 运行 guard/list 与 git diff 检查。
  - 不 push、不 merge。
