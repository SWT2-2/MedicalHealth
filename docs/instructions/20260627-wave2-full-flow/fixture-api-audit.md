# Wave2 Fixture / Internal API 可行性审查

## 元信息

- 创建时间：2026-06-27 13:44
- 创建者：Codex Wave2 Fixture / Internal API 可行性审查 Agent
- 当前 worktree：`/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth-wave2-fixture-api-audit`
- 当前分支：`meilingluo/wave2-fixture-api-audit`
- 目标集成分支：`meilingluo-fix`
- 禁止触碰分支：`main`
- 关联 prompt：`docs/instructions/20260627-wave2-full-flow-prompts/04-fixture-api-audit.md`

## 审查结论

当前后端已经具备较完整的业务公开 API、服务间 internal API、outbox/inbox 表和部分 ops replay/skip 能力。Wave2 fixture 不应通过 SQL 直接改核心状态，而应优先编排现有公开 API 与服务间事件入口；只在“创建稳定跨模块起点”“快速推进已验证状态机”“注入可重放事件”这三类场景新增 test-only internal endpoint。

最高风险点是：一次完整门诊流需要患者、医生、收费员、医技/治疗/药房、病历归档等多角色协作；如果 fixture 绕过任何一个领域服务直接 SQL 改状态，会破坏 outbox/inbox、归档就绪和幂等记录。

## 每个模块建议分类

| 模块 | 建议分类 | 现有可复用能力 | 不足与建议 |
| --- | --- | --- | --- |
| registration-service | 复用现有 API，少量 test-only internal API | 公开挂号、取消、队列 call/skip/accept/complete；internal `/api/internal/registration/payments/succeeded`；outbox `RegistrationCreatedEvent`、`RegistrationPaidEvent`、`RegistrationCancelledEvent`、`QueueChangedEvent` | 建议新增测试专用“创建已支付挂号并等待 visit case”编排能力，不建议直接写 `registration` 或 `queue_ticket` 状态 |
| billing-service | 复用现有 API，新增 test-only internal API | 公开/内部创建费用、支付、退费、发票、结算；internal charge/refund 接口；outbox `ChargeBillCreatedEvent`、`PaymentSucceededEvent`、`Refund*Event`、`Settlement*Event` | 建议新增测试专用“按 businessType 创建并支付账单”能力，封装幂等键和事件派发；不要 SQL 写 `PAID`/`SUCCEEDED` |
| outpatient-service | 复用现有 API，新增 test-only internal API | internal `/api/internal/outpatient/registration-paid-events` 创建 visit case；公开初诊、诊断、AI 建议、医嘱确认；outbox `VisitCaseCreatedEvent`、`MedicalOrderConfirmedEvent` | 建议新增“visit case + 诊断 + 指定类型医嘱确认”的 fixture 编排；是否允许直接创建 visit case 需 test-only 边界 |
| medical-tech-service | 复用现有 API，少量 test-only internal API | internal 支付成功/退款终态事件；公开采样、接收、开始、完成、AI 报告、最终结果；outbox `MedicalTechTaskCreatedEvent`、`MedicalTechTaskCompletedEvent`、`MedicalTechRefund*Event` | 建议 fixture 只从 payment succeeded 事件创建任务，再走公开状态机；可新增“完成检查并确认最终结果”测试编排 |
| treatment-service | 复用现有 API，少量 test-only internal API | internal 支付成功/退款终态事件；公开接收、开始、完成、执行记录、纠错、人工复核；outbox `TreatmentTaskCreatedEvent`、`TreatmentCompletedEvent`、`TreatmentRefund*Event` | 建议 fixture 从 payment succeeded 事件创建任务，再走公开状态机；纠错/复核适合保留公开 API 测试 |
| prescription-service | 复用现有 API，新增 test-only internal API | 公开处方草稿、AI 审核、确认、撤回；internal 支付成功/退款终态、撤回补偿重试；outbox `PrescriptionConfirmedEvent`、`PrescriptionPaidEvent`、`PrescriptionWithdrawnEvent`、`PrescriptionRefund*Event` | 建议新增“创建处方并确认后生成/支付账单”的编排能力；不建议直接改 `PrescriptionStatus`/payment read model |
| pharmacy-service | 复用现有 API，新增 test-only internal API | internal `/prescription-paid-events` 创建发药单、退款终态；公开库存、备药、发药、退药；outbox `DispenseCompletedEvent`、`PharmacyReturn*Event` | 建议新增“确保测试药品库存充足”和“处方已支付到待发药”的 fixture 能力；库存可走公开 API，不直接 SQL 改库存 |
| medical-record-service | 复用现有 API，需要产品/架构决策 | 公开病历生成/保存、归档检查、归档；internal AI final、AI stream completed、archive-readiness；medical-record/notification 有 ops replay/skip | 归档依赖多模块 readiness。建议仅新增 test-only readiness 聚合/重置能力；不要直接 SQL 写 `ARCHIVED` |
| notification-service | 复用现有 internal API，暂不建议 fixture | internal notification-requested 发布通知；公开 latest/pull/mark-read；internal ops list/replay/skip；表含 outbox/inbox/投递 | 通知通常是副作用验证，不应作为主流程 fixture 起点；可复用 ops 能力做证据修复 |

## 可通过现有公开 API 准备的状态

- 挂号：患者创建/取消挂号，医生或候诊角色推进队列 call、skip、recall、accept、complete。
- 收费：患者/收费员查询费用、支付费用、申请退费；收费员审批/拒绝/手工关闭退费、开票、结算。
- 门诊：医生保存初诊、诊断、AI 建议，确认检查/检验/治疗/处方类医嘱。
- 医技：技师采样、接收、开始、完成任务，创建/生成/复核 AI 报告，确认最终结果。
- 治疗：治疗师接收、开始、完成任务，创建执行记录、纠错、处理人工复核。
- 处方：医生创建草稿、AI 审核、确认、撤回。
- 药房：药师维护库存、备药、发药、发起/完成退药。
- 病历：医生生成/保存确认病历，执行归档检查和归档。
- 通知：用户拉取、标记已读；服务间可发布 notification-requested。

## 必须跨多个角色才能准备的状态

- “已支付挂号并进入门诊”：患者挂号 -> billing 创建/支付挂号费 -> registration internal payment succeeded -> outpatient internal registration paid -> 医生接诊。
- “医嘱产生执行任务”：医生确认医嘱 -> billing 创建检查/检验/治疗/处方费用 -> 患者/收费员支付 -> 对应 medical-tech/treatment/prescription internal payment succeeded。
- “处方到药房发药”：医生处方确认 -> billing 支付处方账单 -> prescription 变 PAID -> prescription outbox/integration 调 pharmacy prescription-paid -> 药师备药/发药。
- “退费闭环”：患者或服务申请退费 -> 收费员审批或手工关闭 -> billing 发布退款终态 -> 下游 prescription/medical-tech/treatment/pharmacy 更新退款/取消/人工关闭状态。
- “病历可归档”：医生确认病历 -> billing、medical-tech、treatment、pharmacy 等模块更新 archive-readiness -> medical-record check/archive。

## 适合新增 test-only internal endpoint 的状态

- 稳定创建“已支付挂号 + visit case”的流程起点，返回 registrationId、visitCaseId、patientId、doctorStaffId。
- 稳定创建“指定 businessType 的已支付 charge bill”，自动派发或同步调用目标模块 payment succeeded internal API。
- 稳定创建“门诊医嘱并支付到下游任务/处方草稿”的组合 fixture，避免测试脚本重复处理 Idempotency-Key、traceId、service token。
- 稳定推进 medical-tech/treatment/pharmacy 到典型已完成状态，内部仍调用公开 ApplicationService 状态机，禁止直接 repository 改状态。
- 测试专用 archive-readiness reset/seed，用于构造归档阻断、警告、可归档三类状态，必须通过 medical-record 的 readiness API 或 ApplicationService。

## 绝不能直接 SQL 修改的状态

- `registration.status`、`registration.payment_status`、`queue_ticket.status`：这些状态会影响队列事件和 outpatient visit case。
- `charge_bill.status`、`payment_record.status`、`refund_record.status`：这些状态是下游任务、处方、药房和归档 readiness 的事件源。
- `visit_case.status`、`medical_order` 相关确认状态：直接修改会绕过账单创建和 order outbox。
- `medical_tech_task.status`、`treatment_task.status`、`prescription.status`、`prescription_payment_read_model`：直接修改会绕过 inbox 幂等、任务创建、退款终态和通知。
- `dispense_order.status`、`pharmacy_return_record.status`、库存数量：直接修改可能破坏库存扣减、发药完成事件和退药账单。
- `medical_record_draft.status`、`medical_record.status`、`case_archive.status`、`case_archive_readiness`：直接修改会绕过 AI 完成事件、归档检查和多模块 readiness 聚合。
- `outbox_event`、`outbox_delivery`、`inbox_event`：除 ops replay/skip 外不应手写；测试注入事件应经 internal API 或 outbox publisher。

## Outbox / Inbox 可复用点

- registration-service：outbox publisher/dispatcher 发布挂号和队列事件；payment succeeded internal 入口会 dispatch 新事件。
- billing-service：outbox dispatcher 将支付和退款终态分发到 registration、prescription、medical-tech、treatment、pharmacy，并写 medical-record archive-readiness。
- outpatient-service：确认 visit case 和 medical order 后发布 `VisitCaseCreatedEvent`、`MedicalOrderConfirmedEvent`。
- medical-tech-service：payment/refund internal 入口写 inbox；任务完成、退款完成/手工关闭写 outbox，并更新 medical-record archive-readiness。
- treatment-service：payment/refund internal 入口写 inbox；任务完成、执行纠错、人工复核、退款终态写 outbox，并更新 medical-record archive-readiness。
- prescription-service：payment/refund internal 入口写 inbox；确认、支付、撤回、退款终态写 outbox，已支付事件可驱动 pharmacy。
- pharmacy-service：prescription-paid/refund internal 入口写 inbox；发药完成和退药终态写 outbox，并更新 medical-record archive-readiness。
- medical-record-service：AI final/stream completed 和 archive-readiness internal API；ops controller 支持 outbox/inbox list/replay/skip。
- notification-service：notification-requested internal API；ops controller 支持 notification outbox/inbox list/replay/skip。

## 最高优先级 fixture 能力

1. `createPaidRegistrationVisitCase`：用公开挂号 + billing 支付 + internal event 链生成稳定 `visitCaseId`，作为完整门诊流入口。
2. `createPaidMedicalOrderTarget`：给定 `visitCaseId` 和 order type，确认医嘱、创建账单、支付并返回 medical-tech/treatment/prescription 目标 id。
3. `createPaidPrescriptionDispenseOrder`：创建并确认处方、支付处方账单、驱动 pharmacy prescription-paid，返回 `prescriptionId`、`dispenseOrderId`。
4. `completeExecutionDomainTask`：按模块调用公开状态机完成 medical-tech/treatment/pharmacy 任务，并同步 archive-readiness。
5. `seedArchiveReadinessScenario`：通过 medical-record readiness API 构造 `BLOCKING`、`WARNING`、`READY` 三类归档测试场景。

## 本次只读验证 / 检索命令

未执行 Docker、未运行测试、未连接数据库。本次审查使用以下只读命令：

```bash
git status --short --branch
git branch --show-current
git fetch origin
rg --files backend-services | rg '(registration|billing|outpatient|medical-tech|treatment|prescription|pharmacy|medical-record|notification)-service/.+\\.(java|sql|yml|xml)$'
rg -n '@RestController|@RequestMapping|@PostMapping|@PutMapping|@PatchMapping|@DeleteMapping|internal|Outbox|outbox|Inbox|inbox|publish|@EventListener' backend-services/*-service/src/main -g '*.java'
rg -n 'outbox|inbox|domain_event|event|status|enum|CHECK|CREATE TABLE' backend-services/*-service/src/main/resources -g '*.sql'
rg --files backend-services/{registration,billing,outpatient,medical-tech,treatment,prescription,pharmacy,medical-record,notification}-service/src/main/java | rg '/controller/.*\\.java$'
rg -n 'publish\\(|recordInboxIfNew|OutboxEventPublisher|OutboxDispatcher|EventOps|payment-succeeded|refund-terminal|archive-readiness|prescription-paid|registration-paid|notification-requested' backend-services/{registration,billing,outpatient,medical-tech,treatment,prescription,pharmacy,medical-record,notification}-service/src/main/java -g '*.java'
```

## 执行记录

### 2026-06-27 13:44

- 操作人：Codex Wave2 Fixture / Internal API 可行性审查 Agent
- 当前分支：`meilingluo/wave2-fixture-api-audit`
- 当前状态：已完成只读审查，未提交
- 已做事项：
  - 已追加 prompt 执行记录。
  - 已检索重点模块 Controller、ApplicationService 事件发布、outbox/inbox schema 与状态枚举。
  - 已新增本报告。
- 下一步：
  - 等待主 Agent 或用户决定是否将这些建议转为 fixture/harness 实现任务。
- 注意事项：
  - 本任务未修改业务代码，未新增接口，未执行 Docker，未 push/merge。
