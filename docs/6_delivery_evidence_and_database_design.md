# 数据库设计、交付材料与演示证据索引

本文档用于答辩和交付验收，说明完整门诊链路的核心数据关系、关键状态字段、演示证据和范围边界。业务链路操作步骤见 `docs/4_complete_workflow_chains.md`，逐条验证待办和结果见 `docs/5_workflow_validation_todo.md`。

## 1. 交付入口

- 需求来源：`docs/1_requirements.md`
- 完整链路操作文档：`docs/4_complete_workflow_chains.md`
- 链路验证待办和证据：`docs/5_workflow_validation_todo.md`
- 新设备启动文档：`docs/quick-start-new-device.md`
- 运行验证报告目录：`output/runtime-validation/`
- 浏览器验证材料目录：`output/playwright/`
- API 文档入口：`http://localhost:8080/doc.html`
- OpenAPI JSON：`http://localhost:8080/v3/api-docs`
- 前端入口：`http://localhost:5173/login`

## 2. 总体 ER 关系

```mermaid
erDiagram
  PATIENT_PROFILE ||--o{ PRE_CONSULTATION_SESSION : owns
  PRE_CONSULTATION_SESSION ||--o{ PRE_CONSULTATION_MESSAGE : contains
  PRE_CONSULTATION_SESSION ||--o{ TRIAGE_RESULT : produces
  PATIENT_PROFILE ||--o{ REGISTRATION : registers
  REGISTRATION ||--|| QUEUE_TICKET : creates
  REGISTRATION ||--o| CHARGE_BILL : registration_fee
  QUEUE_TICKET ||--o| VISIT_CASE : accepted_as
  VISIT_CASE ||--o{ INITIAL_CONSULTATION_RECORD : records
  VISIT_CASE ||--o{ AI_SUGGESTION_DRAFT : suggests
  AI_SUGGESTION_DRAFT ||--o{ MEDICAL_ORDER : doctor_confirms
  MEDICAL_ORDER ||--o{ CHARGE_BILL : creates
  CHARGE_BILL ||--o{ PAYMENT_RECORD : paid_by
  MEDICAL_ORDER ||--o{ MEDICAL_TECH_TASK : exam_or_lab
  MEDICAL_ORDER ||--o{ TREATMENT_EXECUTION_TASK : treatment
  MEDICAL_TECH_TASK ||--o{ AI_PRELIMINARY_REPORT : drafts
  MEDICAL_TECH_TASK ||--o{ IMAGE_AI_ANALYSIS_RECORD : analyzes
  MEDICAL_TECH_TASK ||--o| FINAL_RESULT : confirms
  TREATMENT_EXECUTION_TASK ||--o{ TREATMENT_EXECUTION_RECORD : executes
  VISIT_CASE ||--o{ DIAGNOSIS_RECORD : diagnoses
  VISIT_CASE ||--o{ PRESCRIPTION : has
  PRESCRIPTION ||--o{ PRESCRIPTION_ITEM : contains
  PRESCRIPTION ||--o{ PRESCRIPTION_AI_REVIEW_RECORD : reviewed_by_ai
  PRESCRIPTION ||--o{ CHARGE_BILL : prescription_fee
  PRESCRIPTION ||--o{ DISPENSE_ORDER : dispensed_by
  DISPENSE_ORDER ||--o{ DISPENSE_ITEM : contains
  DISPENSE_ORDER ||--o{ PHARMACY_RETURN_RECORD : returned_by
  CHARGE_BILL ||--o{ REFUND_RECORD : refunds
  CHARGE_BILL ||--o{ INVOICE_RECORD : invoices
  PAYMENT_RECORD ||--o{ SETTLEMENT_RECORD : settled_in
  VISIT_CASE ||--o{ MEDICAL_RECORD_DRAFT : ai_generates
  MEDICAL_RECORD_DRAFT ||--o| MEDICAL_RECORD : doctor_confirms
  VISIT_CASE ||--o| CASE_ARCHIVE : archives
  AI_INTERACTION_RECORD ||--o{ AI_STREAM_SESSION : streams
  AI_STREAM_SESSION ||--o{ AI_STREAM_FRAGMENT : emits
  KNOWLEDGE_DOCUMENT ||--o{ KNOWLEDGE_CHUNK : splits
  VECTOR_INDEX_METADATA ||--o{ KNOWLEDGE_CHUNK : indexes
  PROMPT_TEMPLATE_DEFINITION ||--o{ PROMPT_TEMPLATE_VERSION : versions
  OUTBOX_EVENT ||--o{ OUTBOX_DELIVERY : delivers
  INBOX_EVENT ||--o{ OPERATION_AUDIT : audited_by
```

## 3. 数据库与表分布

当前 Docker MySQL 环境包含 14 个独立业务 schema，体现微服务数据边界。

| Schema | 主要职责 | 核心表 |
| --- | --- | --- |
| `his_auth` | 账号、JWT、角色权限、验证码 | `user_account`, `user_account_role`, `role_definition`, `permission_definition`, `login_captcha_challenge`, `refresh_token` |
| `his_patient` | 患者档案、预问诊、分诊 | `patient_profile`, `pre_consultation_session`, `pre_consultation_message`, `triage_result`, `pre_consultation_binding` |
| `his_catalog` | 科室、医生、排班、基础资料、模板 | `department`, `staff_profile`, `doctor_profile`, `doctor_schedule`, `medical_item`, `medicine_catalog`, `prescription_template`, `schedule_suggestion_draft` |
| `his_registration` | 挂号和候诊队列 | `registration`, `queue_ticket` |
| `his_outpatient` | 坐诊、初诊、诊断、医嘱 | `visit_case`, `initial_consultation_record`, `ai_suggestion_draft`, `medical_order`, `diagnosis_record` |
| `his_medical_tech` | 检查、检验、影像 AI 和结果回流 | `medical_tech_task`, `ai_preliminary_report`, `image_ai_analysis_record`, `final_result` |
| `his_treatment` | 处置接收、执行、人工复核 | `treatment_execution_task`, `treatment_execution_record`, `treatment_manual_review_record` |
| `his_prescription` | 处方、处方项目、AI 审核 | `prescription`, `prescription_item`, `prescription_ai_review_record`, `prescription_payment_read_model` |
| `his_billing` | 收费、支付、发票、退费、日结 | `charge_bill`, `charge_item`, `payment_record`, `refund_record`, `invoice_record`, `settlement_record` |
| `his_pharmacy` | 药房发药、退药、库存 | `dispense_order`, `dispense_item`, `pharmacy_return_record`, `pharmacy_inventory_item` |
| `his_medical_record` | AI 病历草稿、正式病历、病案归档 | `medical_record_draft`, `medical_record`, `case_archive`, `case_archive_readiness` |
| `his_ai` | AI 调用、Prompt、RAG、流式响应 | `ai_interaction_record`, `prompt_template_definition`, `prompt_template_version`, `knowledge_document`, `knowledge_chunk`, `vector_index_metadata`, `ai_stream_session`, `ai_stream_fragment` |
| `his_notification` | 实时通知和补拉游标 | `notification_record`, `notification_delivery`, `notification_cursor` |
| `his_ops` | 运维聚合、重试、死信、审计 | `ops_target_health_snapshot`, `ops_command_audit`, `ops_query_audit` |

每个业务 schema 均保留通用治理表：`idempotency_record`、`operation_audit`、`outbox_event`、`outbox_delivery`、`inbox_event` 和 `flyway_schema_history`。

## 4. 关键状态闭环

| 链路 | 主表 | 状态字段 | 终态/关键状态 |
| --- | --- | --- | --- |
| 患者建档 | `his_patient.patient_profile` | `profile_status`, `bind_status` | `COMPLETE`, `BOUND` |
| AI 预问诊 | `his_patient.pre_consultation_session` | `status` | `COMPLETED` |
| AI 分诊 | `his_patient.triage_result` | `ai_status` | `SUCCEEDED` 或 `DEGRADED` |
| 挂号 | `his_registration.registration` | `status`, `payment_status` | `REGISTERED`, `PAID` |
| 候诊 | `his_registration.queue_ticket` | `status` | `WAITING`, `CALLED`, `ACCEPTED`, `COMPLETED`, `SKIPPED` |
| 就诊病例 | `his_outpatient.visit_case` | `status` | `IN_PROGRESS`, `ORDER_CONFIRMED`, `COMPLETED` |
| AI 医嘱建议 | `his_outpatient.ai_suggestion_draft` | `status` | `DRAFT`, `ACCEPTED`, `MODIFIED_ADOPTED`, `REJECTED` |
| 检查/检验任务 | `his_medical_tech.medical_tech_task` | `status` | `CREATED`, `ACCEPTED`, `IN_PROGRESS`, `COMPLETED`, `FINAL_RESULT_CONFIRMED` |
| 处置任务 | `his_treatment.treatment_execution_task` | `status` | `CREATED`, `ACCEPTED`, `IN_PROGRESS`, `COMPLETED` |
| 处方 | `his_prescription.prescription` | `status`, `payment_status` | `CONFIRMED`, `PAID`, `DISPENSED` |
| 处方 AI 审核 | `his_prescription.prescription_ai_review_record` | `status`, `risk_level` | `READY_FOR_REVIEW`, `MODIFIED_ADOPTED`, `LOW/MEDIUM/HIGH` |
| 收费 | `his_billing.charge_bill` | `status` | `UNPAID`, `PAID`, `REFUNDING`, `REFUNDED`, `CLOSED` |
| 退费 | `his_billing.refund_record` | `status` | `APPLIED`, `SUCCEEDED`, `REJECTED`, `FAILED_CLOSED` |
| 发药 | `his_pharmacy.dispense_order` | `status`, `return_status` | `DISPENSED`, `RETURN_REQUESTED`, `RETURNED` |
| 病历 | `his_medical_record.medical_record` | `status` | `SAVED`, `ARCHIVED` |
| 病案归档 | `his_medical_record.case_archive` | `status` | `READY`, `ARCHIVED` |
| AI 流式 | `his_ai.ai_stream_session` | `status` | `OPEN`, `COMPLETED`, `CANCELLED`, `FAILED` |
| 事件治理 | `outbox_event`, `outbox_delivery`, `inbox_event` | `status`, `delivery_status` | `NEW`, `PUBLISHED`, `PROCESSED`, `DEAD_LETTERED`, `DELIVERED` |

## 5. 幂等、审计和异常证据字段

- 业务幂等：关键写接口使用 `Idempotency-Key`，落库到各 schema 的 `idempotency_record`。
- 事件幂等：跨服务事件使用 `event_id`、`aggregate_id`、`aggregate_version`、`handler_name` 防重复投递。
- 操作审计：`operation_audit` 保存操作人、角色、业务 ID、traceId、请求摘要和结果。
- 运维审计：`his_ops.ops_command_audit` 保存重放、跳过、关闭等人工处理原因和结果。
- 错误定位：`trace_id`、`last_error`、`failure_reason`、`skip_reason`、`reject_reason`、`manual_close_reason` 用于演示失败关闭、人工复核和异常分支。

## 6. 已验证运行证据

| 证据类型 | 路径或入口 | 说明 |
| --- | --- | --- |
| 综合运行报告 | `output/runtime-validation/runtime-validation-20260629114832.md` | 记录患者、挂号、就诊、处方、发药、病历、归档和角色边界断言。 |
| Playwright 综合验证 | `output/playwright/task11-comprehensive-browser-validation-result.json` | 记录核心浏览器验证结果。 |
| 业务链路验证 | `docs/5_workflow_validation_todo.md` | 已写入患者建档、AI 医嘱、检查、处置、退药、管理端、运维事件、基础工程的实测证据。 |
| API 文档 | `http://localhost:8080/doc.html` | Swagger UI 聚合 14 个微服务分组。 |
| RAG/Prompt | 管理端 AI 知识库、Prompt 模板页面 | 可查看知识文档、向量索引、Prompt 版本和 RAG 命中。 |
| 实时通知 | 前端右上通知中心 | 显示 WebSocket 连接态，断线后可 REST 补拉。 |
| AI 流式响应 | 患者 AI 分诊、医生 AI 病历/医嘱页面 | SSE 输出 chunk/final/complete，最终内容保存到 `ai_stream_session` 和 `ai_stream_fragment`。 |

## 7. 建议截图或录屏索引

验收录屏建议按角色分段，每张截图需标注角色、页面、业务 ID 和关键状态。

| 顺序 | 角色 | 页面 | 必须露出的证据 |
| --- | --- | --- | --- |
| 1 | 患者 | 登录/注册页 | 验证码、身份证、手机号、注册成功和患者 ID。 |
| 2 | 患者 | AI 问诊/分诊 | 主诉、RAG 依据、推荐科室医生、一键挂号入口。 |
| 3 | 患者 | 挂号/候诊/缴费 | 挂号 ID、队列号、费用单、支付状态。 |
| 4 | 医生 | 坐诊工作台 | 当前患者、AI 预问诊摘要、叫号/接诊状态。 |
| 5 | 医生 | 初诊和 AI 医嘱 | 初诊记录、AI 建议、医生复核确认、检查/检验/处置医嘱。 |
| 6 | 收费员 | 收费工作台 | 检查、检验、处置、处方收费单和支付流水。 |
| 7 | 检查医生/检验医生 | 医技工作台 | 已缴费任务、AI 初步报告、影像分析、最终结果回流。 |
| 8 | 处置医生 | 处置工作台 | 接收、执行记录、完成回流、异常/复核原因。 |
| 9 | 医生 | 处方和病历 | 模板带入、AI 处方审核、医生确认、AI 病历草稿和正式保存。 |
| 10 | 药房 | 发药/退药 | 待发药、确认发药、退药原因、库存恢复。 |
| 11 | 患者 | 我的诊疗 | 处方、取药、检查检验、处置、费用、电子病历可见。 |
| 12 | 管理员 | 排班/知识库/运维 | AI 排班应用、RAG 文档、Prompt 版本、Outbox/死信重放审计。 |

## 8. 范围边界

- 真实支付、医保结算、真实发票系统、真实财务系统不在本项目范围内；系统通过模拟支付、模拟发票号、日结记录和退费记录表达业务状态。
- 真实 PACS/LIS/设备联机不在范围内；检查/检验任务、影像 AI 分析和最终报告通过可审计的模拟数据完成演示。
- AI 模型余额不足或密钥缺失时，系统应通过 Spring AI 适配层或模拟实现返回 `DEGRADED`，业务主流程继续走医生人工复核。
- 电子签名、病案首页编码质控、医保控费、真实药库接口和医院生产安全合规为扩展方向，不作为当前验收阻塞项。
- 演示必须强调“AI 生成 + 人工确认”：AI 分诊、医嘱建议、处方审核、初步报告和病历草稿都不能绕过医生或对应角色确认直接成为终态。

## 9. 验收口径

项目交付可被认为满足数据设计和演示材料要求的条件：

1. 能通过 `docker compose ps`、`doc.html` 和前端登录页证明环境可运行。
2. 能用 `docs/4_complete_workflow_chains.md` 讲清每个角色下一步操作。
3. 能用本文件的 ER 图和表清单解释“状态为什么能闭环”。
4. 能用 `docs/5_workflow_validation_todo.md` 和 `output/runtime-validation/` 证明页面、接口、数据库、跨角色状态一致。
5. 能清楚说明模拟边界，避免把真实支付、真实设备和真实医保作为已实现能力展示。
