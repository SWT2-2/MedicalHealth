# 东软智慧云脑诊疗平台架构级 OOD 设计方案（v2）

## 概述

本方案面向 Spring Boot 3、Spring MVC、Spring Data JPA、Spring AI、MySQL、JWT、Knife4j，以及 Vue 3、TypeScript、Element Plus、Axios、Vue Router、Pinia 的前后端分离教学项目。系统以微服务作为实际落地形态，每个业务服务独立部署、独立持有数据、独立暴露服务级 Knife4j 文档，通过 API 网关向前端提供统一入口，并通过同步 REST/OpenFeign、异步领域事件、Outbox/Inbox、幂等键与 Saga 补偿完成协作。

平台围绕一次门诊 `VisitCase` 串联患者预问诊、智能分诊、挂号候诊、医生坐诊、检查检验、处置、处方、收费支付、发票日结、药房发药、病历病案归档、WebSocket 通知、Spring AI 辅助、RAG 检索、Prompt 模板工程、影像 AI 分析和 AI 医生排班。AI 输出只作为建议、草稿、初步报告、风险提示或排班草案，必须由医生、医技人员、药师或管理员确认后才进入正式业务状态。

核心设计目标如下：

- 微服务是实际运行架构，不使用模块化单体作为主架构，也不以“未来可拆分”替代服务边界设计。
- AI 能力统一由 `ai-service` 通过 Spring AI 封装，业务服务不能直接裸 HTTP 调用模型，也不能直接依赖模型供应商、Prompt 拼接、Embedding 或向量库细节。
- 同步 REST/OpenFeign 只用于用户即时交互、短链路校验和跨服务查询；跨服务状态推进通过事件、Outbox/Inbox、幂等键、Saga 和补偿完成。
- 支付与退款事实只能由 `billing-service` 产生。检查、检验、处置和处方的执行侧任务只能消费明确的支付事实或经过唯一推荐路径派生的事件，禁止双源触发。
- 前端只访问 `api-gateway`。REST、SSE、WebSocket、Knife4j 聚合入口、JWT 登录、角色路由和服务级 API 文档均经网关统一暴露。
- WebSocket 实时通知、通知 REST 补拉和已读、AI 流式响应取消/补拉/状态/最终结果、RAG、Prompt 模板管理、影像 AI 分析、AI 医生排班、前后端分离部署、微服务部署和服务间协作均是必做能力。

## 微服务划分

### 服务总览

`api-gateway` 是统一入口服务，负责路由、CORS、JWT 初步校验、限流、请求追踪、WebSocket/SSE 透传、Knife4j 文档聚合和前端 API base URL 汇聚。它不持有业务数据，不做医疗状态决策。

`auth-service` 负责账号、登录、JWT 签发、角色切换、服务间 token、角色授权、权限缓存和权限变更事件。它拥有账号、角色、权限点、角色权限绑定和登录身份数据，不拥有患者病历或员工业务档案。

`catalog-service` 负责科室、员工/医生业务档案、员工停用联动编排、医生排班、药品、检查项目、检验项目、处置项目、处方模板公共目录、AI 排班草案保存和管理端基础资料。它拥有主数据、目录版本、启停状态和排班正式事实，是其他服务校验基础资料可用性的来源。

`patient-service` 负责患者档案、预问诊会话、患者侧就诊历史读模型、预问诊摘要和患者授权视图。它拥有 `PatientProfile`、`PreConsultationSession` 和患者侧缓存读模型。

`registration-service` 负责医生可挂号号源查询、挂号、退号、候诊、叫号、过号、重叫和候诊队列。它拥有 `Registration`、`QueueTicket` 和挂号候诊状态。

`outpatient-service` 负责门诊坐诊、初诊、诊断、医嘱确认、检查/检验/处置订单事实源、就诊概览和病案主索引。它拥有 `VisitCase`、`InitialConsultationRecord`、`DiagnosisRecord`、`ExaminationOrder`、`LabTestOrder`、`TreatmentOrder` 和 `VisitOverview` 读模型。

`medical-tech-service` 负责检查、检验、医技执行任务、最终结果、结果更正、影像附件元数据、检查 AI 初步报告复核、检验 AI 初步报告复核和影像 AI 分析复核。它拥有执行任务、最终结果、影像附件和医技复核记录；检查/检验订单事实源仍属于 `outpatient-service`。

`treatment-service` 负责门诊非药品处置项目的执行任务、执行记录、执行记录更正、退款后取消执行和结果回流。它拥有 `TreatmentExecutionTask`、`TreatmentExecutionRecord` 与 `TreatmentExecutionCorrection`；处置订单事实源属于 `outpatient-service`，处置项目基础资料属于 `catalog-service`。

`prescription-service` 负责处方草稿、处方模板套用、AI 用药建议采纳映射、AI 处方审核结果绑定、处方确认、处方撤回和处方支付/发药状态读模型。它拥有 `Prescription`、`PrescriptionItem`、`PrescriptionTemplateApplication` 和处方审核业务状态。

`billing-service` 负责费用、费用明细、模拟支付、退款、发票、发票补打/重打、门诊收费日结、差异调整、日结导出和收费员工作台。它拥有 `ChargeBill`、`ChargeItem`、`PaymentRecord`、`RefundRecord`、`InvoiceRecord`、`InvoicePrintRecord`、`SettlementRecord`、`SettlementAdjustment` 和 `SettlementExportRecord`，是支付事实、退款事实、发票事实、日结事实、调整事实和导出审计事实的唯一来源。

`pharmacy-service` 负责待发药队列、配药、发药、退药和模拟库存变动。它拥有 `DispenseRecord`、`PharmacyReturnRecord` 和药房执行状态；药品目录归属 `catalog-service`。

`medical-record-service` 负责正式病历、AI 病历草稿、病案资料归集、完整性检查、归档和归档后补充。它拥有 `MedicalRecord`、`MedicalRecordDraft`、`CaseArchive` 和病案补充记录。

`ai-service` 负责所有 Spring AI 能力、Prompt 模板、模型配置、RAG、Embedding、向量检索、AI 调用记录、流式输出、AI 流式会话、模拟模型和降级实现。它拥有 `AiInteractionRecord`、`AiStreamSession`、`AiStreamFragment`、`PromptTemplateDefinition`、`PromptTemplateVersion`、`KnowledgeDocument`、`KnowledgeChunk`、`EmbeddingJob`、`VectorIndexMetadata` 和 AI 场景配置。

`notification-service` 负责 WebSocket 会话、通知落表、通知已读、重连补拉、游标查询和跨角色 topic 分发。它拥有 `NotificationRecord`、`NotificationDelivery`、`NotificationCursor` 和 WebSocket 会话索引。

`ops-service` 负责聚合各服务 Outbox/Inbox、死信、重放和跳过运维入口。它不拥有业务事实，只保存运维查询审计、重放审计和服务可用性快照；各业务服务继续拥有自己的 Outbox/Inbox 表，`ops-service` 通过内网运维端点和 service token 聚合访问。

### 数据所有权

每个服务拥有独立 MySQL schema 或独立库，禁止跨服务直接 join 和跨服务直接写表。服务间共享对象只传递业务 id、快照和事件，不共享 JPA 实体。历史业务记录保留名称、价格、规格、医生、科室、项目和模板版本快照，避免目录变更污染历史记录。

跨服务读需求通过三种方式解决：用户即时查询使用同步 REST/OpenFeign；列表和工作台使用服务内读模型；跨流程状态刷新使用领域事件更新读模型。`outpatient-service` 的 `VisitOverview` 是门诊工作台读模型，不是所有数据的事实源。

### 服务间依赖方向

`api-gateway` 依赖所有后端服务的路由与文档元数据，但不被业务服务反向调用。`auth-service` 不依赖业务服务，其他服务依赖它校验用户 token 或 service token。

`catalog-service` 是主数据上游，被挂号、门诊、处方、医技、处置、药房、收费和 AI 排班流程查询。它可调用 `auth-service` 完成员工账号绑定、停用和角色缓存失效，但不调用下游业务服务推进医疗状态。

`patient-service` 可同步调用 `ai-service` 完成预问诊分诊编排，可查询 `registration-service` 和 `outpatient-service` 的患者授权读视图。挂号成功、就诊归档和病历发布由事件回写患者侧读模型。

`registration-service` 同步查询 `catalog-service` 排班号源。挂号费用创建的默认且唯一可验收路径是以 service token 同步调用 `billing-service` 创建收费单；失败时挂号进入 `WAIT_PAY_BILL_PENDING`，支付入口禁用，并由后台补偿任务按同一同步命令和同一幂等键重试。`RegistrationCreatedEvent` 只用于患者挂号列表、通知和预问诊绑定读模型，不作为挂号收费建单触发源。支付成功后它发布候诊事件，并触发 `outpatient-service` 创建就诊主索引。

`outpatient-service` 是门诊医嘱事实源。它同步查询目录、患者摘要、AI 建议和费用状态，发布订单确认事件、诊断事件和就诊状态事件。

`medical-tech-service`、`treatment-service`、`pharmacy-service` 都是执行侧服务，只在支付成功后创建执行任务或待发药记录，不反向修改门诊订单事实，而是发布执行结果事件供上游服务更新读模型。

`billing-service` 接收各业务服务的费用创建请求或费用创建事件，发布支付、退款、发票和日结事件。它不直接创建医技、处置或药房任务。

`prescription-service` 可消费 `PaymentSucceededEvent` 更新处方支付读模型，并发布派生 `PrescriptionPaidEvent`。本轮完整交付固定采用 `billing-service -> PaymentSucceededEvent(PRESCRIPTION) -> prescription-service -> PrescriptionPaidEvent -> pharmacy-service`，`pharmacy-service` 只消费 `PrescriptionPaidEvent` 创建待发药记录，禁止同时消费 `PaymentSucceededEvent` 和 `PrescriptionPaidEvent` 作为双源触发。

`ai-service` 被业务服务调用，不主动写业务服务状态。AI 结果通过 aiRecordId、结构化响应和事件被业务服务绑定、审核或采纳。

`notification-service` 只消费通知事件和业务事件，不参与业务状态决策。

### 服务内模块结构

每个业务服务内部采用 Controller、Application Service、Domain、Repository、Infrastructure、Event Adapter 的分层。Controller 负责 HTTP 边界和 Knife4j 文档；Application Service 负责用例编排和事务边界；Domain 保存实体、值对象、策略和状态机；Repository 只访问本服务数据库；Event Adapter 负责发布与消费跨服务事件。

`ai-service` 内部拆为 Scenario、Prompt、RAG、Model Adapter、Streaming、Record、Adapter 七个子模块。业务服务只能依赖 `AiScenarioClient` 或场景化 API，不依赖 `ChatClient`、`ChatModel`、`EmbeddingModel` 或 `VectorStore`。

## 通信、一致性与可靠性

### 同步 REST/OpenFeign 边界

同步 REST/OpenFeign 用于需要立即返回结果的场景：登录验权、目录查询、角色权限查询、医生排班查询、挂号前号源校验、预问诊 BFF 编排、AI 非流式调用、AI 流式会话创建、就诊概览拉取、费用列表、药房待办列表、病案详情查询、通知列表补拉和 Knife4j 文档查看。

同步调用不得在多个服务之间形成长链事务。若一个用例必须跨服务推进状态，发起服务只提交本地事务和 Outbox 事件，其他服务幂等消费后更新本地状态。

### 异步事件边界

异步事件分为全系统跨服务事件、医嘱链路最小依赖事件和服务内本地事件。全系统跨服务事件进入统一 topic、Outbox/Inbox、死信与重放治理；医嘱链路最小依赖事件是检查、检验、处置、处方、收费、发药和病案归档必须消费的稳定子集；服务内事件只能以 `Local...Event` 命名并留在本服务事务或本服务读模型内，不进入跨服务事件目录。

全系统跨服务事件目录包括：`RegistrationCreatedEvent`、`RegistrationCancelledEvent`、`RegistrationPaidEvent`、`VisitCaseCreatedEvent`、`QueueChangedEvent`、`MedicalOrderConfirmedEvent`、`ChargeBillCreatedEvent`、`ChargeBillCancelledEvent`、`PaymentSucceededEvent`、`RefundAppliedEvent`、`RefundSucceededEvent`、`RefundRejectedEvent`、`RefundManuallyClosedEvent`、`MedicalTechTaskCreatedEvent`、`MedicalTechTaskCompletedEvent`、`MedicalTechTaskCancelledEvent`、`TreatmentTaskCreatedEvent`、`TreatmentCancelledEvent`、`TreatmentCompletedEvent`、`TreatmentExecutionRecordCorrectedEvent`、`TreatmentManualReviewResolvedEvent`、`PrescriptionConfirmedEvent`、`PrescriptionWithdrawnEvent`、`PrescriptionPaidEvent`、`PrescriptionRefundCompletedEvent`、`DispenseCompletedEvent`、`DispenseCancelledEvent`、`PharmacyReturnRequestedEvent`、`PharmacyReturnCompletedEvent`、`CaseArchivedEvent`、`AiHighRiskDetectedEvent`、`AiStreamCompletedEvent`、`PromptTemplatePublishedEvent`、`KnowledgeIndexReadyEvent`、`ScheduleSuggestionAppliedEvent`、`SettlementGeneratedEvent`、`SettlementLockedEvent`、`SettlementAdjustmentConfirmedEvent`、`SettlementExportedEvent`、`PermissionChangedEvent`、`NotificationRequestedEvent`。

医嘱链路跨服务最小依赖事件固定为：`MedicalOrderConfirmedEvent`、`PaymentSucceededEvent`、`RefundSucceededEvent`、`MedicalTechTaskCreatedEvent`、`MedicalTechTaskCompletedEvent`、`MedicalTechTaskCancelledEvent`、`TreatmentTaskCreatedEvent`、`TreatmentCancelledEvent`、`TreatmentCompletedEvent`、`TreatmentManualReviewResolvedEvent`、`TreatmentExecutionRecordCorrectedEvent`、`PrescriptionConfirmedEvent`、`PrescriptionWithdrawnEvent`、`PrescriptionPaidEvent`、`PrescriptionRefundCompletedEvent`、`DispenseCompletedEvent`、`DispenseCancelledEvent`、`PharmacyReturnRequestedEvent`、`PharmacyReturnCompletedEvent`。病案归档可以消费全系统事件维护资料读模型，但正式归档时仍按资料来源策略对 blocking 资料实时校验。

### 事件目录覆盖矩阵

事件目录、关键事件表、状态机/API 副作用和最小验收脚本必须使用同一事件名称。P0 事件必须同时出现在全系统目录、关键事件表、相关状态机和最小验收脚本；非 P0 事件不是最短冒烟脚本阻塞项，但一旦在 API 副作用中声明发布，就必须进入全系统目录和关键事件表。教学环境允许裁剪的内容只能是阶段性冒烟脚本覆盖范围，不能裁剪最终交付能力、事件名称、服务边界、Outbox/Inbox 或已声明的消费者契约。

| 事件 | 关键事件表 | P0 最小联调 | 医嘱链路最小依赖 | Outbox/Inbox | 通知投递 | 教学裁剪 | 状态机/API 副作用位置 |
|---|---|---|---|---|---|---|---|
| `RegistrationCreatedEvent` | 是 | 是 | 否 | 是 | 是 | 不裁剪 | 挂号创建 API，患者挂号列表和待缴费提醒 |
| `RegistrationPaidEvent` | 是 | 是 | 否 | 是 | 是 | 不裁剪 | 挂号支付 Saga，创建候诊和就诊主索引 |
| `VisitCaseCreatedEvent` | 是 | 是 | 否 | 是 | 是 | 不裁剪 | `VisitCaseCreationPolicy` 和补偿创建 API |
| `RegistrationCancelledEvent` | 是 | 否 | 否 | 是 | 是 | 可不进入 P0 脚本 | 退号 API、人工处理闭合 |
| `QueueChangedEvent` | 是 | 是 | 否 | 是 | 是 | 不裁剪 | 叫号、过号、重叫、接诊、结束队列 API |
| `ChargeBillCreatedEvent` | 是 | 是 | 否 | 是 | 是 | 不裁剪 | 收费单创建、患者费用列表 |
| `ChargeBillCancelledEvent` | 是 | 否 | 否 | 是 | 是 | 可不进入 P0 脚本 | 未支付退号、处方撤回的收费单取消命令 |
| `PaymentSucceededEvent` | 是 | 是 | 是 | 是 | 是 | 不裁剪 | 支付 API，挂号/医技/处置/处方任务推进 |
| `RefundAppliedEvent` | 是 | 否 | 否 | 是 | 是 | 可不进入 P0 冒烟脚本，完整交付必做 | 退款申请 API |
| `RefundSucceededEvent` | 是 | 否 | 是 | 是 | 是 | 可不进入 P0 冒烟脚本，完整交付必做；医嘱链路依赖保留 | 退款处理成功 API，任务取消和业务退款读模型 |
| `RefundRejectedEvent` | 是 | 否 | 否 | 是 | 是 | 可不进入 P0 冒烟脚本，完整交付必做 | 退款驳回 API |
| `RefundManuallyClosedEvent` | 是 | 否 | 否 | 是 | 是 | 可不进入 P0 冒烟脚本，完整交付必做 | 退款失败人工关闭 API |
| `MedicalOrderConfirmedEvent` | 是 | 是 | 是 | 是 | 是 | 不裁剪 | 医嘱确认 API，收费单创建和病案资料清单 |
| `MedicalTechTaskCreatedEvent` | 是 | 是 | 是 | 是 | 是 | 不裁剪 | 医技服务消费支付成功创建任务 |
| `MedicalTechTaskCompletedEvent` | 是 | 是 | 是 | 是 | 是 | 不裁剪 | 医技结果保存 API |
| `MedicalTechTaskCancelledEvent` | 是 | 否 | 是 | 是 | 是 | 可不进入 P0 脚本 | 未开始医技任务退款取消 |
| `TreatmentTaskCreatedEvent` | 是 | 是 | 是 | 是 | 是 | 不裁剪 | 处置服务消费支付成功创建任务 |
| `TreatmentCancelledEvent` | 是 | 否 | 是 | 是 | 是 | 可不进入 P0 脚本 | 未开始处置任务退款取消 |
| `TreatmentCompletedEvent` | 是 | 是 | 是 | 是 | 是 | 不裁剪 | 处置完成 API |
| `TreatmentExecutionRecordCorrectedEvent` | 是 | 否 | 是 | 是 | 是，生成处置更正通知 | 可不进入 P0 冒烟脚本，完整交付必做 | 处置执行记录更正 API |
| `TreatmentManualReviewResolvedEvent` | 是 | 否 | 是 | 是 | 是 | 可不进入 P0 冒烟脚本，完整交付必做 | 处置人工处理闭合 API |
| `PrescriptionConfirmedEvent` | 是 | 是 | 是 | 是 | 是 | 不裁剪 | 处方确认 API，处方费用创建 |
| `PrescriptionWithdrawnEvent` | 是 | 否 | 是 | 是 | 是 | 可不进入 P0 脚本 | 未支付处方撤回 API |
| `PrescriptionPaidEvent` | 是 | 是 | 是 | 是 | 是 | 不裁剪 | 处方服务消费支付成功后的唯一派生事件 |
| `PrescriptionRefundCompletedEvent` | 是 | 否 | 是 | 是 | 是，生成处方退款闭合通知 | 可不进入 P0 冒烟脚本，完整交付必做 | 未发药退款闭合 |
| `DispenseCompletedEvent` | 是 | 是 | 是 | 是 | 是 | 不裁剪 | 药房发药 API |
| `DispenseCancelledEvent` | 是 | 否 | 是 | 是 | 是 | 可不进入 P0 脚本 | 未发药退款取消 |
| `PharmacyReturnRequestedEvent` | 是 | 否 | 是 | 是 | 是 | 可不进入 P0 冒烟脚本，完整交付必做 | 退药申请 API |
| `PharmacyReturnCompletedEvent` | 是 | 否 | 是 | 是 | 是 | 可不进入 P0 冒烟脚本，完整交付必做 | 退药退款完成 |
| `CaseArchivedEvent` | 是 | 是 | 否 | 是 | 是 | 不裁剪 | 病案归档 API |
| `AiHighRiskDetectedEvent` | 是 | 否 | 否 | 是 | 是 | 可使用 场景 | AI 风险识别后只由 `ai-service` 统一派生高风险通知请求；业务服务只消费风险事件更新读模型或人工确认要求，不直接发布同类通知请求 |
| `AiStreamCompletedEvent` | 是 | 是 | 否 | 是 | 否，默认只刷新业务读模型；仅经下方 AI completion 通知子矩阵显式请求时投递 | 不裁剪 | AI 流式 final，业务服务按场景写回草稿/建议 |
| `PromptTemplatePublishedEvent` | 是 | 否 | 否 | 是 | 否 | 可不进入 P0 冒烟脚本，完整交付必做 | Prompt 模板发布 API |
| `KnowledgeIndexReadyEvent` | 是 | 否 | 否 | 是 | 否 | P0 可用模拟索引，完整交付必做 | 向量索引启用 API |
| `ScheduleSuggestionAppliedEvent` | 是 | 否 | 否 | 是 | 是 | 可不进入 P0 冒烟事件清单，完整交付必做 | AI 排班草案应用 API |
| `SettlementGeneratedEvent` | 是 | 否 | 否 | 是 | 是 | 可不进入 P0 冒烟脚本，完整交付必做 | 日结生成 API |
| `SettlementLockedEvent` | 是 | 否 | 否 | 是 | 是 | 可不进入 P0 冒烟脚本，完整交付必做 | 日结锁定 API |
| `SettlementAdjustmentConfirmedEvent` | 是 | 否 | 否 | 是 | 是 | 可不进入 P0 冒烟脚本，完整交付必做 | 日结差异调整确认 |
| `SettlementExportedEvent` | 是 | 否 | 否 | 是 | 是 | 可不进入 P0 冒烟脚本，完整交付必做 | 日结导出 API |
| `PermissionChangedEvent` | 是 | 是 | 否 | 是 | 否 | 不裁剪 | 角色权限、账号绑定和员工停用 |
| `NotificationRequestedEvent` | 是 | 是 | 否 | 是 | 是 | 不裁剪 | 显式通知请求；通知服务消费后落表和推送；来源字段必须满足事件来源与动作来源 XOR 校验 |

P0 最小验收必须至少覆盖 `RegistrationCreatedEvent`、`ChargeBillCreatedEvent`、`PaymentSucceededEvent`、`RegistrationPaidEvent`、`VisitCaseCreatedEvent`、`QueueChangedEvent`、`MedicalOrderConfirmedEvent`、`MedicalTechTaskCreatedEvent`、`MedicalTechTaskCompletedEvent`、`TreatmentTaskCreatedEvent`、`TreatmentCompletedEvent`、`PrescriptionConfirmedEvent`、`PrescriptionPaidEvent`、`DispenseCompletedEvent`、`AiStreamCompletedEvent`、`NotificationRequestedEvent`、`CaseArchivedEvent` 和 `PermissionChangedEvent`。其中 `ChargeBillCreatedEvent` 是 P0 必测事件，脚本至少必须断言挂号收费单创建事件；若脚本同时覆盖检查/检验、处置和处方收费单创建，也应按同一事件名和 businessType 断言。医技链路和处置链路都必须进入 P0 最短验收：医生至少确认一个检查或检验医嘱并完成医技任务，同时确认一个处置医嘱并完成处置任务；二者都必须经历收费单创建、模拟支付、支付事实消费、任务创建、任务完成和事件断言。`NotificationRequestedEvent` 的 P0 触发路径必须二选一并使用不同断言口径：若选择 P0 高风险 AI 场景，则触发链路固定为 `AiHighRiskDetectedEvent -> NotificationRequestedEvent(AI_HIGH_RISK)`，脚本断言事件来源三元组 `sourceEventId=AiHighRiskDetectedEvent.eventId/sourceEventType=AiHighRiskDetectedEvent/sourceService=ai-service` 存在，且 `sourceActionId/sourceCommandId` 均为空、`notificationType=AI_HIGH_RISK`、`dedupeKey` 和通知落表；若选择病案检查进入 `READY` 后的可归档提醒，则它是 `medical-record-service` 的非事件业务动作，脚本断言动作来源 `sourceActionId` 或 `sourceCommandId` 至少一个存在、`sourceService=medical-record-service`、`sourceEventId/sourceEventType` 均为空、`notificationType=CASE_ARCHIVE_READY`、`dedupeKey` 和通知落表。病案已归档通知仍由 `notification-service` 消费 `CaseArchivedEvent` 生成，不等同于可归档提醒。契约测试必须额外覆盖三类拒绝用例：缺少任何来源字段、非法 producer/sourceService 与 notificationType 组合、事件来源字段和动作来源字段同时出现。`CaseArchivedEvent` 的 P0 确定触发动作固定为医生确认正式病历、病案检查达到 `READY` 后调用 `POST /api/case-archives/archive`；P0 成功路径必须断言归档成功和 `CaseArchivedEvent`，不得以 blocking 结果替代通过条件。`PermissionChangedEvent` 的 P0 确定触发动作固定为管理员对演示角色执行一次真实权限变更，或完成员工账号绑定/停用导致 `auth-service` 递增 permissionsVersion；只读查询和无变化保存不能算作覆盖。权限变更不是普通通知，P0 不断言 `NotificationRecord`、`NotificationDelivery`、未读数或通知补拉列表，只断言事件出现、`permissionsVersion` 递增、网关和业务服务权限缓存按版本失效，以及旧 token 被拒绝或前端通过 `auth/me`、`permissions`、refresh 成功获得新权限快照。`RefundSucceededEvent` 不属于 P0 最短冒烟事件清单，不要求在 P0 脚本执行退款；但它仍属于医嘱链路最小依赖事件和完整交付必做事件。上述 P0 事件在关键事件表、状态机和 API 副作用中缺任一处都视为设计或实现不合格；其他事件可以不进入最短冒烟脚本，但仍必须在完整交付中遵守统一信封、Outbox/Inbox 和死信治理。

事件通过本地 Outbox 表、消息队列或教学环境中的可靠轮询分发实现。消费者以 `eventId` 和业务幂等键写入 Inbox 去重，重复消费返回已处理结果。事件 payload 必须包含事件 id、发生服务、业务对象 id、业务类型、版本号、操作者、发生时间、traceId 和必要快照。

### Saga 与补偿

挂号 Saga：默认落地路径固定为同步创建挂号费用。`registration-service` 在本地创建挂号后，以 service token 同步调用 `billing-service` 创建 `ChargeBill`，成功后在同一用例响应中返回 `chargeBillId`；随后发布 `RegistrationCreatedEvent` 仅用于患者挂号列表、通知和预问诊绑定读模型，不再由 `billing-service` 消费创建挂号费用。若同步创建费用失败，挂号保持 `WAIT_PAY_BILL_PENDING` 或本地待补偿状态，前端不可进入支付，后台补偿任务按 `registrationId` 重试创建费用，成功后由 `billing-service` 发布 `ChargeBillCreatedEvent` 并由 `registration-service` 更新待缴费引用。`billing-service` 发布 `PaymentSucceededEvent(businessType=REGISTRATION)` 后，`registration-service` 幂等创建候诊票并发布 `RegistrationPaidEvent`；`outpatient-service` 只消费 `RegistrationPaidEvent` 创建 `VisitCase`，创建成功后发布 `VisitCaseCreatedEvent`。这是支付成功到就诊主索引创建的唯一推荐路径。`patient-service` 消费 `RegistrationPaidEvent` 绑定预问诊到挂号，消费 `VisitCaseCreatedEvent` 绑定 `visitCaseId` 并开放医生摘要授权。若 `VisitCase` 创建失败，`outpatient-service` 的 Inbox 保持重试，医生叫号和接诊接口在缺少 `visitCaseId` 时返回 `EVENT_PENDING`，并提供服务间补偿创建接口按 `registrationId` 重放创建；禁止由前端直接伪造 `visitCaseId`。

医嘱 Saga：`outpatient-service` 确认检查、检验或处置订单并发布 `MedicalOrderConfirmedEvent`，`billing-service` 创建费用。支付成功后，检查/检验由 `medical-tech-service` 创建执行任务，处置由 `treatment-service` 创建执行任务。退款成功后，执行侧根据任务状态取消未执行任务或标记已执行需人工退费处理。

处方 Saga：`prescription-service` 确认处方并发布 `PrescriptionConfirmedEvent`，`billing-service` 创建处方费用。未支付前撤回处方固定采用唯一默认路径：若没有收费单，`prescription-service` 在本地事务中撤回处方并发布 `PrescriptionWithdrawnEvent(withdrawPath=UNPAID_LOCAL_WITHDRAW)`；若存在未支付 `ChargeBill`，`prescription-service` 先以 service token 同步调用 `billing-service` 取消未支付收费单命令，`billing-service` 在取消事务中发布 `ChargeBillCancelledEvent`，同步调用成功后 `prescription-service` 再提交处方撤回并发布 `PrescriptionWithdrawnEvent(withdrawPath=UNPAID_BILL_CANCELLED)`。`billing-service` 不消费 `PrescriptionWithdrawnEvent` 执行收费单取消写操作，避免事件和同步命令双路径写入。同步取消收费单失败时，处方保持 `CONFIRMED` 或 `WAIT_PAY` 等原可处理状态，只记录 `withdrawStatus=BILL_CANCEL_FAILED_RETRYABLE`，撤回 API 返回可重试动作，不发布 `PrescriptionWithdrawnEvent`。若收费单已支付则拒绝撤回并要求走未发药退款或退药流程。支付成功事实由 `billing-service` 发布 `PaymentSucceededEvent(businessType=PRESCRIPTION)`；`prescription-service` 消费该事件更新本地处方支付读模型并发布唯一派生 `PrescriptionPaidEvent`；`pharmacy-service` 只消费 `PrescriptionPaidEvent` 创建待发药记录。已支付未发药退款成功后，`pharmacy-service` 消费 `RefundSucceededEvent(businessType=PRESCRIPTION)` 将未发药 `DispenseRecord` 置为 `CANCELLED` 并发布 `DispenseCancelledEvent`，`prescription-service` 消费后将处方置为 `REFUNDED` 并发布 `PrescriptionRefundCompletedEvent`。已发药后的退药由 `pharmacy-service` 发起退药事实，再由 `billing-service` 处理退款。

病案归档 Saga：`medical-record-service` 读取各服务状态或消费读模型，存在未支付、未执行、退款处理中、结果未完成、药房未发药或病历未确认时阻止归档；只存在通知失败、非阻塞 AI 降级或 RAG 未命中时允许带 warning 归档。

### 幂等与事件可靠性

所有创建、支付、退款、叫号、接诊、保存结果、确认发药、AI 调用、AI 流式会话、通知投递和排班应用接口都要求 `Idempotency-Key`。服务端以业务对象、动作类型和幂等号建立唯一约束。重复请求返回原结果，不重复创建费用、订单、任务、通知或 AI 调用记录。

每个服务维护 Outbox 和 Inbox。Outbox 与业务状态同事务提交，后台发布器按状态投递；Inbox 记录 `eventId`、handler、处理状态、重试次数和失败原因。若事件版本落后于本地版本，消费者记录跳过；若依赖对象缺失，事件进入可重试或死信列表，由管理端查看和重放。

任务创建防重复使用业务唯一键：医技任务唯一键为 `orderType + orderId`；处置任务唯一键为 `treatmentOrderId + paidPaymentRecordId`；发药记录唯一键为 `prescriptionId + paidPaymentRecordId`。这些唯一键比事件 id 更稳定，可防止支付事实重放、派生事件重放或消息重投导致重复建单。

## 认证授权与文档

前端登录只访问 `api-gateway`，网关转发到 `auth-service`。`auth-service` 签发 JWT，claims 至少包含 accountId、activeRole、roles、patientId、staffId、departmentId、profileId、tenant 或教学班级标识、permissionsVersion、tokenVersion、expiresAt。多角色账号通过 `POST /api/auth/switch-role` 切换角色获得新 access token 和权限快照；刷新、退出、当前账号和权限读取分别由 `POST /api/auth/refresh`、`POST /api/auth/logout`、`GET /api/auth/me`、`GET /api/auth/permissions` 承担。`authStore` 只能根据这些接口恢复登录态、刷新 token、切换角色和清理会话，不能从本地缓存推断权限事实。

### 需求接口兼容与统一认证入口

统一认证事实仍归属 `auth-service`，但为满足原始需求、前端并行开发和验收脚本的稳定路径，网关必须保留患者侧兼容入口。`POST /api/patient/login` 是患者登录兼容入口，由网关路由到 `patient-service` 的患者 BFF，BFF 只校验患者档案是否可登录和账号绑定状态，再以 service token 调用 `auth-service` 的登录/患者账号认证能力；JWT、refresh token、activeRole、roles、permissionsVersion 和 tokenVersion 仍只能由 `auth-service` 生成。兼容入口响应 DTO 必须与 `POST /api/auth/login(loginType=PATIENT)` 保持字段同构，额外可返回 `patientId`、`profileStatus` 和 `profileCompletionHints`，不得签发第二套 token。

`GET /api/patient/info` 是患者信息兼容入口，由 `patient-service` 读取当前 JWT 中的 patientId 并返回患者资料摘要、账号绑定状态、最近预问诊/挂号提示和资料版本；它与正式资料接口 `GET /api/patient/profile` 共享同一授权策略和 DTO 核心字段。`/api/patient/info` 不替代 `GET /api/auth/me`：前者回答“当前患者业务资料是什么”，后者回答“当前登录账号和权限是什么”。前端 API client 固定拆分为 `authApi.login/refresh/me/permissions`、`patientApi.loginCompat/info/profile` 和 `patientApi.preConsultation...`，避免把认证状态和患者档案状态混在同一个 store mutation 中。

Knife4j 展示上，`POST /api/patient/login`、`GET /api/patient/info` 和 `POST /api/patient/register` 必须出现在 `patient-service` 的“患者入口兼容接口”分组，同时在 `auth-service` 的登录接口说明中交叉引用患者兼容入口。验收口径固定为：调用 `POST /api/patient/login` 可以获得可访问患者端页面的 JWT；随后携带该 JWT 调用 `GET /api/patient/info` 可以获得本人患者资料；调用 `GET /api/auth/me` 可以获得同一账号的 activeRole 和权限版本。兼容入口保留整个教学项目周期；若未来废弃，只允许在 API 文档标记 deprecated，并至少保留一个大版本的网关转发，不允许直接删除路径。

### 需求接口兼容矩阵

原始需求中显式给出的 `api/...` 路径必须作为网关兼容入口保留，避免前端、Postman 验收脚本和 Knife4j 截图因新旧 REST 风格不一致而断点。兼容入口只做路由适配、字段别名映射和 DTO 同构，不改变事实源服务、状态机或事件副作用；正式实现仍以本方案后续 `/api/{domain}/...` 契约为准。所有兼容入口都必须出现在对应事实源服务的 Knife4j “需求兼容接口”分组，并在正式接口说明中交叉引用；前端 client 命名统一采用 `xxxCompat` 或在模块 client 中显式标注 legacy path；整个教学项目周期内不得删除，未来废弃只能标记 deprecated 并保留网关转发至少一个大版本。

| 原始需求接口 | 兼容入口归属与正式接口映射 | 响应 DTO 同构要求 | Knife4j 分组 | 前端 client 命名 | 废弃策略 |
|---|---|---|---|---|---|
| `POST /api/patient/register` | `patient-service` 原生保留，映射患者注册用例 | 与正式患者注册 DTO 同构 | 患者入口兼容接口 | `patientApi.register` | 不废弃 |
| `POST /api/patient/login` | `patient-service` BFF 调用 `auth-service` 登录能力 | 与 `POST /api/auth/login(loginType=PATIENT)` 同构，额外返回患者资料提示 | 患者入口兼容接口 | `patientApi.loginCompat` | 可标记 deprecated，但必须保留转发 |
| `GET /api/patient/info` | `patient-service` 当前患者资料摘要，映射 `GET /api/patient/profile` 核心字段 | 与患者资料摘要 DTO 同构，不替代 `auth/me` | 患者入口兼容接口 | `patientApi.info` | 可标记 deprecated，但必须保留转发 |
| `GET /api/doctor/list` | 网关转发到 `catalog-service` 医生/员工可挂号查询，等价于 `GET /api/catalog/staff?staffType=DOCTOR&canRegister=true` 并可联查排班摘要 | 返回医生列表项、科室、职称、可挂号状态、可用排班摘要；字段别名兼容 `doctorId/doctorName` | 医生与排班兼容接口 | `doctorApi.listCompat` | 推荐新页面使用 `catalogApi.staff/doctors`，兼容路径保留 |
| `GET /api/doctor/detail` | 网关转发到 `GET /api/catalog/staff/{staffId}`，支持 `doctorId` 查询参数别名 | 返回医生详情、科室、职称、排班、可挂号时段和业务状态；不得暴露认证账号敏感字段 | 医生与排班兼容接口 | `doctorApi.detailCompat` | 推荐新页面使用 `catalogApi.staffDetail`，兼容路径保留 |
| `POST /api/registration/create` | `registration-service` 兼容创建入口，映射 `POST /api/registrations` | 与正式挂号创建响应同构，兼容字段 `doctorId/timeSlot/payMode` | 挂号兼容接口 | `registrationApi.createCompat` | 推荐新页面使用 `registrationApi.create`，兼容路径保留 |
| `GET /api/registration/list` | `registration-service` 兼容列表入口，映射 `GET /api/registrations`，旧查询字段 `doctorId/departmentId/status/date/pageNo/pageSize` 分别映射正式筛选和分页字段 | 返回分页 `items/page/size/total`，兼容旧字段名，并可带 queue、charge、refund 摘要；患者默认只看本人 | 挂号兼容接口 | `registrationApi.listCompat` | 推荐新页面使用 `registrationApi.list`，兼容路径保留 |
| `POST /api/registration/cancel` | `registration-service` 兼容取消入口，映射 `POST /api/registrations/{registrationId}/cancel-requests` | 返回取消路径、退款引用、候诊状态和可执行动作；兼容请求体中的 `registrationId` | 挂号兼容接口 | `registrationApi.cancelCompat` | 推荐新页面使用正式取消请求接口，兼容路径保留 |
| `POST /api/triage/consult` | `patient-service` 预问诊分诊 BFF，映射创建/追加预问诊后调用 `POST /api/patient/pre-consultations/{sessionId}/triage`；无会话时可在同一用例中隐式创建临时会话 | 非流式返回推荐科室/医生、理由、紧急程度、摘要和 aiRecordId；流式返回 aiStreamSessionId、sseUrl、streamAccessToken、finalResultUrl | 智能分诊兼容接口 | `triageApi.consultCompat` | 推荐新页面使用 `patientApi.preConsultationTriage`，兼容路径保留 |
| `POST /api/prescription/create` | `prescription-service` 兼容创建/确认入口，按请求 `submitMode` 映射处方草稿保存、AI 审核后确认或正式确认接口 | 返回 prescriptionId、状态、AI 审核引用、收费引用和可执行动作；不得跳过医生确认 | 处方兼容接口 | `prescriptionApi.createCompat` | 推荐新页面使用正式处方草稿/确认接口，兼容路径保留 |
| `GET /api/prescription/list` | `prescription-service` 兼容列表入口，映射 `GET /api/prescriptions` | 返回分页处方列表、支付、发药、退药和风险摘要 | 处方兼容接口 | `prescriptionApi.listCompat` | 推荐新页面使用 `prescriptionApi.list`，兼容路径保留 |
| `POST /api/prescription/check` | `prescription-service` 兼容 AI 审核入口，映射 `POST /api/prescriptions/{id}/ai-review`；若前端尚未保存处方，可先创建临时草稿再审核 | 非流式返回 aiReviewRecordId、aiRecordId、riskLevel、warnings、suggestions、reviewStatus 和人工确认要求；流式返回 aiReviewRecordId、aiStreamSessionId、sseUrl、streamAccessToken、streamStatusUrl、finalResultUrl、reviewStatus=GENERATING；高风险按唯一 AI 通知路径处理 | 处方兼容接口 | `prescriptionApi.checkCompat` | 推荐新页面使用正式 AI 审核接口，兼容路径保留 |
| `POST /api/medical-record/generate` | `medical-record-service` 兼容生成入口，映射 `POST /api/medical-records/drafts/generate` | 流式返回 draftId、aiRecordId、aiStreamSessionId、sseUrl、streamAccessToken、streamStatusUrl、finalResultUrl；非流式返回可编辑草稿和 generationStatus | 病历兼容接口 | `medicalRecordApi.generateCompat` | 推荐新页面使用草稿生成接口，兼容路径保留 |
| `POST /api/medical-record/save` | `medical-record-service` 兼容正式保存入口，映射 `POST /api/medical-records` | 返回 medicalRecordId、status、version、readonly 和 archiveHint；只保存医生确认后的正式病历 | 病历兼容接口 | `medicalRecordApi.saveCompat` | 推荐新页面使用正式保存接口，兼容路径保留 |
| `GET /api/medical-record/list` | `medical-record-service` 兼容列表入口，映射 `GET /api/medical-records` | 返回分页病历列表、患者/visit 摘要和归档状态 | 病历兼容接口 | `medicalRecordApi.listCompat` | 推荐新页面使用正式列表接口，兼容路径保留 |
| `GET /api/medical-record/detail` | `medical-record-service` 兼容详情入口，映射 `GET /api/medical-records/{id}`，支持 `recordId` 查询参数别名 | 返回正式病历详情、AI 草稿引用、补充记录和只读规则 | 病历兼容接口 | `medicalRecordApi.detailCompat` | 推荐新页面使用正式详情接口，兼容路径保留 |

兼容入口的网关转发规则必须与正式接口共享认证、幂等、traceId、错误码和事件副作用。若兼容入口为了旧字段命名做 DTO 适配，适配只允许发生在 Controller/BFF 边界，Application Service 和 Domain 仍使用正式领域对象；禁止为兼容路径复制一套业务流程。

网关做 token 解析、过期检查和基础角色路由控制。各业务服务仍必须进行方法级授权，不能信任前端路由。患者只能访问本人数据；医生只能访问本人接诊、授权科室或被转诊授权的数据；检查医生、检验医生、药房人员、收费员和管理员按角色访问对应工作台。

服务间调用默认使用短期内部 JWT service token，不把 mTLS 作为默认实现。`auth-service` 签发或各服务基于共享 `SERVICE_TOKEN_SECRET` 生成 HMAC 签名 token；教学默认采用共享密钥方案，生产增强可切换为 `auth-service` 集中签发和 mTLS。service token claims 包含 `iss`、`sub=callerService`、`aud=targetService`、`scope`、`traceId`、`iat`、`exp`、`tenant`，有效期默认 5 分钟。Feign 拦截器自动携带 `Authorization: Bearer {serviceToken}`、`X-Trace-Id`、`X-Caller-Service` 和 `X-Service-Scope`，目标服务校验签名、aud、exp、scope 和 traceId 一致性。scope 按 `服务.资源.动作` 命名，例如 `billing.charge.create`、`billing.charge.cancel-unpaid`、`billing.payment.read`、`patient.preconsultation.bind`、`outpatient.visit.create`、`ai.scene.invoke`、`ai.stream.manage`、`notification.publish`、`catalog.schedule.apply`。鉴权失败统一返回 `SERVICE_AUTH_REQUIRED`、`SERVICE_SCOPE_DENIED` 或 `SERVICE_TOKEN_EXPIRED`。开发环境通过各服务 `SERVICE_TOKEN_SECRET`、`SERVICE_TOKEN_TTL_SECONDS` 和 `SERVICE_TOKEN_ALLOWED_CLOCK_SKEW_SECONDS` 配置，禁止在代码中硬编码密钥。

角色授权基础配置由 `auth-service` 拥有，`catalog-service` 可维护员工业务档案和岗位归属。权限点分为页面菜单权限、业务操作权限和服务间 scope。员工/账号协作默认由管理端前端顺序调用两个服务：先由 `catalog-service` 创建或修改 `StaffProfile`，再调用 `auth-service` 创建账号或绑定角色；若第二步失败，`catalog-service` 将员工标记为 `ACCOUNT_BIND_FAILED`，保存失败原因、目标账号名、目标角色和可重试上下文，并允许通过绑定状态查询、重试或重新绑定接口恢复。账号恢复动作由 `catalog-service` 以 service token 调用 `auth-service`，scope 固定为 `auth.account.bind`、`auth.account.rebind` 或 `auth.account.disable`；请求必须携带 `Idempotency-Key`、员工版本和操作者。`ACCOUNT_BIND_FAILED`、`AUTH_TIMEOUT_RETRYABLE`、`PERMISSION_SYNC_FAILED` 可重试；`ACCOUNT_ALREADY_BOUND_OTHER_STAFF`、`ACCOUNT_DISABLED_BY_AUTH`、`STAFF_DISABLED` 需要重新绑定或管理员处理。员工只有在 `accountBindingStatus=BOUND` 且业务状态允许时才能启用为可登录岗位；角色或账号绑定成功导致权限快照变化时由 `auth-service` 发布 `PermissionChangedEvent`。员工停用由 `catalog-service` 写入停用事实并调用 `auth-service` 禁用账号、撤销刷新令牌和发布 `PermissionChangedEvent`；排班服务消费员工停用事件后阻止新增排班，并将未来未接诊号源标记为需管理员处理。角色变更后 `auth-service` 增加 `permissionsVersion`，网关和业务服务的权限缓存按版本失效，旧 token 可被拒绝或要求刷新。

Knife4j 文档按服务分别暴露，例如 `/auth/doc.html`、`/catalog/doc.html`、`/outpatient/doc.html`、`/billing/doc.html`、`/ai/doc.html`，也可由网关聚合成 `/doc.html` 统一入口。每个服务的 API 文档必须标注调用方角色、幂等头、核心 DTO、错误码、事件副作用、服务间依赖和是否支持 SSE/WebSocket。

## 核心抽象

### 身份与基础资料

`UserAccount` 是认证聚合根，承担登录凭据、账号状态、默认角色和 token 失效版本。它属于 `auth-service`，只表达认证语义。

`RoleDefinition` 是角色定义实体，承担角色编码、角色名称、启停和角色类型。它用实体而非枚举，是因为教学项目需要在管理端展示和调整角色能力。

`PermissionDefinition` 是权限点实体，承担菜单、操作和服务 scope 的权限语义。它与 `RolePermissionBinding` 协作支撑前端路由守卫、后端方法级授权和服务间鉴权。

`PatientProfile` 是患者长期档案，承担身份、联系方式、过敏史和既往史。它属于 `patient-service`，一次就诊只引用患者 id 和快照。

`StaffProfile` 是员工业务档案，承担姓名、工号、科室、岗位、职称、可挂号标志、可执行项目能力、账号绑定状态和启停状态。它属于 `catalog-service`，认证账号只引用员工 id。

`Department` 是科室基础资料，承担科室编码、类型、位置、启停和可挂号属性。它为挂号、医技、处方、药房和管理端提供目录约束。

`DoctorSchedule` 是正式排班实体，承担医生、科室、日期、时段、号源、挂号费、剩余号源、启停和来源。挂号服务通过同步查询和事件快照校验号源。

`DrugCatalogItem`、`ExaminationCatalogItem`、`LabTestCatalogItem` 和 `TreatmentCatalogItem` 是目录项目实体，分别承担药品、检查、检验和处置项目的名称、规格、价格、适用范围、启停和版本。业务订单保存这些项目的快照而非直接依赖当前目录。

`PrescriptionTemplate` 是处方模板实体，归属 `catalog-service`。它可见范围包括公共、科室、个人和管理员维护范围；模板发布后形成历史快照，处方套用时保存模板版本与药品快照。模板只提高录入效率，不替代医生确认、处方审核或人工责任。

### 患者、挂号与门诊坐诊

`PreConsultationSession` 是患者预问诊会话，承担多轮消息、症状描述、病史、诉求、AI 分诊结果、摘要、绑定状态和授权范围。挂号前只归属患者，挂号成功后绑定 `registrationId` 和 `visitCaseId`。

`PreConsultationMessage` 是会话消息实体，表达患者输入、系统追问、AI 追问、AI 分诊片段和人工补充。它与 `AiInteractionRecord` 通过 aiRecordId 关联，便于医生读取摘要而不暴露模型原始细节；AI 多轮追问的最终消息必须作为普通会话消息落库，而不是只停留在流式片段或 AI 原始记录中。

`PreConsultationAiChatPolicy` 是预问诊多轮 AI 对话策略接口，封装患者消息写入、AI 追问 sequence 分配、会话摘要刷新、是否允许进入分诊、AI 降级后的手工挂号继续规则。它采用策略接口，是因为非流式、流式、AI 和降级实现都要遵守同一业务闭环，而具体模型输出解析方式可以替换。

`Registration` 是挂号聚合根，承担排班选择、挂号费用引用、支付状态、取消、退号和退费入口。它属于 `registration-service`，不会直接修改处方、病历或支付表；未支付退号需要取消收费单时，只通过 service token 同步调用 `billing-service` 的取消未支付收费单命令，成功后再发布挂号取消事实。

`RegistrationCancelManualReview` 是退号人工处理闭合聚合，属于 `registration-service`。它记录退号申请进入人工处理的原因、原挂号状态、原候诊状态、处理结论、操作者、原因说明、财务引用、是否最终取消挂号、是否恢复候诊或就诊状态、是否允许病案归档、版本和闭合时间。它独立建模，是因为已接诊、已进入就诊或已产生后续医嘱的退号不能自动回滚，需要人工结论同时约束挂号状态、候诊状态、财务补充和病案 blocking 规则。

`QueueTicket` 是候诊票实体，承担队列号、叫号、过号、重叫、接诊和结束状态。它通过 `QueueChangedEvent` 通知患者端和医生端刷新。

`VisitCase` 是一次门诊就诊主索引，承担患者、接诊医生、科室、挂号引用、主阶段和归档线索。它属于 `outpatient-service`，只保存跨流程索引和总体阶段，不吞并各子流程状态。

`VisitCaseCreationPolicy` 是就诊主索引创建策略接口，封装从 `RegistrationPaidEvent` 到 `VisitCase` 的幂等创建、排班快照校验、患者快照绑定和预问诊授权触发。它独立为策略接口，是因为医生接诊前的补偿创建、事件重放和人工处理都必须复用同一套业务约束。

`InitialConsultationRecord` 是初诊记录实体，承载医生首轮接诊事实，是 AI 辅助诊断、检查检验建议、处置建议、病历生成和病案归档的输入真相。

`DiagnosisRecord` 是诊断确认实体，承担诊断文本、编码、依据、版本和更正关系。处方、病历和病案均读取最新有效诊断记录。

`DiagnosisSuggestion` 是门诊 AI 辅助诊断建议草稿，属于 `outpatient-service`。它保存 visit、初诊记录、aiRecordId、流式 session、finalVersion、候选诊断、依据、风险等级、解析状态、建议状态和医生决策审计。它独立于 `DiagnosisRecord` 建模，是因为 AI 建议不是正式诊断，必须先形成可查看、可采纳、可修改、可拒绝的业务资源，再由医生确认接口绑定具体建议版本生成正式诊断。

`OrderSuggestion` 是门诊 AI 医嘱建议草稿，属于 `outpatient-service`。它保存 visit、输入诊断草稿或初诊引用、目录上下文版本、aiRecordId、流式 session、finalVersion、建议检查/检验/处置项目、风险提示、解析状态、建议状态和医生采纳审计。它独立于 `ExaminationOrder`、`LabTestOrder` 和 `TreatmentOrder`，是为了避免 AI final 直接生成正式医嘱事实；正式医嘱仍只能由医生创建和确认。

`VisitOverview` 是读模型，聚合挂号、候诊、医嘱、支付、医技、处置、处方、药房、病历、病案和通知摘要。它不是聚合根，前端用它恢复长流程页面。

### 检查、检验、处置与影像分析

`ExaminationOrder`、`LabTestOrder` 和 `TreatmentOrder` 都归属 `outpatient-service`，是医生确认后的医嘱事实源。它们保留项目快照、临床目的、AI 建议来源、支付引用、执行服务引用和状态。`TreatmentOrder` 额外维护 `manualReviewStatus` 读模型子状态，用于表达处置执行侧人工闭合对门诊订单、病案归档和前端工作台的影响，避免把执行任务状态直接当作门诊医嘱主状态。

`TreatmentOrderStatusPolicy` 是处置订单状态策略接口，封装处置订单从草稿、确认、待缴费、已支付、任务已创建、已执行、退款取消到人工处理的合法流转。它独立于检查/检验策略，是因为处置可以出现已执行后退款、部分执行或材料使用等执行侧差异。

`MedicalOrderStatusPolicy` 是检查/检验医嘱状态策略接口，封装检查和检验订单从草稿到确认、缴费、执行和取消的合法流转。它采用 interface，是因为检查和检验共享状态语义但执行结果类型不同。

`MedicalTechTask` 是医技执行任务，关联检查或检验订单，承担接收、开始执行、完成和取消状态。它属于 `medical-tech-service`，AI 初步报告不改变任务执行状态。

`ExaminationResult` 和 `LabTestResult` 是最终结果实体，承担报告文本、结构化指标、附件引用、录入人、审核人和更正版本。最终结果由医技人员确认保存。

`AiPreliminaryReport` 是检查或检验 AI 初步报告复核对象，属于 `medical-tech-service`。它保存 aiRecordId、报告草稿、风险等级、RAG 引用、人工复核状态和被采纳到最终报告的映射，不是正式检查/检验结果。

`ImageAttachment` 是影像或附件元数据，承担样例图片、检查任务、存储引用、缩略图、采集部位和展示参数。教学环境可以使用示例图片或对象存储引用。

`ImageAiAnalysisRecord` 是影像 AI 分析记录，承担分析类型、模型或模拟来源、发现文本、风险等级、置信度、mask/box/heatmap overlay JSON、人工复核状态和报告引用。它独立建模，是为了让影像分析既可展示叠加层，也可被医技人员复核后写入最终报告。

`TreatmentExecutionTask` 是处置执行待办聚合根，属于 `treatment-service`。它由 `PaymentSucceededEvent(businessType=TREATMENT)` 幂等创建，承担接收、开始、完成、退款取消和转人工状态。

`TreatmentExecutionRecord` 是处置执行事实实体，承担执行人、执行时间、执行摘要、材料使用、异常说明、有效版本和对应任务。它只在处置实际执行后生成，不能在支付成功时预先生成；记录错误通过更正生成新有效版本，不能物理删除或覆盖旧事实。

`TreatmentExecutionCorrection` 是处置执行记录更正聚合，属于 `treatment-service`。它记录被更正记录、新有效记录、更正摘要、材料更正、原因、操作者、版本和更正时间；更正会把旧记录标记为 `VOIDED_BY_CORRECTION`，把新记录标记为 `CONFIRMED`，并发布 `TreatmentExecutionRecordCorrectedEvent` 刷新门诊读模型和病案资料。

`TreatmentManualReviewRecord` 是处置人工处理闭合聚合，属于 `treatment-service`。它记录执行中退款、已执行后退款、材料差异或异常处置的处理结论、财务调整引用、是否允许归档、操作者、原因、版本和闭合时间。它独立于执行记录，是因为人工处理不一定改变原执行事实，但会决定病案归档 blocking 是否解除。人工处理闭合接口必须发布 `TreatmentManualReviewResolvedEvent`；服务内读模型刷新只能使用 `LocalTreatmentManualReviewReadModelUpdatedEvent`，不能替代跨服务事件。

### 处方、收费、发票、日结与药房

`Prescription` 是处方聚合根，承担草稿、模板来源、AI 审核绑定、医生确认、支付状态、发药状态和撤回。确认前必须有当前明细对应的 AI 审核记录，除非配置允许降级并填写人工旁路原因。

`PrescriptionItem` 是处方明细实体，保存药品快照、剂量、用法、数量和 AI 建议采纳信息。它不直接引用药品当前价格作为历史费用依据。

`PrescriptionTemplateApplication` 是模板套用记录，表达模板版本、套用人、套用时间、修改差异和处方引用。它让模板历史快照与处方审核衔接，避免模板变更后无法解释处方来源。

`PrescriptionAiReviewRecord` 是处方 AI 审核记录实体，属于 `prescription-service`。它承担处方当前明细快照、aiRecordId、流式 sessionId、finalVersion、风险等级、警示、审核建议、固定字段 `medicationSuggestions`、解析状态、审核状态、医生人工说明和确认引用。它独立于 `Prescription` 建模，是因为同一处方草稿在修改明细后可以重新发起审核，历史审核必须可追溯；处方确认只能绑定与当前处方版本匹配且已完成或已降级可人工确认的审核记录，不能直接把 AI 结果写成正式处方结论。用药建议是 `PRESCRIPTION_REVIEW` 场景的结构化子结果，不作为独立业务场景或独立确认入口。

`ChargeBill` 是收费单聚合根，承担业务类型、业务对象、患者、费用状态、应收金额、实收金额、退款金额、支付记录和发票引用。业务类型明确区分挂号、检查、检验、处置、处方等原始收费来源。已发药退药不是新的支付成功来源，退药退款事实统一由 `RefundRecord`、`RefundSucceededEvent(businessType=PHARMACY_RETURN)` 和必要的 `SettlementAdjustment` 表达；若未来需要退药后补收差额，必须单独建模补收业务对象、收费单创建入口、支付后消费者和归档口径，不能只在支付事件 businessType 中增加孤立枚举。

`ChargeItem` 是费用明细实体，保存目录快照、单价、数量、金额、优惠或减免、业务来源和是否可退。检查、检验、处置和处方均以费用明细驱动患者缴费展示。

`PaymentRecord` 是模拟支付事实，承担支付方式、支付金额、支付状态、支付时间、支付流水和收费员/患者操作来源。它属于 `billing-service`，其他服务只保存 paymentRecordId 或 chargeBillId。

`RefundRecord` 是统一退款事实，覆盖挂号、检查、检验、处置、已支付未发药处方和退药退款。它与 `RefundOperationLog` 协作支撑退款申请、详情查看、人工确认、模拟处理成功、驳回、失败重试、失败后人工关闭和幂等。`RefundSucceededEvent` 的唯一发布点是 `billing-service` 将 `RefundRecord` 从 `PROCESSING` 或 demo 自动处理分支推进为 `SUCCEEDED` 的同一事务；任何业务服务不得自行发布退款成功事实。`MANUAL_CLOSED` 是失败退款的财务人工终态，只能从 `FAILED` 进入，不表示退款成功；关闭请求必须记录操作者、关闭原因、财务说明、是否允许病案归档和关联人工处理引用，并发布 `RefundManuallyClosedEvent` 让业务服务和病案归档解除或保留 blocking。

`InvoiceRecord` 是模拟发票实体，承担发票号、收费单、开票状态、作废状态、日结锁定标记和打印次数。`InvoicePrintRecord` 是补打/重打历史，单独保存打印人、打印时间和原因，不改变原支付事实。

`SettlementRecord` 是门诊收费日结聚合根，承担收费员、日期范围、收款汇总、退款汇总、发票汇总、差异说明、生成、确认、锁定、重算和作废。它只汇总已完成支付和已处理退款，不直接改变支付事实；导出不是主状态，也不是终态，只通过 `SettlementExportRecord`、`exportCount`、`lastExportedAt` 和导出查询体现。

`SettlementAdjustment` 是日结差异调整实体，承担差异来源、金额方向、关联支付或退款、差异原因、管理员确认状态、来源日结、生效日结、业务发生日和应用模式。它不修改 `PaymentRecord` 或 `RefundRecord`，只作为日结解释、跨日调整和审计事实。`sourceSettlementId` 表示差异发现或原始归属日结，`effectiveSettlementId` 表示实际参与汇总的日结，`businessDate` 表示差异业务发生日，`adjustmentApplyMode` 区分锁定前回写当前未锁定日结、锁定后进入下一发生日日结、仅审计不参与汇总。

`SettlementExportRecord` 是日结导出审计实体，承担导出类型、文件名、生成条件、导出人、导出时间、校验摘要、存储引用和是否已被作废日结引用。它让日结导出可重复下载但不可静默覆盖，并为“已导出后作废”提供审计依据。

`DispenseRecord` 是发药事实，承担配药、发药、发药人、时间、退药子状态和处方引用。发药后如需退药，发药主事实保持可追溯，`dispenseReturnStatus` 从 `NONE` 进入 `RETURN_REQUESTED`、`PARTIAL_RETURNED` 或 `RETURNED`；不能删除或回滚原发药事实。

`PrescriptionDispenseStatus` 是处方服务内的发药读模型值对象，表达处方主状态与药房退药后的统一口径。处方主状态在已完成发药后保持 `DISPENSED`，退药由 `dispenseReturnStatus=NONE/RETURN_REQUESTED/PARTIAL_RETURNED/RETURNED/RETURN_CANCELLED` 表达；处方详情 DTO、病案归档资料和患者处方列表都使用该子状态显示退药进度，避免把已发药事实回滚成未发药。

`PharmacyReturnRecord` 是药房退药聚合根，表达退药申请、退药明细、可退条件校验、药师确认、取消、退款申请引用和退款完成引用。退药退款建单的唯一默认路径是 `pharmacy-service` 以 service token 同步调用 `billing-service` 退款申请 API 创建 `RefundRecord`；`PharmacyReturnRequestedEvent` 只通知处方、病案、通知和只读投影，不触发退款建单。退药退款金额以已发药明细、可退数量和收费单可退金额为上限。

### 病历病案

`MedicalRecordDraft` 是 AI 或医生生成的病历草稿，允许医生编辑，不是正式病历。它承担 AI 生成结果入草稿、医生编辑保存、草稿详情恢复、取消生成和废弃的状态管理，AI 草稿绑定 aiRecordId、流式 sessionId、finalVersion 和结构化内容快照。

`MedicalRecordDraftStatus` 是草稿状态枚举，至少包含 `AI_GENERATING`、`AI_DRAFT`、`EDITING`、`READY_FOR_CONFIRM`、`ABANDONED`。AI 生成中只能读取流式片段或状态，不能被归档；AI final 幂等写入后成为 `AI_DRAFT`；医生编辑保存后进入 `EDITING` 或 `READY_FOR_CONFIRM`；放弃草稿进入 `ABANDONED`。

`MedicalRecord` 是正式病历实体，承担主诉、现病史、既往史、体格检查、辅助检查、诊断、处置、处方和随访建议等结构化内容。它只能由医生从已完成草稿或手工结构化内容确认保存，不承载 AI 生成中或医生编辑中的草稿状态。

`MedicalRecordStatus` 是正式病历状态枚举，只表达正式病历生命周期，至少包含 `CONFIRMED`、`ARCHIVED_READONLY`、`SUPPLEMENTED`、`VOIDED`。`CONFIRMED` 表示医生已确认保存，是归档所需的真实完成状态；归档后进入只读语义，后续只能通过 `CaseArchiveSupplement` 或病历补充记录表达；作废必须保留审计并重新确认替代正式病历后才允许归档。

`CaseArchive` 是病案归档聚合根，承担一次就诊资料完整性检查、归档状态、归档人、归档时间和补充说明。它通过跨服务读模型和事件判断是否存在未完成支付、退款、检查、处置、处方、发药或病历。

`CaseArchiveMaterial` 是归档资料项值对象，表达资料项类型、来源服务、来源对象、完成状态、blocking/warning 级别、快照摘要和归档后补充规则。它使归档检查接口能够返回前端可展示的缺项列表。

`CaseArchiveSupplement` 是归档后补充记录，避免归档后直接覆盖历史资料。

### AI 能力与 Spring AI

`AiInteractionRecord` 是 AI 调用记录，承担场景、业务对象、请求摘要、响应摘要、原始响应引用、Prompt 版本、模型配置、RAG 命中、流式状态、解析状态、风险等级、降级状态和人工确认状态。所有 AI 场景必须落表。

`AiScene` 至少包括 `TRIAGE`、`PRE_CONSULTATION_CHAT`、`DIAGNOSTIC_ASSIST`、`ORDER_SUGGESTION`、`PRESCRIPTION_REVIEW`、`MEDICAL_RECORD_DRAFT`、`EXAMINATION_REPORT_ASSIST`、`LAB_REPORT_ASSIST`、`IMAGE_ANALYSIS`、`SCHEDULE_SUGGESTION`。

`MEDICATION_SUGGESTION` 不作为独立公开 `AiScene`、独立 API 入口或独立通知 producer。用药建议固定归入 `PRESCRIPTION_REVIEW` 的 `medicationSuggestions` 结构化字段，并随 `PrescriptionAiReviewRecord` 的审核状态、确认绑定和病案归档引用闭合；若未来拆出独立场景，必须新增业务入口、状态机、确认规则、通知 producer 和归档资料引用后才能进入事件矩阵。

`AiScenarioService` 是场景接口族，定义各 AI 场景的业务级契约。它采用 interface，是为了让业务服务依赖稳定语义，而非依赖模型供应商。

`SpringAiGateway` 是 `ai-service` 内部适配器，封装 Spring AI 的 `ChatClient`、`ChatModel`、`EmbeddingModel`、`VectorStore`、结构化输出解析和 streaming API。业务服务不能直接访问该适配器。

`SpringAiConfig` 是模型配置对象，承载 provider、model、base URL、key、timeout、temperature、profile、stream enabled、RAG enabled、embedding model 和 vector store 配置。配置由 profile 区分真实模型、课程代理、本地模型和模拟实现。

`PromptTemplateDefinition` 表达 Prompt 场景、变量、安全约束、输出 JSON schema、启停状态和归属。`PromptTemplateVersion` 表达具体版本、发布时间、发布人、发布校验结果和回滚关系。AI 调用记录必须写入模板版本。

`KnowledgeDocument`、`KnowledgeChunk`、`EmbeddingJob` 和 `VectorIndexMetadata` 共同表达 RAG 工程链路。文档导入后切分为 chunk，EmbeddingJob 调用 Spring AI `EmbeddingModel` 写入 `VectorStore`，索引元数据记录模型、维度、版本和启停。

`RagRetrievalService` 负责按场景、患者上下文和知识库版本检索片段，并把命中片段、分数和引用写入 AI 调用记录。业务服务只看到引用摘要，不直接操作向量库。

`AiStreamSession` 是流式会话实体，承担 sessionId、aiRecordId、scene、ownerAccountId、ownerRole、createdByService、businessObjectType、businessObjectId、sequence 游标、状态、取消标记、降级标志、错误原因、最终结果引用和过期时间。它支撑前端创建、取消、重连、状态查询、最终结果查询和片段补拉。面向前端直连 SSE 的创建响应必须返回一次性 `streamAccessToken`，token claims 至少包含 `sessionId`、`ownerAccountId`、`scene`、`businessObjectType`、`businessObjectId`、`expiresAt` 和只读 scope，用于 `ai-service` 或网关校验流式读取、片段补拉、状态查询和最终结果读取的所有权。

`AiStreamFragment` 是流式片段实体，保存 sequence、eventType、contentDelta、ragRefs、partialJson、timestamp 和 checksum。它让 SSE 断线后可以按 Last-Event-ID 或 sequence 补拉。

`ChatModelAdapter` 和 `StreamingAdapter` 是模拟实现，必须位于 `ai-service` 的 Spring AI 适配边界内。模型不支持真实流式时，模拟适配器把完整结果拆分为一致的流式事件。

### AI 排班草案

`ScheduleSuggestionDraft` 属于 `catalog-service`，表达一次 AI 排班建议草案。它保存请求条件、目标科室、日期范围、生成状态、aiRecordId、草案版本、冲突汇总、采纳状态、应用结果和管理员备注。草案由 `ai-service` 生成建议内容，由 `catalog-service` 保存、校验和应用。

`ScheduleSuggestionItem` 是草案明细，表达建议日期、时段、医生、科室、号源、挂号费、建议依据、冲突列表、采纳状态、人工修改痕迹、应用结果和失败原因。它支持部分采纳、单条忽略和人工修改后应用。

`ScheduleConflict` 是排班冲突值对象，表达医生时间冲突、科室号源冲突、停诊冲突、员工不可用、重复排班和规则冲突。它使 AI 建议与正式排班唯一约束之间有可解释的衔接。

### 通知

`NotificationRequestedPayload` 是 `NotificationRequestedEvent` 的负载值对象，表达触发来源、sourceEventId、sourceEventType、sourceService、sourceActionId 或 sourceCommandId、notificationType、dedupeKey、目标用户、目标角色、科室、visitCase、风险等级和 payload。它的来源字段采用可直接编码的 XOR 约束：事件来源必须同时提供 `sourceEventId/sourceEventType/sourceService`，并且 `sourceActionId/sourceCommandId` 均为空；动作来源必须提供 `sourceService`，且 `sourceActionId` 或 `sourceCommandId` 至少一个存在，并且 `sourceEventId/sourceEventType` 均为空。两类来源不能同时缺失，也不能同时携带；本方案不定义优先级兜底，冲突 payload 一律拒绝。事件触发的通知必须由生产方把原始业务事件信封中的 `eventId/eventType/producer` 分别写入 `sourceEventId/sourceEventType/sourceService`，`dedupeKey` 默认由 `{sourceEventId}:{notificationType}` 组成；非事件触发的业务动作不得伪造事件来源，必须提供稳定的 `sourceActionId` 或 `sourceCommandId`，`dedupeKey` 默认由 `{sourceService}:{sourceActionId/sourceCommandId}:{notificationType}` 组成。跨服务 topic 中只允许出现 `NotificationRequestedEvent` 这一事件名；不得再以 `NotificationEvent` 作为独立跨服务事件名称。

`NotificationRecord` 是通知落表实体，承担标题、内容、类型、目标、业务引用、已读状态和过期时间。需要可追溯或需补拉的通知必须落表。

`NotificationDelivery` 是投递记录，表达某个用户或 topic 展开后的投递状态、最后尝试时间、失败原因和已读时间。

`NotificationCursor` 是通知列表补拉游标值对象，表达用户、最后通知时间、最后通知 id 和方向。它使断线补拉可以稳定分页，避免只依赖前端时间戳。

`WebSocketSessionRegistry` 是运行时会话注册组件，维护用户、角色、科室、visitCase topic 到 WebSocket session 的映射。它是基础设施组件，不作为业务真相。

## 关键行为契约

### 患者预问诊与分诊

患者预问诊由 `patient-service` 暴露 BFF/业务编排接口。前端先创建 `PreConsultationSession`，再追加患者消息；需要 AI 继续追问时调用多轮对话入口，由 `patient-service` 写入患者消息、创建 `PRE_CONSULTATION_CHAT` AI 调用，并把 AI 追问作为新的 `PreConsultationMessage` 写回同一会话。当患者请求分诊时，`patient-service` 调用 `ai-service` 的 `TRIAGE` 场景，并把 aiRecordId、推荐科室、推荐医生、推荐理由、紧急程度和摘要写回会话。`/api/ai/triage` 是服务间或网关受控 AI 场景接口，不作为患者端直接维护会话状态的入口。

预问诊 AI 聊天必须形成状态闭环。非流式模式下，`POST /api/patient/pre-consultations/{sessionId}/ai-chat` 在本地事务中先写入患者新消息或引用最近患者消息，再调用 `ai-service` 的 `PRE_CONSULTATION_CHAT` 场景，解析成功后按连续 sequence 写入 AI 追问消息、更新 `summaryDraft`、`questionnaireCompleteness`、`aiRecordId` 和 `canEnterTriage`；若 AI 判断信息已足够，响应中的 `nextAction=TRIAGE_AVAILABLE`，前端才能启用分诊按钮。流式模式下，同一接口先创建会话侧 `PreConsultationMessage(AI_ASSISTANT, status=GENERATING)` 占位和 `AiStreamSession(scene=PRE_CONSULTATION_CHAT,businessObjectType=PRE_CONSULTATION_SESSION,businessObjectId=sessionId,messageId)`，返回 `aiStreamSessionId`、`sseUrl`、`streamAccessToken`、`streamStatusUrl` 和 `finalResultUrl`；SSE 片段只用于展示，最终落库由 `patient-service` 消费 `AiStreamCompletedEvent(scene=PRE_CONSULTATION_CHAT)` 按 `preConsultationChat:{messageId}:{sessionId}:final:{finalVersion}` 幂等写回同一条 AI 消息、刷新摘要和 `canEnterTriage`。同一会话每次 AI 追问都必须使用递增 sequence；重复 final 且 checksum 一致时返回既有写回结果，内容冲突进入 Inbox 死信。AI 不可用或解析失败时，会话保留患者消息，状态转为 `DEGRADED_COMPLETED` 或保持 `COLLECTING` 并设置 `manualRegistrationAllowed=true`、`triageUnavailableReason` 和手工选择科室/医生提示，患者仍可不经 TRIAGE 手工挂号；只有 `canEnterTriage=true` 或医生/收费员人工标记信息足够时才允许调用分诊接口。

患者确认挂号时，挂号请求携带 `preConsultationSessionId` 和可选 `triageResultId`。挂号成功后由事件把会话绑定到 `registrationId` 和 `visitCaseId`。医生端读取预问诊摘要时通过 `outpatient-service` 或 `patient-service` 授权接口获取，只允许当前接诊医生、授权科室医生和管理员查看。

预问诊会话状态包括 `CREATED`、`COLLECTING`、`AI_CHAT_RUNNING`、`TRIAGE_READY`、`TRIAGE_RUNNING`、`TRIAGE_COMPLETED`、`DEGRADED_COMPLETED`、`BOUND_REGISTRATION`、`BOUND_VISIT`、`CLOSED`。消息追加只允许在 `CREATED`、`COLLECTING`、`TRIAGE_READY`、`TRIAGE_COMPLETED` 和 `DEGRADED_COMPLETED` 状态发生；触发 AI 追问时短暂进入 `AI_CHAT_RUNNING`，final 写回后回到 `COLLECTING` 或 `TRIAGE_READY`；触发分诊时状态转为 `TRIAGE_RUNNING`，完成后写入 `triageResult`、`summary`、`aiRecordId` 和 `ragRefs`。AI 不可用时，`patient-service` 仍保存会话和患者输入，返回 `DEGRADED_COMPLETED`，允许患者手工选择科室和医生继续挂号。

患者资料与预问诊是患者端主流程入口。患者注册默认由 `patient-service` 编排：先以手机号和身份证号校验患者档案唯一性，再调用 `auth-service` 的账号预占用接口校验登录名或手机号唯一性，随后在本地事务创建 `PatientProfile(PENDING_ACCOUNT_BIND)` 和注册幂等记录，最后以 service token 调用 `auth-service` 创建账号并绑定 patientId。`auth-service` 是 accessToken 唯一签发方，`patient-service` 只透传登录 token 或返回需要重新登录的状态。

患者注册的事务边界不跨库。`patient-service` 本地档案提交成功而账号绑定失败时，档案进入 `ACCOUNT_BIND_FAILED`，返回 `accountBindingRetryToken` 和 `bindingRetryApi`，不签发 accessToken；前端提示稍后重试或由管理员处理。重复注册以 `phone + idNo`、`clientRequestId` 和账号名作为幂等业务键：相同资料重复请求返回既有 patientId；手机号冲突返回 `PATIENT_PHONE_CONFLICT`；身份证冲突返回 `PATIENT_ID_NO_CONFLICT`；账号已被其他患者占用返回 `ACCOUNT_ALREADY_BOUND_OTHER_PATIENT`。`POST /api/patient/account-binding/retry` 复用原注册上下文重试账号创建，成功后由 `auth-service` 签发 token 并返回给 `patient-service` 透传。

### 挂号、收费与候诊

`registration-service` 校验排班快照并创建挂号，随后请求 `billing-service` 创建挂号收费单。患者或收费员完成模拟支付后，`billing-service` 发布 `PaymentSucceededEvent`，payload 中标明 businessType 为 `REGISTRATION`、businessId、chargeBillId、paymentRecordId、patientId、amount 和支付来源。`registration-service` 幂等创建候诊票并发布 `RegistrationPaidEvent`；`outpatient-service` 只通过该事件创建 `VisitCase`，并发布 `VisitCaseCreatedEvent`。医生叫号接口可在 `visitCaseId` 尚未创建时返回 `EVENT_PENDING`，接诊接口必须有 `visitCaseId`；若事件延迟，医生端可触发后台补偿查询 `GET /api/outpatient/visits/by-registration/{registrationId}` 或由服务间补偿接口重放创建。

退号时，`registration-service` 判断挂号支付、收费单和候诊接诊状态。未支付退号固定采用唯一默认路径：若不存在收费单，`registration-service` 在本地事务内把 `Registration` 推进为 `CANCELLED` 并发布 `RegistrationCancelledEvent(cancelPath=UNPAID_LOCAL_CANCEL)`；若已经存在未支付 `ChargeBill`，`registration-service` 先以 service token 同步调用 `billing-service` 的取消未支付收费单命令，`billing-service` 在取消事务中发布 `ChargeBillCancelledEvent`，同步调用成功后 `registration-service` 再提交本地取消并发布 `RegistrationCancelledEvent(cancelPath=UNPAID_BILL_CANCELLED)`。`billing-service` 不消费 `RegistrationCancelledEvent` 执行收费单取消写操作，避免事件和同步命令双路径写入。同步取消收费单失败时，挂号保持原 `WAIT_PAY`，只记录 `cancelStatus=BILL_CANCEL_FAILED_RETRYABLE`，退号 API 返回 `chargeBillCancelStatus=FAILED_RETRYABLE` 和 `availableActions=RETRY_CANCEL/CONTACT_CASHIER`，不发布 `RegistrationCancelledEvent`；后台补偿以 `registrationCancel:{registrationId}:{chargeBillId}:{reasonCode}` 为幂等键重试同一命令。已支付但未接诊的退号先进入 `CANCEL_REQUESTED/REFUNDING`，由 `billing-service` 处理退款；`RefundSucceededEvent(businessType=REGISTRATION)` 到达后，`registration-service` 幂等推进 `Registration=CANCELLED`、`QueueTicket=CANCELLED`，再发布 `RegistrationCancelledEvent(cancelPath=PAID_REFUND_SUCCEEDED)` 和 `QueueChangedEvent`。退款被驳回时挂号解除退款中状态并保留原候诊或已支付状态，返回可继续候诊或重新申请；退款失败时保持 `REFUND_FAILED`，允许收费员重试或人工关闭；已接诊、已进入 `IN_VISIT` 或已产生后续医嘱的挂号不能自动取消，只能进入 `MANUAL_REVIEW_REQUIRED` 并创建 `RegistrationCancelManualReview`。

退号人工处理必须通过 `POST /api/registrations/{registrationId}/cancel-manual-reviews/{reviewId}/resolve` 闭合。结论包括 `APPROVE_CANCEL_WITH_REFUND_REF`、`APPROVE_CANCEL_NO_REFUND`、`REJECT_AND_RESTORE_QUEUE`、`REJECT_KEEP_VISITING`、`MARK_COMPLETED_WITH_FINANCIAL_NOTE`。处理结论需要记录操作者、原因、财务引用、是否取消挂号、是否恢复原候诊/就诊状态和是否允许归档。允许状态转移为 `MANUAL_REVIEW_REQUIRED -> CANCELLED/PAID/QUEUED/VISITING/COMPLETED`；结论为最终取消时发布 `RegistrationCancelledEvent(cancelPath=MANUAL_REVIEW_APPROVED)` 和必要的 `QueueChangedEvent`，结论为恢复时只发布 `QueueChangedEvent` 或本地审计事件，不发布取消事件。病案归档对 `MANUAL_REVIEW_REQUIRED` 视为 blocking；人工结论 `allowArchive=true` 且目标状态为 `COMPLETED` 或存在明确取消闭合时解除 blocking，否则继续作为 warning 或 blocking 展示。

### 医生坐诊、医嘱与处置

医生端可以通过 `outpatient-service` 工作台看到候诊队列读模型，但候诊票的叫号、过号、重叫、接诊和结束写入唯一归属 `registration-service`。若保留 outpatient 前端入口，它只能作为 BFF 以 service token 调用 `registration-service` 的队列接口，必须原样传递 `Idempotency-Key`、`traceId` 和操作者身份；BFF 调用失败时按下游错误码透传 `EVENT_PENDING`、`QUEUE_STATE_CONFLICT`、`DOWNSTREAM_UNAVAILABLE`，不在本地写 `QueueTicket`。接诊动作先由 `registration-service` 将 `QueueTicket` 写为 `IN_VISIT`，再由 `outpatient-service` 查询或补偿创建 `VisitCase`；`visitCaseId` 未就绪时返回 `EVENT_PENDING`，医生端可重试或触发服务间补偿，禁止前端伪造就诊主索引。保存初诊后，医生可调用 AI 辅助诊断与医嘱建议。`ai-service` 返回的内容先由 `outpatient-service` 保存为 `DiagnosisSuggestion` 或 `OrderSuggestion`，医生选择采纳、修改、拒绝或手工覆盖。正式诊断、检查、检验和处置订单由医生确认接口创建并成为事实源。

门诊 AI 诊断建议的非流式模式由 `outpatient-service` 汇总初诊、预问诊、历史摘要和 RAG refs 后调用 `DIAGNOSTIC_ASSIST`，同步创建 `DiagnosisSuggestion(READY_FOR_REVIEW)` 并返回 `diagnosisSuggestionId`、候选诊断、依据和风险。流式模式先创建 `DiagnosisSuggestion(GENERATING)`，再创建 `AiStreamSession(scene=DIAGNOSTIC_ASSIST,businessObjectType=VISIT_CASE,businessObjectId=visitCaseId,diagnosisSuggestionId)`；`AiStreamCompletedEvent` 必须携带 `diagnosisSuggestionId` 或可由 `visitCaseId + sessionId` 唯一反查。`outpatient-service` 消费 final 后按 `diagnosisSuggestion:{diagnosisSuggestionId}:{sessionId}:final:{finalVersion}` 幂等写回候选诊断和依据，成功进入 `READY_FOR_REVIEW`，解析失败进入 `PARSE_FAILED_REVIEWABLE`，模型失败进入 `FAILED_RETRYABLE`。医生在 `POST /api/outpatient/diagnoses/confirm` 中可以引用 `diagnosisSuggestionId`、`aiRecordId` 和 `finalVersion`，也可以修改文本后确认；采纳、修改采纳和拒绝都写入建议审计，正式 `DiagnosisRecord` 只在确认接口中生成。

门诊 AI 医嘱建议采用同样的建议资源模型。非流式模式创建 `OrderSuggestion(READY_FOR_REVIEW)` 并返回 `orderSuggestionId`；流式模式创建 `OrderSuggestion(GENERATING)` 和 `AiStreamSession(scene=ORDER_SUGGESTION,businessObjectType=VISIT_CASE,businessObjectId=visitCaseId,orderSuggestionId)`，completion 由 `outpatient-service` 按 `orderSuggestion:{orderSuggestionId}:{sessionId}:final:{finalVersion}` 幂等写回。医生创建正式医嘱时通过 `aiSuggestionRef` 引用 `orderSuggestionId`、`aiRecordId`、`finalVersion`、`suggestedItemIds` 和采纳方式；采纳意味着把建议转成订单草稿，修改采纳记录差异，拒绝只保留审计。AI 建议不得直接发布 `MedicalOrderConfirmedEvent`，也不得绕过医生确认生成收费单。

检查、检验和处置订单创建后进入医生确认和待缴费状态。`outpatient-service` 发布统一 `MedicalOrderConfirmedEvent`，payload 中用 orderType 区分 `EXAMINATION`、`LAB_TEST`、`TREATMENT`，并包含订单 id、项目快照、金额、visitCaseId、patientId 和医生信息。`billing-service` 据此创建费用。支付成功事件仍以 businessType 区分检查、检验和处置，执行侧服务据此创建任务。

处置订单的执行由 `treatment-service` 负责。它只在收到 `PaymentSucceededEvent(businessType=TREATMENT)` 后创建 `TreatmentExecutionTask`，并发布 `TreatmentTaskCreatedEvent`。执行人员接收、开始、完成后发布 `TreatmentCompletedEvent`。`outpatient-service` 消费事件更新处置订单读模型为已完成，并把处置记录纳入 `VisitOverview` 和病案归档资料。处置人工闭合后的唯一映射口径如下：未开始退款成功时 `TreatmentExecutionTask=CANCELLED`、`TreatmentOrder.status=REFUNDED`、`manualReviewStatus=NONE`、`CaseArchiveMaterial=pass`；执行中退款且人工结论 `APPROVE_CANCEL_WITH_REFUND` 时任务为 `MANUAL_REVIEW_RESOLVED`、订单为 `REFUNDED`、`manualReviewStatus=RESOLVED_ALLOW_ARCHIVE`、退款必须为 `SUCCEEDED` 或 `MANUAL_CLOSED` 且 `allowArchive=true` 才解除 blocking；执行中退款但结论 `REJECT_REFUND_CONTINUE_EXECUTION` 时任务回到 `IN_PROGRESS` 或保持 `MANUAL_REVIEW_RESOLVED` 并要求继续执行，订单为 `EXECUTING`，病案仍 blocking；已完成后退款结论 `KEEP_EXECUTED_WITH_FINANCIAL_NOTE` 时任务保持 `COMPLETED`，订单保持 `EXECUTED`，退款事实为 `SUCCEEDED/MANUAL_CLOSED/REJECTED` 之一，病案为 warning 或 pass；任何 `allowArchive=false` 或财务调整引用不可读时 `CaseArchiveMaterial` 保持 blocking。

处置执行记录更正通过 `POST /api/treatment/execution-records/{recordId}/corrections` 完成。更正请求必须包含 `correctedSummary`、`materialsUsed`、`correctionReason`、`operatorId` 和 `version`；服务端创建新有效记录并返回 `newRecordId`、`voidedRecordId`。更正会发布 `TreatmentExecutionRecordCorrectedEvent`，`outpatient-service` 更新处置读模型中的最新有效执行摘要，`medical-record-service` 刷新未归档病案资料或在已归档病案上追加 `CaseArchiveSupplement`。

退款成功时，`treatment-service` 消费 `RefundSucceededEvent(businessType=TREATMENT)`。若任务尚未开始，任务转为 `CANCELLED` 并发布 `TreatmentCancelledEvent`，`outpatient-service` 将处置订单转为 `REFUNDED`。若任务已开始但未完成，任务转为 `MANUAL_REVIEW_REQUIRED`，由收费员或管理员处理是否允许部分退款。若任务已完成，执行事实不撤销，退款只作为财务调整和病案补充资料，不把处置订单回滚为未执行。

处置人工处理闭合必须通过 `POST /api/treatment/tasks/{taskId}/manual-review/resolve` 完成并发布 `TreatmentManualReviewResolvedEvent`。结论枚举固定为 `APPROVE_CANCEL_WITH_REFUND`、`APPROVE_PARTIAL_REFUND_WITH_ADJUSTMENT`、`REJECT_REFUND_CONTINUE_EXECUTION`、`KEEP_EXECUTED_WITH_FINANCIAL_NOTE`、`MARK_ABNORMAL_RESOLVED_NO_REFUND`；事件 payload 必须带 `taskStatusAfterResolve`、`orderStatusAfterResolve`、`manualReviewStatus`、`refundRecordId`、`refundStatus`、`financialAdjustmentRef`、`allowArchive` 和 `caseArchiveBlockingLevel`。`outpatient-service` 消费后把 `GET /api/outpatient/orders/{id}` 的响应同步更新为 `currentStatus`、`manualReviewStatus`、`manualReviewRef`、`refundRef`、`caseArchiveBlockingLevel` 和 `availableActions`，前端工作台不得自行从任务状态推断订单终态。若请求 `allowArchive=false`，`medical-record-service` 消费后继续保留 blocking 项，并在 `CaseArchiveMaterial` 中显示处理结论和跳转入口。若结论类型要求财务调整但缺少 `financialAdjustmentRef`，`treatment-service` 拒绝闭合并返回 `FINANCIAL_ADJUSTMENT_REQUIRED`；若消费端发现引用的日结调整尚未确认，则将 Inbox 置为可重试或 warning，不解除归档 blocking。若人工结论被更正，必须新建更正版本并再次发布 `TreatmentManualReviewResolvedEvent`，消费者按 `manualReviewId + version` 更新读模型，只保留最高版本为当前结论。

### 检查、检验、AI 初步报告与影像分析

检查或检验支付成功后，`medical-tech-service` 创建 `MedicalTechTask`。医技人员接收、开始执行后，可调用检查 AI 初步报告、检验 AI 初步报告或影像 AI 分析。AI 初步报告输入为订单快照、任务信息、结构化指标、附件摘要、影像元数据或患者上下文；输出为初步报告、风险等级、引用知识片段、aiRecordId 和人工复核状态。`POST /api/medical-tech/tasks/{taskId}/ai-preliminary-report` 支持非流式和流式双模式，必须由同一业务接口创建或复用 `AiPreliminaryReport`，前端不得绕过该接口直接创建通用 AI 流式会话。

AI 初步报告必须经过独立复核接口闭合。`AiPreliminaryReport` 状态包括 `GENERATING`、`READY_FOR_REVIEW`、`PARSE_FAILED_REVIEWABLE`、`ADOPTED`、`MODIFIED_ADOPTED`、`REJECTED`、`SUPERSEDED`，复核动作包括 `ADOPT`、`MODIFY`、`REJECT`。非流式模式由 `medical-tech-service` 同步调用 `ai-service` 场景接口，解析成功后写入 `draftText/riskLevel/ragRefs` 并返回 `reviewStatus=READY_FOR_REVIEW`；流式模式先创建 `AiPreliminaryReport(GENERATING)` 和 `AiStreamSession(scene=EXAMINATION_REPORT_ASSIST/LAB_REPORT_ASSIST,businessObjectType=MEDICAL_TECH_TASK,businessObjectId=taskId,reportId)`，响应返回 `reportId`、`aiRecordId`、`aiStreamSessionId`、`sseUrl`、`streamAccessToken`、`streamStatusUrl`、`finalResultUrl` 和 `reviewStatus=GENERATING`。流式 final 固定由 `medical-tech-service` 消费 `AiStreamCompletedEvent` 写回同一条 `AiPreliminaryReport`，幂等键为 `aiPreReport:{reportId}:{sessionId}:final:{finalVersion}`；重复 final 返回既有写回结果，缺少报告记录时 Inbox 重试并在耗尽后死信，结构化解析失败进入 `PARSE_FAILED_REVIEWABLE` 并保存 raw final，复核接口只允许 `REJECT` 或 `MODIFY` 后采纳。采纳或修改采纳时，`medical-tech-service` 可根据报告生成结果草稿，返回 `adoptedResultDraftId` 并把草稿绑定到任务；拒绝时只保留 AI 记录、原因和复核审计，不允许直接写入最终结果。复核接口使用 `version` 和 `Idempotency-Key` 防止重复采纳，同一份报告只能产生一个当前有效的采纳草稿。

影像 AI 分析保存为 `ImageAiAnalysisRecord`，包括 findingText、riskLevel、confidence、overlayJson、overlaySchemaVersion、overlayCoordinateSystem、source、reviewStatus 和 aiRecordId。非流式模式由 `medical-tech-service` 同步调用 `ai-service` 后一次性写入 finding 与 overlay；流式模式先创建 `ImageAiAnalysisRecord(GENERATING)`，再以 `scene=IMAGE_ANALYSIS`、`businessObjectType=IMAGE_ATTACHMENT`、`businessObjectId=imageId`、`analysisId` 写入 `AiStreamSession` 授权快照，文本说明按 SSE 片段展示，overlay 只允许在 final payload 中出现。`AiStreamCompletedEvent(scene=IMAGE_ANALYSIS)` 固定由 `medical-tech-service` 消费并写回同一条分析记录，payload 必须直接包含 `analysisId`，或保证可通过 `businessObjectType=IMAGE_ATTACHMENT + businessObjectId=imageId + sessionId` 唯一查询到 `ImageAiAnalysisRecord`。写回幂等键为 `imageAnalysis:{analysisId}:{sessionId}:final:{finalVersion}`；重复 completion 只返回既有写回结果；记录缺失进入可重试 Inbox，重试耗尽后死信并保留运维入口；overlay 解析失败时记录进入 `PARSE_FAILED_REVIEWABLE` 并保留 raw final；通知副作用只在首次成功写回或高风险识别时触发。前端不能直接把 final overlay 写入业务库，只能展示片段并调用复核接口。医技人员可以采纳、修改或拒绝 AI 结果；只有最终保存的 `ExaminationResult` 或 `LabTestResult` 才作为正式报告进入门诊医生端。

影像 overlay schema 固定为版本化 JSON：包含 `schemaVersion`、`coordinateSystem=PIXEL/NORMALIZED`、`imageWidth`、`imageHeight`、`layers`、`boxes`、`masks`、`heatmaps`、`labels`、`confidence` 和 `checksum`。final 解析失败时，`ImageAiAnalysisRecord` 进入 `PARSE_FAILED_REVIEWABLE`，保留 findingText、rawFinalRef 和错误摘要，overlayJson 为空，医技人员仍可人工填写或重新发起分析；复核接口的前置状态为 `READY_FOR_REVIEW`、`PARSE_FAILED_REVIEWABLE` 或 `DEGRADED_READY_FOR_REVIEW`。

结果完成事件刷新医生端、患者端和病案读模型，并触发 WebSocket 通知。若通知失败，医生端仍可通过 `VisitOverview` 看到最终结果。

医技任务取消是跨服务事实。退款成功或授权人工取消未开始任务时，`medical-tech-service` 将任务置为 `CANCELLED` 并发布 `MedicalTechTaskCancelledEvent`，payload 至少包含 `taskId`、`orderId`、`orderType`、`visitCaseId`、`refundRecordId`、`cancelReason`、`cancelledAt`。`outpatient-service` 消费后把检查/检验订单读模型推进为退款取消或已取消，`medical-record-service` 将对应病案资料项标记为 pass 或 warning，`notification-service` 推送患者端和医生端状态变化。已进入 `IN_PROGRESS` 或 `COMPLETED` 的任务不能通过取消事件回滚，只能走结果更正或人工退款说明。

### 处方、模板、AI 审核、收费与药房

医生可从公共、科室或个人处方模板生成处方草稿。套用模板时，`prescription-service` 通过 `catalog-service` 获取模板版本和药品快照，并保存 `PrescriptionTemplateApplication`。处方模板的维护、发布、停用和可见范围归属 `catalog-service`；处方草稿、审核和确认归属 `prescription-service`。

处方审核通过 `ai-service` 的 `PRESCRIPTION_REVIEW` 场景完成，高风险结果由 `ai-service` 统一发布 `AiHighRiskDetectedEvent`，并由 `ai-service` 内部通知请求生成器在同一 Outbox 链路中派生 `NotificationRequestedEvent`；`notification-service` 不直接消费 `AiHighRiskDetectedEvent` 生成高风险通知。业务服务只绑定风险结论、更新风险读模型和记录人工说明，不发布 AI 高风险通知请求，也不自行发明高风险跨服务事件。用药建议不再作为 `MEDICATION_SUGGESTION` 独立场景出现，而是 `PRESCRIPTION_REVIEW` 结果中的固定 `medicationSuggestions` 字段，与 warnings、interactionRisks 和 dosageHints 一起写入 `PrescriptionAiReviewRecord`。医生确认处方时可以采纳或忽略这些子建议，但确认绑定仍只引用 `aiReviewRecordId/finalVersion`，不引用独立 medication suggestion 资源。医生确认处方后，`prescription-service` 发布 `PrescriptionConfirmedEvent`，`billing-service` 创建处方费用。患者支付成功后，事实事件只能由 `billing-service` 发布 `PaymentSucceededEvent(businessType=PRESCRIPTION)`。

处方 AI 审核必须提供非流式与流式双模式。非流式模式由 `prescription-service` 汇总处方当前版本、诊断、过敏史、检查检验结果和用药上下文后调用 `ai-service`，同步创建 `PrescriptionAiReviewRecord(READY_FOR_CONFIRM)` 并返回风险、警示、建议和 aiRecordId。流式模式先在 `prescription-service` 创建 `PrescriptionAiReviewRecord(GENERATING)` 并绑定 `prescriptionId`、处方版本、reviewRecordId 和 `clientRequestId`，再以 `scene=PRESCRIPTION_REVIEW`、`businessObjectType=PRESCRIPTION`、`businessObjectId=prescriptionId`、`reviewRecordId` 创建 `AiStreamSession`，响应立即返回 `reviewStatus=GENERATING`、`aiStreamSessionId`、`sseUrl`、`streamAccessToken`、`streamStatusUrl` 和 `finalResultUrl`；前端只展示 SSE 片段和恢复进度，不直接写处方审核结果。`AiStreamCompletedEvent(scene=PRESCRIPTION_REVIEW)` 的 payload 必须携带 `prescriptionId` 和 `reviewRecordId`，或者携带可由 `businessObjectType=PRESCRIPTION + businessObjectId + sessionId` 唯一反查到同一审核记录的业务键。`prescription-service` 消费 completion 后按 `prescriptionAiReview:{reviewRecordId}:{sessionId}:final:{finalVersion}` 幂等解析 final：成功则把记录推进为 `READY_FOR_CONFIRM`，解析失败则进入 `PARSE_FAILED_REVIEWABLE` 并保留 raw final，取消或模型失败分别进入 `CANCELLED` 或 `FAILED_RETRYABLE`。AI 审核完成度的唯一事实源是 `PrescriptionAiReviewRecord.reviewStatus` 和处方详情中的当前审核记录引用；`Prescription.status` 在医生确认前保持 `DRAFT`，不设置审核完成类主状态。医生确认处方的前置是绑定当前处方版本的审核记录；高风险必须填写 `manualOverrideReason` 或药师/管理员配置要求的人工说明，且只有医生确认接口能推进正式处方状态。

AI 高风险通知生产者矩阵固定如下，所有场景的唯一通知请求 producer 均为 `ai-service` 内部通知请求生成器。它消费或监听本服务事务中的 `AiHighRiskDetectedEvent`，按 `sourceEventId=AiHighRiskDetectedEvent.eventId` 派生 `NotificationRequestedEvent(type=AI_HIGH_RISK)`，payload 中 `dedupeKey={sourceEventId}:AI_HIGH_RISK`，生产方内部 Outbox 幂等可另用 `aiRisk:{aiRecordId}:{riskLevel}`，但不得把 target 或风险等级写入通知请求的 `dedupeKey`；派生失败进入 `ai-service` 通知请求 Outbox 重试或死信，不回滚 AI 调用记录。业务服务消费 `AiHighRiskDetectedEvent` 时只能维护风险摘要、人工确认要求或页面红点读模型，若需要业务专属通知文案，只能通过 `ai-service` 的场景配置提供模板变量，不改变 producer。

| AI 场景 | 高风险事件 producer | 通知请求 producer | 业务服务职责 | 目标计算 | 重试/死信归属 |
|---|---|---|---|---|---|
| `TRIAGE`、`PRE_CONSULTATION_CHAT` | `ai-service` | `ai-service` 内部通知请求生成器 | `patient-service` 更新预问诊风险摘要和人工提示，不直接通知患者模型原文 | 接诊医生、分诊管理员；患者只接收脱敏就诊建议 | `ai-service` Outbox/Inbox 与通知请求死信 |
| `DIAGNOSTIC_ASSIST`、`ORDER_SUGGESTION` | `ai-service` | `ai-service` 内部通知请求生成器 | `outpatient-service` 标记医生需人工确认风险建议 | 接诊医生、必要时科室主任或管理员 | `ai-service` Outbox/Inbox 与通知请求死信 |
| `PRESCRIPTION_REVIEW` | `ai-service` | `ai-service` 内部通知请求生成器 | `prescription-service` 绑定审核记录、`medicationSuggestions` 子结果和人工说明要求 | 开方医生、药师或药房审核角色、必要时管理员 | `ai-service` Outbox/Inbox 与通知请求死信 |
| `EXAMINATION_REPORT_ASSIST`、`LAB_REPORT_ASSIST`、`IMAGE_ANALYSIS` | `ai-service` | `ai-service` 内部通知请求生成器 | `medical-tech-service` 标记报告或影像分析需复核 | 当前医技人员、执行科室负责人、接诊医生 | `ai-service` Outbox/Inbox 与通知请求死信 |
| `MEDICAL_RECORD_DRAFT` | `ai-service` | `ai-service` 内部通知请求生成器 | `medical-record-service` 标记草稿需医生复核，不推进正式病历 | 生成草稿医生、病案管理员可选 | `ai-service` Outbox/Inbox 与通知请求死信 |
| `SCHEDULE_SUGGESTION` | `ai-service` | `ai-service` 内部通知请求生成器 | `catalog-service` 标记排班草案风险或冲突需管理员确认 | 发起管理员、排班管理员角色 | `ai-service` Outbox/Inbox 与通知请求死信 |

本轮完整交付固定采用唯一可验收路径：`billing-service -> PaymentSucceededEvent(businessType=PRESCRIPTION) -> prescription-service -> PrescriptionPaidEvent -> pharmacy-service`。`PrescriptionPaidEvent` 只能由 `prescription-service` 在消费支付事实、更新本地处方支付读模型后发布；`pharmacy-service` 只消费 `PrescriptionPaidEvent` 创建待发药记录，不直接消费处方支付的 `PaymentSucceededEvent` 建单。省略派生事件的教学裁剪方案只允许写入附录或降级说明，不属于本轮默认实现、最小验收脚本或事件测试路径。发药记录唯一键为 `prescriptionId + paymentRecordId`，重复事件只返回既有发药记录。

处方未支付撤回只允许在 `DRAFT`、`CONFIRMED` 或 `WAIT_PAY` 且未支付时发生。已完成 AI 审核但未确认的处方仍按 `Prescription.status=DRAFT` 处理，撤回或放弃草稿不读取处方主状态中的审核完成值，而是把当前未绑定的 `PrescriptionAiReviewRecord` 置为 `CANCELLED` 或在处方明细版本变化时置为 `SUPERSEDED`。默认路径与未支付退号保持一致：不存在收费单时由 `prescription-service` 本地撤回并发布 `PrescriptionWithdrawnEvent`；存在未支付 `ChargeBill` 时，`prescription-service` 必须先同步调用 `billing-service` 的取消未支付收费单命令，成功后再提交处方撤回并发布 `PrescriptionWithdrawnEvent`。`billing-service` 不消费 `PrescriptionWithdrawnEvent` 取消收费单，`PrescriptionWithdrawnEvent` 只表达处方撤回事实并供病案、通知和读模型更新使用。同步取消失败时处方保持原状态，撤回接口返回 `chargeBillCancelStatus=FAILED_RETRYABLE`、`availableActions=RETRY_WITHDRAW/CONTACT_CASHIER`，后台补偿以 `prescriptionWithdraw:{prescriptionId}:{chargeBillId}:{reasonCode}` 为幂等键重试同一同步命令；若收费单已经支付、退款中或日结锁定，则直接拒绝撤回并提示走退款或退药流程。

已支付未发药退款的默认闭环是：`prescription-service` 申请退款，`billing-service` 成功后发布 `RefundSucceededEvent(businessType=PRESCRIPTION)`，`pharmacy-service` 取消 `PENDING/PREPARING/READY` 的未发药记录并发布 `DispenseCancelledEvent`，`prescription-service` 消费后写 `Prescription.status=REFUNDED` 并发布 `PrescriptionRefundCompletedEvent`。`medical-record-service` 消费 `PrescriptionRefundCompletedEvent` 后将处方资料项标记为退款闭合；若药房已发药，则 `pharmacy-service` 拒绝取消并要求走退药链路。

退药由药房发起，`pharmacy-service` 先校验 `DispenseRecord` 已发药、未重复退药、退药数量不超过已发数量、药品仍可退、处方未归档阻塞或允许归档后补充。退药退款建单固定采用同步命令优先且唯一可验收路径：`pharmacy-service` 在创建 `PharmacyReturnRecord` 前或同一应用用例中，以 service token 调用 `billing-service` 的退款申请 API，幂等键为 `pharmacyReturn:{dispenseId}:{clientRequestId}`，请求携带 `businessType=PHARMACY_RETURN`、`businessId=returnRecordId 或预分配 returnRequestId`、`chargeBillId`、`returnItems`、`amount`、`reason` 和药师操作者。`billing-service` 成功创建 `RefundRecord` 并发布 `RefundAppliedEvent` 后，`pharmacy-service` 才提交退药申请事实，把 `DispenseRecord.dispenseReturnStatus` 写为 `RETURN_REQUESTED`、保存 `refundRecordId/refundStatus=APPLIED|CONFIRMED|PROCESSING`，并发布 `PharmacyReturnRequestedEvent` 供处方、病案、通知和药房读模型刷新。`billing-service` 不消费 `PharmacyReturnRequestedEvent` 创建退款；该事件重放只能刷新只读投影或通知，不能补建 `RefundRecord`。

若同步退款申请失败，`PharmacyReturnRecord` 不进入 `RETURN_REQUESTED`，发药子状态保持原状态，退药接口返回 `refundApplyStatus=FAILED_RETRYABLE`、`availableActions=RETRY_RETURN_REQUEST/CONTACT_CASHIER`，后台补偿按同一幂等键重试同一退款申请命令；若 `billing-service` 返回不可退或金额冲突，退药申请被拒绝并保存失败审计，不发布 `PharmacyReturnRequestedEvent`。`RefundAppliedEvent`、`RefundRejectedEvent`、`RefundManuallyClosedEvent` 和 `RefundSucceededEvent(businessType=PHARMACY_RETURN)` 到达后，`pharmacy-service` 只更新既有 `PharmacyReturnRecord` 的退款读模型，不创建新退药申请。退款成功后，`pharmacy-service` 按退药数量写入 `PARTIAL_RETURNED` 或 `RETURNED`、发布 `PharmacyReturnCompletedEvent`；重复 `RefundSucceededEvent` 按 `refundRecordId` 幂等跳过，缺少退药记录进入 Inbox 重试和死信。`prescription-service` 消费完成事件后保持 `Prescription.status=DISPENSED` 并更新 `dispenseReturnStatus`、`returnedItems`、`refundRecordId` 和可归档摘要；`medical-record-service` 将退药事实纳入发药资料项。若药房取消退药且退款尚未成功，则 `PharmacyReturnRecord` 进入 `CANCELLED`，`dispenseReturnStatus` 回到 `NONE` 或前一部分退药状态；若已有退款申请，必须先由收费员驳回、失败人工关闭或确认无需退款后才能取消，取消动作保留审计且不发布退款成功事件。

### 收费、发票和日结闭环

收费单创建来源有两类：业务服务同步请求创建费用，或业务服务发布费用创建事件后由 `billing-service` 消费创建。挂号可使用同步创建以便立即返回支付入口；检查、检验、处置和处方优先使用事件创建以降低耦合。无论来源如何，`billing-service` 都以 businessType、businessId 和 Idempotency-Key 保证不重复创建。

支付成功事件 payload 必须区分 `REGISTRATION`、`EXAMINATION`、`LAB_TEST`、`TREATMENT` 和 `PRESCRIPTION` 等真实收费来源，并包含 chargeBillId、paymentRecordId、patientId、visitCaseId、amount、paidAt、operatorRole 和 itemSnapshots。下游执行服务只根据明确 businessType 创建对应任务。退药退款不得通过 `PaymentSucceededEvent` 表达，`PHARMACY_RETURN` 只出现在退款申请、退款成功、药房退药完成和日结调整语义中。

发票由 `billing-service` 在支付成功后按配置自动生成，或由收费员通过 `POST /api/billing/charge-bills/{id}/invoices` 手动生成。自动开票开关由收费场景、支付渠道和收费员窗口配置决定；关闭自动开票时，支付成功只把 `ChargeBill.invoiceStatus` 推进为 `NOT_INVOICED` 或 `AVAILABLE_TO_ISSUE`，不会隐式创建 `InvoiceRecord`。手动开票必须校验收费单已支付、未重复开票、可开票金额、患者/抬头快照、operatorId、开票原因和幂等键，响应返回 invoiceId、invoiceNo、status、printRecordId，并把 `ChargeBill.invoiceStatus` 推进为 `ISSUED`。重复开票默认拒绝，允许的补开只能针对原发票作废、抬头错误或历史未开票场景，并必须保存补开原因。已锁定日结后禁止原期间作废发票，允许按补打规则新增 `InvoicePrintRecord`；锁定后补开只能归属补开发生日或生成 `SettlementAdjustment`，不得静默改写已锁定汇总。发票详情、补打、重打、作废和打印历史均通过独立接口管理。日结由收费员或管理员按日期、收费员和收款方式生成，汇总支付、退款、发票和差异说明；日结生成后不修改支付事实，只保存汇总快照和导出记录。

日结锁定前，允许对纳入期间内的费用进行支付、退款、发票补打、发票作废、差异调整和重算。差异调整创建请求必须形成 `SettlementAdjustment(DRAFT)`，字段口径固定为 `sourceSettlementId`、`businessDate`、`adjustmentApplyMode`、可选 `effectiveSettlementId`、`adjustmentType`、`amount`、`direction`、`sourceRef`、`reason` 和 `evidenceRefs`；服务端响应同时返回按当前日结锁定状态计算出的目标日结建议、是否可参与汇总和后续动作。管理员确认后调整进入 `CONFIRMED` 并发布 `SettlementAdjustmentConfirmedEvent`；若 `sourceSettlementId` 指向未锁定日结且 `adjustmentApplyMode=CURRENT_UNLOCKED_SETTLEMENT`，确认后回写当前日结汇总并要求重算；若来源日结已锁定或调整发生在跨日退款后，`adjustmentApplyMode=NEXT_OPEN_SETTLEMENT`，确认后只参与下一次符合 `businessDate` 或退款发生日的未锁定日结，`effectiveSettlementId` 在汇总时写入；若仅用于解释差异，`adjustmentApplyMode=AUDIT_ONLY`，不进入汇总金额。确认响应必须返回 `sourceSettlementId`、`businessDate`、`adjustmentApplyMode`、`effectiveSettlementId`、`includedInSummary`、`targetSettlementStatus`、`nextAction` 和 `voidedByAdjustmentId`。日结锁定后，禁止修改已纳入日结的支付事实、发票作废和原期间重算；允许发票补打但补打记录挂到补打发生日；允许跨日退款，但退款归属退款发生日的日结，或在原日结上生成只读调整项。已确认调整被作废时，若尚未进入任何 `effectiveSettlementId` 可直接置为 `VOIDED`；若已进入有效日结，只能新增方向相反的冲销调整。日结详情 DTO、导出 DTO、调整创建/确认响应和 `SettlementAdjustmentConfirmedEvent` payload 必须使用同一字段口径。

### 病历病案

医生调用 AI 病历生成时先通过业务编排启动接口创建或复用 `MedicalRecordDraft(AI_GENERATING)`。非流式模式由 `medical-record-service` 汇总 visit、预问诊、初诊、诊断、医技结果、处置、处方、发药和退款摘要后调用 `ai-service`，在同一用例中把完成的 AI 结果写入草稿并返回 draftId、structuredContent 和 aiRecordId。流式模式先创建草稿和 AI 流式会话，返回 draftId、aiStreamSessionId、sseUrl、streamAccessToken、streamStatusUrl 和 finalResultUrl；前端直连 SSE 只展示片段，业务 final 主路径必须由 `medical-record-service` 消费 `AiStreamCompletedEvent(scene=MEDICAL_RECORD_DRAFT)` 幂等落入同一草稿，内部 final 回写命令只用于服务间补偿、运维重放或非流式同步回写。

AI final 入草稿与医生编辑保存是独立契约。final 写入接口只接受已完成的 aiRecordId、streamSessionId 和 finalVersion，按 `medicalRecordDraft:{draftId}:{streamSessionId}:final:{finalVersion}` 幂等解析结构化内容，成功后草稿进入 `AI_DRAFT`；解析失败进入可编辑降级草稿并保留 raw final 引用；取消生成后草稿进入 `ABANDONED` 或保留最近可编辑版本。医生在草稿详情页可恢复流式状态、补拉 final、取消生成、编辑保存草稿，草稿达到 `READY_FOR_CONFIRM` 后才能保存为 `MedicalRecord(CONFIRMED)`。`medical-record-service` 进行完整性检查时判断是否存在 `MedicalRecord.status=CONFIRMED` 的正式病历，而不是把 AI 草稿态混入正式病历状态。

AI 病历 final 回写的主路径固定为 `medical-record-service` 消费 `AiStreamCompletedEvent(scene=MEDICAL_RECORD_DRAFT)` 后在本服务事务中写入 `MedicalRecordDraft`；`POST /internal/medical-records/drafts/{draftId}/ai-final` 只作为 `ai-service` 内部补偿命令、`ops-service` 运维重放命令或非流式同步回写命令，不作为前端可直接调用的第二条业务入口，也不在网关公开 API 分组展示。仲裁顺序为：同一 `draftId + streamSessionId` 下，`finalVersion` 必须单调递增且同版本唯一；首次成功写入的 `finalVersion` 成为草稿当前 AI 版本；重复收到同版本且内容 checksum 一致时返回既有写回结果；同版本但 checksum 不一致时拒绝写入并返回 `FINAL_VERSION_CONTENT_CONFLICT`，Inbox 进入死信或补偿命令返回 409；更高 `finalVersion` 只有在草稿仍处于 `AI_GENERATING` 或 `AI_DRAFT` 且医生尚未保存更高人工编辑版本时才能替代当前 AI 版本。解析失败或模型降级不新增病历草稿状态，草稿状态保持或转入 `AI_DRAFT`，并通过独立字段 `degraded=true`、`parseStatus=DEGRADED_COMPLETED/PARSE_FAILED_REVIEWABLE`、`rawFinalRef` 和错误摘要表达降级来源，医生可继续编辑。若医生已经进入 `EDITING` 或 `READY_FOR_CONFIRM`，更高 final 不覆盖医生内容，只追加为 `MedicalRecordDraftAiVersion` 历史并在详情中提示可手动对比采纳。运维重放必须使用原 `eventId` 或原内部命令幂等键，不得制造新的 finalVersion；重放结果按上述规则记录为 `APPLIED`、`DUPLICATE_SKIPPED`、`OLDER_VERSION_SKIPPED`、`CONTENT_CONFLICT_DEAD_LETTERED` 或 `DOCTOR_EDIT_PROTECTED`。

归档时读取各服务状态或本地事件读模型。未完成支付、退款处理中、检查/检验结果未完成、处置未执行、处方未发药或正式病历缺失是 blocking item；通知失败、AI 降级、RAG 命中为空是 warning item。

### AI 流式响应

前端先调用业务服务或 `ai-service` 的 AI 流式会话创建接口，获得 sessionId、aiRecordId、SSE URL 和必返 `streamAccessToken`。SSE URL 固定为经网关访问的相对路径 `/api/ai/stream-sessions/{sessionId}/events`，开发和演示环境不再使用独立 `/sse` 前缀；前端通过原 Axios base URL 的同源网关建立 EventSource 或 fetch streaming 连接。`streamAccessToken` 是只读、短期、一次性或短期可复用的流式访问授权，必须绑定 `sessionId`、`ownerAccountId`、`scene`、`businessObjectType`、`businessObjectId`、`expiresAt` 和 scope；浏览器原生 EventSource 以 query 参数携带，支持 header 的实现也可同时携带 JWT header。`ai-service` 或网关以该 token 校验会话所有权，患者只能读取本人会话，医生/医技按业务授权快照读取，管理员按审计权限读取，服务间调用使用 service token。随后通过 SSE 连接接收 `start`、`chunk`、`citation`、`partial-json`、`final`、`error`、`cancelled`、`done` 事件。每个事件都有递增 sequence，前端按 sequence 缓存并展示。

用户取消时调用取消接口，`AiStreamSession` 从 `STREAMING` 转为 `CANCEL_REQUESTED`，模型适配器停止或忽略后续片段，最终转为 `CANCELLED` 并产生 `cancelled` 和 `done` 事件。SSE 断线后，前端以 `Last-Event-ID` 或 last sequence 调用片段补拉接口，再重连或直接查询最终结果。模型完成、解析失败、降级完成和用户取消都必须写入 `AiInteractionRecord` 和 `AiStreamSession`。

### Prompt 模板与 RAG 管理

Prompt 模板由 `ai-service` 管理。管理员创建模板草稿，完成变量、输出 schema、安全提示和场景权限配置后发起发布校验。发布校验必须检查必填变量、JSON schema、场景绑定、禁用词和回归样例。发布成功后新版本成为该场景默认版本；回滚时生成回滚关系并把默认版本指向旧版本，不删除历史版本。

知识库由 `ai-service` 管理。管理员导入文档后，文档进入解析、切分、Embedding、索引构建、启用或失败重试状态。Embedding 必须通过 Spring AI `EmbeddingModel`，向量写入通过 Spring AI `VectorStore` 或模拟向量存储适配器。业务 AI 场景只能使用已启用的知识库版本。检索测试接口必须返回 chunkRefs、score、sourceDocument 和可展示引用摘要。

### AI 医生排班

管理员在管理端选择科室、日期范围、医生可用时间、历史挂号量、历史接诊量和规则约束，调用 `catalog-service` 创建排班建议任务。`catalog-service` 组装目录上下文并调用 `ai-service` 的 `SCHEDULE_SUGGESTION` 场景。`ai-service` 生成结构化建议并返回 aiRecordId；`catalog-service` 保存 `ScheduleSuggestionDraft` 和 `ScheduleSuggestionItem`，执行冲突校验并标记每条建议的可采纳性。

管理员可编辑草案、部分采纳、忽略单条建议或重新校验冲突。应用时由 `catalog-service` 使用正式排班唯一约束和乐观锁写入 `DoctorSchedule`。成功和失败结果回写到草案，并发布 `ScheduleSuggestionAppliedEvent`。

排班草案生成、流式中断和页面刷新都以 `ScheduleSuggestionDraft` 为恢复锚点。`POST /api/catalog/schedule-suggestions` 在流式模式下必须先在 `catalog-service` 创建 `ScheduleSuggestionDraft(GENERATING)` 并提交本地事务，再以 `businessObjectType=SCHEDULE_SUGGESTION_DRAFT`、`businessObjectId=draftId` 调用 `ai-service` 创建流式会话，随后立即返回 `draftId`、`status/generationStatus`、`aiRecordId`、`aiStreamSessionId`、`sseUrl`、`streamAccessToken`、`draftVersion`、`readonly=false` 和 `availableActions`。前端收到流式响应后可直接连接 `sseUrl` 展示生成片段；若页面刷新、SSE 断线或创建响应已返回但前端未成功连接，则先调用草案详情接口恢复 `aiStreamSessionId`、`generationStatus` 和已解析明细，再按 `aiStreamSessionId` 补拉片段或重连 SSE。非流式模式也先创建草案，再调用 AI 并把 final 解析为明细，响应中 `aiStreamSessionId` 固定为空，`generationStatus` 明确为 `COMPLETED`、`DEGRADED_EDITABLE` 或 `GENERATE_FAILED_EDITABLE`。

`AiStreamCompletedEvent(scene=SCHEDULE_SUGGESTION)` 或非流式响应 final 由 `catalog-service` 幂等解析为 `ScheduleSuggestionItem`，去重键为 `draftId + aiRecordId + finalVersion`。重复 final 只返回既有明细版本；解析失败时草案进入 `GENERATE_FAILED_EDITABLE`，保留 raw final 引用并允许管理员手工编辑或重试；用户取消时草案进入 `CANCELLED` 且只读；模型降级时草案进入 `DEGRADED_EDITABLE`，允许管理员继续编辑、校验和部分应用。管理员稍后进入页面时先查询草案详情和明细，再按 streamSessionId 补拉 AI 片段或按 aiRecordId 查看最终记录；已应用草案只读，未应用且未取消草案可继续编辑、重新校验、部分应用或废弃。

AI 排班草案状态拆分为三个闭合口径：`generationStatus` 只表达 AI 生成结果，取值为 `NOT_STARTED`、`GENERATING`、`COMPLETED`、`GENERATE_FAILED_EDITABLE`、`DEGRADED_EDITABLE`、`CANCELLED`；`draftStatus` 表达草案可编辑生命周期，取值为 `EDITABLE`、`VALIDATING`、`READY_TO_APPLY`、`READONLY`、`CANCELLED`；`applyStatus` 表达正式排班写入结果，取值为 `NOT_APPLIED`、`APPLYING`、`APPLIED`、`PARTIALLY_APPLIED`、`APPLY_FAILED`。`READONLY` 不是 AI 生成终态，而是 `draftStatus`：当 `generationStatus=CANCELLED`、`applyStatus=APPLIED/PARTIALLY_APPLIED` 或管理员显式锁定草案时进入 `READONLY`。`GENERATE_FAILED_EDITABLE` 与 `DEGRADED_EDITABLE` 都允许人工新增或修改 `ScheduleSuggestionItem`，但前者必须展示解析失败或模型失败原因，后者展示降级来源。`APPLIED` 表示选中项全部写入正式 `DoctorSchedule`；`PARTIALLY_APPLIED` 表示部分项因冲突或管理员选择未写入，草案整体只读，未应用项只能复制成新草案再处理。

## 最小可编码 API 契约

### 通用契约

所有前端接口经网关使用 `/api/{domain}/...`。统一响应结构包含 `code`、`message`、`data`、`traceId`、`timestamp`，错误响应额外包含 `error.service`、`error.stage`、`error.reason`、`error.retryable`、`error.requiredAction` 和可选 `error.permissionsVersion`。分页请求使用 `page`、`size`、`sort`，筛选参数按业务字段命名。创建、确认、支付、退款、发药、归档、AI 调用、AI 流式会话和排班应用接口必须携带 `Idempotency-Key`。常见错误码包括 `AUTH_REQUIRED`、`TOKEN_EXPIRED`、`TOKEN_REVOKED`、`PERMISSION_VERSION_EXPIRED`、`ROLE_SWITCH_REQUIRED`、`FORBIDDEN`、`SERVICE_AUTH_REQUIRED`、`SERVICE_SCOPE_DENIED`、`VALIDATION_FAILED`、`NOT_FOUND`、`STATE_CONFLICT`、`IDEMPOTENCY_REPLAY`、`DOWNSTREAM_UNAVAILABLE`、`AI_DEGRADED`、`EVENT_PENDING`。

网关和下游服务的鉴权错误优先级固定为：网关无法解析或 token 过期时返回 `AUTH_REQUIRED/TOKEN_EXPIRED`，不转发下游；网关角色路由不匹配时返回 `ROLE_SWITCH_REQUIRED` 或 `FORBIDDEN`；下游方法级授权失败时保留下游 `service` 和 `reason` 并返回 `FORBIDDEN`；下游发现 `permissionsVersion` 落后时返回 `PERMISSION_VERSION_EXPIRED`，前端先用 refresh token 换取新 token，失败再跳登录；服务间 token 失败只返回给调用服务或网关运维视图，不暴露内部密钥细节。角色切换必须调用 `auth-service` 重新签发 token，旧 token 在网关和业务服务缓存中按 permissionsVersion 或 tokenVersion 拒绝。

Axios 拦截器状态机为 `READY -> REFRESHING -> RETRYING -> READY` 或 `READY -> LOGIN_REQUIRED`。收到 `TOKEN_EXPIRED` 时只允许发起一次 `POST /api/auth/refresh` 单飞刷新，刷新成功后用新 access token、refresh token、activeRole、permissionsVersion 和 tokenVersion 更新 `authStore` 并重放安全请求；刷新失败、`TOKEN_REVOKED` 或 refresh token 失效时调用 `POST /api/auth/logout` 做尽力退出并进入 `LOGIN_REQUIRED`。收到 `PERMISSION_VERSION_EXPIRED` 时先调用 `GET /api/auth/permissions` 或 `GET /api/auth/me` 刷新权限和菜单，必要时再调用 refresh 获取新 token；收到 `ROLE_SWITCH_REQUIRED` 时跳转角色选择页并通过 `POST /api/auth/switch-role` 获得新 token，旧 token 按 tokenVersion 或 permissionsVersion 拒绝；收到 `FORBIDDEN` 时显示无权限并刷新路由守卫缓存；收到 `DOWNSTREAM_UNAVAILABLE` 或 `EVENT_PENDING` 时页面展示可重试状态并补拉对应详情。Vue Router 守卫只依据 `authStore.activeRole`、`permissionStore.permissionsVersion` 和菜单权限决定是否进入页面，页面内操作仍以接口返回为准。

列表接口的响应 data 统一为 `items`、`page`、`size`、`total`、`sort`、`filtersApplied`。筛选枚举至少包括业务类型、状态、角色、科室、医生、日期范围、风险等级、是否已读、是否已归档。

### 患者资料与预问诊 API

| 接口 | 调用角色 | 请求/查询最小字段 | 响应 data 最小结构 | 状态/权限/幂等 | AI 关联与降级 |
|---|---|---|---|---|---|
| `POST /api/patient/register` | 匿名、收费员 | `name`、`gender`、`birthDate`、`phone`、`idNo`、`password` 或 `accountBindingMode`、`allergyHistory`、`pastHistory` | `patientId`、`accountId`、`profileStatus`、`accountBindingStatus`、`accessToken` 可选 | 需要幂等；匿名注册后只能访问本人档案；收费员可创建线下患者档案 | 不调用 AI；账号绑定失败返回 `ACCOUNT_BIND_FAILED` 并允许重试 |
| `POST /api/patient/login` | 匿名患者 | `username` 或 `phone`、`password`、`clientSessionId`、`captcha` 可选 | `accessToken`、`refreshToken`、`activeRole=PATIENT`、`roles`、`permissionsVersion`、`tokenVersion`、`patientId`、`profileStatus`、`profileCompletionHints` | 兼容入口；不要求幂等；由 `patient-service` BFF 调用 `auth-service` 签发 token；响应与 `POST /api/auth/login(loginType=PATIENT)` 字段同构 | 不涉及 AI；账号未绑定返回 `PATIENT_ACCOUNT_NOT_BOUND` |
| `GET /api/patient/info` | 患者 | 当前 JWT，`includeLatestVisitHint` 可选 | `patientId`、`basicInfo`、`contact`、`profileStatus`、`profileVersion`、`accountBindingStatus`、`latestPreConsultationRef` 可选、`latestRegistrationRef` 可选 | 兼容入口；患者只能读本人；与 `GET /api/patient/profile` 共享资料授权，不替代 `GET /api/auth/me` | 不涉及 AI；可返回最近预问诊摘要引用但不返回模型原文 |
| `POST /api/patient/account-binding/retry` | 匿名持重试令牌、收费员、管理员 | `patientId`、`accountBindingRetryToken` 或管理员凭证、`clientRequestId` | `patientId`、`accountId`、`accountBindingStatus=BOUND`、`accessToken` 可选、`retryCount` | 需要幂等；只重试 `ACCOUNT_BIND_FAILED` 档案；accessToken 仍由 `auth-service` 签发后透传 | `ACCOUNT_BIND_CONTEXT_EXPIRED`、`ACCOUNT_ALREADY_BOUND_OTHER_PATIENT`、`PATIENT_PHONE_CONFLICT` |
| `GET /api/patient/profile` | 患者 | 无或 `patientId` | `patientId`、`basicInfo`、`allergyHistory`、`pastHistory`、`contact`、`profileVersion` | 患者只能读本人；管理员和收费员使用管理查询接口 | 不涉及 AI |
| `PATCH /api/patient/profile` | 患者、收费员、管理员 | `basicInfo`、`allergyHistory`、`pastHistory`、`contact`、`profileVersion` | `patientId`、`profileVersion`、`updatedAt` | 需要幂等；乐观锁；患者只能改本人非受限字段 | 档案变化不回写既有 AI 记录，只影响后续调用输入 |
| `POST /api/patient/pre-consultations` | 患者、收费员 | `patientId`、`chiefComplaint`、`visitPurpose`、`initialSymptoms`、`source` | `sessionId`、`status=CREATED`、`patientSnapshot`、`createdAt` | 需要幂等；患者只能为本人创建；收费员可代建但需记录操作者 | 不调用 AI；为后续 AI 记录预留 `businessObjectType=PRE_CONSULTATION_SESSION` |
| `POST /api/patient/pre-consultations/{sessionId}/messages` | 患者、收费员 | `role`、`content`、`structuredSymptoms`、`clientMessageNo`、`attachments` 可选 | `messageId`、`sessionId`、`status`、`sequence`、`acceptedAt` | 需要幂等；状态必须允许追加；`clientMessageNo` 防重复 | 可记录 `aiRecordId` 为空的人工消息；AI 降级不影响消息保存 |
| `POST /api/patient/pre-consultations/{sessionId}/ai-chat` | 患者、收费员 | `sessionId`、`patientMessageId` 可选、`content` 可选、`structuredSymptoms` 可选、`streamMode`、`ragEnabled`、`clientRequestId` | 非流式返回 `sessionId`、`patientMessageId`、`aiMessageId`、`aiRecordId`、`status=COLLECTING/TRIAGE_READY/DEGRADED_COMPLETED`、`sequence`、`assistantMessage`、`summaryDraft`、`questionnaireCompleteness`、`canEnterTriage`、`manualRegistrationAllowed`、`nextAction`；流式返回 `sessionId`、`patientMessageId`、`aiMessageId`、`aiRecordId`、`aiStreamSessionId`、`sseUrl=/api/ai/stream-sessions/{aiStreamSessionId}/events`、`streamAccessToken`、`streamStatusUrl`、`finalResultUrl`、`status=AI_CHAT_RUNNING`、`nextSequence` | 需要幂等；患者只能操作本人未关闭会话；同一 `clientRequestId` 不重复写患者消息或 AI 占位消息；流式 final 由 `patient-service` 消费 `AiStreamCompletedEvent(scene=PRE_CONSULTATION_CHAT)` 写回 `PreConsultationMessage` 并刷新会话摘要；AI 失败时保留患者消息并允许手工挂号 | `PRE_CONSULTATION_NOT_FOUND`、`SESSION_NOT_EDITABLE`、`AI_CHAT_RUNNING`、`AI_DEGRADED`、`STREAM_NOT_SUPPORTED` |
| `POST /api/patient/pre-consultations/{sessionId}/triage` | 患者、收费员 | `streamMode`、`ragEnabled`、`preferredDepartmentId` 可选、`clientRequestId` | 非流式返回 `preConsultationSessionId`、`triageResultId`、`aiRecordId`、`status`、`recommendedDepartments`、`recommendedDoctors`、`urgencyLevel`、`summary`、`ragRefs`、`aiStreamSessionId=null`；流式返回 `preConsultationSessionId`、`aiStreamSessionId`、`aiRecordId`、`sseUrl=/api/ai/stream-sessions/{aiStreamSessionId}/events`、`streamAccessToken`、`streamStatusUrl`、`finalResultUrl`、`status=TRIAGE_RUNNING` | 需要幂等；状态转为 `TRIAGE_RUNNING`；完成后为 `TRIAGE_COMPLETED` 或 `DEGRADED_COMPLETED` | 默认实现固定为 `patient-service` 编排并返回 `ai-service` 创建的流式会话信息，不提供 patient-service 代理 SSE；模型失败返回降级摘要和手工挂号提示 |
| `GET /api/patient/pre-consultations/{sessionId}` | 患者、医生、管理员 | `includeMessages`、`includeAiRefs` | `sessionId`、`status`、`messages` 可选、`triageResult`、`summary`、`bindingRefs`、`aiRecordIds` | 患者读本人；医生仅在已绑定本次接诊或授权科室后读取；管理员按权限读取 | 返回 AI 记录引用，不暴露模型密钥、原始 Prompt 或内部向量库细节 |
| `POST /api/patient/pre-consultations/{sessionId}/bind-registration` | `registration-service` 服务间、患者 | `registrationId`、`triageResultId` 可选、`patientId`、`idempotencyKey` | `sessionId`、`status=BOUND_REGISTRATION`、`registrationId` | 服务间 scope `patient.preconsultation.bind`；患者只能绑定本人新挂号 | 绑定 aiRecordId 到挂号快照；若分诊降级仍允许绑定 |
| `POST /api/patient/pre-consultations/{sessionId}/bind-visit` | `outpatient-service` 服务间 | `visitCaseId`、`registrationId`、`doctorId`、`departmentId` | `sessionId`、`status=BOUND_VISIT`、`visitCaseId`、`doctorAuthorized=true` | 服务间 scope；幂等；由 `VisitCaseCreatedEvent` 或同步编排触发 | 医生端读取摘要的授权依据由该绑定产生 |
| `GET /api/patient/pre-consultations/{sessionId}/doctor-summary` | 门诊医生 | `visitCaseId`、`doctorId` | `sessionId`、`patientSnapshot`、`chiefComplaint`、`summary`、`triageResult`、`messageDigest`、`aiRecordId`、`degraded` | 仅当前接诊医生、授权科室医生和管理员可读；访问落审计 | AI 降级时返回患者原始描述和降级原因，医生仍可接诊 |

`PreConsultationSessionStatus` 枚举必须在接口文档中固定为 `CREATED`、`COLLECTING`、`AI_CHAT_RUNNING`、`TRIAGE_READY`、`TRIAGE_RUNNING`、`TRIAGE_COMPLETED`、`DEGRADED_COMPLETED`、`BOUND_REGISTRATION`、`BOUND_VISIT`、`CLOSED`。`PreConsultationMessage.role` 固定为 `PATIENT`、`AI_ASSISTANT`、`SYSTEM`、`STAFF`，AI 追问消息必须有 `aiRecordId`、`aiStreamSessionId` 可选、`finalVersion` 可选和递增 `sequence`。`TriageUrgencyLevel` 至少包括 `LOW`、`MEDIUM`、`HIGH`、`EMERGENCY_HINT`，其中 `EMERGENCY_HINT` 只能提示线下急诊或人工处理，不能自动完成医疗决策。

### 基础资料、账号与权限 API

| 接口 | 调用角色 | 请求/查询最小字段 | 响应 data 最小结构 | 幂等/事件副作用 | 关键错误 |
|---|---|---|---|---|---|
| `POST /api/auth/login` | 全部 | `username`、`password`、`loginType` | `accessToken`、`refreshToken`、`activeRole`、`roles`、`permissionsVersion`、`profileRefs` | 不要求幂等；记录登录审计 | `BAD_CREDENTIALS`、`ACCOUNT_DISABLED` |
| `POST /api/auth/refresh` | 登录用户、前端拦截器 | `refreshToken`、`accessToken` 可选、`clientSessionId`、`permissionsVersion` 可选 | `accessToken`、`refreshToken` 可轮换、`activeRole`、`roles`、`permissionsVersion`、`tokenVersion`、`expiresAt`、`refreshExpiresAt` | 同一 refresh token 刷新幂等窗口内返回同一结果；旧 access token 可立即失效或保留短宽限期；记录刷新审计 | `REFRESH_TOKEN_EXPIRED`、`REFRESH_TOKEN_REVOKED`、`TOKEN_REUSE_DETECTED` |
| `POST /api/auth/switch-role` | 多角色登录用户 | `targetRole`、`refreshToken`、`clientSessionId`、`reason` 可选 | `accessToken`、`refreshToken` 可轮换、`activeRole`、`roles`、`permissionsVersion`、`profileRefs`、`menuVersion`、`tokenVersion` | 需要幂等；切换成功提升 tokenVersion，旧角色 token 被拒绝或进入短宽限；记录角色切换审计 | `ROLE_NOT_OWNED`、`ROLE_DISABLED`、`ROLE_SWITCH_NOT_ALLOWED` |
| `POST /api/auth/logout` | 登录用户、前端退出 | `refreshToken` 可选、`clientSessionId`、`logoutScope=CURRENT_SESSION/ALL_SESSIONS` | `loggedOut`、`revokedTokenVersion`、`revokedRefreshTokens`、`logoutAt` | 幂等；撤销 refresh token，发布或记录会话失效审计；access token 通过 tokenVersion/黑名单短期失效 | `LOGOUT_ALREADY_DONE` |
| `GET /api/auth/me` | 登录用户 | `includePermissions`、`includeMenus`、`clientPermissionsVersion` 可选 | `accountId`、`activeRole`、`roles`、`profileRefs`、`permissionsVersion`、`tokenVersion`、`menus` 可选、`permissions` 可选、`sessionStatus` | 不要求幂等；用于应用启动恢复登录态和权限版本校验 | `AUTH_REQUIRED`、`TOKEN_REVOKED` |
| `GET /api/auth/permissions` | 登录用户 | `role` 可选、`clientPermissionsVersion` 可选、`includeMenus` | `activeRole`、`permissionsVersion`、`permissionCodes`、`menus`、`operationScopes`、`changed=false` 可选 | 不要求幂等；若客户端版本已最新可返回轻量 unchanged 响应 | `PERMISSION_VERSION_EXPIRED`、`ROLE_DISABLED` |
| `POST /api/auth/roles/{roleId}/permissions` | 管理员 | `permissionCodes`、`version` | `roleId`、`permissionsVersion`、`changedPermissions` | 需要幂等；发布 `PermissionChangedEvent` | `ROLE_DISABLED`、`VERSION_CONFLICT` |
| `POST /api/catalog/staff` | 管理员 | `name`、`departmentId`、`staffType`、`title`、`canRegister`、`capabilities`、`accountBindingMode` | `staffId`、`status`、`accountBindingStatus`、`nextAction` | 需要幂等；可触发账号绑定编排 | `DEPARTMENT_DISABLED`、`ACCOUNT_BIND_FAILED` |
| `PATCH /api/catalog/staff/{staffId}/status` | 管理员 | `targetStatus`、`reason`、`version` | `staffId`、`status`、`affectedSchedules`、`accountActionStatus` | 需要幂等；`catalog-service` 发布 `LocalStaffStatusChangedEvent` 刷新本服务排班约束，并调用 `auth-service` 禁用账号或变更角色；权限缓存失效由 `auth-service` 发布 `PermissionChangedEvent` | `ACTIVE_REGISTRATION_EXISTS`、`VERSION_CONFLICT` |
| `GET /api/catalog/staff/{staffId}/account-binding-status` | 管理员 | `includeFailureDetail`、`includeAuthSnapshot` | `staffId`、`accountId` 可选、`accountBindingStatus`、`failureReason`、`retryable`、`availableActions`、`lastAttemptAt`、`version` | 不要求幂等；用于前端恢复失败绑定；读取 auth 快照需 service scope `auth.account.read` | `STAFF_NOT_FOUND`、`SERVICE_SCOPE_DENIED` |
| `POST /api/catalog/staff/{staffId}/account-binding/retry` | 管理员 | `clientRequestId`、`operatorId`、`version` | `staffId`、`accountId`、`accountBindingStatus=BOUND`、`permissionsVersion`、`retryCount`、`nextAction` | 前置 `ACCOUNT_BIND_FAILED` 或 `PERMISSION_SYNC_FAILED`；需要幂等；以 service token scope `auth.account.bind` 重放原绑定上下文；成功时由 `auth-service` 发布 `PermissionChangedEvent` | `ACCOUNT_BIND_NOT_RETRYABLE`、`ACCOUNT_ALREADY_BOUND_OTHER_STAFF`、`VERSION_CONFLICT` |
| `POST /api/catalog/staff/{staffId}/account-binding/rebind` | 管理员 | `targetAccountId` 或 `username`、`roles`、`unbindOldAccount`、`operatorId`、`reason`、`version` | `staffId`、`oldAccountId` 可选、`accountId`、`accountBindingStatus=BOUND`、`permissionsVersion`、`reboundAt` | 前置 `ACCOUNT_BIND_FAILED`、`ACCOUNT_CONFLICT` 或管理员授权重新绑定；需要幂等；scope `auth.account.rebind`；旧账号解绑或角色变化由 `auth-service` 发布 `PermissionChangedEvent` | `ACCOUNT_ALREADY_BOUND_OTHER_STAFF`、`STAFF_DISABLED`、`REBIND_SCOPE_DENIED` |
| `POST /api/catalog/departments` | 管理员 | `name`、`code`、`type`、`location`、`registerable` | `departmentId`、`status`、`version` | 需要幂等 | `DUPLICATE_CODE` |
| `POST /api/catalog/items/{itemType}` | 管理员 | `code`、`name`、`spec`、`price`、`departmentScope`、`enabled` | `itemId`、`itemType`、`status`、`version` | 需要幂等；目录版本递增 | `DUPLICATE_CODE`、`INVALID_PRICE` |
| `POST /api/catalog/prescription-templates` | 医生、管理员 | `scope`、`name`、`departmentId`、`items`、`visibility` | `templateId`、`status`、`version` | 需要幂等 | `DRUG_DISABLED`、`SCOPE_FORBIDDEN` |
| `POST /api/catalog/prescription-templates/{id}/publish` | 医生、管理员 | `version`、`publishNote` | `templateId`、`status`、`publishedVersion`、`visibleScope` | 需要幂等；发布目录版本事件 | `TEMPLATE_INVALID`、`VERSION_CONFLICT` |
| `GET /api/catalog/prescription-templates/{id}/apply-preview` | 门诊医生 | `doctorId`、`patientId`、`visitCaseId` | `templateVersion`、`drugSnapshots`、`warnings`、`defaultItems` | 不要求幂等 | `TEMPLATE_DISABLED`、`VISIBILITY_FORBIDDEN` |

#### `catalog-service` 关键资源最小 DTO

| 资源 | 创建/编辑请求最小字段 | 列表项最小字段 | 详情字段 | 启停字段 | 版本/快照字段 | 服务间快照查询字段 |
|---|---|---|---|---|---|---|
| 科室 `Department` | `code`、`name`、`type`、`location`、`registerable`、`parentId` 可选、`sortOrder` | `departmentId`、`code`、`name`、`type`、`registerable`、`status`、`version` | 基础信息、位置、可挂号标志、关联员工数、排班启用状态 | `targetStatus`、`reason`、`version` | `snapshotVersion`、`effectiveFrom`、`effectiveTo`、`changedBy` | `departmentIds`、`requiredVersion`、`includeDisabled` |
| 员工/医生 `StaffProfile` | `name`、`gender`、`departmentId`、`staffType`、`title`、`canRegister`、`capabilities`、`accountBindingMode`、`phone` | `staffId`、`name`、`departmentName`、`staffType`、`title`、`canRegister`、`accountBindingStatus`、`status`、`version` | 业务档案、账号引用、岗位能力、可执行项目、未来排班摘要 | `targetStatus`、`reason`、`disableFutureSchedules`、`version` | `staffSnapshotVersion`、`departmentSnapshot`、`capabilityVersion` | `staffIds`、`capabilityCode`、`scheduleDate`、`includeAccountStatus` |
| 医生排班 `DoctorSchedule` | `doctorId`、`departmentId`、`date`、`slot`、`totalQuota`、`registrationFee`、`source`、`stopReason` 可选 | `scheduleId`、`doctorSnapshot`、`departmentSnapshot`、`date`、`slot`、`totalQuota`、`remainingQuota`、`status`、`version` | 号源扣减摘要、挂号引用、AI 草案来源、停诊记录 | `targetStatus`、`reason`、`version`；停诊必须返回受影响挂号数 | `scheduleSnapshotVersion`、`feeSnapshot`、`quotaVersion` | `scheduleIds`、`doctorId`、`departmentId`、`dateRange`、`requireRemainingQuota` |
| 药品 `DrugCatalogItem` | `code`、`name`、`spec`、`unit`、`price`、`manufacturer`、`departmentScope`、`contraindicationSummary`、`enabled` | `drugId`、`code`、`name`、`spec`、`unit`、`price`、`status`、`priceVersion` | 价格历史、禁忌摘要、可见科室、库存模拟参数 | `targetStatus`、`reason`、`version` | `catalogVersion`、`priceVersion`、`effectiveFrom`、`snapshotName/spec/unit/price` | `drugIds`、`priceVersion` 可选、`departmentId`、`includeDisabled` |
| 检查项目 `ExaminationCatalogItem` | `code`、`name`、`bodyPart`、`executionDepartmentId`、`price`、`departmentScope`、`reportTemplateRef`、`enabled` | `itemId`、`code`、`name`、`bodyPart`、`price`、`executionDepartmentName`、`status`、`version` | 适用科室、执行科室、影像附件要求、费用项映射、报告模板 | `targetStatus`、`reason`、`version` | `catalogVersion`、`priceVersion`、`executionRuleVersion` | `itemIds`、`departmentId`、`bodyPart`、`includeDisabled` |
| 检验项目 `LabTestCatalogItem` | `code`、`name`、`sampleType`、`price`、`referenceRangeSummary`、`executionDepartmentId`、`departmentScope`、`enabled` | `itemId`、`code`、`name`、`sampleType`、`price`、`status`、`referenceVersion` | 参考值版本、样本要求、执行科室、费用项映射 | `targetStatus`、`reason`、`version` | `catalogVersion`、`priceVersion`、`referenceVersion` | `itemIds`、`sampleType`、`departmentId`、`referenceVersion` 可选 |
| 处置项目 `TreatmentCatalogItem` | `code`、`name`、`executionRequirement`、`executorCapability`、`price`、`materialRule`、`departmentScope`、`enabled` | `itemId`、`code`、`name`、`price`、`executorCapability`、`status`、`version` | 执行要求、材料规则、执行人员能力、费用项映射、可退规则 | `targetStatus`、`reason`、`version` | `catalogVersion`、`priceVersion`、`materialRuleVersion` | `itemIds`、`executorCapability`、`departmentId`、`includeRefundRule` |
| 处方模板 `PrescriptionTemplate` | `scope=PUBLIC/DEPARTMENT/PERSONAL`、`ownerDoctorId` 可选、`departmentId` 可选、`name`、`items`、`visibility`、`diagnosisTags` | `templateId`、`name`、`scope`、`owner`、`departmentName`、`publishedVersion`、`status`、`updatedAt` | 模板明细、药品快照、可见范围、发布历史、停用原因、复制来源 | `targetStatus`、`reason`、`version` | `templateVersion`、`drugSnapshotVersion`、`publishedAt`、`publisherId` | `templateId`、`version`、`doctorId`、`departmentId`、`visitCaseId` |

#### `catalog-service` 管理端与服务间查询矩阵

| 资源 | 管理端维护接口类别 | 服务间查询接口类别 | 最小筛选/请求字段 | 响应/版本要求 | 启停与快照规则 |
|---|---|---|---|---|---|
| 科室 `Department` | 列表、详情、创建、编辑、启停 | 按 id 批量查询、可挂号科室查询、版本快照查询 | `keyword`、`type`、`registerable`、`status`、`ids`、`version` | 返回 `departmentId`、`code`、`name`、`type`、`status`、`version`、`registerable` | 停用后禁止新挂号和新排班；历史挂号保留科室快照 |
| 员工/医生 `StaffProfile` | 列表、详情、创建、编辑、账号绑定、启停、能力维护 | 医生可挂号查询、员工能力校验、医生快照查询 | `departmentId`、`staffType`、`canRegister`、`capability`、`accountBindingStatus`、`status` | 返回员工业务档案、账号绑定状态、岗位能力、版本 | 停用触发权限缓存失效和排班处理；历史业务保留医生快照 |
| 正式排班 `DoctorSchedule` | 列表、详情、创建、编辑、停诊、号源调整、AI 草案应用 | 号源查询、排班快照、可挂号时段查询 | `departmentId`、`doctorId`、`dateRange`、`slot`、`status` | 返回 `scheduleId`、医生/科室快照、日期时段、总号源、剩余号源、版本 | 号源扣减由 `registration-service` 按排班快照和幂等号校验；停诊需阻止新增挂号 |
| 药品 `DrugCatalogItem` | 列表、详情、创建、编辑、启停、价格版本 | 批量药品快照、可开药品查询 | `keyword`、`departmentScope`、`status`、`ids`、`version` | 返回药品名称、规格、单位、价格、禁忌摘要、版本 | 停用后不能新开处方；处方保存药品和价格快照 |
| 检查项目 `ExaminationCatalogItem` | 列表、详情、创建、编辑、启停、价格版本 | 医嘱项目校验、项目快照查询 | `keyword`、`departmentScope`、`bodyPart`、`status`、`ids` | 返回项目、适用科室、价格、执行科室、版本 | 停用后不能新建医嘱；已缴费任务继续按快照执行或人工取消 |
| 检验项目 `LabTestCatalogItem` | 列表、详情、创建、编辑、启停、参考值版本 | 医嘱项目校验、项目快照查询 | `keyword`、`sampleType`、`departmentScope`、`status`、`ids` | 返回项目、样本类型、参考值摘要、价格、版本 | 参考值变更生成新版本；历史检验结果保留当时参考值快照 |
| 处置项目 `TreatmentCatalogItem` | 列表、详情、创建、编辑、启停、价格版本 | 处置医嘱校验、执行能力查询 | `keyword`、`departmentScope`、`executorCapability`、`status`、`ids` | 返回项目、执行要求、价格、材料规则、版本 | 停用后不能新建处置订单；已支付任务按快照或人工处理 |
| 处方模板 `PrescriptionTemplate` | 列表、详情、创建、编辑、发布、停用、复制为个人模板 | 模板可见性校验、套用预览、模板版本快照 | `scope`、`departmentId`、`doctorId`、`status`、`publishedVersion` | 返回模板版本、药品快照、可见范围、发布状态、风险提示 | 只有已发布版本可被套用；停用不影响已套用处方 |

基础资料路径不得再使用未定义的占位资源名作为前后端协作口径。管理端和服务间固定 endpoint 如下，Controller、前端 API client、Knife4j 分组和批量快照查询必须引用同一套资源名。

| 资源 | 列表 | 详情 | 创建 | 编辑 | 启停/状态 | 版本快照 | 服务间批量快照 |
|---|---|---|---|---|---|---|---|
| 科室 | `GET /api/catalog/departments` | `GET /api/catalog/departments/{departmentId}` | `POST /api/catalog/departments` | `PATCH /api/catalog/departments/{departmentId}` | `PATCH /api/catalog/departments/{departmentId}/status` | `GET /api/catalog/departments/{departmentId}/versions/{version}` | `POST /internal/catalog/departments/snapshots/query` |
| 员工/医生 | `GET /api/catalog/staff` | `GET /api/catalog/staff/{staffId}` | `POST /api/catalog/staff` | `PATCH /api/catalog/staff/{staffId}` | `PATCH /api/catalog/staff/{staffId}/status` | `GET /api/catalog/staff/{staffId}/versions/{version}` | `POST /internal/catalog/staff/snapshots/query` |
| 医生排班 | `GET /api/catalog/doctor-schedules` | `GET /api/catalog/doctor-schedules/{scheduleId}` | `POST /api/catalog/doctor-schedules` | `PATCH /api/catalog/doctor-schedules/{scheduleId}` | `PATCH /api/catalog/doctor-schedules/{scheduleId}/status` | `GET /api/catalog/doctor-schedules/{scheduleId}/versions/{version}` | `POST /internal/catalog/doctor-schedules/snapshots/query` |
| 药品 | `GET /api/catalog/drugs` | `GET /api/catalog/drugs/{drugId}` | `POST /api/catalog/drugs` | `PATCH /api/catalog/drugs/{drugId}` | `PATCH /api/catalog/drugs/{drugId}/status` | `GET /api/catalog/drugs/{drugId}/versions/{version}` | `POST /internal/catalog/drugs/snapshots/query` |
| 检查项目 | `GET /api/catalog/examination-items` | `GET /api/catalog/examination-items/{itemId}` | `POST /api/catalog/examination-items` | `PATCH /api/catalog/examination-items/{itemId}` | `PATCH /api/catalog/examination-items/{itemId}/status` | `GET /api/catalog/examination-items/{itemId}/versions/{version}` | `POST /internal/catalog/examination-items/snapshots/query` |
| 检验项目 | `GET /api/catalog/lab-test-items` | `GET /api/catalog/lab-test-items/{itemId}` | `POST /api/catalog/lab-test-items` | `PATCH /api/catalog/lab-test-items/{itemId}` | `PATCH /api/catalog/lab-test-items/{itemId}/status` | `GET /api/catalog/lab-test-items/{itemId}/versions/{version}` | `POST /internal/catalog/lab-test-items/snapshots/query` |
| 处置项目 | `GET /api/catalog/treatment-items` | `GET /api/catalog/treatment-items/{itemId}` | `POST /api/catalog/treatment-items` | `PATCH /api/catalog/treatment-items/{itemId}` | `PATCH /api/catalog/treatment-items/{itemId}/status` | `GET /api/catalog/treatment-items/{itemId}/versions/{version}` | `POST /internal/catalog/treatment-items/snapshots/query` |
| 处方模板 | `GET /api/catalog/prescription-templates` | `GET /api/catalog/prescription-templates/{templateId}` | `POST /api/catalog/prescription-templates` | `PATCH /api/catalog/prescription-templates/{templateId}` | `PATCH /api/catalog/prescription-templates/{templateId}/status` | `GET /api/catalog/prescription-templates/{templateId}/versions/{version}` | `POST /internal/catalog/prescription-templates/snapshots/query` |

服务间查询接口位于 `/internal/catalog/...` 或经网关受控的 `/api/catalog/internal/...`，必须校验 service token scope，例如 `catalog.department.read`、`catalog.item.snapshot`、`catalog.schedule.read`。通用 `POST /api/catalog/snapshots/query` 只允许作为调试或兼容入口，正式业务服务优先使用上表固定批量快照路径。

### 核心查询 API 矩阵

核心资源的列表与详情查询是前端工作台和病案归档的必备契约，不允许只依赖 `VisitOverview` 自行拼装。所有详情 DTO 必须包含 `id`、`status/currentStatus`、`version`、`readonly`、`availableActions`、关键业务引用和来源服务快照；归档、日结锁定或病历确认后的资源默认只读，后续变更通过更正、补充或反向调整表达。

| 资源 | 最小查询接口 | 主要调用角色 | 最小筛选字段 | 响应 DTO 定位 | 权限范围 | 只读规则 |
|---|---|---|---|---|---|---|
| 处方列表/详情 | `GET /api/prescriptions`、`GET /api/prescriptions/{id}` | 医生、患者、药房、收费员、管理员 | `visitCaseId`、`patientId`、`status`、`paymentStatus`、`dispenseReturnStatus`、`riskLevel` | `PrescriptionListItemDTO`、`PrescriptionDetailDTO`，含 AI 审核、支付、发药和退药摘要 | 患者本人；医生接诊授权；药房已支付相关；管理员全量 | 归档后只读；退药更新子状态和补充资料 |
| 处方 AI 审核记录 | `GET /api/prescriptions/{id}/ai-review-records` | 医生、药房、管理员 | `riskLevel`、`reviewStatus` | `PrescriptionAiReviewRecordDTO`，含 aiRecordId、promptVersion、风险与医生决策 | 药房只读风险摘要；原始模型文本脱敏 | 医生确认后审核记录不可覆盖，只能新建记录 |
| 发药/退药 | `GET /api/pharmacy/dispenses`、`GET /api/pharmacy/dispenses/{id}`、`GET /api/pharmacy/returns/{id}` | 药房、患者、医生、收费员、管理员 | `status`、`prescriptionId`、`visitCaseId`、`dispenseReturnStatus` | `DispenseListItemDTO`、`DispenseDetailDTO`、`PharmacyReturnDetailDTO` | 患者本人；医生接诊授权；收费员按退款关联；管理员全量 | 已发药不回滚；退药以子状态和退药记录补充 |
| 正式病历 | `GET /api/medical-records`、`GET /api/medical-records/{id}` | 医生、患者、管理员 | `visitCaseId`、`patientId`、`doctorId`、`status` | `MedicalRecordListItemDTO`、`MedicalRecordDetailDTO`，含结构化正文、AI 草稿引用和补充记录 | 患者只读本人已确认病历；医生按接诊授权 | 确认或归档后只读，修改必须追加补充 |
| 病案 | `GET /api/case-archives/{id}`、`GET /api/case-archives/{id}/materials` | 医生、患者、管理员、服务间 | `materialType`、`blockingLevel`、`sourceService` | `CaseArchiveDetailDTO`、`CaseArchiveMaterialDTO`，含资料快照、缺项、跳转引用 | 患者只看本人病案摘要；服务间按 scope | 归档快照不可覆盖，只能追加补充 |
| 医技任务/结果/影像 | `GET /api/medical-tech/tasks/{taskId}`、`GET /api/medical-tech/results/{resultId}`、`GET /api/medical-tech/images/{imageId}`、`GET /api/medical-tech/images/{imageId}/content` | 医技、医生、患者、管理员 | `orderType`、`status`、`visitCaseId`、`includeAttachments` | `MedicalTechTaskDetailDTO`、`MedicalTechResultDetailDTO`、`ImageAttachmentDTO` | 患者只看本人已发布结果；医生按接诊授权 | 已完成结果只更正不覆盖；归档后附件走快照只读 |
| 处置任务/执行/人工处理 | `GET /api/treatment/tasks/{taskId}`、`GET /api/treatment/execution-records/{recordId}`、`GET /api/treatment/manual-reviews/{id}` | 处置、医生、收费员、管理员、服务间 | `visitCaseId`、`status`、`includeManualReview` | `TreatmentTaskDetailDTO`、`TreatmentExecutionRecordDTO`、`TreatmentManualReviewDTO` | 医生接诊授权；收费员按退款/人工处理授权 | 执行记录只能更正；人工闭合按版本覆盖当前结论 |
| 医嘱订单 | `GET /api/outpatient/orders`、`GET /api/outpatient/orders/{id}` | 医生、患者、收费员、管理员、服务间 | `orderType`、`status`、`paymentStatus`、`taskStatus`、`dateRange` | `OutpatientOrderListItemDTO`、`OutpatientOrderDetailDTO`，含支付、任务、结果、退款和可执行动作 | 患者本人；医生接诊授权；收费员按费用关联 | 结果完成或退款闭合后只读 |
| 门诊就诊/概览 | `GET /api/outpatient/visits/{visitCaseId}`、`GET /api/outpatient/visits/{visitCaseId}/overview` | 医生、患者、管理员、服务间 | `includeInitialRecord`、`includeDiagnoses`、`includeArchiveState` | `VisitCaseDetailDTO`、`VisitOverviewDTO`，含 visit 阶段、患者/医生/科室快照、挂号引用、初诊引用、当前有效诊断、授权范围、归档只读状态、可执行动作和版本 | 患者本人；医生接诊或科室授权；服务间按 `outpatient.visit.read` scope | 归档后 visit 与概览只读，状态变化通过补充资料或来源服务更正 |
| 门诊诊断 | `GET /api/outpatient/visits/{visitCaseId}/diagnoses`、`GET /api/outpatient/diagnoses/{diagnosisId}` | 医生、患者、管理员、服务间 | `status`、`effectiveOnly`、`includeVersions` | `DiagnosisListItemDTO`、`DiagnosisDetailDTO`，含诊断文本、编码、依据、当前有效版本、AI 来源引用、更正关系、确认医生和版本 | 患者本人已确认诊断；医生接诊授权；病案服务按 scope | 诊断确认后不覆盖旧版本，更正生成新有效版本 |
| AI 调用记录 | `GET /api/ai/records`、`GET /api/ai/records/{aiRecordId}` | 患者、医生、医技、管理员、服务间 | `scene`、`businessObjectType`、`businessObjectId`、`riskLevel`、`degraded`、`dateRange`、分页 | `AiInteractionRecordDTO`，含 scene、业务对象、promptVersion、modelConfigSnapshot、ragRefs、parseStatus、riskLevel、degraded、streamSessionId、finalRef、人工确认状态、脱敏 rawTextRef、durationMs 和 errorSummary | 患者只能读本人可见摘要；医生/医技按业务授权；管理员读审计；服务间按 `ai.record.read` scope | AI 记录不可修改，只能补充人工确认状态或绑定业务采纳记录 |

### 挂号、门诊、医嘱与处置 API

| 接口 | 调用角色 | 请求/查询最小字段 | 响应 data 最小结构 | 幂等/事件副作用 | 关键错误 |
|---|---|---|---|---|---|
| `POST /api/registrations` | 患者、收费员 | `patientId`、`scheduleId`、`departmentId`、`doctorId`、`timeSlot`、`preConsultationSessionId`、`payMode` | `registrationId`、`status=WAIT_PAY` 或 `WAIT_PAY_BILL_PENDING`、`chargeBillId` 可选、`amount`、`chargeBillPending`、`queuePreview`、`createdAt` | 需要幂等；默认同步创建挂号收费单，成功才返回 `chargeBillId`；发布 `RegistrationCreatedEvent` 仅用于读模型和通知，不触发收费建单 | `SCHEDULE_FULL`、`SCHEDULE_DISABLED`、`DUPLICATE_ACTIVE_REGISTRATION`、`CHARGE_BILL_CREATE_FAILED` |
| `GET /api/registrations` | 患者、门诊医生、收费员、管理员 | `patientId`、`doctorId`、`departmentId`、`status`、`paymentStatus`、`queueStatus`、`refundStatus`、`dateFrom/dateTo` 或 `date`、`includeQueue`、`includeCharge`、`includeRefund`、分页 `page/size/sort`；兼容入口 `pageNo/pageSize` 映射为 `page/size` | `items` 含 `registrationId`、`patientSnapshot`、`doctorSnapshot`、`departmentSnapshot`、`scheduleSnapshot`、`timeSlot`、`status`、`paymentStatus`、`queueSummary` 可选、`chargeSummary` 可选、`refundSummary` 可选、`visitCaseId` 可选、`createdAt`、`availableActions`，以及 `page`、`size`、`total`、`sort`、`filtersApplied` | 不要求幂等；患者默认只能看本人且忽略外部传入的其他 `patientId`；医生只能看本人号源、接诊队列或授权科室；收费员可按费用/窗口授权查询；管理员按权限全量；兼容 `GET /api/registration/list` 的旧字段 `doctorId/departmentId/status/date/pageNo/pageSize` 和旧响应别名 `list/current/total` 只在 Controller 边界映射，正式 DTO 固定为 `items/page/size/total` | `FORBIDDEN`、`INVALID_DATE_RANGE`、`REGISTRATION_FILTER_UNSUPPORTED` |
| `GET /api/outpatient/visits/by-registration/{registrationId}` | 门诊医生、服务间 | `registrationId`、`includePreConsultation` | `visitCaseId`、`registrationId`、`patientSnapshot`、`doctorId`、`departmentId`、`status`、`eventStatus` | 不要求幂等；若事件未处理返回 `EVENT_PENDING` | `VISIT_NOT_CREATED`、`EVENT_PENDING` |
| `POST /api/outpatient/visits/recover-by-registration/{registrationId}` | `registration-service` 服务间、管理员 | `registrationId`、`paymentRecordId`、`reason`、`sourceEventId` | `visitCaseId`、`created`、`status`、`preConsultationBindStatus` | 需要幂等；补偿创建 `VisitCase` 并发布 `VisitCaseCreatedEvent` | `REGISTRATION_NOT_PAID`、`VISIT_ALREADY_EXISTS` |
| `POST /api/registrations/{registrationId}/cancel-requests` | 患者、收费员 | `reason`、`requesterRole`、`version` | `registrationId`、`status`、`cancelPath=UNPAID_LOCAL_CANCEL/UNPAID_BILL_CANCELLED/PAID_REFUND_REQUIRED/MANUAL_REVIEW_REQUIRED`、`refundRecordId` 可选、`refundStatus` 可选、`chargeBillCancelStatus`、`manualReviewId` 可选、`queueTicketStatus`、`availableActions` | 需要幂等；未支付且存在收费单时先同步调用 `billing-service` 取消未支付收费单，成功后才发布 `RegistrationCancelledEvent`；`billing-service` 不消费挂号取消事件执行取消写入；已支付发起退款，退款成功后由 `RefundSucceededEvent(REGISTRATION)` 推进 `Registration/QueueTicket=CANCELLED` 并发布取消和队列事件；已接诊或有后续医嘱创建人工处理记录 | `REGISTRATION_IN_VISIT`、`REGISTRATION_ALREADY_VISITING`、`REGISTRATION_HAS_MEDICAL_ORDER`、`CHARGE_BILL_CANCEL_FAILED_RETRYABLE`、`REFUND_REJECTED`、`REFUND_FAILED_RETRYABLE`、`NOT_REFUNDABLE`、`VERSION_CONFLICT` |
| `GET /api/registrations/{registrationId}` | 患者、门诊医生、收费员 | `includeQueue`、`includeRefund`、`includeCancelAudit` | `registrationId`、`status`、`paymentStatus`、`cancelStatus`、`manualReviewStatus`、`queueTicket`、`refundRef`、`refundStatus`、`chargeBillCancelStatus`、`visitCaseId` 可选、`availableActions` | 不要求幂等；按患者本人或岗位授权过滤；用于展示退款驳回、退款失败重试、已接诊人工处理和最终取消闭环 | `REGISTRATION_NOT_FOUND`、`FORBIDDEN` |
| `POST /api/registrations/{registrationId}/cancel-manual-reviews/{reviewId}/resolve` | 管理员、收费员负责人 | `conclusion`、`operatorId`、`reason`、`financialRef` 可选、`cancelRegistration`、`restoreQueueStatus` 可选、`allowArchive`、`version` | `registrationId`、`manualReviewId`、`status=CANCELLED/PAID/QUEUED/VISITING/COMPLETED`、`queueTicketStatus` 可选、`cancelled`、`allowArchive`、`financialRef`、`resolvedAt`、`availableActions` | 前置 `MANUAL_REVIEW_REQUIRED`；需要幂等；结论为取消时发布 `RegistrationCancelledEvent(cancelPath=MANUAL_REVIEW_APPROVED)` 和必要的 `QueueChangedEvent`，恢复候诊或就诊时只发布队列变化和审计；病案归档按 `allowArchive` 和目标状态解除或保留 blocking | `MANUAL_REVIEW_NOT_FOUND`、`MANUAL_REVIEW_ALREADY_RESOLVED`、`FINANCIAL_REF_REQUIRED`、`INVALID_RESTORE_STATE`、`VERSION_CONFLICT` |
| `POST /api/registrations/queue/{ticketId}/call` | 门诊医生、outpatient BFF 服务间 | `doctorId`、`departmentId`、`callRound`、`version` | `queueTicketId`、`status=CALLED`、`calledAt`、`registrationId`、`visitCaseId` 可选、`nextAction` | 需要幂等；由 `registration-service` 写 `QueueTicket` 并发布 `QueueChangedEvent` | `QUEUE_NOT_FOUND`、`NOT_CURRENT_DOCTOR`、`QUEUE_STATE_CONFLICT` |
| `POST /api/registrations/queue/{ticketId}/pass` | 门诊医生、outpatient BFF 服务间 | `doctorId`、`reason`、`version` | `queueTicketId`、`status=PASSED`、`passedAt`、`nextTicketHint` | 需要幂等；发布 `QueueChangedEvent` | `QUEUE_NOT_CALLED`、`QUEUE_STATE_CONFLICT` |
| `POST /api/registrations/queue/{ticketId}/recall` | 门诊医生、outpatient BFF 服务间 | `doctorId`、`reason`、`callRound`、`version` | `queueTicketId`、`status=RECALLED`、`recalledAt`、`callRound` | 需要幂等；发布 `QueueChangedEvent` | `QUEUE_NOT_PASSED`、`RECALL_LIMIT_EXCEEDED` |
| `POST /api/registrations/queue/{ticketId}/start-visit` | 门诊医生、outpatient BFF 服务间 | `registrationId`、`doctorId`、`visitCaseId` 可选、`version` | `queueTicketId`、`status=IN_VISIT`、`visitCaseId`、`patientSnapshotRef`、`preConsultationSummaryRef` | 需要幂等；由 `registration-service` 写队列，必要时调用 outpatient 补偿查询；发布 `QueueChangedEvent` | `VISIT_NOT_READY`、`QUEUE_NOT_CALLED`、`EVENT_PENDING` |
| `POST /api/registrations/queue/{ticketId}/finish` | 门诊医生、outpatient BFF 服务间 | `doctorId`、`visitCaseId`、`finishReason`、`version` | `queueTicketId`、`status=FINISHED`、`finishedAt`、`registrationStatus` | 需要幂等；发布 `QueueChangedEvent` | `QUEUE_NOT_IN_VISIT`、`VISIT_NOT_COMPLETABLE` |
| `POST /api/outpatient/doctor/queue/{ticketId}/{action}` | 门诊医生 | `action=call/pass/recall/start-visit/finish`、对应字段 | 透传 `registration-service` 响应，并附加 outpatient 工作台刷新提示 | BFF 入口；不写 `QueueTicket`；必须传递原 `Idempotency-Key` 和 service token | 透传 registration 错误；下游不可用返回 `DOWNSTREAM_UNAVAILABLE` |
| `GET /api/outpatient/visits/{visitCaseId}` | 门诊医生、患者、管理员、服务间 | `includeInitialRecord`、`includeCurrentDiagnosis`、`includeArchiveState`、`includeAuthorization` | `visitCaseId`、`stage`、`registrationRef`、`patientSnapshot`、`doctorSnapshot`、`departmentSnapshot`、`initialRecordRef`、`currentDiagnosisRef`、`authorizationScope`、`archiveReadonly`、`availableActions`、`version` | 不要求幂等；病案归档实时校验初诊和诊断时使用；患者只看本人已接诊或已归档就诊 | `VISIT_NOT_FOUND`、`FORBIDDEN`、`VISIT_NOT_READY` |
| `GET /api/outpatient/visits/{visitCaseId}/overview` | 门诊医生、患者、管理员 | `includeOrders`、`includePrescription`、`includeBilling`、`includeResults`、`includeArchiveWarnings` | `visitCaseId`、`stage`、`queueSummary`、`initialRecordSummary`、`diagnosisSummary`、`orderSummary`、`prescriptionSummary`、`billingSummary`、`medicalRecordSummary`、`archiveState`、`availableActions`、`version` | 不要求幂等；前端工作台和患者就诊详情刷新入口；只读模型，不作为事实源 | `VISIT_NOT_FOUND`、`FORBIDDEN` |
| `GET /api/outpatient/visits/{visitCaseId}/diagnoses` | 门诊医生、患者、管理员、服务间 | `status`、`effectiveOnly`、`includeVersions` | `items` 含 `diagnosisId`、`visitCaseId`、`diagnosisText`、`diagnosisCode`、`basis`、`status`、`effective`、`aiRecordId` 可选、`confirmedBy`、`confirmedAt`、`version` | 不要求幂等；病案归档要求至少存在当前有效诊断 | `VISIT_NOT_FOUND`、`DIAGNOSIS_NOT_FOUND`、`FORBIDDEN` |
| `GET /api/outpatient/diagnoses/{diagnosisId}` | 门诊医生、患者、管理员、服务间 | `includeHistory`、`includeAiRefs` | `diagnosisId`、`visitCaseId`、`diagnosisText`、`diagnosisCode`、`basis`、`status`、`effective`、`version`、`previousVersionRef`、`aiRecordId`、`readonly`、`availableActions` | 不要求幂等；服务间用于病案诊断资料快照；更正只能生成新版本 | `DIAGNOSIS_NOT_FOUND`、`FORBIDDEN` |
| `POST /api/outpatient/initial-records` | 门诊医生 | `visitCaseId`、`chiefComplaint`、`presentIllness`、`physicalExam`、`doctorNote` | `initialRecordId`、`visitCaseId`、`status`、`version` | 需要幂等；更新 `VisitOverview` | `VISIT_NOT_IN_PROGRESS` |
| `POST /api/outpatient/visits/{visitCaseId}/ai-diagnosis` | 门诊医生 | `visitCaseId`、`initialRecordId`、`preConsultationSessionId`、`historyScope`、`ragEnabled`、`streamMode`、`clientRequestId` | 非流式返回 `aiRecordId`、`diagnosisSuggestionId`、`riskLevel`、`diagnosisCandidates`、`basisRefs`、`ragRefs`、`degraded`、`suggestionStatus=READY_FOR_REVIEW`、`finalVersion`；流式返回 `aiStreamSessionId`、`aiRecordId`、`sseUrl=/api/ai/stream-sessions/{aiStreamSessionId}/events`、`streamAccessToken`、`streamStatusUrl`、`finalResultUrl`、`diagnosisSuggestionId`、`suggestionStatus=GENERATING` | 需要幂等；创建或复用 `DiagnosisSuggestion`；流式 final 由 `outpatient-service` 消费 `AiStreamCompletedEvent(scene=DIAGNOSTIC_ASSIST)` 按 `diagnosisSuggestionId + streamSessionId + finalVersion` 写回；高风险由 `ai-service` 发布 `AiHighRiskDetectedEvent` 并经唯一通知请求生成器派生 `NotificationRequestedEvent` | `INITIAL_RECORD_REQUIRED`、`AI_DEGRADED`、`VISIT_NOT_IN_PROGRESS` |
| `GET /api/outpatient/visits/{visitCaseId}/diagnosis-suggestions` | 门诊医生、管理员 | `status`、`riskLevel`、`includeSuperseded`、分页 | `items` 含 `diagnosisSuggestionId`、`visitCaseId`、`aiRecordId`、`aiStreamSessionId` 可选、`finalVersion`、`riskLevel`、`suggestionStatus`、`diagnosisCandidates` 摘要、`doctorDecision`、`createdAt`、`version` | 不要求幂等；医生按接诊授权读取；用于页面恢复和审计 | `VISIT_NOT_FOUND`、`FORBIDDEN` |
| `GET /api/outpatient/diagnosis-suggestions/{diagnosisSuggestionId}` | 门诊医生、管理员、服务间 | `includeAiRefs`、`includeDecisionAudit` | `diagnosisSuggestionId`、`visitCaseId`、`initialRecordId`、`aiRecordId`、`aiStreamSessionId`、`finalVersion`、`diagnosisCandidates`、`basisRefs`、`ragRefs`、`riskLevel`、`parseStatus`、`suggestionStatus`、`doctorDecision`、`adoptedDiagnosisId` 可选、`version`、`availableActions` | 不要求幂等；只读建议资源；正式诊断需走确认接口 | `SUGGESTION_NOT_FOUND`、`FORBIDDEN` |
| `POST /api/outpatient/visits/{visitCaseId}/ai-order-suggestions` | 门诊医生 | `visitCaseId`、`initialRecordId`、`diagnosisDraftRef`、`catalogScope`、`orderTypes`、`ragEnabled`、`streamMode`、`clientRequestId` | 非流式返回 `aiRecordId`、`orderSuggestionId`、`suggestedOrders`、`riskWarnings`、`catalogRefs`、`ragRefs`、`degraded`、`suggestionStatus=READY_FOR_REVIEW`、`finalVersion`；流式返回 `aiStreamSessionId`、`aiRecordId`、`sseUrl=/api/ai/stream-sessions/{aiStreamSessionId}/events`、`streamAccessToken`、`streamStatusUrl`、`finalResultUrl`、`orderSuggestionId`、`suggestionStatus=GENERATING` | 需要幂等；创建或复用 `OrderSuggestion`；流式 final 由 `outpatient-service` 消费 `AiStreamCompletedEvent(scene=ORDER_SUGGESTION)` 写回；正式医嘱仍由创建和确认接口写入 | `CATALOG_UNAVAILABLE`、`AI_DEGRADED`、`VISIT_NOT_IN_PROGRESS` |
| `GET /api/outpatient/visits/{visitCaseId}/order-suggestions` | 门诊医生、管理员 | `status`、`orderType`、`riskLevel`、分页 | `items` 含 `orderSuggestionId`、`visitCaseId`、`aiRecordId`、`aiStreamSessionId` 可选、`finalVersion`、`suggestedOrders` 摘要、`riskWarnings`、`suggestionStatus`、`doctorDecision`、`createdAt`、`version` | 不要求幂等；医生按接诊授权读取；用于流式恢复和建议列表 | `VISIT_NOT_FOUND`、`FORBIDDEN` |
| `GET /api/outpatient/order-suggestions/{orderSuggestionId}` | 门诊医生、管理员、服务间 | `includeAiRefs`、`includeDecisionAudit` | `orderSuggestionId`、`visitCaseId`、`aiRecordId`、`aiStreamSessionId`、`finalVersion`、`suggestedOrders`、`catalogRefs`、`riskWarnings`、`parseStatus`、`suggestionStatus`、`doctorDecision`、`adoptedOrderRefs`、`version`、`availableActions` | 不要求幂等；只读建议资源；正式医嘱需走订单接口 | `SUGGESTION_NOT_FOUND`、`FORBIDDEN` |
| `POST /api/outpatient/diagnoses/confirm` | 门诊医生 | `visitCaseId`、`diagnosisText`、`diagnosisCode`、`diagnosisSuggestionId` 可选、`aiRecordId` 可选、`finalVersion` 可选、`basis`、`decision=ADOPT/MODIFY_ADOPT/MANUAL`、`version` | `diagnosisId`、`visitCaseId`、`status`、`confirmedAt`、`diagnosisSuggestionId` 可选、`doctorDecision` | 需要幂等；引用建议时必须属于同一 visit 且处于 `READY_FOR_REVIEW/PARSE_FAILED_REVIEWABLE`；确认后把建议置为 `ADOPTED/MODIFIED_ADOPTED` 并绑定 `adoptedDiagnosisId`；只发布 `LocalDiagnosisUpdatedEvent` 刷新本服务 `VisitOverview`，不产生跨服务事件；病案服务按详情 API 实时读取诊断 | `INITIAL_RECORD_REQUIRED`、`SUGGESTION_NOT_READY`、`SUGGESTION_VISIT_MISMATCH`、`VERSION_CONFLICT` |
| `POST /api/outpatient/orders` | 门诊医生 | `visitCaseId`、`orderType`、`items`、`clinicalPurpose`、`aiSuggestionRef` 可选，含 `orderSuggestionId/aiRecordId/finalVersion/adoptionMode` | `orderId`、`orderType`、`status`、`amountPreview`、`itemSnapshots`、`aiSuggestionRef` 可选 | 需要幂等；保存订单草稿；引用建议时记录采纳、修改采纳或手工覆盖审计，不改变建议以外的正式状态 | `ITEM_DISABLED`、`VISIT_CLOSED`、`SUGGESTION_NOT_READY`、`SUGGESTION_VISIT_MISMATCH` |
| `POST /api/outpatient/orders/{id}/confirm` | 门诊医生 | `orderId`、`orderType`、`doctorId`、`confirmNote`、`aiSuggestionRef` | `orderId`、`orderType`、`status`、`chargeBillPending`、`itemSnapshots`、`amount` | 需要幂等；发布 `MedicalOrderConfirmedEvent` | `ORDER_DRAFT_REQUIRED`、`ITEM_DISABLED`、`VISIT_CLOSED` |
| `GET /api/outpatient/orders` | 门诊医生、患者、收费员、管理员 | `visitCaseId`、`patientId`、`orderType`、`status`、`paymentStatus`、`taskStatus`、`dateRange`、分页 | `items` 含 `orderId`、`orderType`、`visitCaseId`、`patientSnapshot`、`itemSnapshots`、`status`、`chargeBillRef`、`paymentRef`、`taskRef`、`resultRef`、`refundRef`、`availableActions`、`version` | 不要求幂等；患者只看本人；医生按接诊授权；归档后只读 | `FORBIDDEN` |
| `GET /api/outpatient/orders/{id}` | 门诊医生、患者、收费员、管理员、服务间 | `orderType`、`includeBilling`、`includeTask`、`includeResult`、`includeRefund` | `orderId`、`orderType`、`visitCaseId`、`clinicalPurpose`、`itemSnapshots`、`aiSuggestionRef`、`chargeBillRef`、`paymentRef`、`taskRef`、`resultRef`、`refundRef`、`currentStatus`、`availableActions`、`version`、`readonly` | 不要求幂等；服务间用于状态校验；归档或锁定后只读 | `ORDER_NOT_FOUND`、`FORBIDDEN` |
| `POST /api/outpatient/orders/{id}/cancel` | 门诊医生、收费员、管理员 | `orderType`、`reason`、`requesterRole`、`version` | `orderId`、`orderType`、`status`、`refundRequired`、`refundRecordId` 可选、`availableActions` | 需要幂等；未支付草稿/确认单可取消；已支付调用退款入口或返回人工处理 | `ORDER_ALREADY_EXECUTED`、`REFUND_REQUIRED`、`VERSION_CONFLICT` |
| `POST /api/outpatient/orders/{id}/refund-requests` | 门诊医生、患者、收费员 | `orderType`、`chargeBillId`、`reason`、`requesterRole`、`version` | `refundRecordId`、`orderId`、`orderType`、`refundStatus`、`orderStatus`、`manualReviewRequired` | 需要幂等；校验执行侧状态后调用 `billing-service`；退款成功再由执行侧取消或转人工 | `TASK_ALREADY_STARTED`、`NOT_REFUNDABLE`、`ORDER_NOT_PAID` |
| `GET /api/treatment/tasks` | 处置人员、医生 | `status`、`departmentId`、`visitCaseId`、`dateRange` | `items` 含 `taskId`、`treatmentOrderId`、`patientSnapshot`、`itemSnapshot`、`status`、`paidAt` | 不要求幂等 | `FORBIDDEN` |
| `GET /api/treatment/tasks/{taskId}` | 处置人员、门诊医生、收费员、管理员、服务间 | `includeOrder`、`includeExecutionRecord`、`includeManualReview`、`includeRefund` | `taskId`、`treatmentOrderId`、`visitCaseId`、`patientSnapshot`、`itemSnapshot`、`status`、`paymentRef`、`executionRecordRef`、`manualReviewRef`、`refundRef`、`availableActions`、`version`、`readonly` | 不要求幂等；医生按就诊授权；归档后只读 | `TASK_NOT_FOUND`、`FORBIDDEN` |
| `POST /api/treatment/tasks/{taskId}/accept` | 处置人员 | `operatorId`、`version` | `taskId`、`status`、`acceptedAt` | 需要幂等 | `TASK_NOT_PENDING`、`VERSION_CONFLICT` |
| `POST /api/treatment/tasks/{taskId}/complete` | 处置人员 | `operatorId`、`executionSummary`、`materialsUsed`、`abnormalNote`、`version`、`clientRecordNo` | `recordId`、`taskId`、`status=COMPLETED`、`completedAt` | 前置 `IN_PROGRESS`；处置最短成功路径固定为 `accept -> start -> complete`，前端只有在任务 `IN_PROGRESS` 时启用完成按钮；需要幂等；发布 `TreatmentCompletedEvent` | `TASK_NOT_IN_PROGRESS`、`TREATMENT_START_REQUIRED`、`VERSION_CONFLICT` |

### 医技与处置状态动作补充 API

| 接口 | 调用角色 | 请求/查询最小字段 | 响应 data 最小结构 | 前置状态/幂等/事件副作用 | 关键错误 |
|---|---|---|---|---|---|
| `POST /api/medical-tech/tasks/{taskId}/start` | 检查医生、检验医生 | `operatorId`、`version`、`startNote` | `taskId`、`status=IN_PROGRESS`、`startedAt` | 前置 `ACCEPTED`；需要幂等；更新任务版本，不发布跨服务完成事件 | `TASK_NOT_ACCEPTED`、`VERSION_CONFLICT` |
| `POST /api/medical-tech/tasks/{taskId}/result-drafts` | 检查医生、检验医生 | `resultText`、`structuredItems`、`attachmentIds`、`aiReportRef`、`version` | `draftId`、`taskId`、`status=RESULT_DRAFT`、`savedAt` | 前置 `IN_PROGRESS` 或 `RESULT_DRAFT`；需要幂等；不发布完成事件 | `TASK_NOT_IN_PROGRESS`、`VERSION_CONFLICT` |
| `POST /api/medical-tech/tasks/{taskId}/cancel` | 医技负责人、收费员服务间 | `refundRecordId`、`cancelReason`、`operatorId`、`version` | `taskId`、`status=CANCELLED`、`cancelledAt` | 前置 `PENDING` 或 `ACCEPTED`；由 `RefundSucceededEvent` 或授权人工触发；发布 `MedicalTechTaskCancelledEvent` | `TASK_ALREADY_STARTED`、`REFUND_NOT_SUCCEEDED` |
| `POST /api/treatment/tasks/{taskId}/start` | 处置人员 | `operatorId`、`version`、`startNote` | `taskId`、`status=IN_PROGRESS`、`startedAt` | 前置 `ACCEPTED`；需要幂等 | `TASK_NOT_ACCEPTED`、`VERSION_CONFLICT` |
| `POST /api/treatment/tasks/{taskId}/cancel` | 处置人员、收费员服务间 | `refundRecordId`、`cancelReason`、`operatorId`、`version` | `taskId`、`status=CANCELLED`、`cancelledAt` | 前置 `PENDING` 或 `ACCEPTED`；退款成功后取消；发布 `TreatmentCancelledEvent` | `TASK_ALREADY_STARTED`、`REFUND_NOT_SUCCEEDED` |
| `POST /api/treatment/tasks/{taskId}/manual-review/resolve` | 收费员、管理员、处置负责人 | `conclusion`、`financialAdjustmentRef`、`allowArchive`、`operatorId`、`reason`、`version` | `manualReviewId`、`taskId`、`status`、`taskStatusAfterResolve`、`orderStatusAfterResolve`、`manualReviewStatus`、`refundStatus`、`caseArchiveBlockingLevel`、`allowArchive`、`resolvedAt` | 前置 `MANUAL_REVIEW_REQUIRED`；需要幂等；必须发布 `TreatmentManualReviewResolvedEvent`，服务内读模型另发 `LocalTreatmentManualReviewReadModelUpdatedEvent` | `TASK_NOT_MANUAL_REVIEW`、`FINANCIAL_ADJUSTMENT_REQUIRED`、`ARCHIVE_NOT_ALLOWED` |
| `POST /api/treatment/execution-records/{recordId}/corrections` | 处置人员、处置负责人 | `correctedSummary`、`materialsUsed`、`correctionReason`、`operatorId`、`version` | `correctionId`、`newRecordId`、`voidedRecordId`、`status`、`correctedAt` | 前置原记录为 `CONFIRMED` 或当前有效版本；需要幂等；发布 `TreatmentExecutionRecordCorrectedEvent` | `RECORD_NOT_EFFECTIVE`、`CORRECTION_REASON_REQUIRED`、`VERSION_CONFLICT` |
| `GET /api/treatment/execution-records/{recordId}` | 处置人员、门诊医生、管理员、服务间 | `includeCorrections`、`includeTask` | `recordId`、`taskId`、`treatmentOrderId`、`visitCaseId`、`executionSummary`、`materialsUsed`、`abnormalNote`、`status`、`correctionRefs`、`version`、`readonly` | 不要求幂等；归档后只读，错误更正必须新建版本 | `RECORD_NOT_FOUND`、`FORBIDDEN` |
| `GET /api/treatment/manual-reviews/{id}` | 收费员、管理员、处置负责人、门诊医生、服务间 | `includeFinancialAdjustment`、`includeAudit` | `manualReviewId`、`taskId`、`treatmentOrderId`、`visitCaseId`、`conclusion`、`financialAdjustmentRef`、`allowArchive`、`caseArchiveBlockingLevel`、`reason`、`version`、`resolvedAt`、`readonly` | 不要求幂等；服务间用于病案归档 blocking 判定 | `MANUAL_REVIEW_NOT_FOUND`、`FORBIDDEN` |

医技任务最小状态流固定为 `PENDING -> ACCEPTED -> IN_PROGRESS -> RESULT_DRAFT -> COMPLETED`，教学实现允许从 `IN_PROGRESS` 直接提交完成，但不能从 `ACCEPTED` 直接完成；取消只允许在未开始前发生。处置任务最小状态流固定为 `PENDING -> ACCEPTED -> IN_PROGRESS -> COMPLETED`，主 API 与状态机保持三步执行路径：`accept` 只能把待办从 `PENDING` 推进到 `ACCEPTED`，`start` 只能从 `ACCEPTED` 推进到 `IN_PROGRESS`，`complete` 只能从 `IN_PROGRESS` 创建 `TreatmentExecutionRecord(CONFIRMED)` 并发布 `TreatmentCompletedEvent`。本方案不定义 `complete` 自动接收或自动开始的旁路；前端按钮状态按 `availableActions` 暴露，`PENDING` 只显示接收，`ACCEPTED` 只显示开始，`IN_PROGRESS` 才显示完成。退款取消只允许未开始任务直接取消，执行中或已完成退款必须进入人工处理闭合。

### 医技、影像分析与结果 API

| 接口 | 调用角色 | 请求/查询最小字段 | 响应 data 最小结构 | 幂等/事件副作用 | 关键错误 |
|---|---|---|---|---|---|
| `GET /api/medical-tech/tasks` | 检查医生、检验医生 | `orderType`、`status`、`departmentId`、`dateRange` | `items` 含 `taskId`、`orderId`、`patientSnapshot`、`itemSnapshots`、`status`、`paidAt` | 不要求幂等 | `FORBIDDEN` |
| `GET /api/medical-tech/tasks/{taskId}` | 检查医生、检验医生、门诊医生、管理员 | `includeOrder`、`includeImages`、`includeAiReports`、`includeResult` | `taskId`、`orderId`、`orderType`、`visitCaseId`、`patientSnapshot`、`itemSnapshots`、`status`、`paymentRef`、`imageRefs`、`aiReportRefs`、`resultRef`、`version`、`readonly` | 不要求幂等；门诊医生只能读本次接诊相关任务；归档后只读 | `TASK_NOT_FOUND`、`FORBIDDEN` |
| `POST /api/medical-tech/tasks/{taskId}/accept` | 检查医生、检验医生 | `operatorId`、`version` | `taskId`、`status`、`acceptedAt` | 需要幂等 | `TASK_NOT_PENDING` |
| `POST /api/medical-tech/tasks/{taskId}/attachments` | 检查医生、检验医生 | `attachmentType`、`fileName`、`contentType`、`storageMode`、`contentRef` 或 multipart、`bodyPart`、`sampleImageCode` 可选、`clientRequestId` | `imageId`、`taskId`、`storageRef`、`thumbnailRef`、`status=AVAILABLE`、`overlayCoordinateSystem`、`createdAt` | 需要幂等；绑定影像或示例图片到任务；不发布跨服务事件 | `TASK_NOT_ACCEPTED`、`UNSUPPORTED_CONTENT_TYPE`、`IMAGE_TOO_LARGE` |
| `GET /api/medical-tech/tasks/{taskId}/images` | 检查医生、检验医生、门诊医生、管理员 | `includeAnalysis`、`includeThumbnails` | `items` 含 `imageId`、`taskId`、`fileName`、`bodyPart`、`thumbnailUrl`、`analysisRefs`、`archiveSnapshotRef`、`createdAt` | 不要求幂等；按任务授权读取 | `TASK_NOT_FOUND`、`FORBIDDEN` |
| `POST /api/medical-tech/tasks/{taskId}/ai-preliminary-report` | 检查医生、检验医生 | `taskId`、`scene=EXAMINATION_REPORT_ASSIST/LAB_REPORT_ASSIST`、`streamMode`、`clientRequestId`、`inputRef` 或 `inlineInput`、`promptVersion` 可选、`ragEnabled` | 非流式返回 `reportId`、`aiRecordId`、`draftText`、`riskLevel`、`ragRefs`、`reviewStatus=READY_FOR_REVIEW`、`aiStreamSessionId=null`；流式返回 `reportId`、`aiRecordId`、`aiStreamSessionId`、`sseUrl=/api/ai/stream-sessions/{aiStreamSessionId}/events`、`streamAccessToken`、`streamStatusUrl`、`finalResultUrl`、`reviewStatus=GENERATING` | 需要幂等；流式 final 由 `medical-tech-service` 消费 `AiStreamCompletedEvent(scene=EXAMINATION_REPORT_ASSIST/LAB_REPORT_ASSIST)` 写回 `AiPreliminaryReport`；高风险由 `ai-service` 发布 `AiHighRiskDetectedEvent` 并经唯一通知请求生成器派生 `NotificationRequestedEvent` | `TASK_NOT_ACCEPTED`、`AI_CONFIG_INVALID`、`STREAM_NOT_SUPPORTED` |
| `GET /api/medical-tech/ai-preliminary-reports/{reportId}` | 检查医生、检验医生、门诊医生、管理员 | `includeAiRefs`、`includeReviewHistory`、`includeStreamStatus` | `reportId`、`taskId`、`orderId`、`orderType`、`aiRecordId`、`aiStreamSessionId` 可选、`streamStatusUrl` 可选、`finalResultUrl` 可选、`draftText`、`riskLevel`、`ragRefs`、`parseStatus`、`reviewStatus`、`reviewedBy`、`reviewedAt`、`version`、`adoptedResultDraftId`、`availableActions` | 不要求幂等；按任务授权读取；用于流式恢复和复核前置判断；门诊医生只能读本次就诊相关报告摘要 | `REPORT_NOT_FOUND`、`FORBIDDEN` |
| `POST /api/medical-tech/ai-preliminary-reports/{reportId}/review` | 检查医生、检验医生 | `reviewAction=ADOPT/MODIFY/REJECT`、`editedText`、`reason`、`version` | `reportId`、`reviewStatus`、`adoptedResultDraftId`、`reviewedBy`、`reviewedAt`、`version` | 需要幂等；前置 `READY_FOR_REVIEW` 或 `PARSE_FAILED_REVIEWABLE`；`ADOPT` 只允许解析成功报告，`MODIFY` 可处理解析失败或人工改写，`REJECT` 只保存复核原因 | `REPORT_NOT_READY`、`AI_REPORT_GENERATING`、`EDITED_TEXT_REQUIRED`、`VERSION_CONFLICT` |
| `POST /api/medical-tech/tasks/{taskId}/result-drafts/from-ai-report` | 检查医生、检验医生 | `reportId`、`editedText` 可选、`version` | `draftId`、`taskId`、`reportId`、`status=RESULT_DRAFT`、`savedAt` | 需要幂等；要求报告已 `ADOPTED` 或 `MODIFIED_ADOPTED`；副作用为结果草稿读模型更新 | `AI_REPORT_NOT_ADOPTED`、`TASK_NOT_IN_PROGRESS` |
| `GET /api/medical-tech/images/{imageId}` | 检查医生、检验医生、门诊医生、管理员 | `includeAnalysis`、`includeOverlay`、`includeArchiveRef` | `imageId`、`taskId`、`orderId`、`storageRef`、`thumbnailRef`、`contentUrl` 或 `downloadToken`、`metadata`、`overlayCoordinateSystem`、`analysisRecords`、`readonly` | 不要求幂等；只返回授权范围内的资源引用或预签名 URL | `IMAGE_NOT_FOUND`、`FORBIDDEN` |
| `GET /api/medical-tech/images/{imageId}/content` | 检查医生、检验医生、门诊医生、管理员 | `variant=original/thumbnail/overlay`、`download` | 文件流或预签名 URL、`contentType`、`checksum`、`expiresAt` | 不要求幂等；访问落审计；归档后仍只读可访问快照 | `IMAGE_NOT_FOUND`、`CONTENT_EXPIRED` |
| `POST /api/medical-tech/images/{imageId}/analysis` | 检查医生 | `imageId`、`taskId`、`analysisType`、`inputRef`、`streamMode`、`ragEnabled`、`clientRequestId`、`promptVersion` 可选 | 非流式返回 `analysisId`、`aiRecordId`、`findingText`、`riskLevel`、`confidence`、`overlayJson`、`overlaySchemaVersion`、`overlayStatus=READY`、`version`、`reviewStatus=READY_FOR_REVIEW`、`aiStreamSessionId=null`、`streamStatusUrl=null`、`finalResultUrl=null`；流式返回 `analysisId`、`aiRecordId`、`aiStreamSessionId`、`sseUrl=/api/ai/stream-sessions/{aiStreamSessionId}/events`、`streamAccessToken`、`streamStatusUrl=/api/ai/stream-sessions/{aiStreamSessionId}`、`finalResultUrl=/api/ai/stream-sessions/{aiStreamSessionId}/final-result`、`overlayStatus=PENDING_FINAL`、`version`、`reviewStatus=GENERATING` | 需要幂等；按 `imageId + analysisType + clientRequestId` 防重复；流式 final 由 `medical-tech-service` 消费 `AiStreamCompletedEvent(scene=IMAGE_ANALYSIS)` 写回 `ImageAiAnalysisRecord`；重复 completion 幂等，缺记录重试/死信，overlay 解析失败进入 `PARSE_FAILED_REVIEWABLE` 且 `overlayStatus=PARSE_FAILED`；高风险由 `AiHighRiskDetectedEvent` 后续显式派生 `NotificationRequestedEvent` | `IMAGE_NOT_FOUND`、`TASK_NOT_FOUND`、`UNSUPPORTED_ANALYSIS_TYPE`、`AI_CONFIG_INVALID`、`IMAGE_VERSION_CHANGED` |
| `POST /api/medical-tech/images/{imageId}/analysis/{analysisId}/review` | 检查医生 | `reviewAction=ADOPT/MODIFY/REJECT`、`editedFinding` 可选、`overlayAdjustment` 可选、`reason`、`version` | `analysisId`、`reviewStatus=ADOPTED/MODIFIED_ADOPTED/REJECTED`、`overlayStatus`、`adoptedResultDraftId` 可选、`adoptedToReport`、`reviewedAt`、`version` | 需要幂等；前置 `READY_FOR_REVIEW`、`PARSE_FAILED_REVIEWABLE` 或 `DEGRADED_READY_FOR_REVIEW`；`ADOPT` 只允许解析成功且 overlay 可展示的记录；`MODIFY` 可保存人工 finding 和 overlay 调整后生成 `adoptedResultDraftId`；`REJECT` 只保存原因，不写最终报告草稿；复核后状态映射为 `ADOPTED/MODIFIED_ADOPTED/REJECTED` | `ANALYSIS_NOT_READY`、`ANALYSIS_GENERATING`、`OVERLAY_PARSE_FAILED_ADOPT_NOT_ALLOWED`、`EDITED_FINDING_REQUIRED`、`VERSION_CONFLICT` |
| `POST /api/medical-tech/tasks/{taskId}/results` | 检查医生、检验医生 | `taskId`、`resultText`、`structuredItems`、`attachmentIds`、`aiReportRef`、`version` | `resultId`、`taskId`、`status`、`completedAt`、`riskLevel` | 需要幂等；发布 `MedicalTechTaskCompletedEvent` | `RESULT_ALREADY_COMPLETED` |
| `GET /api/medical-tech/results/{resultId}` | 检查医生、检验医生、门诊医生、患者、管理员 | `includeAttachments`、`includeAiRefs`、`includeCorrections` | `resultId`、`taskId`、`orderId`、`orderType`、`visitCaseId`、`resultText`、`structuredItems`、`attachmentRefs`、`aiReportRef`、`correctionRefs`、`status`、`readonly` | 不要求幂等；患者只能读本人已发布结果；归档后只读 | `RESULT_NOT_FOUND`、`FORBIDDEN` |

影像附件来源可以是上传文件、对象存储引用或课程示例图片。示例图片必须由 `catalog-service` 或 `medical-tech-service` 种子数据提供 `sampleImageCode`、部位、示例说明和授权范围；正式上传文件保存 `storageRef`、`thumbnailRef`、checksum 和 contentType。overlay 坐标系固定记录为原图像素坐标或归一化坐标，并在 `overlayCoordinateSystem` 中声明，前端叠加层必须以该字段还原。病案归档时只保存附件快照引用、缩略图引用、最终报告引用和已复核的 overlay 摘要，不把大文件直接复制进病案表。

### 处方、收费、药房、病历 API

| 接口 | 调用角色 | 请求/查询最小字段 | 响应 data 最小结构 | 幂等/事件副作用 | 关键错误 |
|---|---|---|---|---|---|
| `POST /api/prescriptions` | 门诊医生 | `visitCaseId`、`diagnosisId`、`items`、`templateApplicationRef` | `prescriptionId`、`status`、`amountPreview`、`version` | 需要幂等；保存草稿 | `DIAGNOSIS_REQUIRED`、`DRUG_DISABLED` |
| `GET /api/prescriptions` | 门诊医生、患者、药房人员、收费员、管理员 | `visitCaseId`、`patientId`、`doctorId`、`status`、`paymentStatus`、`dispenseStatus`、`dispenseReturnStatus`、`riskLevel`、`dateRange`、分页 | `items` 含 `prescriptionId`、`visitCaseId`、`patientSnapshot`、`doctorSnapshot`、`status`、`paymentRef`、`dispenseRef`、`dispenseReturnStatus`、`riskLevel`、`availableActions` | 不要求幂等；患者只看本人；药房只看已支付待发药或已发药相关处方；归档后只读 | `FORBIDDEN` |
| `GET /api/prescriptions/{id}` | 门诊医生、患者、药房人员、收费员、管理员、服务间 | `includeItems`、`includeAiReview`、`includeBilling`、`includeDispense`、`includeReturns` | `prescriptionId`、`visitCaseId`、`diagnosisRef`、`items`、`templateApplicationRef`、`aiReviewRecord`、`status`、`chargeBillRef`、`paymentRef`、`dispenseRef`、`dispenseReturnStatus`、`returnedItems`、`refundRefs`、`version`、`readonly` | 不要求幂等；归档后只读；服务间只读用于病案和药房 | `PRESCRIPTION_NOT_FOUND`、`FORBIDDEN` |
| `POST /api/prescriptions/{id}/ai-review` | 门诊医生 | `prescriptionId`、`prescriptionVersion`、`patientSnapshotRef`、`diagnosisRef`、`resultRefs`、`ragEnabled`、`streamMode`、`clientRequestId` | 非流式返回 `aiReviewRecordId`、`aiRecordId`、`riskLevel`、`warnings`、`suggestions`、`medicationSuggestions`、`ragRefs`、`parseStatus=PARSED/DEGRADED_COMPLETED/PARSE_FAILED_REVIEWABLE`、`reviewStatus=READY_FOR_CONFIRM`、`aiStreamSessionId=null`、`version`；流式返回 `aiReviewRecordId`、`aiRecordId`、`aiStreamSessionId`、`sseUrl=/api/ai/stream-sessions/{aiStreamSessionId}/events`、`streamAccessToken`、`streamStatusUrl`、`finalResultUrl`、`reviewStatus=GENERATING`、`parseStatus=PENDING`、`version` | 需要幂等；按 `prescriptionId + prescriptionVersion + clientRequestId` 防重复；新建审核时将同一处方旧版本未确认审核置为 `SUPERSEDED`；流式 final 由 `prescription-service` 消费 `AiStreamCompletedEvent(scene=PRESCRIPTION_REVIEW)` 写回 `PrescriptionAiReviewRecord` 和 `medicationSuggestions` 字段；解析失败进入 `PARSE_FAILED_REVIEWABLE`，医生确认前必须绑定当前处方版本的审核记录；高风险由 `ai-service` 发布 `AiHighRiskDetectedEvent` 并经唯一通知请求生成器派生 `NotificationRequestedEvent` | `PRESCRIPTION_EMPTY`、`AI_DEGRADED`、`STREAM_NOT_SUPPORTED`、`PRESCRIPTION_VERSION_CHANGED` |
| `GET /api/prescriptions/{id}/ai-review-records` | 门诊医生、管理员、药房人员 | `riskLevel`、`reviewStatus`、`prescriptionVersion`、`includeRaw`、分页 | `items` 含 `aiReviewRecordId`、`aiRecordId`、`promptVersion`、`prescriptionVersion`、`riskLevel`、`warnings`、`suggestions`、`medicationSuggestions`、`parseStatus`、`reviewStatus`、`doctorDecision`、`confirmedPrescriptionId` 可选、`supersededByReviewRecordId` 可选、`createdAt`、`version` | 不要求幂等；药房只能读风险摘要和用药建议摘要；原始模型文本默认脱敏；处方明细版本变化后旧审核记录只能展示为历史或 `SUPERSEDED`，不能被确认接口引用 | `FORBIDDEN` |
| `POST /api/prescriptions/{id}/confirm` | 门诊医生 | `prescriptionId`、`doctorId`、`aiReviewRecordId`、`manualOverrideReason` 可选、`allowManualAiBypass=false` 可选、`version` | `prescriptionId`、`status`、`chargeBillPending`、`riskLevel`、`confirmedAt`、`aiReviewRecordId`、`aiReviewRecordStatus=CONFIRMED_BOUND` 或等价绑定态、`doctorDecision`、`chargeBillId` 可选 | 需要幂等；必须传入当前处方版本且 `reviewStatus=READY_FOR_CONFIRM` 的审核记录；缺少 `aiReviewRecordId`、审核记录不存在、非当前处方、版本不匹配、已 `SUPERSEDED/CANCELLED/FAILED_RETRYABLE` 或不处于可确认状态时拒绝确认并返回 `AI_REVIEW_REQUIRED` 或更细业务错误；`PARSE_FAILED_REVIEWABLE` 或配置允许的人工旁路必须填写 `manualOverrideReason`、记录 `doctorDecision=MANUAL_OVERRIDE` 并进入审计，默认 P0 不启用人工旁路；高风险必须填写人工说明；确认成功后把审核记录推进为 `CONFIRMED_BOUND` 或等价绑定态，并发布 `PrescriptionConfirmedEvent`，由 `billing-service` 创建处方收费单 | `AI_REVIEW_REQUIRED`、`AI_REVIEW_NOT_READY`、`AI_REVIEW_SUPERSEDED`、`AI_REVIEW_VERSION_MISMATCH`、`HIGH_RISK_OVERRIDE_REQUIRED`、`MANUAL_AI_BYPASS_DISABLED`、`VERSION_CONFLICT` |
| `POST /api/billing/charge-bills/{id}/pay` | 患者、收费员 | `chargeBillId`、`payMethod`、`amount`、`operatorRole`、`clientPayNo` | `paymentRecordId`、`chargeBillId`、`businessType`、`businessId`、`status=PAID`、`paidAt`、`invoiceStatus`、`invoiceIssueMode=AUTO_ISSUED/MANUAL_AVAILABLE/NOT_AVAILABLE`、`invoiceId` 可选、`availableActions` | 需要幂等；发布 `PaymentSucceededEvent`；仅自动开票成功时返回 `invoiceId`，自动开票关闭或不满足开票条件时返回手动开票动作 | `AMOUNT_MISMATCH`、`BILL_PAID`、`BILL_CANCELLED` |
| `POST /internal/billing/charge-bills` | `registration-service`、`billing-service` 内部补偿任务、可选 `outpatient-service`/`prescription-service` 服务间 | `businessType=REGISTRATION/EXAMINATION/LAB_TEST/TREATMENT/PRESCRIPTION`、`businessId`、`visitCaseId` 可选、`patientId`、`itemSnapshots`、`amount`、`sourceService`、`sourceCommandId`、`amountConflictPolicy=REJECT/RETURN_EXISTING_IF_SAME`、`idempotencyKey` | `chargeBillId`、`businessType`、`businessId`、`status=WAIT_PAY`、`paymentUrl`、`amount`、`createdEventId`、`idempotencyReplay`、`createdAt` | 内网接口，必须 service token scope `billing.charge.create`；`businessType + businessId` 与 `Idempotency-Key` 双重防重复；金额与既有收费单不一致时返回冲突，不静默覆盖；成功创建收费单后同事务写 Outbox 并发布 `ChargeBillCreatedEvent`；挂号建单和补偿只允许走该同步命令，`RegistrationCreatedEvent` 不触发建单 | `SERVICE_AUTH_REQUIRED`、`SERVICE_SCOPE_DENIED`、`BILL_DUPLICATED`、`AMOUNT_CONFLICT`、`BUSINESS_TYPE_UNSUPPORTED`、`BILL_CANCELLED` |
| `POST /internal/billing/charge-bills/{id}/cancel-unpaid` | `registration-service`、`prescription-service` 服务间 | `chargeBillId`、`businessType`、`businessId`、`cancelReason`、`sourceService`、`sourceCommandId`、`operatorId` 可选、`idempotencyKey` | `chargeBillId`、`businessType`、`businessId`、`status=CANCELLED`、`cancelledEventId`、`cancelledAt`、`idempotencyReplay` | 内网接口，必须 service token scope `billing.charge.cancel-unpaid`；前置 `ChargeBill.status=CREATED/WAIT_PAY` 且无成功支付、无日结锁定；重复取消返回既有取消结果；成功取消后同事务发布 `ChargeBillCancelledEvent`，挂号未支付退号和处方未支付撤回必须先收到该同步成功响应后才提交本地取消/撤回事实 | `SERVICE_AUTH_REQUIRED`、`SERVICE_SCOPE_DENIED`、`BILL_NOT_FOUND`、`BILL_PAID`、`BILL_SETTLED`、`BILL_CANCELLED`、`BUSINESS_REF_MISMATCH`、`VERSION_CONFLICT` |
| `POST /api/billing/refunds/apply` | 患者、收费员、药房人员 | `businessType`、`businessId`、`chargeBillId`、`reason`、`amount`、`requesterRole` | `refundRecordId`、`status`、`refundableAmount`、`requiresManualReview` | 需要幂等；发布 `RefundAppliedEvent` | `NOT_REFUNDABLE`、`EXECUTION_STARTED`、`REFUND_DUPLICATED` |
| `GET /api/billing/refunds/{id}` | 收费员、管理员、患者、服务间 | `includeLogs`、`includeBusinessSnapshot` | `refundRecordId`、`businessType`、`businessId`、`chargeBillId`、`amount`、`status`、`refundableRules`、`operationLogs` | 不要求幂等；患者只能看本人 | `REFUND_NOT_FOUND`、`FORBIDDEN` |
| `POST /api/billing/refunds/{id}/confirm` | 收费员、管理员 | `confirmAmount`、`confirmNote`、`operatorId`、`version` | `refundRecordId`、`status=CONFIRMED`、`confirmedAt`、`nextAction` | 前置 `APPLIED`；需要幂等；demo 可配置自动进入 `PROCESSING` | `REFUND_NOT_APPLIED`、`AMOUNT_EXCEEDS_REFUNDABLE` |
| `POST /api/billing/refunds/{id}/process-success` | 收费员、管理员、demo 自动任务 | `processNo`、`operatorId`、`processedAt`、`version` | `refundRecordId`、`status=SUCCEEDED`、`refundedAt`、`settlementDay` | 前置 `CONFIRMED` 或 `PROCESSING`；需要幂等；唯一发布 `RefundSucceededEvent` | `REFUND_NOT_CONFIRMED`、`PROCESS_DUPLICATED` |
| `POST /api/billing/refunds/{id}/reject` | 收费员、管理员 | `rejectReason`、`operatorId`、`version` | `refundRecordId`、`status=REJECTED`、`rejectedAt` | 前置 `APPLIED` 或 `CONFIRMED`；需要幂等；发布 `RefundRejectedEvent`，通知由 `notification-service` 消费生成 | `REFUND_TERMINAL`、`REJECT_REASON_REQUIRED` |
| `POST /api/billing/refunds/{id}/retry` | 收费员、管理员、demo 自动任务 | `retryReason`、`operatorId`、`version` | `refundRecordId`、`status=PROCESSING`、`retryCount` | 前置 `FAILED`；需要幂等；不重复发布成功事件 | `REFUND_NOT_FAILED`、`RETRY_LIMIT_EXCEEDED` |
| `POST /api/billing/refunds/{id}/manual-close` | 收费员、管理员 | `closeReason`、`financialNote`、`allowArchive`、`relatedManualReviewRef` 可选、`operatorId`、`version` | `refundRecordId`、`status=MANUAL_CLOSED`、`allowArchive`、`closedAt`、`availableActions` | 前置 `FAILED`；需要幂等；发布 `RefundManuallyClosedEvent`；不发布 `RefundSucceededEvent`，不把退款金额计入成功退款汇总 | `REFUND_NOT_FAILED`、`CLOSE_REASON_REQUIRED`、`FINANCIAL_NOTE_REQUIRED`、`VERSION_CONFLICT` |
| `POST /api/prescriptions/{id}/withdraw` | 门诊医生 | `reason`、`doctorId`、`version`、`chargeBillId` 可选 | `prescriptionId`、`status`、`withdrawnAt` 可选、`chargeBillCancelStatus=NOT_REQUIRED/SUCCEEDED/FAILED_RETRYABLE`、`availableActions`、`withdrawPath` | 前置 `DRAFT`、`CONFIRMED`、`WAIT_PAY` 且未支付；需要幂等；已审核未确认仍是 `DRAFT`，通过当前 `PrescriptionAiReviewRecord.reviewStatus` 展示审核进度，不作为撤回前置状态；存在未支付收费单时先同步调用 `billing-service` 取消，成功后再提交撤回并发布 `PrescriptionWithdrawnEvent`；同步取消失败时不撤回、不发事件并返回重试动作 | `PRESCRIPTION_ALREADY_PAID`、`VERSION_CONFLICT`、`CHARGE_BILL_ALREADY_PAID`、`CHARGE_BILL_CANCEL_FAILED` |
| `POST /api/prescriptions/{id}/refund-requests` | 门诊医生、患者、收费员 | `chargeBillId`、`reason`、`requesterRole`、`version` | `refundRecordId`、`prescriptionId`、`status=REFUNDING` | 前置 `PAID` 且未发药；需要幂等；调用 `billing-service` 退款申请 | `DISPENSE_ALREADY_STARTED`、`NOT_REFUNDABLE` |
| `POST /api/pharmacy/dispenses/{id}/prepare` | 药房人员 | `pharmacistId`、`items`、`version` | `dispenseRecordId`、`status=PREPARING`、`preparedItems` | 前置 `PENDING`；需要幂等 | `DISPENSE_NOT_PENDING`、`VERSION_CONFLICT` |
| `GET /api/pharmacy/dispenses` | 药房人员、患者、门诊医生、管理员 | `status`、`patientId`、`prescriptionId`、`visitCaseId`、`dispenseReturnStatus`、`dateRange`、分页 | `items` 含 `dispenseRecordId`、`prescriptionId`、`visitCaseId`、`patientSnapshot`、`status`、`dispenseReturnStatus`、`preparedItemsSummary`、`pharmacistId`、`availableActions` | 不要求幂等；患者只看本人；医生按就诊授权；归档后只读 | `FORBIDDEN` |
| `GET /api/pharmacy/dispenses/{id}` | 药房人员、患者、门诊医生、管理员、服务间 | `includePrescription`、`includeReturnRecords`、`includeInventorySnapshot` | `dispenseRecordId`、`prescriptionId`、`visitCaseId`、`patientSnapshot`、`itemSnapshots`、`status`、`dispenseReturnStatus`、`returnRecords`、`refundRefs`、`dispensedAt`、`version`、`readonly` | 不要求幂等；服务间用于病案资料校验 | `DISPENSE_NOT_FOUND`、`FORBIDDEN` |
| `POST /api/pharmacy/dispenses/{id}/ready` | 药房人员 | `pharmacistId`、`items`、`version` | `dispenseRecordId`、`status=READY`、`readyAt` | 前置 `PREPARING`；需要幂等；通知患者可取药 | `DISPENSE_NOT_PREPARING`、`VERSION_CONFLICT` |
| `POST /api/pharmacy/dispenses/{id}/cancel-before-dispense` | 药房人员、收费员服务间 | `refundRecordId`、`reason`、`operatorId`、`version` | `dispenseRecordId`、`status=CANCELLED`、`cancelledAt` | 前置 `PENDING`、`PREPARING` 或 `READY`；退款成功且未发药；发布 `DispenseCancelledEvent`，`prescription-service` 消费后发布 `PrescriptionRefundCompletedEvent` | `DISPENSE_ALREADY_DONE`、`REFUND_NOT_SUCCEEDED` |
| `POST /api/pharmacy/dispenses/{id}/confirm` | 药房人员 | `dispenseRecordId`、`pharmacistId`、`items`、`remark` | `dispenseRecordId`、`prescriptionId`、`status`、`dispensedAt` | 需要幂等；发布 `DispenseCompletedEvent` | `PRESCRIPTION_NOT_PAID`、`DISPENSE_ALREADY_DONE` |
| `POST /api/pharmacy/dispenses/{id}/return-requests` | 药房人员 | `dispenseRecordId`、`returnItems`、`reason`、`requesterId`、`clientRequestId` | `returnRecordId`、`dispenseRecordId`、`status=RETURN_REQUESTED`、`refundableAmountPreview`、`refundRecordId`、`refundStatus`、`availableActions` | 需要幂等；先以 service token 同步调用 `billing-service` 退款申请 API 创建 `RefundRecord`，成功后才发布 `PharmacyReturnRequestedEvent`；退款申请失败时不进入退药中并返回重试动作 | `DISPENSE_NOT_DONE`、`RETURN_NOT_ALLOWED`、`RETURN_DUPLICATED`、`REFUND_APPLY_FAILED_RETRYABLE`、`NOT_REFUNDABLE` |
| `POST /api/pharmacy/returns/{returnRecordId}/confirm` | 药房人员、收费员服务间 | `returnRecordId`、`confirmItems`、`refundRecordId`、`operatorId`、`version` | `returnRecordId`、`status`、`dispenseStatus`、`refundStatus`、`confirmedAt` | 需要幂等；只接受既有退药记录和既有退款记录；退款成功后发布 `PharmacyReturnCompletedEvent`，不得在本接口补建退款 | `REFUND_NOT_SUCCEEDED`、`RETURN_REFUND_NOT_FOUND`、`VERSION_CONFLICT` |
| `GET /api/pharmacy/returns/{returnRecordId}` | 药房人员、患者、门诊医生、收费员、管理员、服务间 | `includeRefund`、`includeDispense`、`includeAudit` | `returnRecordId`、`dispenseRecordId`、`prescriptionId`、`visitCaseId`、`returnItems`、`status`、`refundRecordId`、`refundStatus`、`cancelInfo`、`completedAt`、`version`、`readonly` | 不要求幂等；患者只看本人；服务间用于处方和病案读模型 | `RETURN_NOT_FOUND`、`FORBIDDEN` |
| `POST /api/pharmacy/returns/{returnRecordId}/cancel` | 药房人员 | `returnRecordId`、`reason`、`operatorId`、`version` | `returnRecordId`、`status=CANCELLED`、`dispenseStatus=DISPENSED`、`cancelledAt` | 需要幂等；取消退药审计，不发布退款成功事件 | `RETURN_ALREADY_COMPLETED`、`VERSION_CONFLICT` |
| `POST /api/medical-records/drafts/generate` | 门诊医生 | `visitCaseId`、`inputScope`、`doctorSupplement`、`ragEnabled`、`streamMode`、`clientRequestId` | 非流式返回 `draftId`、`structuredContent`、`aiRecordId`、`status=AI_DRAFT`、`warnings`；流式返回 `draftId`、`aiStreamSessionId`、`aiRecordId`、`sseUrl=/api/ai/stream-sessions/{aiStreamSessionId}/events`、`streamAccessToken`、`streamStatusUrl`、`finalResultUrl`、`status=AI_GENERATING` | 需要幂等；只启动病历生成并创建/更新 `MedicalRecordDraft`，不保存正式病历；流式 final 主路径由消费 `AiStreamCompletedEvent(scene=MEDICAL_RECORD_DRAFT)` 写回草稿，内部补偿命令仅用于重放和非流式同步回写 | `VISIT_NOT_READY`、`AI_CONFIG_INVALID`、`DRAFT_GENERATING_EXISTS` |
| `POST /internal/medical-records/drafts/{draftId}/ai-final` | `ai-service` 服务间、`ops-service` 运维重放、`medical-record-service` 内部命令 | `draftId`、`aiRecordId`、`aiStreamSessionId`、`finalVersion`、`finalResultRef` 或 `structuredContent`、`parseStatus` | `draftId`、`status=AI_DRAFT` 或 `EDITING`、`aiRecordId`、`finalVersion`、`structuredContent`、`warnings` | 内网接口，必须 service token scope `medical-record.draft.ai-final.write` 或运维重放 scope；前端和门诊医生不可直接调用；只接受已完成 final；按 `draftId + streamSessionId + finalVersion` 仲裁写入草稿；重复 completion 返回既有结果；解析失败保留 raw final 并进入可编辑降级草稿 | `SERVICE_AUTH_REQUIRED`、`SERVICE_SCOPE_DENIED`、`AI_RESULT_NOT_FINAL`、`DRAFT_NOT_GENERATING`、`FINAL_VERSION_CONTENT_CONFLICT` |
| `GET /api/medical-records/drafts/{draftId}` | 门诊医生、管理员、服务间 | `includeAiRefs`、`includeStreamStatus`、`includeEditHistory` | `draftId`、`visitCaseId`、`status`、`structuredContent`、`aiRecordId`、`aiStreamSessionId`、`streamStatusUrl` 可选、`finalResultUrl` 可选、`finalVersion`、`availableActions`、`version` | 不要求幂等；用于草稿详情、流式恢复锚点和医生编辑恢复；读取 token 缺失或过期时前端统一调用 `POST /api/ai/stream-sessions/{id}/read-token` 重新授权 | `DRAFT_NOT_FOUND`、`FORBIDDEN` |
| `POST /api/medical-records/drafts/{draftId}/cancel-generation` | 门诊医生 | `reason`、`lastReceivedSequence`、`version` | `draftId`、`status=ABANDONED` 或 `EDITING`、`cancelledAt`、`aiStreamSessionStatus` | 需要幂等；调用 `ai-service` 取消流式会话；已完成 final 不回滚，只停止继续生成 | `DRAFT_NOT_GENERATING`、`VERSION_CONFLICT` |
| `PATCH /api/medical-records/drafts/{draftId}` | 门诊医生 | `structuredContent`、`doctorEditNote`、`targetStatus=EDITING/READY_FOR_CONFIRM`、`version` | `draftId`、`status`、`structuredContent`、`version`、`updatedAt` | 需要幂等；医生编辑保存草稿，不生成正式病历 | `DRAFT_NOT_EDITABLE`、`VERSION_CONFLICT` |
| `POST /api/medical-records` | 门诊医生 | `visitCaseId`、`draftId` 可选、`structuredContent`、`doctorConfirmNote`、`version` | `medicalRecordId`、`visitCaseId`、`status=CONFIRMED`、`savedAt` | 需要幂等；只保存正式病历；若引用草稿，草稿必须为 `READY_FOR_CONFIRM` 或医生确认覆盖 | `DRAFT_NOT_READY`、`VERSION_CONFLICT` |
| `GET /api/medical-records` | 门诊医生、患者、管理员 | `visitCaseId`、`patientId`、`doctorId`、`status`、`dateRange`、分页 | `items` 含 `medicalRecordId`、`visitCaseId`、`patientSnapshot`、`doctorSnapshot`、`status`、`confirmedAt`、`caseArchiveRef`、`readonly` | 不要求幂等；患者只看本人已确认病历；医生按接诊授权 | `FORBIDDEN` |
| `GET /api/medical-records/{id}` | 门诊医生、患者、管理员、服务间 | `includeDraftRef`、`includeAiRefs`、`includeSupplements` | `medicalRecordId`、`visitCaseId`、`structuredContent`、`doctorConfirmNote`、`aiRecordId`、`status`、`supplementRefs`、`version`、`readonly` | 不要求幂等；归档后只读，修改只能生成补充记录 | `MEDICAL_RECORD_NOT_FOUND`、`FORBIDDEN` |
| `POST /api/case-archives/check` | 门诊医生、管理员 | `visitCaseId`、`checkMode` | `visitCaseId`、`canArchive`、`blockingItems`、`warningItems`、`materials`、`checkedAt` | 不要求幂等；更新检查读模型 | `VISIT_NOT_FOUND` |
| `POST /api/case-archives/archive` | 门诊医生、管理员 | `visitCaseId`、`archiveNote`、`confirmWarnings` | `caseArchiveId`、`status`、`archivedAt`、`materialSnapshots` | 需要幂等；发布 `CaseArchivedEvent` | `ARCHIVE_BLOCKED`、`ALREADY_ARCHIVED` |
| `GET /api/case-archives/{id}` | 门诊医生、患者、管理员、服务间 | `includeMaterials`、`includeSupplements`、`includeWarnings` | `caseArchiveId`、`visitCaseId`、`patientSnapshot`、`status`、`archivedAt`、`archivedBy`、`warningSummary`、`materialSummary`、`supplementRefs`、`readonly` | 不要求幂等；患者只看本人已归档病案摘要；归档后只读 | `CASE_ARCHIVE_NOT_FOUND`、`FORBIDDEN` |
| `GET /api/case-archives/{id}/materials` | 门诊医生、患者、管理员、服务间 | `materialType`、`blockingLevel`、`sourceService`、`includeSnapshot`、分页 | `items` 含 `materialId`、`materialType`、`sourceService`、`sourceObjectId`、`currentStatus`、`requiredStatus`、`blockingLevel`、`snapshotSummary`、`jumpRef`、`supplementRule` | 不要求幂等；患者端默认只展示可读摘要；服务间用于归档校验 | `CASE_ARCHIVE_NOT_FOUND`、`FORBIDDEN` |

### 发票与日结 API

| 接口 | 调用角色 | 请求/查询最小字段 | 响应 data 最小结构 | 幂等/事件副作用 | 关键错误 |
|---|---|---|---|---|---|
| `POST /api/billing/charge-bills/{id}/invoices` | 收费员 | `chargeBillId`、`invoiceType`、`title`、`patientSnapshot`、`operatorId`、`issueReason`、`idempotencyKey` | `invoiceId`、`invoiceNo`、`status=ISSUED`、`printRecordId` 可选、`chargeBillId`、`invoiceStatus=ISSUED` | 需要幂等；手动开票入口；校验收费单已支付、未重复开票、未超出可开金额；更新 `ChargeBill.invoiceStatus`；可按配置立即生成打印记录 | `BILL_NOT_PAID`、`INVOICE_ALREADY_ISSUED`、`SETTLEMENT_LOCKED_REISSUE_REQUIRED` |
| `POST /api/billing/invoices/{id}/reprint` | 收费员 | `invoiceId`、`reason`、`printerId` | `invoiceId`、`printRecordId`、`printCount`、`status`、`settlementDay` | 需要幂等；不改变支付事实 | `INVOICE_VOIDED`、`PRINT_LIMIT_EXCEEDED` |
| `POST /api/billing/invoices/{id}/void` | 收费员、管理员 | `invoiceId`、`reason`、`operatorId` | `invoiceId`、`status`、`voidedAt`、`voidReason` | 需要幂等；未锁定日结时刷新日结读模型 | `SETTLEMENT_LOCKED`、`INVOICE_ALREADY_VOIDED` |
| `POST /api/billing/settlements/generate` | 收费员、管理员 | `cashierId`、`dateRange`、`payMethods`、`includeRefunds` | `settlementId`、`status`、`paymentSummary`、`refundSummary`、`invoiceSummary`、`differenceItems` | 需要幂等；生成日结快照 | `EMPTY_SETTLEMENT`、`PERIOD_LOCKED` |
| `POST /api/billing/settlements/{id}/lock` | 收费员、管理员 | `settlementId`、`confirmDifference`、`operatorId` | `settlementId`、`status`、`lockedAt`、`summarySnapshot` | 需要幂等；发布日结锁定事件 | `DIFFERENCE_UNCONFIRMED` |
| `POST /api/billing/settlements/{id}/recalculate` | 收费员、管理员 | `settlementId`、`reason`、`version` | `settlementId`、`status`、`differenceItems`、`recalculatedAt` | 需要幂等；仅未锁定可重算 | `SETTLEMENT_LOCKED`、`VERSION_CONFLICT` |
| `POST /api/billing/settlements/{id}/adjustments` | 管理员 | `sourceSettlementId`、`businessDate`、`adjustmentApplyMode`、`effectiveSettlementId` 可选、`adjustmentType`、`amount`、`direction`、`sourceRef`、`reason`、`evidenceRefs` | `adjustmentId`、`sourceSettlementId`、`businessDate`、`adjustmentApplyMode`、`effectiveSettlementId` 可选、`status=DRAFT`、`amount`、`direction`、`includedInSummary=false`、`targetSettlementStatus`、`nextAction` | 需要幂等；创建差异调整草稿，服务端校验锁定状态并返回目标日结计算结果 | `SETTLEMENT_VOIDED`、`ADJUSTMENT_DUPLICATED`、`ADJUSTMENT_MODE_INVALID` |
| `POST /api/billing/settlement-adjustments/{adjustmentId}/confirm` | 管理员 | `adjustmentId`、`confirmNote`、`operatorId`、`version` | `adjustmentId`、`status=CONFIRMED`、`sourceSettlementId`、`businessDate`、`adjustmentApplyMode`、`effectiveSettlementId` 可选、`includedInSummary`、`targetSettlementStatus`、`nextAction`、`confirmedAt` | 需要幂等；发布 `SettlementAdjustmentConfirmedEvent`；事件、日结详情和导出明细使用同一字段口径 | `ADJUSTMENT_INVALID`、`VERSION_CONFLICT` |
| `POST /api/billing/settlements/{id}/exports` | 收费员、管理员 | `settlementId`、`exportType`、`format`、`includeDetails`、`operatorId` | `exportRecordId`、`fileName`、`downloadUrl`、`checksum`、`exportedAt` | 需要幂等；创建 `SettlementExportRecord` 并发布 `SettlementExportedEvent` | `SETTLEMENT_NOT_READY`、`EXPORT_GENERATION_FAILED` |
| `GET /api/billing/settlement-exports/{exportRecordId}/download` | 收费员、管理员 | `exportRecordId` | 文件流或一次性下载地址、`checksum`、`expiresAt` | 不要求幂等；记录下载审计 | `EXPORT_NOT_FOUND`、`EXPORT_EXPIRED` |
| `POST /api/billing/settlements/{id}/void` | 管理员 | `settlementId`、`reason`、`operatorId` | `settlementId`、`status`、`voidedAt`、`replacementRequired` | 需要幂等；保留作废审计 | `SETTLEMENT_NOT_LOCKED`、`EXPORT_ALREADY_USED` |

#### `billing-service` 收费员工作台查询 API

| 接口 | 调用角色 | 筛选/请求最小字段 | 响应 data 最小结构 | 权限范围 | 日结锁定展示规则 |
|---|---|---|---|---|---|
| `GET /api/billing/charge-bills` | 收费员、管理员、患者 | `businessType`、`status`、`patientKeyword`、`visitCaseId`、`cashierId`、`dateRange`、`settlementStatus`、分页 | `items` 含 `chargeBillId`、`businessType`、`businessId`、`patientSnapshot`、`amounts`、`status`、`invoiceStatus`、`settlementId`、`createdAt` | 患者只看本人；收费员看本人或授权窗口；管理员看全部 | 已锁定日结的收费单标记 `settlementLocked=true`，禁止原期间重算入口 |
| `GET /api/billing/charge-bills/{id}` | 收费员、管理员、患者 | `includeItems`、`includePayments`、`includeRefunds`、`includeInvoice` | `chargeBill`、`items`、`paymentRecords`、`refundRecords`、`invoiceRefs`、`settlementRef`、`operationLogs` | 同上；服务间按 scope 读取 | 锁定后详情只读，跨日退款显示为新发生日调整 |
| `GET /api/billing/charge-bills/{id}/items` | 收费员、管理员、患者 | `itemType`、`refundableOnly` | `items` 含目录快照、数量、单价、金额、可退标志、来源业务 | 同收费单详情 | 已锁定费用明细不得编辑，只能显示调整项 |
| `GET /api/billing/payments` | 收费员、管理员 | `payMethod`、`status`、`cashierId`、`patientKeyword`、`dateRange`、`settlementId`、分页 | `items` 含 `paymentRecordId`、`chargeBillId`、`amount`、`payMethod`、`paidAt`、`cashierId`、`settlementStatus` | 收费员默认看本人支付；管理员可跨收费员 | 锁定支付记录展示锁定日结号，不允许作废或改金额 |
| `GET /api/billing/refunds` | 收费员、管理员、患者 | `businessType`、`status`、`cashierId`、`patientKeyword`、`dateRange`、`settlementDay`、分页 | `items` 含 `refundRecordId`、`chargeBillId`、`businessType`、`amount`、`status`、`reason`、`refundedAt`、`settlementDay` | 患者只看本人；收费员按授权窗口；管理员全量 | 原日结锁定后产生的退款按退款日展示，并关联原收费单 |
| `GET /api/billing/invoices` | 收费员、管理员、患者 | `invoiceNo`、`status`、`patientKeyword`、`dateRange`、`settlementId`、分页 | `items` 含 `invoiceId`、`invoiceNo`、`chargeBillId`、`amount`、`status`、`printCount`、`settlementLocked` | 患者只看本人发票 | 锁定后允许补打但不允许作废；补打挂发生日 |
| `GET /api/billing/invoices/{id}` | 收费员、管理员、患者 | `includePrintHistory` | `invoice`、`chargeBillSummary`、`printHistory`、`voidInfo`、`settlementRef` | 同发票列表 | 已锁定展示只读锁定信息和可补打动作 |
| `GET /api/billing/invoices/{id}/print-history` | 收费员、管理员 | `dateRange`、分页 | `items` 含 `printRecordId`、`printedAt`、`printerId`、`reason`、`settlementDay` | 收费员看授权发票，管理员全量 | 补打记录独立归属打印发生日 |
| `GET /api/billing/settlements` | 收费员、管理员 | `cashierId`、`status`、`dateRange`、`payMethod`、分页 | `items` 含 `settlementId`、`cashierId`、`dateRange`、`status`、`paymentSummary`、`refundSummary`、`differenceSummary`、`lockedAt` | 收费员看本人日结，管理员全量 | 锁定、作废、导出状态直接控制前端动作按钮 |
| `GET /api/billing/settlements/{id}` | 收费员、管理员 | `includeDetails`、`includeExports` | `settlement`、`paymentSummary`、`refundSummary`、`invoiceSummary`、`differenceItems`、`adjustments`、`exportRecords` | 同日结列表 | 锁定后重算按钮禁用，只允许导出、查看、按规则作废 |
| `GET /api/billing/settlements/{id}/details` | 收费员、管理员 | `detailType`、`businessType`、分页 | `items` 含支付、退款、发票、调整项明细和来源业务引用 | 同日结列表 | 明细只读；跨日退款以调整项或退款日明细呈现 |
| `GET /api/billing/settlements/{id}/exports` | 收费员、管理员 | `exportType`、分页 | `items` 含 `exportRecordId`、`fileName`、`exportedAt`、`operatorId`、`checksum` | 同日结列表 | 导出不改变日结事实，作废需保留已导出痕迹 |

### 运维与事件可靠性 API

运维 API 默认由独立 `ops-service` 聚合并经 `api-gateway` 暴露为 `/api/ops/events/...`。各业务服务只暴露内网 `/internal/ops/events/...` 只读和重放端点，`ops-service` 以 service token 和 `ops.event.read`、`ops.event.manage` scope 按 `sourceService`、`consumerService` 或配置的服务清单 fan-out 查询，再合并分页游标、脱敏 payload 和运维审计。`api-gateway` 将 `/api/ops/**` 固定路由到 `ops-service`，前端、联调人员和 `medical-record-service` 均只理解这一统一入口，不直接选择内部服务 URL。默认只允许管理员、联调运维角色或带 `ops.event.manage` scope 的服务 token 访问；跨服务聚合超时默认 3 秒，部分服务不可用时响应包含 `partial=true`、`unavailableServices` 和 `staleServices`，归档死信检查遇到影响当前 visit 的服务不可用时按 blocking 处理，只有明确配置为非事实源的通知类服务不可用才降级为 warning。payload 默认脱敏，只展示业务 id、摘要、traceId、错误摘要和允许查看的 `payloadView`。

| 接口 | 调用角色 | 筛选/请求最小字段 | 响应 data 最小结构 | 权限/幂等/副作用 | 关键错误 |
|---|---|---|---|---|---|
| `GET /api/ops/events/outbox` | 管理员、联调运维 | `sourceService`、`eventType`、`businessId`、`visitCaseId`、`status`、`subscriberService`、`handlerName`、`dateRange`、分页 | `items` 含 `eventId`、`eventType`、`sourceService`、`businessId`、`visitCaseId`、`status`、`retryCount`、`lastError`、`payloadView`、`createdAt`、`updatedAt`、`deliveries`；`deliveries` 含订阅方、handler、投递状态、重试次数和失败原因 | 只读；payload 按角色脱敏；HTTP poller 模式必须展示 handler 级投递明细 | `OPS_FORBIDDEN` |
| `GET /api/ops/events/inbox` | 管理员、联调运维 | `consumerService`、`handlerName`、`eventType`、`businessId`、`visitCaseId`、`status`、分页 | `items` 含 `eventId`、`eventType`、`sourceService`、`handlerName`、`businessId`、`visitCaseId`、`status`、`retryCount`、`lastError`、`payloadView`、`processedAt` | 只读；用于定位消费失败和旧版本跳过 | `OPS_FORBIDDEN` |
| `GET /api/ops/events/dead-letters` | 管理员、联调运维 | `service`、`eventType`、`businessId`、`visitCaseId`、`handlerName`、`dateRange`、分页 | `items` 含 `eventId`、`eventType`、`sourceService`、`handlerName`、`businessId`、`visitCaseId`、`status=DEAD_LETTERED`、`retryCount`、`lastError`、`payloadView`、`operationAudit` | 只读；归档检查可按 visitCaseId 查询是否存在 blocking 死信 | `OPS_FORBIDDEN` |
| `POST /api/ops/events/{eventId}/replay` | 管理员、联调运维 | `sourceService`、`targetHandler` 可选、`reason`、`operatorId` | `eventId`、`replayTaskId`、`status`、`retryCount`、`operationAudit` | 需要幂等；保留原 `eventId` 和业务幂等键，不生成新业务事实；写运维审计 | `EVENT_NOT_REPLAYABLE`、`HANDLER_NOT_FOUND` |
| `POST /api/ops/events/{eventId}/skip` | 管理员 | `sourceService`、`handlerName`、`reason`、`operatorId`、`riskAccepted`、`archiveImpact=NON_BLOCKING/BLOCKING_ACCEPTED` | `eventId`、`inboxStatus`、`manualSkip=true`、`skipReason`、`archiveImpact`、`skippedBy`、`skippedAt`、`operationAudit` | 需要幂等；只能跳过可人工确认不影响事实的事件；跳过写入 `inbox_event` 或运维审计的可编码字段，`archiveImpact=NON_BLOCKING` 才直接解除归档 blocking，`BLOCKING_ACCEPTED` 只能在归档快照中保留风险接受说明后解除 | `EVENT_NOT_SKIPPABLE`、`RISK_CONFIRM_REQUIRED` |

### AI 流式、Prompt 与 RAG API

流式读取类接口统一使用 `streamAccessToken` 做会话所有权授权，普通业务 JWT 只能用于调用创建、取消、重新授权和业务服务代理接口，不能替代读取 token 访问 SSE、片段补拉、状态和 final。浏览器 EventSource 使用 query 参数 `streamAccessToken`；支持自定义 header 的客户端可使用 `Authorization: Bearer {streamAccessToken}`。如果同时携带业务 JWT 和 `streamAccessToken`，读取授权以 `streamAccessToken` 为准，业务 JWT 只用于网关审计和基础登录态辅助；token 过期返回 `STREAM_TOKEN_EXPIRED`。前端恢复时统一调用 `POST /api/ai/stream-sessions/{id}/read-token`，由 `ai-service` 使用业务 JWT、session 绑定的业务对象和授权快照重新校验后签发短期读取 token；不能直接重建业务对象。业务详情接口可以返回 `aiStreamSessionId`、`streamStatusUrl` 和 `finalResultUrl` 作为恢复锚点，但不再被要求隐式续签 token。服务间读取使用 service token 和 `ai.stream.read` scope，可不携带前端 `streamAccessToken`。

| 接口 | 调用角色 | 请求/查询最小字段 | 响应 data 最小结构 | 幂等/事件副作用 | 关键错误 |
|---|---|---|---|---|---|
| `POST /api/ai/stream-sessions` | 患者、医生、医技、管理员、服务间 | `scene`、`businessObjectType`、`businessObjectId`、`inputRef` 或 `inlineInput`、`streamMode`、`ragEnabled`、`promptVersion`、`clientRequestId`、业务服务传入的授权快照 | `sessionId`、`aiRecordId`、`sseUrl=/api/ai/stream-sessions/{id}/events`、`streamAccessToken`、`status`、`expiresAt`、`supportedEvents` | 需要幂等；创建 `AiInteractionRecord` 和 `AiStreamSession`；`streamAccessToken` 绑定 session、owner、scene、业务对象、过期时间和只读 scope | `SCENE_NOT_ALLOWED`、`PROMPT_DISABLED`、`AI_CONFIG_INVALID`、`STREAM_AUTH_CONTEXT_REQUIRED` |
| `POST /api/ai/scenes/{scene}/invoke` | 服务间、管理员测试、受控业务前端 | `scene`、`businessObjectType`、`businessObjectId`、`inputRef` 或 `inlineInput`、`ragEnabled`、`promptVersion`、`modelConfigCode` 可选、`clientRequestId`、`callerScope` | `aiRecordId`、`scene`、`parsedResult`、`rawTextRef`、`ragRefs`、`degraded`、`riskLevel`、`parseStatus`、`promptVersion`、`modelConfigSnapshot`、`durationMs` | 需要幂等；非流式统一入口；只创建 AI 记录和建议/草稿，不推进业务正式状态 | `SCENE_NOT_ALLOWED`、`BUSINESS_OBJECT_FORBIDDEN`、`PROMPT_DISABLED`、`AI_DEGRADED`、`PARSE_FAILED` |
| `POST /api/ai/stream-sessions/{id}/read-token` | 会话所有者、管理员、服务间 | 业务 JWT 或 service token、`businessObjectType`、`businessObjectId`、`scene` 可选、`reason=RECONNECT/DETAIL_RECOVERY/TOKEN_EXPIRED`、`lastKnownSequence` 可选 | `sessionId`、`aiRecordId`、`streamAccessToken`、`expiresAt`、`readScope`、`sseUrl=/api/ai/stream-sessions/{id}/events`、`streamStatusUrl=/api/ai/stream-sessions/{id}`、`fragmentsUrl`、`finalResultUrl`、`lastSequence`、`status` | 需要幂等窗口；普通用户必须先通过业务 JWT 认证，再由 `ai-service` 校验 session 绑定的 owner、scene、业务对象和授权快照；患者只能续签本人会话，医生/医技按业务授权快照续签，管理员按审计权限续签；service token 需 `ai.stream.read-token` scope；只签发读取 token，不创建新会话、不推进业务状态 | `SESSION_NOT_FOUND`、`SESSION_FORBIDDEN`、`STREAM_SESSION_EXPIRED`、`BUSINESS_OBJECT_FORBIDDEN`、`STREAM_READ_TOKEN_DENIED` |
| `GET /api/ai/stream-sessions/{id}/events` | 会话所有者、服务间 | `streamAccessToken` query 或 Authorization header、`Last-Event-ID` header 或 `fromSequence`、`timeout` | SSE 事件：`id=sequence`、`event`、`data` 含 `sessionId`、`sequence`、`eventType`、`delta`、`ragRefs`、`partialJson`、`finalRef`、`error` | 不要求幂等；连接不中断会话事实；`streamAccessToken` 为前端读取必需授权，普通业务 JWT 不替代；`ai-service` 或网关校验 token 的 session、owner、scene、业务对象和只读 scope | `SESSION_NOT_FOUND`、`SESSION_FORBIDDEN`、`STREAM_TOKEN_INVALID`、`STREAM_TOKEN_EXPIRED` |
| `POST /api/ai/stream-sessions/{id}/cancel` | 会话所有者、服务间 | `reason`、`lastReceivedSequence` | `sessionId`、`status`、`cancelRequestedAt`、`finalSequence` | 需要幂等；终态为 `CANCELLED` 或保持已完成终态 | `SESSION_TERMINAL` |
| `GET /api/ai/stream-sessions/{id}` | 会话所有者、服务间 | `streamAccessToken` query/header；服务间可用 service token | `sessionId`、`aiRecordId`、`scene`、`status`、`lastSequence`、`finalAvailable`、`error`、`degraded`、`expiresAt` | 不要求幂等；读取授权规则与 SSE 一致 | `SESSION_NOT_FOUND`、`STREAM_TOKEN_INVALID`、`STREAM_TOKEN_EXPIRED` |
| `GET /api/ai/stream-sessions/{id}/fragments` | 会话所有者、服务间 | `streamAccessToken` query/header、`fromSequence`、`toSequence`、`includePayload` | `sessionId`、`fragments`、`nextSequence`、`hasMore`、`terminalStatus` | 不要求幂等；用于断线补拉；读取授权规则与 SSE 一致 | `SEQUENCE_RANGE_INVALID`、`STREAM_TOKEN_INVALID`、`STREAM_TOKEN_EXPIRED` |
| `GET /api/ai/stream-sessions/{id}/final-result` | 会话所有者、服务间 | `streamAccessToken` query/header、`includeRaw`、`includeParsed` | `sessionId`、`status`、`aiRecordId`、`finalText`、`parsedResult`、`ragRefs`、`degraded`、`error` | 不要求幂等；仅终态可返回完整结果；读取授权规则与 SSE 一致 | `FINAL_NOT_READY`、`STREAM_TOKEN_INVALID`、`STREAM_TOKEN_EXPIRED` |
| `GET /api/ai/records` | 患者、医生、医技、管理员、服务间 | `scene`、`businessObjectType`、`businessObjectId`、`riskLevel`、`degraded`、`parseStatus`、`dateRange`、分页 | `items` 含 `aiRecordId`、`scene`、`businessObjectType`、`businessObjectId`、`promptVersion`、`riskLevel`、`degraded`、`parseStatus`、`aiStreamSessionId`、`finalRef`、`createdAt` | 不要求幂等；用于审计、病案 warning、场景消费者反查 | `FORBIDDEN` |
| `GET /api/ai/records/{aiRecordId}` | 患者、医生、医技、管理员、服务间 | `includeRaw`、`includeRagRefs`、`includePromptSnapshot`、`includeModelSnapshot` | `aiRecordId`、`scene`、`businessObjectType`、`businessObjectId`、`requestSummary`、`responseSummary`、`promptVersion`、`modelConfigSnapshot`、`ragRefs`、`parseStatus`、`riskLevel`、`degraded`、`aiStreamSessionId`、`finalRef`、`humanConfirmationStatus`、`rawTextRef` 脱敏、`durationMs`、`errorSummary` | 不要求幂等；患者默认不返回 raw；服务间读取用于处方审核、影像分析、排班草案、病历草稿和归档快照 | `AI_RECORD_NOT_FOUND`、`AI_RECORD_FORBIDDEN` |
| `POST /api/ai/prompt-templates` | 管理员 | `scene`、`name`、`variables`、`outputSchema`、`safetyRules`、`content` | `templateId`、`status`、`draftVersion` | 需要幂等 | `SCENE_INVALID`、`VARIABLE_INVALID` |
| `GET /api/ai/prompt-templates` | 管理员、服务间只读 | `scene`、`status`、`keyword`、`activeOnly`、分页 | `items` 含 `templateId`、`scene`、`name`、`status`、`activeVersion`、`latestVersion`、`owner`、`updatedAt`、`versionNote` | 不要求幂等；服务间只读当前启用模板摘要 | `FORBIDDEN` |
| `PATCH /api/ai/prompt-templates/{id}` | 管理员 | `name`、`variables`、`outputSchema`、`safetyRules`、`content`、`editNote`、`baseVersion` | `templateId`、`draftVersion`、`status=DRAFT`、`updatedAt` | 需要幂等；已发布版本不原地覆盖，生成新草稿版本 | `PROMPT_TEMPLATE_NOT_FOUND`、`VERSION_CONFLICT` |
| `GET /api/ai/prompt-templates/{id}/versions` | 管理员、服务间只读 | `status`、`page`、`size` | `items` 含 `version`、`status`、`publishNote`、`validationReportRef`、`publishedBy`、`publishedAt`、`disabledAt`、`rollbackFrom` | 不要求幂等；用于版本说明和审计 | `PROMPT_TEMPLATE_NOT_FOUND` |
| `POST /api/ai/prompt-templates/{id}/publish` | 管理员 | `templateId`、`version`、`validationSampleIds`、`publishNote` | `templateId`、`publishedVersion`、`status`、`validationReport` | 需要幂等；发布 `PromptTemplatePublishedEvent` | `VALIDATION_FAILED`、`VERSION_CONFLICT` |
| `POST /api/ai/prompt-templates/{id}/rollback` | 管理员 | `targetVersion`、`reason` | `templateId`、`activeVersion`、`status`、`rollbackFrom` | 需要幂等 | `TARGET_VERSION_INVALID` |
| `POST /api/ai/prompt-templates/{id}/disable` | 管理员 | `version` 可选、`reason`、`replacementTemplateId` 可选 | `templateId`、`disabledVersion`、`status`、`affectedScenes` | 需要幂等；禁用当前默认版本时场景必须有替代版本或进入不可用状态 | `PROMPT_IN_USE_NO_REPLACEMENT`、`PROMPT_TEMPLATE_NOT_FOUND` |
| `POST /api/ai/knowledge-documents/import` | 管理员 | `knowledgeBaseCode`、`documentName`、`sourceType`、`contentRef`、`tags` | `documentId`、`status`、`embeddingJobId` | 需要幂等；创建文档处理任务 | `UNSUPPORTED_SOURCE` |
| `GET /api/ai/knowledge-documents` | 管理员、医生只读 | `knowledgeBaseCode`、`status`、`tag`、`keyword`、分页 | `items` 含 `documentId`、`knowledgeBaseCode`、`documentName`、`status`、`chunkCount`、`activeIndexId`、`version`、`updatedAt` | 不要求幂等；医生只能读启用知识库摘要 | `FORBIDDEN` |
| `GET /api/ai/knowledge-documents/{id}` | 管理员、医生只读 | `includeJobs`、`includeIndexes` | `documentId`、`knowledgeBaseCode`、`documentName`、`sourceType`、`status`、`tags`、`chunkCount`、`embeddingJobRefs`、`indexRefs`、`disabledReason`、`version` | 不要求幂等 | `KNOWLEDGE_DOCUMENT_NOT_FOUND`、`FORBIDDEN` |
| `GET /api/ai/knowledge-documents/{id}/chunks` | 管理员、医生只读 | `keyword`、`minScore`、分页 | `items` 含 `chunkId`、`documentId`、`chunkNo`、`snippet`、`metadata`、`embeddingStatus`、`indexStatus` | 不要求幂等；医生只看可引用摘要，不返回敏感全文 | `KNOWLEDGE_DOCUMENT_NOT_FOUND` |
| `POST /api/ai/knowledge-documents/{id}/disable` | 管理员 | `reason`、`disableIndexes`、`replacementDocumentId` 可选 | `documentId`、`status=DISABLED`、`disabledIndexIds`、`affectedScenes` | 需要幂等；禁用后 RAG 不再检索对应 chunk，历史 AI 记录保留引用快照 | `DOCUMENT_IN_USE_WARNING`、`KNOWLEDGE_DOCUMENT_NOT_FOUND` |
| `GET /api/ai/embedding-jobs/{id}` | 管理员 | 无 | `embeddingJobId`、`status`、`documentId`、`chunkCount`、`embeddedCount`、`failedReason`、`retryable` | 不要求幂等 | `JOB_NOT_FOUND` |
| `POST /api/ai/embedding-jobs/{id}/retry` | 管理员 | `retryReason` | `embeddingJobId`、`status`、`retryCount` | 需要幂等；重置失败步骤 | `JOB_NOT_RETRYABLE` |
| `GET /api/ai/vector-indexes` | 管理员、服务间只读 | `knowledgeBaseCode`、`status`、`modelCode`、`enabled`、分页 | `items` 含 `indexId`、`knowledgeBaseCode`、`version`、`status`、`embeddingModel`、`dimension`、`chunkCount`、`enabled`、`builtAt` | 不要求幂等；服务间用于确认 RAG 可用性 | `FORBIDDEN` |
| `POST /api/ai/vector-indexes/{id}/enable` | 管理员 | `enabled`、`reason` | `indexId`、`status`、`activeVersion` | 需要幂等；发布 `KnowledgeIndexReadyEvent` | `INDEX_NOT_READY` |
| `POST /api/ai/rag/retrieval-test` | 管理员、医生 | `scene`、`query`、`knowledgeBaseCode`、`topK`、`filters` | `queryId`、`chunks` 含 `chunkId`、`score`、`source`、`snippet` | 不要求幂等；记录测试审计 | `INDEX_DISABLED` |

SSE 规则：`sequence` 从 1 递增，SSE `id` 等于 sequence；客户端断线重连时优先传 `Last-Event-ID`，服务端从下一 sequence 继续发送。`final`、`error`、`cancelled` 后必须发送 `done`。完成终态为 `COMPLETED` 或 `DEGRADED_COMPLETED`；取消终态为 `CANCELLED`；错误终态为 `FAILED`。取消接口幂等，若会话已经完成则返回当前终态，不回滚最终结果。

`/api/ai/scenes/{scene}/invoke` 是非流式场景的统一最小契约。业务服务通过 Feign 调用时必须携带 service scope，例如 `ai.scene.invoke` 和具体场景 scope；普通前端默认不直接调用，只有管理端测试或明确受控的业务页面可经网关访问。`scene` 必须映射到 `AiScene` 枚举，`businessObjectType` 必须与场景矩阵匹配，`inputRef` 优先引用业务服务已授权的输入快照，`inlineInput` 只用于测试或简单场景。返回的 `parsedResult` 可被业务服务保存为建议、草稿、AI 审核或分析记录；正式诊断、医嘱、处方、病历、结果、排班应用仍由业务确认接口完成。

### 通知 API

| 接口 | 调用角色 | 请求/查询最小字段 | 响应 data 最小结构 | 幂等/事件副作用 | 关键错误 |
|---|---|---|---|---|---|
| `GET /api/notifications` | 登录用户 | `cursor`、`size`、`type`、`readStatus`、`riskLevel` | `items` 含 `notificationId`、`title`、`type`、`content`、`jumpRef`、`read`、`createdAt`，以及 `nextCursor`、`hasMore` | 不要求幂等；按当前用户过滤 | `CURSOR_INVALID` |
| `GET /api/notifications/pull` | 登录用户 | `afterEventId` 或 `afterCursor`、`limit` | `items`、`nextCursor`、`serverTime`、`missedCount` | 不要求幂等；用于 WebSocket 断线补拉 | `CURSOR_EXPIRED` |
| `POST /api/notifications/{id}/read` | 登录用户 | `notificationId` | `notificationId`、`read`、`readAt` | 幂等；重复已读返回既有结果 | `NOTIFICATION_FORBIDDEN` |
| `POST /api/notifications/read-batch` | 登录用户 | `notificationIds` 或 `beforeCursor`、`type` | `readCount`、`ignoredIds`、`latestUnreadCount` | 幂等；批量更新当前用户 delivery | `BATCH_TOO_LARGE` |
| `GET /api/notifications/unread-count` | 登录用户 | `type`、`riskLevel` | `totalUnread`、`byType`、`byRiskLevel` | 不要求幂等 | `FORBIDDEN` |

目标用户/角色广播规则：业务事件可指定 targetUsers、targetRoles、departmentId 或 visitCaseId。`notification-service` 在落表时展开为用户维度 `NotificationDelivery`，角色广播只发给当时拥有该角色且未被停用的账号。已读状态只影响当前用户 delivery，不影响同一角色下其他用户。

### AI 排班 API

| 接口 | 调用角色 | 请求/查询最小字段 | 响应 data 最小结构 | 幂等/事件副作用 | 关键错误 |
|---|---|---|---|---|---|
| `POST /api/catalog/schedule-suggestions` | 管理员 | `departmentId`、`dateRange`、`doctorIds`、`rules`、`historyRange`、`aiMode`、`streamMode`、`clientRequestId` | 流式返回 `draftId`、`status`、`generationStatus=GENERATING`、`aiRecordId`、`aiStreamSessionId`、`sseUrl=/api/ai/stream-sessions/{aiStreamSessionId}/events`、`streamAccessToken`、`draftVersion`、`readonly=false`、`availableActions`；非流式返回 `draftId`、`status`、`generationStatus=COMPLETED/DEGRADED_EDITABLE/GENERATE_FAILED_EDITABLE`、`aiRecordId`、`aiStreamSessionId=null`、`draftVersion`、`itemCount`、`conflictSummary`、`readonly`、`availableActions` | 需要幂等；流式模式创建草案和 AI 流式会话后立即返回，前端直接连接 `sseUrl`；非流式模式等待 final 解析完成或失败后返回；刷新恢复走详情接口 | `DEPARTMENT_DISABLED`、`AI_DEGRADED`、`AI_STREAM_CREATE_FAILED`、`SCHEDULE_DRAFT_CREATE_FAILED` |
| `GET /api/catalog/schedule-suggestions` | 管理员 | `departmentId`、`dateRange`、`status`、`createdBy`、分页 | `items` 含 `draftId`、`departmentId`、`dateRange`、`status`、`aiRecordId`、`aiStreamSessionId`、`draftVersion`、`conflictSummary`、`appliedScheduleIds`、`failedReason`、`updatedAt` | 不要求幂等；管理端刷新和稍后继续编辑入口 | `FORBIDDEN` |
| `GET /api/catalog/schedule-suggestions/{draftId}` | 管理员 | `includeItems`、`includeAiProgress`、`includeApplyResult` | `draftId`、`status`、`generationStatus`、`aiRecordId`、`aiStreamSessionId`、`draftVersion`、`conflictSummary`、`adoptableCount`、`appliedScheduleIds`、`failedReason`、`adminRemark`、`readonly`、`availableActions` | 不要求幂等；流式中断后按该 DTO 恢复进度和最终结果 | `SCHEDULE_DRAFT_NOT_FOUND` |
| `GET /api/catalog/schedule-suggestions/{draftId}/items` | 管理员 | `status`、`conflictOnly`、`adoptableOnly`、分页 | `items` 含 `itemId`、`suggestedDate`、`slot`、`doctorSnapshot`、`departmentSnapshot`、`quota`、`fee`、`basis`、`conflicts`、`adoptStatus`、`manualModified`、`appliedScheduleId`、`failedReason`、`version` | 不要求幂等；用于部分采纳和人工编辑恢复 | `SCHEDULE_DRAFT_NOT_FOUND` |
| `PATCH /api/catalog/schedule-suggestions/{draftId}/items/{itemId}` | 管理员 | `doctorId`、`date`、`slot`、`quota`、`action`、`version` | `itemId`、`status`、`conflicts`、`modified` | 需要幂等；更新草案项 | `VERSION_CONFLICT` |
| `POST /api/catalog/schedule-suggestions/{draftId}/validate` | 管理员 | `draftVersion` | `draftId`、`status`、`conflictSummary`、`items` | 不要求幂等；重新校验冲突 | `DRAFT_NOT_READY` |
| `POST /api/catalog/schedule-suggestions/{draftId}/apply` | 管理员 | `applyMode`、`itemIds`、`confirmConflicts`、`version` | `draftId`、`appliedCount`、`failedItems`、`scheduleIds`、`status` | 需要幂等；写入正式排班并发布 `ScheduleSuggestionAppliedEvent` | `CONFLICT_UNCONFIRMED`、`VERSION_CONFLICT` |
| `POST /api/catalog/schedule-suggestions/{draftId}/cancel` | 管理员 | `reason`、`version` | `draftId`、`status=CANCELLED`、`cancelledAt`、`readonly=true` | 需要幂等；若存在流式会话则调用 `ai-service` 取消；不删除草案审计 | `DRAFT_ALREADY_APPLIED`、`VERSION_CONFLICT` |

## 核心状态机

### 唯一状态枚举表

| 对象 | 唯一状态字段 | 枚举值 | 归档/前端筛选口径 |
|---|---|---|---|
| `Registration` | `Registration.status` | `CREATED`、`WAIT_PAY_BILL_PENDING`、`WAIT_PAY`、`PAID`、`QUEUED`、`CANCEL_REQUESTED`、`REFUNDING`、`REFUND_FAILED`、`MANUAL_REVIEW_REQUIRED`、`CANCELLED`、`VISITING`、`COMPLETED` | 完整就诊归档要求 `Registration.status=COMPLETED` 且 `QueueTicket.status=FINISHED`；未形成 visit 的 `CANCELLED` 只作为挂号历史，不生成完整病案；`REFUNDING/REFUND_FAILED/MANUAL_REVIEW_REQUIRED` 均不是取消终态，需要退款成功、重试或人工闭合后才能转为 `CANCELLED` 或恢复原状态 |
| `QueueTicket` | `QueueTicket.status` | `WAITING`、`CALLED`、`PASSED`、`RECALLED`、`IN_VISIT`、`FINISHED`、`CANCELLED` | `FINISHED` 表示候诊流程闭合；`WAITING/QUEUED` 不能作为可归档完成态 |
| `Prescription` | `Prescription.status` | `DRAFT`、`CONFIRMED`、`WAIT_PAY`、`PAID`、`DISPENSING`、`DISPENSED`、`WITHDRAWN`、`REFUNDING`、`REFUNDED` | `DRAFT` 覆盖保存草稿、待 AI 审核和已审核待确认；AI 审核完成度只看 `PrescriptionAiReviewRecord.reviewStatus` 与当前审核记录引用；`WITHDRAWN`、`REFUNDED`、`DISPENSED` 是处方主流程闭合态；已发药退药不回滚 `DISPENSED` |
| `PrescriptionAiReviewRecord` | `reviewStatus` | `GENERATING`、`READY_FOR_CONFIRM`、`PARSE_FAILED_REVIEWABLE`、`FAILED_RETRYABLE`、`CANCELLED`、`SUPERSEDED`、`CONFIRMED_BOUND` | `READY_FOR_CONFIRM` 且处方版本匹配才可被确认接口直接接受；`PARSE_FAILED_REVIEWABLE` 只能在人工旁路配置开启且填写说明时确认，P0 默认不启用；处方明细版本变化会把旧未确认审核置为 `SUPERSEDED`；确认成功后绑定为 `CONFIRMED_BOUND` |
| `PrescriptionAiReviewRecord` | `parseStatus` | `PENDING`、`PARSED`、`DEGRADED_COMPLETED`、`PARSE_FAILED_REVIEWABLE` | `parseStatus` 是独立解析结果字段，不替代 `reviewStatus`；流式生成中为 `PENDING`，模型降级但可结构化时为 `DEGRADED_COMPLETED`，解析失败但可人工查看时为 `PARSE_FAILED_REVIEWABLE` |
| `DiagnosisSuggestion` | `suggestionStatus` | `GENERATING`、`READY_FOR_REVIEW`、`PARSE_FAILED_REVIEWABLE`、`FAILED_RETRYABLE`、`CANCELLED`、`SUPERSEDED`、`ADOPTED`、`MODIFIED_ADOPTED`、`REJECTED` | AI 诊断建议只作为医生确认诊断的输入；`ADOPTED/MODIFIED_ADOPTED/REJECTED` 是建议资源终态，不等同于正式诊断状态；重新生成建议或初诊版本变化会把旧未处理建议置为 `SUPERSEDED` |
| `OrderSuggestion` | `suggestionStatus` | `GENERATING`、`READY_FOR_REVIEW`、`PARSE_FAILED_REVIEWABLE`、`FAILED_RETRYABLE`、`CANCELLED`、`SUPERSEDED`、`ADOPTED`、`MODIFIED_ADOPTED`、`REJECTED` | AI 医嘱建议只作为订单草稿创建输入；正式医嘱仍由 `ExaminationOrder/LabTestOrder/TreatmentOrder` 状态表达；采纳建议不发布跨服务医嘱确认事件，只有订单确认接口才发布 `MedicalOrderConfirmedEvent` |
| `ImageAiAnalysisRecord` | `reviewStatus` | `GENERATING`、`READY_FOR_REVIEW`、`PARSE_FAILED_REVIEWABLE`、`DEGRADED_READY_FOR_REVIEW`、`ADOPTED`、`MODIFIED_ADOPTED`、`REJECTED`、`SUPERSEDED` | `READY_FOR_REVIEW/DEGRADED_READY_FOR_REVIEW/PARSE_FAILED_REVIEWABLE` 可进入复核；`ADOPTED/MODIFIED_ADOPTED/REJECTED` 是复核终态；重新分析或影像版本变化会把旧未复核记录置为 `SUPERSEDED` |
| `ImageAiAnalysisRecord` | `overlayStatus` | `PENDING_FINAL`、`READY`、`PARSE_FAILED`、`ADJUSTED`、`NOT_AVAILABLE` | `overlayStatus` 只表达叠加层可展示性；`PARSE_FAILED` 不阻止人工复核，但禁止直接 `ADOPT`，只能 `MODIFY` 或 `REJECT`；`ADJUSTED` 表示复核时保存了人工 overlay 调整 |
| `DispenseRecord` | `DispenseRecord.status` | `PENDING`、`PREPARING`、`READY`、`DISPENSED`、`CANCELLED` | `CANCELLED` 只表示未发药退款取消；已发药后保持 `DISPENSED` |
| `DispenseRecord` | `dispenseReturnStatus` | `NONE`、`RETURN_REQUESTED`、`PARTIAL_RETURNED`、`RETURNED`、`RETURN_CANCELLED` | `RETURN_CANCELLED` 是退药申请取消终态，不使用 `CANCELLED` 混写退药子状态 |
| `PharmacyReturnRecord` | `PharmacyReturnRecord.status` | `REQUESTED`、`CONFIRMED`、`REFUNDING`、`COMPLETED`、`CANCELLED`、`REJECTED` | 退药记录自身可为 `CANCELLED`，映射到发药子状态 `RETURN_CANCELLED` |
| `MedicalRecordDraft` | `MedicalRecordDraft.status` | `AI_GENERATING`、`AI_DRAFT`、`EDITING`、`READY_FOR_CONFIRM`、`ABANDONED` | 草稿只用于 AI 生成、医生编辑和确认前恢复；不能满足归档；`READY_FOR_CONFIRM` 只能作为正式病历保存的输入；AI 降级或解析失败通过 `degraded`、`parseStatus` 和 `rawFinalRef` 表达，不新增 `DEGRADED_EDITABLE` 草稿状态 |
| `MedicalRecord` | `MedicalRecord.status` | `CONFIRMED`、`ARCHIVED_READONLY`、`SUPPLEMENTED`、`VOIDED` | 归档检查只接受存在 `MedicalRecord.status=CONFIRMED` 的正式病历；归档动作成功后正式病历转为 `ARCHIVED_READONLY`；归档后补充使展示态可为 `SUPPLEMENTED`，不覆盖原确认正文；`VOIDED` 不能满足归档 |
| `ScheduleSuggestionDraft` | `generationStatus` | `NOT_STARTED`、`GENERATING`、`COMPLETED`、`GENERATE_FAILED_EDITABLE`、`DEGRADED_EDITABLE`、`CANCELLED` | 只表达 AI 生成结果；`GENERATE_FAILED_EDITABLE/DEGRADED_EDITABLE` 均允许人工编辑，`CANCELLED` 终止生成并进入只读 |
| `ScheduleSuggestionDraft` | `draftStatus` | `EDITABLE`、`VALIDATING`、`READY_TO_APPLY`、`READONLY`、`CANCELLED` | 表达草案编辑生命周期；`READONLY` 由取消、应用完成、部分应用或管理员锁定触发，不等同于 AI 生成成功 |
| `ScheduleSuggestionDraft` | `applyStatus` | `NOT_APPLIED`、`APPLYING`、`APPLIED`、`PARTIALLY_APPLIED`、`APPLY_FAILED` | 表达正式排班写入结果；`APPLIED/PARTIALLY_APPLIED` 后草案不可再直接编辑，只能复制为新草案 |
| `ScheduleSuggestionItem` | `itemStatus` | `SUGGESTED`、`MANUAL_ADDED`、`MODIFIED`、`IGNORED`、`CONFLICTED`、`APPLIED`、`APPLY_FAILED` | 明细项独立表达采纳和应用结果；草案 `PARTIALLY_APPLIED` 时未应用项保持 `IGNORED/CONFLICTED/APPLY_FAILED` 的只读快照 |
| `CaseArchive` | `CaseArchive.status` | `OPEN`、`CHECKING`、`BLOCKED`、`READY`、`ARCHIVED`、`SUPPLEMENTED` | `READY` 才允许归档动作，`ARCHIVED/SUPPLEMENTED` 是病案终态 |

### 跨服务事实源状态表

| 对象 | 状态 | 允许动作 | 前置条件 | 写入服务 | 发布事件 | 消费方反应 | 幂等键 | 补偿动作 | 终态 |
|---|---|---|---|---|---|---|---|---|---|
| `Registration` | `CREATED`、`WAIT_PAY_BILL_PENDING`、`WAIT_PAY`、`PAID`、`QUEUED`、`CANCEL_REQUESTED`、`REFUNDING`、`REFUND_FAILED`、`MANUAL_REVIEW_REQUIRED`、`CANCELLED`、`VISITING`、`COMPLETED` | 创建、同步建费用、支付确认、未支付退号、已支付退款退号、退款驳回恢复、退款失败重试、已接诊人工处理、人工处理闭合、接诊、完成 | 排班可用、患者有效、未重复活跃挂号 | `registration-service` | `RegistrationCreatedEvent`、`RegistrationPaidEvent`、`RegistrationCancelledEvent`、`QueueChangedEvent` | `patient-service` 绑定预问诊；`outpatient-service` 建 visit 或感知取消；`notification-service` 推送；`billing-service` 不消费 `RegistrationCreatedEvent` 建挂号费用，也不消费 `RegistrationCancelledEvent` 取消收费单；未支付收费单取消只接受同步命令 | `registration:{scheduleId}:{patientId}:{slot}`、`registrationCancel:{registrationId}:{chargeBillId}:{reasonCode}`、`registrationManualReview:{registrationId}:{reviewId}:{version}` | 挂号费用创建失败进入待补偿；未支付退号先同步取消未支付收费单，成功后取消挂号，失败保持 `WAIT_PAY` 并记录可重试取消状态；已支付退号等待 `RefundSucceededEvent(REGISTRATION)` 后取消挂号和候诊；退款驳回恢复原状态，退款失败可重试；已接诊进入人工处理，可闭合到 `CANCELLED/PAID/QUEUED/VISITING/COMPLETED` | `CANCELLED`、`COMPLETED` |
| `QueueTicket` | `WAITING`、`CALLED`、`PASSED`、`RECALLED`、`IN_VISIT`、`FINISHED`、`CANCELLED` | 叫号、过号、重叫、接诊、结束 | 挂号已支付、医生匹配 | `registration-service` | `QueueChangedEvent` | 前端刷新队列；通知服务推送 | `queue:{ticketId}:{action}` | 误叫号可重叫或过号；退号取消候诊 | `FINISHED`、`CANCELLED` |
| `ExaminationOrder` | `DRAFT`、`CONFIRMED`、`WAIT_PAY`、`PAID`、`TASK_CREATED`、`RESULT_COMPLETED`、`CANCELLED`、`REFUNDING`、`REFUNDED` | 草稿保存、确认、支付、任务创建、结果完成、取消、退款 | 诊断/初诊存在、项目启用 | `outpatient-service` | `MedicalOrderConfirmedEvent`、`LocalOrderReadModelUpdatedEvent` | `billing-service` 建费用；`medical-tech-service` 建任务；病案读模型刷新 | `order:{orderId}:{action}` | 未执行可退费取消；已完成只能更正或人工退款 | `RESULT_COMPLETED`、`CANCELLED`、`REFUNDED` |
| `LabTestOrder` | `DRAFT`、`CONFIRMED`、`WAIT_PAY`、`PAID`、`TASK_CREATED`、`RESULT_COMPLETED`、`CANCELLED`、`REFUNDING`、`REFUNDED` | 与检查订单一致 | 与检查订单一致 | `outpatient-service` | `MedicalOrderConfirmedEvent` | 与检查订单一致 | `order:{orderId}:{action}` | 与检查订单一致 | `RESULT_COMPLETED`、`CANCELLED`、`REFUNDED` |
| `TreatmentOrder` | `DRAFT`、`CONFIRMED`、`WAIT_PAY`、`PAID`、`TASK_CREATING`、`TASK_CREATED`、`EXECUTING`、`EXECUTED`、`CANCEL_REQUESTED`、`CANCELLED`、`REFUNDING`、`REFUNDED`、`MANUAL_REVIEW_REQUIRED`；子状态 `manualReviewStatus=NONE/PENDING/RESOLVED_ALLOW_ARCHIVE/RESOLVED_BLOCKING/RESOLVED_WARNING` | 草稿保存、确认、支付读模型更新、任务创建、执行中、执行完成、取消、退款、人工处理 | 初诊存在、处置项目启用、费用已支付或退款事实明确 | `outpatient-service` | `MedicalOrderConfirmedEvent`、`LocalTreatmentOrderReadModelUpdatedEvent` | `billing-service` 建费用；`treatment-service` 建任务；病案读模型刷新；`TreatmentManualReviewResolvedEvent` 消费后更新 `manualReviewStatus`、`manualReviewRef`、`refundRef` 和 `caseArchiveBlockingLevel` | `treatmentOrder:{orderId}:{action}` | 任务创建失败重试；未执行退款取消；已执行退款只生成财务调整和病案补充；人工结论按映射表恢复执行、转退款终态或保留 warning/blocking | `EXECUTED`、`CANCELLED`、`REFUNDED` |
| `DiagnosisSuggestion` | `GENERATING`、`READY_FOR_REVIEW`、`PARSE_FAILED_REVIEWABLE`、`FAILED_RETRYABLE`、`CANCELLED`、`SUPERSEDED`、`ADOPTED`、`MODIFIED_ADOPTED`、`REJECTED` | AI 诊断建议生成、流式 final 写回、查看、采纳、修改采纳、拒绝、因初诊版本变化失效 | visit 处于接诊中，初诊记录存在，医生有接诊授权 | `outpatient-service` | 消费 `AiStreamCompletedEvent(scene=DIAGNOSTIC_ASSIST)` 写回建议；采纳或拒绝只发本地读模型事件，不发布跨服务诊断事件 | 医生工作台建议可见；病案不直接读取建议作为正式诊断，只读取确认后的 `DiagnosisRecord`；高风险通知由 `ai-service` 唯一派生 | `diagnosisSuggestion:{visitCaseId}:{clientRequestId}`、`diagnosisSuggestion:{diagnosisSuggestionId}:{streamSessionId}:final:{finalVersion}`、`diagnosisSuggestionDecision:{diagnosisSuggestionId}:{version}` | 重复 final 返回既有建议版本；解析失败允许医生人工查看后修改采纳或拒绝；确认诊断时绑定 `adoptedDiagnosisId`；初诊变更后旧未处理建议置为 `SUPERSEDED` | `ADOPTED`、`MODIFIED_ADOPTED`、`REJECTED`、`SUPERSEDED`、`CANCELLED` |
| `OrderSuggestion` | `GENERATING`、`READY_FOR_REVIEW`、`PARSE_FAILED_REVIEWABLE`、`FAILED_RETRYABLE`、`CANCELLED`、`SUPERSEDED`、`ADOPTED`、`MODIFIED_ADOPTED`、`REJECTED` | AI 医嘱建议生成、流式 final 写回、查看、采纳为订单草稿、修改采纳、拒绝、因诊断/目录上下文变化失效 | visit 处于接诊中，目录上下文可读，医生有接诊授权 | `outpatient-service` | 消费 `AiStreamCompletedEvent(scene=ORDER_SUGGESTION)` 写回建议；创建订单草稿只发本地读模型事件；订单确认接口才发布 `MedicalOrderConfirmedEvent` | 医生工作台建议可见；正式医嘱和收费只来自订单确认；病案读取正式医嘱，不读取未采纳建议 | `orderSuggestion:{visitCaseId}:{clientRequestId}`、`orderSuggestion:{orderSuggestionId}:{streamSessionId}:final:{finalVersion}`、`orderSuggestionDecision:{orderSuggestionId}:{version}` | 重复 final 返回既有建议版本；解析失败允许人工转订单或拒绝；已采纳建议绑定 `adoptedOrderRefs`；目录版本变化后旧未处理建议置为 `SUPERSEDED` | `ADOPTED`、`MODIFIED_ADOPTED`、`REJECTED`、`SUPERSEDED`、`CANCELLED` |
| `MedicalTechTask` | `PENDING`、`ACCEPTED`、`IN_PROGRESS`、`RESULT_DRAFT`、`COMPLETED`、`CANCELLED` | 接收、开始、保存草稿、完成、退款取消 | 订单已支付，任务未重复创建 | `medical-tech-service` | `MedicalTechTaskCreatedEvent`、`MedicalTechTaskCompletedEvent`、`MedicalTechTaskCancelledEvent` | `outpatient-service` 更新订单读模型；`medical-record-service` 刷新归档资料；通知服务推送 | `medicalTechTask:{orderId}:{orderType}` | 未开始可取消；已完成只能结果更正 | `COMPLETED`、`CANCELLED` |
| `AiPreliminaryReport` | `GENERATING`、`READY_FOR_REVIEW`、`PARSE_FAILED_REVIEWABLE`、`ADOPTED`、`MODIFIED_ADOPTED`、`REJECTED`、`SUPERSEDED` | 生成、流式 final 写回、查看、采纳、修改采纳、拒绝、被新报告替代 | 医技任务已接收或执行中，AI 记录生成成功；复核前必须完成 final 写回或非流式解析 | `medical-tech-service` | 通常不发布跨服务事件；消费 `AiStreamCompletedEvent(scene=EXAMINATION_REPORT_ASSIST/LAB_REPORT_ASSIST)` 写回草稿；采纳生成结果草稿后随最终结果事件传播 | 医技结果草稿可见；门诊医生只能读摘要；流式恢复读取 `aiStreamSessionId/streamStatusUrl/finalResultUrl` | `aiPreReport:{taskId}:{clientRequestId}`、`aiPreReport:{reportId}:{streamSessionId}:final:{finalVersion}`、`aiPreReportReview:{reportId}:{action}` | 采纳重复返回既有 `adoptedResultDraftId`；重复 final 幂等跳过；解析失败保留 raw final 并要求修改采纳或拒绝；拒绝后可重新生成新报告 | `ADOPTED`、`MODIFIED_ADOPTED`、`REJECTED`、`SUPERSEDED` |
| `ImageAiAnalysisRecord` | `GENERATING`、`READY_FOR_REVIEW`、`PARSE_FAILED_REVIEWABLE`、`DEGRADED_READY_FOR_REVIEW`、`ADOPTED`、`MODIFIED_ADOPTED`、`REJECTED`、`SUPERSEDED`；叠加层 `overlayStatus=PENDING_FINAL/READY/PARSE_FAILED/ADJUSTED/NOT_AVAILABLE` | 创建分析、流式 final 写回、查看、采纳、修改采纳、拒绝、被新分析替代 | 影像附件可读且任务授权有效；流式复核前必须完成 final 写回或解析为可复核失败态；`ADOPT` 要求 overlay 可展示或不需要 overlay | `medical-tech-service` | 消费 `AiStreamCompletedEvent(scene=IMAGE_ANALYSIS)` 写回分析记录；复核本身不发布跨服务事件，只有最终结果保存后通过 `MedicalTechTaskCompletedEvent` 传播正式报告 | 前端 overlay 展示、医技结果草稿引用、病案影像资料摘要；完成提示仅按 AI completion 通知子矩阵显式请求 | `imageAnalysis:{imageId}:{analysisType}:{clientRequestId}`、`imageAnalysis:{analysisId}:{streamSessionId}:final:{finalVersion}`、`imageAnalysisReview:{analysisId}:{reviewAction}:{version}` | 重复 final 返回既有写回；overlay 解析失败进入 `PARSE_FAILED_REVIEWABLE/overlayStatus=PARSE_FAILED`，只能修改采纳或拒绝；影像内容或分析类型重新生成时旧未复核记录置为 `SUPERSEDED`；复核后不得覆盖，只能新建分析或在结果草稿中更正 | `ADOPTED`、`MODIFIED_ADOPTED`、`REJECTED`、`SUPERSEDED` |
| `TreatmentExecutionTask` | `PENDING`、`ACCEPTED`、`IN_PROGRESS`、`COMPLETED`、`CANCEL_REQUESTED`、`CANCELLED`、`MANUAL_REVIEW_REQUIRED`、`MANUAL_REVIEW_RESOLVED` | 支付后创建、接收、开始、完成、退款取消、转人工、人工处理闭合 | `PaymentSucceededEvent.businessType=TREATMENT`，`TreatmentOrder` 已确认，未重复建任务 | `treatment-service` | `TreatmentTaskCreatedEvent`、`TreatmentCancelledEvent`、`TreatmentCompletedEvent`、`TreatmentManualReviewResolvedEvent` | `outpatient-service` 更新处置订单读模型；`medical-record-service` 解除或保留归档 blocking；通知服务推送 | `treatmentTask:{treatmentOrderId}:{paymentRecordId}` | 未接收/未开始可取消；执行中退款转人工；已完成不撤销执行事实 | `COMPLETED`、`CANCELLED`、`MANUAL_REVIEW_RESOLVED` |
| `TreatmentExecutionRecord` | `DRAFT`、`CONFIRMED`、`CORRECTED`、`VOIDED_BY_CORRECTION` | 保存执行事实、确认、更正 | 任务处于执行中或完成动作提交 | `treatment-service` | `TreatmentCompletedEvent`、`TreatmentExecutionRecordCorrectedEvent` | 门诊处置读模型和病案读模型刷新 | `treatmentRecord:{taskId}:{operatorId}:{clientRecordNo}`、`treatmentRecordCorrection:{recordId}:{version}` | 记录错误只能更正为新版本，不物理删除；已归档病案追加补充 | `CONFIRMED`、`VOIDED_BY_CORRECTION` |
| `Prescription` | `DRAFT`、`CONFIRMED`、`WAIT_PAY`、`PAID`、`DISPENSING`、`DISPENSED`、`WITHDRAWN`、`REFUNDING`、`REFUNDED` | 保存草稿、AI 审核记录创建/绑定前读取、确认、支付读模型更新、发药、撤回、未发药退款、退药退款 | 诊断存在，明细有效；确认时必须传入当前处方版本且 `reviewStatus=READY_FOR_CONFIRM` 的 `PrescriptionAiReviewRecord`；高风险需人工说明；未支付且有收费单撤回前必须同步取消未支付收费单成功 | `prescription-service` | `PrescriptionConfirmedEvent`、`PrescriptionWithdrawnEvent`、`PrescriptionPaidEvent`、`PrescriptionRefundCompletedEvent`、`LocalPrescriptionReadModelUpdatedEvent` | `billing-service` 建费用或通过同步命令取消未支付费用；`pharmacy-service` 建发药记录；`medical-record-service` 刷新处方资料；处方服务只消费高风险读模型，高风险通知请求由 `ai-service` 唯一派生；列表、详情、按钮可用状态均从 `Prescription.status` 与当前 `PrescriptionAiReviewRecord.reviewStatus` 组合计算 | `prescription:{id}:{version}:{action}`；撤回补偿 `prescriptionWithdraw:{prescriptionId}:{chargeBillId}:{reasonCode}` | 未确认草稿保持 `DRAFT`；处方明细变化将旧未绑定审核置为 `SUPERSEDED` 并要求重新审核；未支付可撤回；同步取消收费单失败时保持原状态并可重试；已支付未发药退款成功后等待 `DispenseCancelledEvent`；已发药走退药 | `DISPENSED`、`WITHDRAWN`、`REFUNDED` |
| `PrescriptionAiReviewRecord` | `GENERATING`、`READY_FOR_CONFIRM`、`PARSE_FAILED_REVIEWABLE`、`FAILED_RETRYABLE`、`CANCELLED`、`SUPERSEDED`、`CONFIRMED_BOUND`；解析字段 `parseStatus=PENDING/PARSED/DEGRADED_COMPLETED/PARSE_FAILED_REVIEWABLE` | 创建审核、流式 final 写回、重试、取消、处方明细变更后失效、医生确认绑定 | 处方草稿存在且版本未变化；确认前审核记录必须匹配当前处方版本；高风险或解析失败人工确认必须有说明且配置允许 | `prescription-service` | 消费 `AiStreamCompletedEvent(scene=PRESCRIPTION_REVIEW)` 写回；确认处方后随 `PrescriptionConfirmedEvent` 携带 `aiReviewRecordId/riskLevel` | 药房只读风险摘要；病案资料读取审核记录；高风险通知由 `ai-service` 唯一派生，处方服务只更新本地风险读模型 | `prescriptionAiReview:{prescriptionId}:{prescriptionVersion}:{clientRequestId}`、`prescriptionAiReview:{reviewRecordId}:{streamSessionId}:final:{finalVersion}`、`prescriptionConfirm:{prescriptionId}:{aiReviewRecordId}:{version}` | 重复审核返回既有记录；处方明细变化将旧未确认记录置为 `SUPERSEDED`；流式失败进入 `FAILED_RETRYABLE` 可重新审核；取消进入 `CANCELLED`；确认成功写 `doctorDecision` 和 `confirmedPrescriptionId` 后置为 `CONFIRMED_BOUND` | `CONFIRMED_BOUND`、`CANCELLED`、`SUPERSEDED`、`FAILED_RETRYABLE` |
| `ChargeBill` | `CREATED`、`WAIT_PAY`、`PAID`、`PARTIAL_REFUND`、`REFUNDING`、`REFUNDED`、`CANCELLED` | 创建、支付、退款申请、退款处理、取消 | 来源业务有效、金额匹配 | `billing-service` | `ChargeBillCreatedEvent`、`ChargeBillCancelledEvent`、`PaymentSucceededEvent`、`RefundSucceededEvent`、`RefundRejectedEvent` | 执行侧创建任务；业务侧更新支付/取消/退款读模型；通知服务推送 | `charge:{businessType}:{businessId}`、`pay:{billId}:{clientPayNo}` | 支付失败保持待支付；退款失败人工重试；未支付费用可由来源撤回取消 | `PAID`、`REFUNDED`、`CANCELLED` |
| `RefundRecord` | `APPLIED`、`CONFIRMED`、`PROCESSING`、`SUCCEEDED`、`FAILED`、`REJECTED`、`MANUAL_CLOSED` | 申请、确认、处理、失败重试、驳回、失败后人工关闭 | 原费用可退、下游状态允许；人工关闭只允许 `FAILED` 前置状态 | `billing-service` | `RefundAppliedEvent`、`RefundSucceededEvent`、`RefundRejectedEvent`、`RefundManuallyClosedEvent` | 业务侧取消未执行任务、标记人工处理、恢复可处理状态，或按人工关闭的 `allowArchive` 和财务说明解除/保留归档 blocking | `refund:{businessType}:{businessId}:{reasonCode}`、`refundManualClose:{refundRecordId}:{version}` | 失败可重试或人工关闭；执行已完成转人工；驳回后业务侧解除退款中状态；人工关闭不表示退款成功且不触发下游取消 | `SUCCEEDED`、`REJECTED`、`MANUAL_CLOSED` |
| `DispenseRecord` | 主状态 `PENDING`、`PREPARING`、`READY`、`DISPENSED`、`CANCELLED`；退药子状态 `NONE`、`RETURN_REQUESTED`、`PARTIAL_RETURNED`、`RETURNED`、`RETURN_CANCELLED` | 配药、发药、未发药取消、退药申请、退药完成、退药取消 | 处方已支付、药品快照有效；退药申请必须已通过同步退款申请命令获得 `refundRecordId` | `pharmacy-service` | `DispenseCompletedEvent`、`DispenseCancelledEvent`、`PharmacyReturnRequestedEvent`、`PharmacyReturnCompletedEvent` | `prescription-service`、`medical-record-service` 归档读模型刷新；`billing-service` 只通过同步退款申请 API 和退款事件协作，不消费退药申请事件建单 | `dispense:{prescriptionId}:{paymentRecordId}`、`dispenseCancel:{dispenseId}:{refundRecordId}`、`pharmacyReturn:{dispenseId}:{clientRequestId}`、`pharmacyReturnRefundApply:{dispenseId}:{clientRequestId}` | 未发药退款成功后取消；已发药主状态保持 `DISPENSED`，退药由子状态表达；退款申请失败不进入 `RETURN_REQUESTED`，退款失败保持 `RETURN_REQUESTED` 待重试、驳回、人工关闭或取消 | 主状态 `DISPENSED/CANCELLED`，退药子状态 `NONE/PARTIAL_RETURNED/RETURNED/RETURN_CANCELLED` |
| `MedicalRecordDraft` | `AI_GENERATING`、`AI_DRAFT`、`EDITING`、`READY_FOR_CONFIRM`、`ABANDONED` | 启动 AI 生成、final 入草稿、草稿详情恢复、取消生成、医生编辑、准备确认 | visit 可生成病历、医生有接诊授权、AI final 已完成或医生手工编辑 | `medical-record-service` | 通常不发布跨服务事件；流式 final 消费 `AiStreamCompletedEvent(scene=MEDICAL_RECORD_DRAFT)` | 医生工作台恢复草稿；正式保存接口读取草稿快照 | `medicalRecordDraft:{visitCaseId}:{clientRequestId}`、`medicalRecordDraft:{draftId}:{streamSessionId}:final:{finalVersion}`、`medicalRecordDraftEdit:{draftId}:{version}` | 流式失败可降级为可编辑草稿；取消生成保留审计；重复 final 返回既有草稿版本 | `READY_FOR_CONFIRM`、`ABANDONED` |
| `ScheduleSuggestionDraft` | `generationStatus=NOT_STARTED/GENERATING/COMPLETED/GENERATE_FAILED_EDITABLE/DEGRADED_EDITABLE/CANCELLED`；`draftStatus=EDITABLE/VALIDATING/READY_TO_APPLY/READONLY/CANCELLED`；`applyStatus=NOT_APPLIED/APPLYING/APPLIED/PARTIALLY_APPLIED/APPLY_FAILED` | 创建草案、启动 AI 生成、final 解析、人工编辑、校验、取消、应用正式排班、复制新草案 | 管理员有排班权限；科室、医生和日期范围有效；应用前冲突已确认或已剔除 | `catalog-service` | `ScheduleSuggestionAppliedEvent` 仅在正式写入排班后发布；生成失败、降级和取消不发布跨服务事件 | `registration-service` 刷新可挂号排班读模型；`notification-service` 通知管理员应用结果 | `scheduleDraft:{departmentId}:{dateRange}:{clientRequestId}`、`scheduleDraftFinal:{draftId}:{streamSessionId}:{finalVersion}`、`scheduleDraftApply:{draftId}:{applyMode}:{version}` | final 解析失败进入 `GENERATE_FAILED_EDITABLE`；模型降级进入 `DEGRADED_EDITABLE`；应用失败保留失败项；已应用或部分应用后进入只读，只能复制新草案 | `APPLIED`、`PARTIALLY_APPLIED`、`CANCELLED` |
| `ScheduleSuggestionItem` | `SUGGESTED`、`MANUAL_ADDED`、`MODIFIED`、`IGNORED`、`CONFLICTED`、`APPLIED`、`APPLY_FAILED` | AI 建议生成、人工新增、人工修改、忽略、冲突标记、应用成功、应用失败 | 所属草案处于可编辑或应用中；医生/科室/时段可校验 | `catalog-service` | 随草案应用统一发布 `ScheduleSuggestionAppliedEvent`，不逐条发布跨服务事件 | 前端展示部分采纳结果和失败原因 | `scheduleItem:{draftId}:{itemId}:{version}` | 冲突项可修改或忽略；应用失败项保留只读失败原因，复制新草案后才能继续处理 | `APPLIED`、`IGNORED`、`APPLY_FAILED` |
| `SettlementRecord` | `DRAFT`、`GENERATED`、`DIFFERENCE_PENDING`、`CONFIRMED`、`LOCKED`、`RECALCULATED`、`VOIDED` | 生成、差异确认、锁定、未锁定重算、作废 | 期间内支付/退款可汇总，未被其他锁定日结占用 | `billing-service` | `SettlementGeneratedEvent`、`SettlementLockedEvent`、`SettlementAdjustmentConfirmedEvent` | 收费员工作台刷新；通知调整结果 | `settlement:{cashierId}:{dateRange}:{payMethods}` | 锁定后跨日退款归属退款日或生成调整项；作废保留审计和导出痕迹；导出不改变主状态 | `LOCKED`、`VOIDED` |
| `CaseArchive` | `OPEN`、`CHECKING`、`BLOCKED`、`READY`、`ARCHIVED`、`SUPPLEMENTED` | 检查、归档、补充 | visit 存在、资料清单可读 | `medical-record-service` | `CaseArchivedEvent` | 患者端就诊历史刷新；通知服务推送 | `archive:{visitCaseId}` | 归档前 blocking 则不归档；归档后只补充不覆盖 | `ARCHIVED` |
| `AiStreamSession` | `CREATED`、`STREAMING`、`CANCEL_REQUESTED`、`COMPLETED`、`FAILED`、`CANCELLED`、`DEGRADED_COMPLETED`、`EXPIRED` | 开始、发送片段、取消、完成、失败、降级、过期 | 场景授权、Prompt 可用、模型配置有效 | `ai-service` | `AiStreamCompletedEvent`、`AiHighRiskDetectedEvent` | 业务服务绑定 final；高风险由 `ai-service` 内部通知请求生成器唯一派生 `NotificationRequestedEvent` 后由通知服务投递 | `aiStream:{scene}:{businessObjectType}:{businessObjectId}:{clientRequestId}` | 模型失败可模拟流式降级；取消保留片段 | `COMPLETED`、`FAILED`、`CANCELLED`、`DEGRADED_COMPLETED`、`EXPIRED` |

### Prompt 与 RAG 状态表

| 对象 | 状态 | 允许动作 | 前置条件 | 写入服务 | 副作用 | 终态 |
|---|---|---|---|---|---|---|
| `PromptTemplateVersion` | `DRAFT`、`VALIDATING`、`PUBLISHED`、`DISABLED`、`ROLLED_BACK`、`FAILED_VALIDATION` | 创建草稿、校验、发布、停用、回滚 | 变量完整、schema 合法、场景有效 | `ai-service` | 发布后成为场景可选版本；回滚只改变 activeVersion，不删除历史 | `PUBLISHED`、`DISABLED`、`ROLLED_BACK` |
| `KnowledgeDocument` | `IMPORTED`、`PARSING`、`CHUNKED`、`EMBEDDING`、`INDEXING`、`READY`、`ENABLED`、`DISABLED`、`FAILED` | 导入、解析、切分、Embedding、索引、启停、失败重试 | 文档格式支持、知识库存在 | `ai-service` | 生成 chunk、EmbeddingJob 和索引元数据 | `ENABLED`、`DISABLED` |
| `EmbeddingJob` | `PENDING`、`RUNNING`、`PARTIAL_FAILED`、`FAILED`、`SUCCEEDED`、`RETRYING`、`CANCELLED` | 启动、重试、取消 | 文档已切分、模型配置有效 | `ai-service` | 调用 Spring AI EmbeddingModel，写入 VectorStore | `SUCCEEDED`、`FAILED`、`CANCELLED` |
| `VectorIndexMetadata` | `BUILDING`、`READY`、`ENABLED`、`DISABLED`、`STALE`、`FAILED` | 构建、启用、停用、重建 | EmbeddingJob 成功 | `ai-service` | 被 RAG 检索使用；发布知识索引就绪事件 | `ENABLED`、`DISABLED`、`FAILED` |

## 事件契约

### 通用事件信封

所有事件使用统一信封：`eventId`、`eventType`、`eventVersion`、`producer`、`occurredAt`、`traceId`、`tenant`、`operatorId`、`operatorRole`、`businessType`、`businessId`、`aggregateVersion`、`idempotencyKey`、`payload`。消费者以 `eventId` 去重，以 `businessId` 和 `aggregateVersion` 处理乱序。落后版本跳过并记录，缺依赖版本进入重试，超过重试阈值进入死信队列。

### 关键事件表

| 事件 | producer | topic | consumers | payload 最小字段 | 幂等键/版本 | 乱序与失败处理 | 读模型更新 |
|---|---|---|---|---|---|---|---|
| `RegistrationCreatedEvent` | `registration-service` | `registration.created.v1` | `patient-service`、`notification-service` | `registrationId`、`patientId`、`scheduleId`、`departmentId`、`doctorId`、`preConsultationSessionId`、`chargeBillId`、`amount`、`createdAt` | `registration:{scheduleId}:{patientId}:{slot}`，按挂号版本 | 预问诊会话不存在则重试或记录 warning；`billing-service` 不消费该事件创建挂号费用 | 患者挂号列表、待缴费提醒 |
| `RegistrationPaidEvent` | `registration-service` | `registration.paid.v1` | `outpatient-service`、`patient-service`、`notification-service` | `registrationId`、`queueTicketId`、`patientId`、`doctorId`、`departmentId`、`scheduleSnapshot`、`paidAt`、`paymentRecordId` | `registration:{id}:paid:{paymentRecordId}` | 由 `PaymentSucceededEvent(REGISTRATION)` 派生；重复只返回既有候诊票 | 患者候诊、医生队列、就诊主索引 |
| `VisitCaseCreatedEvent` | `outpatient-service` | `outpatient.visit-case.created.v1` | `patient-service`、`registration-service`、`medical-record-service`、`notification-service` | `visitCaseId`、`registrationId`、`patientId`、`doctorId`、`departmentId`、`queueTicketId`、`preConsultationSessionId`、`createdAt` | `visitCase:{registrationId}`，按 visit 版本 | 只能由 `RegistrationPaidEvent` 或补偿创建派生；重复事件按 `registrationId` 返回既有 visit；患者绑定失败进入重试 | 预问诊绑定就诊、医生接诊授权、病案主索引 |
| `RegistrationCancelledEvent` | `registration-service` | `registration.cancelled.v1` | `outpatient-service`、`patient-service`、`notification-service` | `registrationId`、`patientId`、`queueTicketId`、`cancelReason`、`cancelPath`、`chargeBillId` 可选、`refundRecordId` 可选、`manualReviewId` 可选、`cancelledAt` | `registration:{id}:cancel:{reasonCode}:{version}` | 未支付且存在收费单时必须先同步取消未支付收费单并收到成功结果；`billing-service` 不消费本事件执行取消写入；已支付取消必须由 `RefundSucceededEvent(REGISTRATION)` 后派生；退款驳回不发布取消事件，退款失败保持可重试；已接诊人工处理未闭合前不得发布 | 患者挂号状态、队列移除、通知 |
| `QueueChangedEvent` | `registration-service` | `registration.queue.changed.v1` | `outpatient-service`、`patient-service`、`notification-service` | `queueTicketId`、`registrationId`、`doctorId`、`departmentId`、`oldStatus`、`newStatus`、`queueNo`、`changedAt` | `queue:{ticketId}:{newStatus}:{version}` | 旧队列版本跳过；缺 visit 时仅刷新候诊读模型 | 患者候诊状态、医生队列、叫号通知 |
| `ChargeBillCreatedEvent` | `billing-service` | `billing.charge-bill.created.v1` | `registration-service`、`outpatient-service`、`prescription-service`、`patient-service`、`notification-service` | `chargeBillId`、`businessType`、`businessId`、`patientId`、`visitCaseId`、`amount`、`itemSnapshots`、`createdAt` | `charge:{businessType}:{businessId}` | 重复创建按业务唯一键返回既有账单；金额冲突入死信 | 待缴费状态、患者费用列表、收费员工作台 |
| `ChargeBillCancelledEvent` | `billing-service` | `billing.charge-bill.cancelled.v1` | 来源业务服务、`medical-record-service`、`notification-service` | `chargeBillId`、`businessType`、`businessId`、`cancelReason`、`sourceCommandId` 或 `sourceEventId`、`cancelledAt`、`operatorId` | `charge:{businessType}:{businessId}:cancel:{version}` | 仅未支付收费单可取消；挂号未支付退号和处方未支付撤回默认由来源服务同步命令触发本事件；重复取消返回既有结果；已支付冲突同步返回状态冲突，不依赖异步死信恢复业务状态 | 待缴费列表移除、业务撤回状态、病案资料闭合 |
| `PaymentSucceededEvent` | `billing-service` | `billing.payment.succeeded.v1` | `registration-service`、`medical-tech-service`、`treatment-service`、`prescription-service`、`outpatient-service`、`medical-record-service`、`notification-service` | `chargeBillId`、`paymentRecordId`、`businessType=REGISTRATION/EXAMINATION/LAB_TEST/TREATMENT/PRESCRIPTION`、`businessId`、`patientId`、`visitCaseId`、`amount`、`paidAt`、`itemSnapshots` | `pay:{billId}:{clientPayNo}`，按收费单版本 | 下游按 businessType 分派；依赖对象缺失重试；重复支付事件忽略；退药退款不使用支付成功事件表达，差异只进入退款或日结调整事实 | 支付状态、待执行任务、患者费用列表、通知 |
| `RefundAppliedEvent` | `billing-service` | `billing.refund.applied.v1` | `registration-service`、`medical-tech-service`、`treatment-service`、`prescription-service`、`pharmacy-service`、`medical-record-service`、`notification-service` | `refundRecordId`、`chargeBillId`、`businessType`、`businessId`、`amount`、`reason`、`requiresManualReview`、`appliedAt` | `refund:{businessType}:{businessId}:{reasonCode}` | 下游可返回不可退或人工处理建议；不取消业务事实 | 退款申请状态、工作台待处理 |
| `RefundSucceededEvent` | `billing-service` | `billing.refund.succeeded.v1` | `registration-service`、`medical-tech-service`、`treatment-service`、`prescription-service`、`pharmacy-service`、`medical-record-service`、`notification-service` | `refundRecordId`、`chargeBillId`、`businessType`、`businessId`、`paymentRecordId`、`amount`、`refundedAt`、`settlementDay` | `refund:{businessType}:{businessId}:{reasonCode}` | `REGISTRATION` 由 `registration-service` 幂等推进挂号和候诊取消并发布 `RegistrationCancelledEvent`、`QueueChangedEvent`；其他未执行任务取消，已执行任务转人工或生成财务调整；重复事件忽略 | 退款状态、挂号取消、任务取消、病案补充、通知 |
| `RefundRejectedEvent` | `billing-service` | `billing.refund.rejected.v1` | `registration-service`、`medical-tech-service`、`treatment-service`、`prescription-service`、`pharmacy-service`、`medical-record-service`、`notification-service` | `refundRecordId`、`chargeBillId`、`businessType`、`businessId`、`rejectReason`、`rejectedAt`、`operatorId` | `refund:{refundRecordId}:reject:{version}` | `REGISTRATION` 解除 `REFUNDING` 并恢复可候诊或已支付状态，不发布取消事件；其他业务侧解除退款中或保留人工处理；重复驳回按版本跳过 | 退款状态通知、工作台恢复可处理状态、病案 warning |
| `RefundManuallyClosedEvent` | `billing-service` | `billing.refund.manually-closed.v1` | `registration-service`、`medical-tech-service`、`treatment-service`、`prescription-service`、`pharmacy-service`、`medical-record-service`、`notification-service` | `refundRecordId`、`chargeBillId`、`businessType`、`businessId`、`closeReason`、`financialNote`、`allowArchive`、`relatedManualReviewRef`、`closedAt`、`operatorId` | `refundManualClose:{refundRecordId}:{version}` | 只从 `FAILED` 产生；消费者不得当作退款成功处理，不得发布取消或发药完成类事实；`allowArchive=true` 时病案可按财务说明解除退款 blocking，否则继续 blocking；重复版本跳过 | 退款人工关闭状态、财务说明、病案 blocking 解除或保留、通知 |
| `MedicalOrderConfirmedEvent` | `outpatient-service` | `outpatient.medical-order.confirmed.v1` | `billing-service`、`medical-record-service`、`notification-service` | `orderId`、`orderType`、`visitCaseId`、`patientId`、`doctorId`、`itemSnapshots`、`amount`、`clinicalPurpose`、`aiSuggestionRef` | `order:{orderId}:confirm`，按订单版本 | 旧版本跳过；费用创建失败进入死信可重放 | 费用待缴、病案资料清单、患者通知 |
| `MedicalTechTaskCreatedEvent` | `medical-tech-service` | `medical-tech.task.created.v1` | `outpatient-service`、`medical-record-service`、`notification-service` | `taskId`、`orderId`、`orderType`、`visitCaseId`、`patientId`、`paymentRecordId`、`itemSnapshots`、`createdAt` | `medicalTechTask:{orderType}:{orderId}` | 只能由 `PaymentSucceededEvent(EXAMINATION/LAB_TEST)` 派生；重复忽略 | 医嘱任务已创建、医技待办、患者通知 |
| `MedicalTechTaskCancelledEvent` | `medical-tech-service` | `medical-tech.task.cancelled.v1` | `outpatient-service`、`medical-record-service`、`notification-service` | `taskId`、`orderId`、`orderType`、`visitCaseId`、`refundRecordId`、`cancelReason`、`cancelledAt` | `medicalTechTask:{taskId}:cancel:{refundRecordId}` | 只允许未开始任务取消；重复事件忽略；订单读模型缺失则重试 | 检查/检验订单取消或退款取消、病案资料项 pass/warning、通知 |
| `TreatmentTaskCreatedEvent` | `treatment-service` | `treatment.task.created.v1` | `outpatient-service`、`medical-record-service`、`notification-service` | `taskId`、`treatmentOrderId`、`visitCaseId`、`patientId`、`paymentRecordId`、`itemSnapshot`、`createdAt` | `treatmentTask:{orderId}:{paymentRecordId}` | 若门诊订单读模型缺失则重试 | 处置订单任务已创建、通知 |
| `TreatmentCancelledEvent` | `treatment-service` | `treatment.task.cancelled.v1` | `outpatient-service`、`medical-record-service`、`notification-service` | `taskId`、`treatmentOrderId`、`visitCaseId`、`refundRecordId`、`cancelReason`、`cancelledAt` | `treatmentTask:{taskId}:cancel:{refundRecordId}` | 已完成任务不能取消，转人工事件 | 处置订单退款取消、病案资料项更新 |
| `TreatmentCompletedEvent` | `treatment-service` | `treatment.completed.v1` | `outpatient-service`、`medical-record-service`、`notification-service` | `taskId`、`treatmentOrderId`、`visitCaseId`、`recordId`、`summary`、`materialsUsed`、`completedAt` | `treatment:{taskId}:complete` | 缺订单重试；重复完成忽略 | 处置状态、病案资料项、通知 |
| `TreatmentExecutionRecordCorrectedEvent` | `treatment-service` | `treatment.execution-record.corrected.v1` | `outpatient-service`、`medical-record-service`、`notification-service` | `correctionId`、`taskId`、`treatmentOrderId`、`visitCaseId`、`newRecordId`、`voidedRecordId`、`correctedSummary`、`materialsUsed`、`correctionReason`、`operatorId`、`correctedAt` | `treatmentRecordCorrection:{voidedRecordId}:{newRecordId}` | 重复更正事件按 `newRecordId` 跳过；缺病案读模型重试；已归档则追加补充 | 最新有效处置摘要、病案资料补充、通知 |
| `TreatmentManualReviewResolvedEvent` | `treatment-service` | `treatment.manual-review.resolved.v1` | `outpatient-service`、`medical-record-service`、`billing-service`、`notification-service` | `manualReviewId`、`taskId`、`treatmentOrderId`、`visitCaseId`、`conclusion`、`taskStatusAfterResolve`、`orderStatusAfterResolve`、`manualReviewStatus`、`refundRecordId`、`refundStatus`、`financialAdjustmentRef`、`allowArchive`、`caseArchiveBlockingLevel`、`reason`、`version`、`resolvedAt` | `treatmentManualReview:{taskId}:{version}` | 事件必须由人工闭合接口发布；重复版本忽略；结论变更以更高版本覆盖；`outpatient-service` 按事件字段更新 `TreatmentOrder` 读模型和详情 DTO；`allowArchive=false` 或 `caseArchiveBlockingLevel=blocking` 时归档 blocking 保留；缺少必需财务调整引用时生产端不得发布，消费端发现引用不可读则重试或 blocking | 处置人工处理状态、门诊处置订单读模型、归档 blocking 解除或保留、财务调整提示 |
| `MedicalTechTaskCompletedEvent` | `medical-tech-service` | `medical-tech.task.completed.v1` | `outpatient-service`、`medical-record-service`、`notification-service` | `taskId`、`orderId`、`orderType`、`visitCaseId`、`resultId`、`resultSummary`、`riskLevel`、`completedAt` | `task:{taskId}:complete`，按任务版本 | `outpatient-service` 若订单读模型缺失则重试 | 医生工作台结果、病案资料项、通知 |
| `PrescriptionConfirmedEvent` | `prescription-service` | `prescription.confirmed.v1` | `billing-service`、`medical-record-service`、`notification-service` | `prescriptionId`、`visitCaseId`、`patientId`、`doctorId`、`items`、`amount`、`aiReviewRecordId`、`riskLevel` | `prescription:{id}:confirm:{version}` | 高风险允许确认但必须带人工说明；费用失败可重放 | 处方待缴费、病案处方项、风险通知 |
| `PrescriptionWithdrawnEvent` | `prescription-service` | `prescription.withdrawn.v1` | `medical-record-service`、`notification-service`、`billing-service` 只读读模型可选 | `prescriptionId`、`visitCaseId`、`patientId`、`chargeBillId` 可选、`withdrawPath`、`chargeBillCancelStatus`、`withdrawReason`、`withdrawnAt`、`doctorId`、`version` | `prescription:{id}:withdraw:{version}` | 只在处方本地撤回已提交后发布；若存在收费单，发布前必须已同步取消成功；`billing-service` 不消费本事件执行取消写入；重复撤回跳过 | 处方撤回、待缴费移除确认、病案资料闭合 |
| `PrescriptionPaidEvent` | `prescription-service` | `prescription.paid.v1` | `pharmacy-service`、`medical-record-service`、`notification-service` | `prescriptionId`、`chargeBillId`、`paymentRecordId`、`patientId`、`visitCaseId`、`paidAt`、`paymentEventId` | `prescription:{id}:paid:{paymentRecordId}` | 只能由 `PaymentSucceededEvent` 派生；药房若已建单则忽略 | 药房待发药、患者取药状态 |
| `PrescriptionRefundCompletedEvent` | `prescription-service` | `prescription.refund-completed.v1` | `medical-record-service`、`notification-service`、`billing-service` 读模型 | `prescriptionId`、`visitCaseId`、`patientId`、`refundRecordId`、`chargeBillId`、`dispenseRecordId` 可选、`completedAt`、`reason` | `prescription:{id}:refundCompleted:{refundRecordId}` | 只在未发药取消或处方退款闭合后发布；重复事件按 refundRecordId 跳过 | 处方退款终态、病案处方项、患者通知 |
| `DispenseCompletedEvent` | `pharmacy-service` | `pharmacy.dispense.completed.v1` | `prescription-service`、`medical-record-service`、`notification-service` | `dispenseRecordId`、`prescriptionId`、`visitCaseId`、`patientId`、`pharmacistId`、`dispensedAt`、`itemSnapshots` | `dispense:{recordId}:complete` | 处方读模型缺失重试 | 处方发药状态、病案发药项、通知 |
| `DispenseCancelledEvent` | `pharmacy-service` | `pharmacy.dispense.cancelled.v1` | `prescription-service`、`medical-record-service`、`notification-service` | `dispenseRecordId`、`prescriptionId`、`visitCaseId`、`patientId`、`refundRecordId`、`cancelReason`、`cancelledAt`、`previousStatus` | `dispense:{recordId}:cancel:{refundRecordId}` | 只允许未发药状态取消；处方服务消费后推进 `REFUNDED` 并发布 `PrescriptionRefundCompletedEvent` | 未发药取消、处方退款闭合、病案资料闭合 |
| `PharmacyReturnRequestedEvent` | `pharmacy-service` | `pharmacy.return.requested.v1` | `prescription-service`、`medical-record-service`、`notification-service`；`billing-service` 可选只读投影，不得建单 | `returnRecordId`、`dispenseRecordId`、`prescriptionId`、`chargeBillId`、`refundRecordId`、`visitCaseId`、`patientId`、`returnItems`、`amountPreview`、`reason`、`requestedAt` | `pharmacyReturn:{dispenseId}:{clientRequestId}` | 发布前必须已通过同步命令创建 `RefundRecord`；事件重放不得创建退款；处方读模型进入退药中；缺少 `refundRecordId` 的事件为契约错误进入死信 | 退药申请状态、退款待处理、病案发药项更新 |
| `PharmacyReturnCompletedEvent` | `pharmacy-service` | `pharmacy.return.completed.v1` | `prescription-service`、`medical-record-service`、`notification-service` | `returnRecordId`、`dispenseRecordId`、`prescriptionId`、`refundRecordId`、`visitCaseId`、`patientId`、`returnedItems`、`returnCompletionType`、`dispenseReturnStatus`、`completedAt` | `pharmacyReturn:{returnRecordId}:complete:{refundRecordId}` | 只能由退款成功或人工确认后发布；重复完成忽略；`prescription-service` 保持处方主状态 `DISPENSED` 并更新退药子状态；病案资料保存发药事实和退药事实 | 处方退药完成、病案补充、患者通知 |
| `CaseArchivedEvent` | `medical-record-service` | `medical-record.case.archived.v1` | `patient-service`、`outpatient-service`、`notification-service` | `caseArchiveId`、`visitCaseId`、`patientId`、`archivedAt`、`materialSummary`、`warnings` | `archive:{visitCaseId}` | 已归档重复事件忽略 | 患者电子病历列表、就诊闭环状态 |
| `AiStreamCompletedEvent` | `ai-service` | `ai.stream.completed.v1` | `patient-service`(`PRE_CONSULTATION_CHAT/TRIAGE`)、`outpatient-service`(`DIAGNOSTIC_ASSIST/ORDER_SUGGESTION`)、`prescription-service`(`PRESCRIPTION_REVIEW`)、`medical-record-service`(`MEDICAL_RECORD_DRAFT`)、`medical-tech-service`(`EXAMINATION_REPORT_ASSIST/LAB_REPORT_ASSIST/IMAGE_ANALYSIS`)、`catalog-service`(`SCHEDULE_SUGGESTION`) | `sessionId`、`aiRecordId`、`scene`、`businessObjectType`、`businessObjectId`、`preConsultationMessageId` 当 `scene=PRE_CONSULTATION_CHAT` 时必填或可由 `businessObjectType=PRE_CONSULTATION_SESSION + businessObjectId + sessionId` 唯一反查、`diagnosisSuggestionId` 当 `scene=DIAGNOSTIC_ASSIST` 时必填或可由 `businessObjectType=VISIT_CASE + businessObjectId + sessionId` 唯一反查、`orderSuggestionId` 当 `scene=ORDER_SUGGESTION` 时必填或可由同一业务键唯一反查、`prescriptionId` 和 `reviewRecordId` 当 `scene=PRESCRIPTION_REVIEW` 时必填或可由 `businessObjectType=PRESCRIPTION + businessObjectId + sessionId` 唯一反查、`draftId` 当 `scene=MEDICAL_RECORD_DRAFT` 时必填或可由 `businessObjectType=VISIT_CASE + businessObjectId + sessionId` 唯一反查、`reportId` 当 `scene=EXAMINATION_REPORT_ASSIST/LAB_REPORT_ASSIST` 时必填或可由 `businessObjectType=MEDICAL_TECH_TASK + businessObjectId + sessionId` 唯一反查、`analysisId` 当 `scene=IMAGE_ANALYSIS` 时必填或可由 `businessObjectType + businessObjectId + sessionId` 唯一反查、`terminalStatus`、`finalRef`、`finalVersion`、`degraded`、`completedAt` | `aiStream:{sessionId}:completed:{finalVersion}` | 业务服务只绑定 final，不自动推进正式状态；重复完成按 scene 业务键忽略；`PRE_CONSULTATION_CHAT` 由 `patient-service` 以 `preConsultationChat:{messageId}:{sessionId}:final:{finalVersion}` 写回 AI 追问消息并刷新会话摘要和 `canEnterTriage`；`DIAGNOSTIC_ASSIST` 由 `outpatient-service` 以 `diagnosisSuggestion:{diagnosisSuggestionId}:{sessionId}:final:{finalVersion}` 写回 `DiagnosisSuggestion`；`ORDER_SUGGESTION` 由 `outpatient-service` 以 `orderSuggestion:{orderSuggestionId}:{sessionId}:final:{finalVersion}` 写回 `OrderSuggestion`；`PRESCRIPTION_REVIEW` 由 `prescription-service` 以 `prescriptionAiReview:{reviewRecordId}:{sessionId}:final:{finalVersion}` 写回 `PrescriptionAiReviewRecord` 和 `medicationSuggestions` 字段，缺审核记录重试后死信，解析失败进入 `PARSE_FAILED_REVIEWABLE` 且医生确认前置为必须人工说明或重新审核；`MEDICAL_RECORD_DRAFT` 由 `medical-record-service` 以 `medicalRecordDraft:{draftId}:{sessionId}:final:{finalVersion}` 写回草稿，缺草稿重试后死信，解析失败进入可编辑降级草稿；`EXAMINATION_REPORT_ASSIST/LAB_REPORT_ASSIST` 由 `medical-tech-service` 以 `aiPreReport:{reportId}:{sessionId}:final:{finalVersion}` 写回 `AiPreliminaryReport`，缺报告重试后死信，结构化报告解析失败进入 `PARSE_FAILED_REVIEWABLE` 且复核前置为不可采纳；`IMAGE_ANALYSIS` 由 `medical-tech-service` 以 `imageAnalysis:{analysisId}:{sessionId}:final:{finalVersion}` 写回，记录缺失重试后死信，overlay 解析失败置为可复核失败态；流式完成默认不生成通知，只有 AI completion 通知子矩阵列明的场景才允许由对应业务服务显式发布 `NotificationRequestedEvent` | AI 消息/草稿/建议可见、处方审核记录写回、病历草稿写回、医技初步报告写回、影像分析写回 |
| `AiHighRiskDetectedEvent` | `ai-service` | `ai.high-risk.detected.v1` | 相关业务服务、`ai-service` 内部通知请求生成器 | `aiRecordId`、`scene`、`businessObjectType`、`businessObjectId`、`riskLevel`、`riskSummary`、`targetRoles`、`targetUsers` 可选 | `aiRisk:{aiRecordId}` | 不由 `notification-service` 直接消费生成通知；AI 高风险通知请求唯一由 `ai-service` 内部通知请求生成器按 `sourceEventId=AiHighRiskDetectedEvent.eventId` 派生 `NotificationRequestedEvent`，payload `dedupeKey` 固定为 `{sourceEventId}:AI_HIGH_RISK`，投递展开再按目标去重；业务服务只更新风险读模型或人工确认要求；通知请求失败不回滚 AI 记录，进入 `ai-service` 通知请求重试或死信 | 风险提示请求、业务风险读模型 |
| `PromptTemplatePublishedEvent` | `ai-service` | `ai.prompt-template.published.v1` | 相关业务服务 | `templateId`、`scene`、`publishedVersion`、`publishedAt`、`publisherId` | `prompt:{templateId}:{version}:publish` | 消费方刷新 prompt 版本缓存；失败可重试；不进入普通通知投递 | AI 配置读模型刷新 |
| `KnowledgeIndexReadyEvent` | `ai-service` | `ai.knowledge-index.ready.v1` | 相关业务服务 | `indexId`、`knowledgeBaseCode`、`version`、`chunkCount`、`enabled` | `knowledge:{indexId}:{version}:ready` | 缓存刷新失败不影响索引事实；不进入普通通知投递 | RAG 可用状态、AI 配置读模型刷新 |
| `ScheduleSuggestionAppliedEvent` | `catalog-service` | `catalog.schedule-suggestion.applied.v1` | `registration-service`、`notification-service` | `draftId`、`departmentId`、`dateRange`、`appliedItems`、`failedItems`、`scheduleIds`、`appliedAt`、`operatorId` | `scheduleSuggestion:{draftId}:apply:{version}` | 排班缓存刷新失败可重试；已存在 scheduleId 跳过；病案归档不依赖排班草案应用事件 | 可挂号号源刷新、管理端通知 |
| `SettlementGeneratedEvent` | `billing-service` | `billing.settlement.generated.v1` | `notification-service`、`billing-service` 内部读模型 | `settlementId`、`cashierId`、`dateRange`、`status`、`paymentSummary`、`refundSummary`、`differenceSummary`、`generatedAt` | `settlement:{cashierId}:{dateRange}:{payMethods}` | 重复生成返回既有日结；汇总差异进入待确认 | 收费员工作台、日结通知 |
| `SettlementLockedEvent` | `billing-service` | `billing.settlement.locked.v1` | `notification-service`、`billing-service` 内部读模型 | `settlementId`、`cashierId`、`dateRange`、`summarySnapshot`、`lockedAt`、`operatorId` | `settlement:{id}:lock:{version}` | 锁定事件重复忽略；后续退款归属发生日或调整项 | 日结只读锁定状态、通知 |
| `SettlementAdjustmentConfirmedEvent` | `billing-service` | `billing.settlement-adjustment.confirmed.v1` | `notification-service`、`billing-service` 内部读模型 | `adjustmentId`、`sourceSettlementId`、`effectiveSettlementId` 可选、`businessDate`、`adjustmentApplyMode`、`includedInSummary`、`targetSettlementStatus`、`nextAction`、`adjustmentType`、`amount`、`direction`、`sourceRef`、`reason`、`voidedByAdjustmentId` 可选、`confirmedAt`、`operatorId` | `settlementAdjustment:{adjustmentId}:confirm:{version}` | 重复确认忽略；`CURRENT_UNLOCKED_SETTLEMENT` 触发当前日结重算；`NEXT_OPEN_SETTLEMENT` 等待下一未锁定日结汇总写入 effective；已参与汇总的调整作废只能用反向调整冲销 | 日结差异说明、收费员工作台、日结详情和导出 DTO |
| `SettlementExportedEvent` | `billing-service` | `billing.settlement.exported.v1` | `notification-service`、`billing-service` 内部读模型 | `exportRecordId`、`settlementId`、`exportType`、`format`、`fileName`、`checksum`、`exportedAt`、`operatorId` | `settlementExport:{settlementId}:{exportType}:{format}:{version}` | 重复导出返回既有导出记录；文件生成失败不改变日结事实 | 导出记录、作废限制提示 |
| `PermissionChangedEvent` | `auth-service` | `auth.permission.changed.v1` | `api-gateway`、所有业务服务 | `roleId`、`changedPermissions`、`permissionsVersion`、`changedAt`、`operatorId`、`affectedAccountIds` 可选 | `permission:{roleId}:{permissionsVersion}` | 消费方按版本刷新权限缓存；旧版本跳过；失败可重试；不由 `notification-service` 消费，不生成 `NotificationRecord` 或 `NotificationDelivery` | 网关和服务权限缓存失效、前端权限刷新控制消息 |
| `NotificationRequestedEvent` | 按 `notificationType` 受限：`AI_HIGH_RISK` 只能由 `ai-service` 发布，`CASE_ARCHIVE_READY` 只能由 `medical-record-service` 发布，`AI_SCHEDULE_DRAFT_COMPLETED` 只能由 `catalog-service` 发布，`MEDICAL_RECORD_DRAFT_COMPLETED` 只能由 `medical-record-service` 发布，`IMAGE_ANALYSIS_COMPLETED` 只能由 `medical-tech-service` 发布；其他显式通知请求必须在通知触发矩阵中声明 producer | `notification.requested.v1` | `notification-service` | 来源字段二选一：事件来源必须含 `sourceEventId`、`sourceEventType`、`sourceService` 且不得含 `sourceActionId/sourceCommandId`；动作来源必须含 `sourceService` 和 `sourceActionId` 或 `sourceCommandId` 且不得含 `sourceEventId/sourceEventType`；另含 `notificationType`、`dedupeKey`、`targetUsers`、`targetRoles`、`departmentId`、`visitCaseId`、`title`、`content`、`jumpRef`、`riskLevel` | `notify:{dedupeKey}:{target}`；事件触发默认 `dedupeKey={sourceEventId}:{notificationType}`，非事件触发默认 `dedupeKey={sourceService}:{sourceActionId/sourceCommandId}:{notificationType}` | `notification-service` 必须按 producer 矩阵校验 `producer/sourceService/notificationType`，并按 XOR 规则拒绝缺来源、事件/动作来源冲突、事件来源不完整、动作来源不完整；契约测试必须覆盖非法 producer、缺来源、事件/动作来源冲突三类错误；同源同目标只生成一条通知；投递失败可补拉 | 通知记录、未读数、来源追溯字段 |

状态机中列为跨服务发布事件的名称必须出现在关键事件表；若某个服务只需要本地事务内事件，命名为 `Local...Event` 并不进入跨服务 topic。`ExaminationOrder`、`LabTestOrder`、`TreatmentOrder`、处方详情和药房工作台的读模型刷新均属于本服务内部本地事件，不作为跨服务契约。医嘱链路最小依赖事件采用本章前述固定子集；全系统事件目录还包含账号权限、排班、AI、通知、日结和病案等跨服务事件。任何状态机、Saga 或 API 副作用新增跨服务事件时，必须同步补充关键事件表的 producer、consumer、topic、payload、幂等键、失败处理和读模型副作用。

## AI 流式场景绑定

| 场景 | 支持流式 | businessObjectType | inputRef/inlineInput | final 转换结果 | 业务确认接口 |
|---|---|---|---|---|---|
| 预问诊 AI 追问 | 是 | `PRE_CONSULTATION_SESSION` | 预问诊消息、患者主诉、病史 | `PreConsultationMessage(AI_ASSISTANT)`、会话摘要和 `canEnterTriage`，不直接分诊 | `POST /api/patient/pre-consultations/{sessionId}/triage` 或手工挂号 |
| 预问诊/分诊 | 是 | `PRE_CONSULTATION_SESSION` | 预问诊消息、患者主诉、病史 | 分诊摘要、推荐科室和医生、紧急程度，写回 `PreConsultationSession` | 患者挂号接口引用 `preConsultationSessionId` |
| 辅助诊断 | 是 | `VISIT_CASE` | 初诊记录、预问诊摘要、历史摘要 | `DiagnosisSuggestion` 和风险提示，不直接成为诊断 | `POST /api/outpatient/diagnoses/confirm` |
| 医嘱建议 | 是 | `VISIT_CASE` | 初诊、诊断草稿、目录上下文 | `OrderSuggestion`，包含检查/检验/处置建议草稿 | `POST /api/outpatient/orders` 与 `confirm` |
| 处方审核 | 是 | `PRESCRIPTION` | 处方明细、诊断、过敏史、检查检验结果 | AI 审核记录、风险等级、高风险事件 | `POST /api/prescriptions/{id}/confirm` |
| 病历生成 | 是 | `VISIT_CASE` | 预问诊、初诊、结果、处置、处方、诊断 | `MedicalRecordDraft` 草稿；流式 final 先入草稿，不直接保存正式病历 | `POST /api/medical-records` 保存正式病历 |
| 检查初步报告 | 是 | `MEDICAL_TECH_TASK` | 检查订单、影像摘要、附件元数据 | `AiPreliminaryReport` | 医技结果保存或 AI 初步报告复核接口 |
| 检验初步报告 | 是 | `MEDICAL_TECH_TASK` | 检验指标、项目参考值、患者上下文 | `AiPreliminaryReport` | 医技结果保存或 AI 初步报告复核接口 |
| 影像 AI 分析 | 可流式文本，叠加层一次性返回 | `IMAGE_ATTACHMENT` | 影像元数据、示例图引用、检查任务 | `ImageAiAnalysisRecord`，含 overlay JSON | `POST /api/medical-tech/images/{imageId}/analysis/{analysisId}/review` |
| AI 医生排班 | 可流式 | `SCHEDULE_SUGGESTION_DRAFT` | 科室、日期范围、医生可用性、历史量 | `ScheduleSuggestionDraft` 和明细 | 排班草案校验与应用接口 |

`POST /api/ai/stream-sessions` 必须校验 scene 与调用角色、业务对象类型是否匹配。所有面向前端的业务编排接口在 `streamMode=true` 时必须返回统一恢复字段：`aiStreamSessionId`、`aiRecordId`、`sseUrl`、`streamAccessToken`、`streamStatusUrl`、`finalResultUrl`，并避免把业务会话 id 命名为 `sessionId`。门诊辅助诊断和医嘱建议也遵守该契约，前端可用同一 `aiStore` 执行取消、状态查询、片段补拉、final 查询和页面刷新恢复。`final` 事件只生成草稿、建议或审核记录；业务状态推进必须由对应业务确认接口完成，并引用 `aiRecordId` 或 `aiStreamSessionId`。

### AI 场景入口矩阵

| 场景 | 前端优先调用入口 | 业务服务编排入口 | `ai-service` 场景入口 | 非流式 | 流式 | 最终落库确认 |
|---|---|---|---|---|---|---|
| 预问诊 AI 追问 | `POST /api/patient/pre-consultations/{id}/ai-chat` | `patient-service` 写入患者消息、汇总会话和患者档案后调用 AI | `PRE_CONSULTATION_CHAT` 场景 | 支持，返回 AI 追问消息、摘要草稿和 `canEnterTriage` | 支持，由患者服务返回 SSE URL，final 写回 `PreConsultationMessage` | `patient-service` 更新会话摘要；`TRIAGE_READY` 后才能进入分诊，降级后可手工挂号 |
| 预问诊/分诊 | `POST /api/patient/pre-consultations/{id}/triage` | `patient-service` 汇总会话、患者档案、目录偏好后调用 AI | `POST /api/ai/scenes/triage/invoke` 或 `POST /api/ai/stream-sessions(scene=TRIAGE)`，仅服务间或受控网关 | 支持，直接返回推荐结果和摘要 | 支持，由患者服务返回 SSE URL | `patient-service` 写回 `PreConsultationSession`；挂号接口引用会话 |
| 辅助诊断 | `POST /api/outpatient/visits/{visitCaseId}/ai-diagnosis` | `outpatient-service` 汇总初诊、预问诊、历史摘要和 RAG refs，创建或复用 `DiagnosisSuggestion` | `DIAGNOSTIC_ASSIST` 场景 | 支持，返回 `diagnosisSuggestionId/aiRecordId/riskLevel/diagnosisCandidates/suggestionStatus=READY_FOR_REVIEW` | 支持，返回 `diagnosisSuggestionId/aiRecordId/aiStreamSessionId/sseUrl/streamAccessToken/streamStatusUrl/finalResultUrl/suggestionStatus=GENERATING`，final 写回建议资源 | `POST /api/outpatient/diagnoses/confirm` 引用 `diagnosisSuggestionId/finalVersion` 或手工确认诊断 |
| 检查/检验/处置建议 | `POST /api/outpatient/visits/{visitCaseId}/ai-order-suggestions` | `outpatient-service` 汇总诊断草稿、目录上下文和患者信息，创建或复用 `OrderSuggestion` | `ORDER_SUGGESTION` 场景 | 支持，返回 `orderSuggestionId/aiRecordId/suggestedOrders/suggestionStatus=READY_FOR_REVIEW` | 支持，返回 `orderSuggestionId/aiRecordId/aiStreamSessionId/sseUrl/streamAccessToken/streamStatusUrl/finalResultUrl/suggestionStatus=GENERATING`，final 写回建议资源 | `POST /api/outpatient/orders` 和 `confirm` 引用 `orderSuggestionId/finalVersion` 创建正式医嘱 |
| 处方审核/用药建议 | `POST /api/prescriptions/{id}/ai-review` | `prescription-service` 汇总处方、诊断、过敏史、检查检验结果，创建或复用 `PrescriptionAiReviewRecord` | `PRESCRIPTION_REVIEW` 场景；用药建议是 `medicationSuggestions` 子结果 | 支持，返回 `aiReviewRecordId/aiRecordId/riskLevel/warnings/suggestions/medicationSuggestions/reviewStatus=READY_FOR_CONFIRM` | 支持，返回 `aiReviewRecordId/aiRecordId/aiStreamSessionId/sseUrl/streamAccessToken/streamStatusUrl/finalResultUrl/reviewStatus=GENERATING`，final 由 `AiStreamCompletedEvent` 写回审核记录和 `medicationSuggestions` | `POST /api/prescriptions/{id}/confirm` 绑定当前处方版本的审核记录和人工说明；高风险需人工确认 |
| 病历生成 | `POST /api/medical-records/drafts/generate` | `medical-record-service` 汇总病案资料清单和医生输入，先创建或复用 `MedicalRecordDraft` | `MEDICAL_RECORD_DRAFT` 场景 | 支持，返回 `draftId/structuredContent/aiRecordId` 并落入草稿 | 支持，返回 `draftId/aiStreamSessionId/sseUrl/streamAccessToken/streamStatusUrl/finalResultUrl`，医生端逐段展示，final 由草稿回写契约幂等保存 | `PATCH /api/medical-records/drafts/{draftId}` 编辑草稿，`POST /api/medical-records` 保存正式病历 |
| 检查初步报告 | `POST /api/medical-tech/tasks/{id}/ai-preliminary-report` | `medical-tech-service` 汇总检查任务、附件和订单快照，创建或复用 `AiPreliminaryReport` | `EXAMINATION_REPORT_ASSIST` 场景 | 支持，返回 `reportId/aiRecordId/draftText/riskLevel/ragRefs/reviewStatus=READY_FOR_REVIEW` | 支持，返回 `reportId/aiRecordId/aiStreamSessionId/sseUrl/streamAccessToken/streamStatusUrl/finalResultUrl/reviewStatus=GENERATING`，final 由 `AiStreamCompletedEvent` 写回报告 | AI 初步报告复核接口采纳后生成结果草稿，最终结果保存接口发布正式结果 |
| 检验初步报告 | `POST /api/medical-tech/tasks/{id}/ai-preliminary-report` | `medical-tech-service` 汇总检验指标、参考值和患者上下文，创建或复用 `AiPreliminaryReport` | `LAB_REPORT_ASSIST` 场景 | 支持，返回 `reportId/aiRecordId/draftText/riskLevel/ragRefs/reviewStatus=READY_FOR_REVIEW` | 支持，返回 `reportId/aiRecordId/aiStreamSessionId/sseUrl/streamAccessToken/streamStatusUrl/finalResultUrl/reviewStatus=GENERATING`，final 由 `AiStreamCompletedEvent` 写回报告 | AI 初步报告复核接口采纳后生成结果草稿，最终结果保存接口发布正式结果 |
| 影像 AI 分析 | `POST /api/medical-tech/images/{imageId}/analysis` | `medical-tech-service` 传影像元数据、示例图引用和检查任务 | `IMAGE_ANALYSIS` 场景 | 支持，overlay 一次性返回 | 支持文本说明流式，overlay final 返回 | `POST /api/medical-tech/images/{imageId}/analysis/{analysisId}/review` 复核 |
| AI 医生排班 | `POST /api/catalog/schedule-suggestions` | `catalog-service` 汇总医生、科室、历史量和规则 | `SCHEDULE_SUGGESTION` 场景 | 支持，生成草案 | 支持，管理端展示生成进度 | 排班草案校验与 `apply` 写入正式排班 |
| RAG 检索测试 | `POST /api/ai/rag/retrieval-test` | 无业务推进，仅管理端或医生测试 | `RagRetrievalService` | 支持 | 不需要 | 不写业务状态，只记录测试审计 |

优先级规则：前端业务页面优先调用业务服务 BFF 或业务资源接口；`/api/ai/stream-sessions` 只用于通用流式会话创建、管理端测试或业务服务已明确授权的场景；`/api/ai/scenes/*` 是服务间场景入口，默认不让普通前端绕过业务服务直接调用。任何 AI final 都只是草稿、建议、审核或分析记录，正式业务状态只能由上表的业务确认接口写入。

## 病案归档资料清单

| 资料项 | 来源服务 | 来源对象 | 读取方式 | 完成判定 | blocking/warning | 归档快照 | 归档后补充规则 |
|---|---|---|---|---|---|---|---|
| 挂号与候诊 | `registration-service` | `Registration`、`QueueTicket` | 服务查询或事件读模型 | 挂号未取消且接诊完成 | blocking | 挂号号源、医生、科室、时间、候诊状态 | 只能补充说明，不改原始挂号事实 |
| 预问诊摘要 | `patient-service` | `PreConsultationSession` | 授权查询 | 已绑定 visit 或明确无预问诊 | warning | 主诉、症状、AI 分诊摘要、aiRecordId | 可补充人工摘要 |
| 初诊记录 | `outpatient-service` | `InitialConsultationRecord` | 本地/服务查询 | 医生已保存 | blocking | 首诊文本、体征、医生、时间 | 更正生成补充记录 |
| 检查订单与结果 | `outpatient-service`、`medical-tech-service` | `ExaminationOrder`、`ExaminationResult` | 事件读模型加详情查询 | 有检查订单则必须结果完成或已退款取消 | blocking | 订单快照、支付状态、报告摘要、附件引用 | 结果更正作为补充版本 |
| 检验订单与结果 | `outpatient-service`、`medical-tech-service` | `LabTestOrder`、`LabTestResult` | 事件读模型加详情查询 | 有检验订单则必须结果完成或已退款取消 | blocking | 订单快照、指标摘要、报告摘要 | 结果更正作为补充版本 |
| 处置记录 | `outpatient-service`、`treatment-service` | `TreatmentOrder`、`TreatmentExecutionRecord` | 事件读模型加详情查询 | 有处置订单则必须完成、退款取消或人工处理闭合 | blocking | 处置项目、执行人、执行时间、摘要、退款说明 | 可追加执行补充说明 |
| 诊断记录 | `outpatient-service` | `DiagnosisRecord` | 本地/服务查询 | 至少一个有效确诊或初步诊断 | blocking | 诊断文本、编码、依据、医生 | 更正为新版本 |
| 处方与 AI 审核 | `prescription-service` | `Prescription`、AI 审核引用 | 服务查询 | 有处方则必须确认；高风险需人工说明 | blocking | 处方明细、模板来源、aiReviewRecordId、风险级别 | 退药后补充退药事实 |
| 收费支付与退款 | `billing-service` | `ChargeBill`、`PaymentRecord`、`RefundRecord` | 服务查询或事件读模型 | 应缴费用已支付、取消或退款完成 | blocking | 收费单、支付、退款、发票摘要 | 日结不改变病案，仅补充财务说明 |
| 发药 | `pharmacy-service` | `DispenseRecord` | 事件读模型加详情查询 | 已支付处方必须发药、退药或取消 | blocking | 发药人、时间、药品快照、退药状态 | 退药作为补充资料 |
| 正式病历 | `medical-record-service` | `MedicalRecord` | 本地查询 | 医生已确认保存 | blocking | 病历结构化内容、医生、确认时间 | 补充记录，不覆盖已归档文本 |
| AI 相关记录 | `ai-service` | `AiInteractionRecord` | 服务查询 | AI 调用失败不阻止主流程，需记录降级 | warning | 场景、promptVersion、modelConfig、ragRefs、degraded | 可补充 AI 调用说明 |
| 通知投递 | `notification-service` | `NotificationRecord` | 服务查询 | 通知失败不影响医疗事实 | warning | 关键通知摘要、投递状态 | 可重放通知，不改病案状态 |

归档检查响应必须返回 `materials`、`blockingItems` 和 `warningItems`。每个缺项包含 `materialType`、`sourceService`、`sourceObjectId`、`currentStatus`、`requiredStatus`、`message`、`actionHint` 和 `jumpRef`，前端可直接展示并跳转处理。

### 病案归档资料来源策略

`medical-record-service` 对归档资料采用混合读取策略：工作台预览和缺项提示优先使用本服务事件读模型；正式归档动作必须对 blocking 资料实时调用事实源服务校验，warning 资料允许使用读模型并记录最大滞后。服务间查询均走 Feign/service token，超时默认 2 秒，重试默认 2 次；重试后仍失败时，blocking 资料按 `SOURCE_UNAVAILABLE_BLOCKING` 阻止归档，warning 资料按 `SOURCE_UNAVAILABLE_WARNING` 允许医生确认后归档。

| 资料项 | 事实源服务 | 推荐读取方式 | 服务间 API | 读模型事件 | 最大滞后 | 读取失败规则 | 重试策略 |
|---|---|---|---|---|---|---|---|
| 挂号与候诊 | `registration-service` | 正式归档实时查询，预览用读模型 | `GET /api/registrations/{registrationId}` | `RegistrationPaidEvent`、`QueueChangedEvent`、`RegistrationCancelledEvent` | 30 秒 | blocking，无法确认接诊完成时不允许归档 | Feign 超时后重试 2 次，仍失败进入 blocking |
| 预问诊摘要 | `patient-service` | 授权实时查询优先，读模型兜底 | `GET /api/patient/pre-consultations/{id}/doctor-summary` | `VisitCaseCreatedEvent` 绑定读模型 | 5 分钟 | warning，缺失摘要不阻止归档但记录原因 | 重试 1 次，失败写 warning |
| 初诊与诊断 | `outpatient-service` | 本地 visit 引用加实时查询 | `GET /api/outpatient/visits/{visitCaseId}`、`GET /api/outpatient/visits/{visitCaseId}/overview`、`GET /api/outpatient/visits/{visitCaseId}/diagnoses`、`GET /api/outpatient/diagnoses/{diagnosisId}` | 本服务本地事实或 `LocalVisitOverviewUpdatedEvent` | 0 秒 | blocking，缺初诊或当前有效诊断不允许归档；诊断版本不可读时不使用概览兜底 | 本地查询无重试，跨服务查询重试 2 次 |
| 检查/检验订单 | `outpatient-service` | 正式归档实时查询订单，事件读模型辅助 | `GET /api/outpatient/orders/{id}` | `MedicalOrderConfirmedEvent`、退款/任务事件 | 30 秒 | blocking，订单状态未知不允许归档 | 重试 2 次，失败进入 blocking |
| 医技任务与结果 | `medical-tech-service` | 正式归档实时查询任务和结果 | `GET /api/medical-tech/tasks/{taskId}`、`GET /api/medical-tech/results/{resultId}` | `MedicalTechTaskCreatedEvent`、`MedicalTechTaskCompletedEvent`、`MedicalTechTaskCancelledEvent` | 30 秒 | blocking，结果或取消事实无法确认不允许归档 | 重试 2 次；若结果附件读取失败但结果文本可读，则附件 warning |
| 影像附件与 AI 分析 | `medical-tech-service` | 结果归档实时查询附件元数据，内容不强制下载 | `GET /api/medical-tech/tasks/{taskId}/images`、`GET /api/medical-tech/images/{imageId}` | 医技结果完成事件携带附件摘要 | 5 分钟 | 影像元数据缺失为 warning；结果依赖的关键附件缺失为 blocking | 元数据重试 2 次；内容 URL 失败可后续补充 |
| 处置订单与执行 | `outpatient-service`、`treatment-service` | 订单实时查询，执行任务/人工闭合实时查询 | `GET /api/outpatient/orders/{id}`、`GET /api/treatment/tasks/{taskId}`、`GET /api/treatment/execution-records/{recordId}`、`GET /api/treatment/manual-reviews/{id}` | `TreatmentTaskCreatedEvent`、`TreatmentCompletedEvent`、`TreatmentManualReviewResolvedEvent` | 30 秒 | blocking，执行未闭合或 `allowArchive=false` 不允许归档 | 重试 2 次；人工闭合事件死信需运维处理 |
| 处方与 AI 审核 | `prescription-service` | 正式归档实时查询处方详情 | `GET /api/prescriptions/{id}`、`GET /api/prescriptions/{id}/ai-review-records` | `PrescriptionConfirmedEvent`、`PrescriptionPaidEvent`、发药/退药事件 | 30 秒 | blocking，高风险缺人工说明或状态未知不允许归档 | 重试 2 次，失败进入 blocking |
| 收费支付与退款 | `billing-service` | 正式归档实时查询费用和退款 | `GET /api/billing/charge-bills/{id}`、`GET /api/billing/refunds/{id}` | `ChargeBillCreatedEvent`、`PaymentSucceededEvent`、`RefundSucceededEvent`、`RefundManuallyClosedEvent` | 30 秒 | blocking，费用未闭合或退款处理中不允许归档；`MANUAL_CLOSED` 仅在 `allowArchive=true` 且有财务说明时解除 blocking | 重试 2 次；日结详情失败不阻止医疗归档，仅 warning |
| 发药与退药 | `pharmacy-service` | 正式归档实时查询发药和退药详情 | `GET /api/pharmacy/dispenses/{id}`、`GET /api/pharmacy/returns/{id}` | `PrescriptionPaidEvent`、`DispenseCompletedEvent`、`PharmacyReturnRequestedEvent`、`PharmacyReturnCompletedEvent` | 30 秒 | blocking，待发药或退药中不允许归档；退药完成可归档 | 重试 2 次，失败进入 blocking |
| 正式病历 | `medical-record-service` | 本地强一致查询 | `GET /api/medical-records/{id}` | 本地保存事件 | 0 秒 | blocking，正式病历缺失不允许归档 | 本地查询无网络重试 |
| AI 记录 | `ai-service` | 读模型加按需实时查询 | `GET /api/ai/records`、`GET /api/ai/records/{aiRecordId}` 或流式 final 查询 | `AiStreamCompletedEvent`、`AiHighRiskDetectedEvent` | 5 分钟 | warning，AI 降级、RAG 未命中或查询失败不阻止人工确认后的归档；若业务资料必须引用 AI 审核则由处方/医技事实源校验人工确认 | 重试 1 次，失败写 warning |
| 通知投递 | `notification-service` | 读模型或通知服务查询 | `GET /api/notifications` 管理过滤或内部通知详情 | `NotificationRequestedEvent` 和业务事件 | 5 分钟 | warning，通知不是医疗事实源 | 不重试或异步补拉 |
| Outbox/Inbox | `ops-service` 聚合各服务 | 统一运维 API 查询当前 visit 相关死信 | `GET /api/ops/events/dead-letters?visitCaseId=...` | 各服务运维表，经 `ops-service` 聚合 | 30 秒 | 影响当前 visit 的 dead-letter 为 blocking；聚合部分失败且涉及事实源服务时 blocking；明确不影响事实的可人工跳过 | 运维重放或跳过后重新归档检查 |

### 病案归档边界状态映射

| 资料项 | 状态来源 | 状态字段 | currentStatus | 归档级别 | requiredStatus | actionHint | jumpRef | 归档后补充规则 |
|---|---|---|---|---|---|---|---|---|
| 挂号 | `registration-service` | `Registration.status` | `CREATED`、`WAIT_PAY_BILL_PENDING`、`WAIT_PAY`、`PAID`、`QUEUED`、`VISITING` | blocking | 完整就诊要求 `COMPLETED`；未形成 visit 的取消挂号要求 `CANCELLED` | 完成缴费、接诊并结束就诊，或取消挂号 | `registration.detail` | 不允许归档 |
| 候诊 | `registration-service` | `QueueTicket.status` | `WAITING`、`CALLED`、`PASSED`、`RECALLED`、`IN_VISIT` | blocking | `FINISHED` 或 `CANCELLED` | 完成接诊和候诊结束 | `registration.queue.detail` | 不允许归档 |
| 挂号取消 | `registration-service` | `Registration.status` + `VisitCase` 是否存在 | `CANCELLED` 且未形成 `VisitCase` | pass | `CANCELLED` | 无需归档为完整就诊，只保留挂号取消记录 | `registration.detail` | 作为患者历史挂号记录，不生成完整病案 |
| 挂号退号人工处理 | `registration-service` | `Registration.status` + `RegistrationCancelManualReview.allowArchive` | `MANUAL_REVIEW_REQUIRED` | blocking | `CANCELLED` 或 `COMPLETED/PAID/QUEUED/VISITING` 且人工结论允许继续处理；归档要求 `allowArchive=true` 且就诊链路最终闭合 | 完成退号人工处理闭合，必要时补充财务引用或恢复候诊/就诊状态 | `registration.cancel-manual-review` | 人工结论和财务引用作为病案补充或 warning 保存 |
| 候诊完成 | `registration-service` | `QueueTicket.status` | `FINISHED` | pass | `FINISHED` | 无 | `outpatient.visit.overview` | 挂号事实只读保存 |
| 检查订单 | `outpatient-service` | `ExaminationOrder.status` | `DRAFT`、`CONFIRMED`、`WAIT_PAY` | blocking | `RESULT_COMPLETED`、`CANCELLED` 或 `REFUNDED` | 确认缴费并完成检查，或取消/退款闭合 | `outpatient.order.detail` | 不允许归档 |
| 检查任务 | `medical-tech-service` | `MedicalTechTask.status` | `PENDING`、`ACCEPTED`、`IN_PROGRESS`、`RESULT_DRAFT` | blocking | `COMPLETED` 或 `CANCELLED` | 完成检查任务并保存正式结果，或退款取消 | `medical-tech.task.detail` | 不允许归档 |
| 检查退款取消 | `outpatient-service` + `medical-tech-service` | `ExaminationOrder.status` + `MedicalTechTask.status` | `REFUNDED` + `CANCELLED` | pass | `REFUNDED` + `CANCELLED` | 无 | `medical-tech.task.detail` | 保存取消原因和退款快照 |
| 检查结果 | `medical-tech-service` | `ExaminationResult.status` | `COMPLETED` | pass | `COMPLETED` | 无 | `medical-tech.result.detail` | 归档后结果更正追加补充版本 |
| 检验订单 | `outpatient-service` | `LabTestOrder.status` | `DRAFT`、`CONFIRMED`、`WAIT_PAY` | blocking | `RESULT_COMPLETED`、`CANCELLED` 或 `REFUNDED` | 确认缴费并完成检验，或取消/退款闭合 | `outpatient.order.detail` | 不允许归档 |
| 检验任务 | `medical-tech-service` | `MedicalTechTask.status` | `PENDING`、`ACCEPTED`、`IN_PROGRESS`、`RESULT_DRAFT` | blocking | `COMPLETED` 或 `CANCELLED` | 完成检验任务并保存正式结果，或退款取消 | `medical-tech.task.detail` | 不允许归档 |
| 检验退款取消 | `outpatient-service` + `medical-tech-service` | `LabTestOrder.status` + `MedicalTechTask.status` | `REFUNDED` + `CANCELLED` | pass | `REFUNDED` + `CANCELLED` | 无 | `medical-tech.task.detail` | 保存取消原因和退款快照 |
| 检验结果 | `medical-tech-service` | `LabTestResult.status` | `COMPLETED` | pass | `COMPLETED` | 无 | `medical-tech.result.detail` | 归档后结果更正追加补充版本 |
| 处方草稿 | `prescription-service` | `Prescription.status` + 当前 `PrescriptionAiReviewRecord.reviewStatus` | `Prescription.status=DRAFT`，无论是否已有 `READY_FOR_CONFIRM` 审核记录 | warning | `Prescription.status=CONFIRMED/WAIT_PAY/PAID/DISPENSING/DISPENSED` 或 `WITHDRAWN`；确认前必须绑定当前版本 `reviewStatus=READY_FOR_CONFIRM` 的审核记录 | 医生确认处方或撤回草稿；若明细变更则旧审核置为 `SUPERSEDED` 并重新审核 | `prescription.detail` | 未确认草稿不作为正式治疗资料；审核完成度不写入处方主状态 |
| 处方支付 | `prescription-service` | `Prescription.status` | `CONFIRMED`、`WAIT_PAY` | blocking | `PAID`、`DISPENSED`、`WITHDRAWN` 或 `REFUNDED` | 完成支付，或撤回/退款闭合 | `billing.charge.detail` | 不允许归档 |
| 处方发药 | `prescription-service` | `Prescription.status` | `PAID`、`DISPENSING` | blocking | `DISPENSED` 或 `REFUNDED` | 药房完成发药，或未发药退款闭合 | `pharmacy.dispense.detail` | 不允许归档 |
| 处方退款 | `prescription-service` | `Prescription.status` | `REFUNDING` | blocking | `REFUNDED` 或恢复可处理状态 | 等待退款成功、驳回或人工处理 | `billing.refund.detail` | 不允许归档 |
| 处方终态 | `prescription-service` | `Prescription.status` | `DISPENSED`、`REFUNDED`、`WITHDRAWN` | pass | 当前终态；`REFUNDED` 必须由 `PrescriptionRefundCompletedEvent` 或同等事实闭合 | 无 | `prescription.detail` | 退药后追加补充资料 |
| 发药主状态 | `pharmacy-service` | `DispenseRecord.status` | `PENDING`、`PREPARING`、`READY` | blocking | `DISPENSED` 或 `CANCELLED` | 完成发药或取消未发药 | `pharmacy.dispense.detail` | 不允许归档 |
| 发药完成 | `pharmacy-service` | `DispenseRecord.status` | `DISPENSED` | pass | `DISPENSED` | 无 | `pharmacy.dispense.detail` | 后续退药作为病案补充 |
| 退药处理中 | `pharmacy-service` | `DispenseRecord.dispenseReturnStatus` | `RETURN_REQUESTED` | blocking | `PARTIAL_RETURNED`、`RETURNED` 或 `RETURN_CANCELLED` | 完成退药退款或取消退药 | `pharmacy.return.detail` | 不允许归档 |
| 退药终态 | `pharmacy-service` | `DispenseRecord.dispenseReturnStatus` | `PARTIAL_RETURNED`、`RETURNED`、`RETURN_CANCELLED` | pass | 当前退药终态 | 无 | `pharmacy.return.detail` | 保存退药或取消快照 |
| 病历草稿未确认 | `medical-record-service` | `MedicalRecordDraft.status` + `MedicalRecord` 是否存在 | `AI_GENERATING`、`AI_DRAFT`、`EDITING`、`READY_FOR_CONFIRM` 且不存在 `MedicalRecord.status=CONFIRMED` | blocking | 存在 `MedicalRecord.status=CONFIRMED` 的正式病历 | 完成 AI final 回写、医生编辑并确认保存正式病历 | `medical-record.editor` | 草稿不进入正式归档，只作为确认前工作痕迹 |
| 正式病历缺失 | `medical-record-service` | `MedicalRecord.status` 或记录是否存在 | `MISSING`、`VOIDED` | blocking | `CONFIRMED` | 医生确认并保存正式病历；作废后需重新确认替代正式病历 | `medical-record.editor` | 不允许归档 |
| 正式病历确认 | `medical-record-service` | `MedicalRecord.status` | `CONFIRMED`、`ARCHIVED_READONLY`、`SUPPLEMENTED` | pass | 归档前接受 `CONFIRMED`；归档后为 `ARCHIVED_READONLY` 或 `SUPPLEMENTED` | 无 | `medical-record.detail` | 归档后修改只能走补充记录 |
| 病案检查 | `medical-record-service` | `CaseArchive.status` | `OPEN`、`CHECKING` | warning | `READY` | 执行完整性检查 | `case-archive.check` | 不直接归档 |
| 病案阻塞 | `medical-record-service` | `CaseArchive.status` | `BLOCKED` | blocking | `READY` | 处理所有 blocking 资料项 | `case-archive.check` | 不允许归档 |
| 病案就绪 | `medical-record-service` | `CaseArchive.status` | `READY` | pass | `ARCHIVED` | 确认 warning 后归档 | `case-archive.archive` | 归档动作生成快照 |
| 病案归档 | `medical-record-service` | `CaseArchive.status` | `ARCHIVED`、`SUPPLEMENTED` | pass | 当前终态 | 无 | `case-archive.detail` | 只能追加补充，不覆盖归档快照 |
| 退款处理中 | `billing-service` | `RefundRecord.status` | `APPLIED`、`CONFIRMED`、`PROCESSING`、`FAILED` | blocking | `SUCCEEDED`、`REJECTED` 或 `MANUAL_CLOSED` | 等待退款成功、驳回、重试或人工关闭失败退款 | `billing.refund.detail` | 不允许归档，除非管理员人工关闭并写入补充说明 |
| 退款终态 | `billing-service` | `RefundRecord.status` | `SUCCEEDED`、`REJECTED`、`MANUAL_CLOSED` | pass 或 warning | 当前终态；`MANUAL_CLOSED` 要求 `allowArchive=true` 和 `financialNote` | 无 | `billing.refund.detail` | 成功、驳回或人工关闭快照进入病案；人工关闭不视为退款成功 |
| 处置执行 | `treatment-service` | `TreatmentExecutionTask.status` | `IN_PROGRESS`、`CANCEL_REQUESTED` | blocking | `COMPLETED`、`CANCELLED` 或 `MANUAL_REVIEW_RESOLVED` | 完成处置或等待退款取消 | `treatment.task.detail` | 不允许归档 |
| 处置人工处理 | `treatment-service` | `TreatmentExecutionTask.status` + `TreatmentManualReviewRecord.allowArchive` | `MANUAL_REVIEW_REQUIRED` | blocking | `MANUAL_REVIEW_RESOLVED` 且 `allowArchive=true` | 完成人工处理闭合 | `treatment.manual-review` | `allowArchive=true` 后可解除 blocking |
| 处置已完成退款 | `treatment-service` + `billing-service` | `TreatmentExecutionTask.status` + `RefundRecord.status` | `COMPLETED` + `SUCCEEDED/MANUAL_CLOSED/REJECTED` | warning | 财务调整或人工财务说明已记录 | 确认财务调整或人工关闭说明 | `billing.refund.detail` | 作为归档后财务补充，不回滚执行事实 |
| 医技取消 | `medical-tech-service` | `MedicalTechTask.status` | `CANCELLED` | warning | `CANCELLED` 且退款闭合 | 确认取消原因和退款状态 | `medical-tech.task.detail` | 取消原因、退款结果作为资料项保存 |
| 医技结果更正 | `medical-tech-service` | `ExaminationResult.status` 或 `LabTestResult.status` | `CORRECTED` 或存在更正版本 | warning | 最新有效版本可读 | 查看最新有效版本 | `medical-tech.result.detail` | 归档后更正只追加 `CaseArchiveSupplement` |
| Outbox | 各服务 | `outbox_event.status` + `outbox_delivery.deliveryStatus` | `FAILED`、`DEAD_LETTERED`，或 HTTP poller 下影响当前 visit 的订阅方 `outbox_delivery.deliveryStatus` 未成功且未被人工跳过 | blocking | `outbox_event.status=PUBLISHED`，且 HTTP poller 多订阅方中影响当前 visit 的相关 `outbox_delivery.deliveryStatus` 全部成功或带 `manualSkip=true` 且 `archiveImpact=NON_BLOCKING/BLOCKING_ACCEPTED` | 管理端重放失败 handler 或标记跳过 | `ops.event.dlq` | 未处理前不允许归档；跳过需保留 handler 级运维审计和归档风险说明 |
| Inbox | 各服务 | `inbox_event.status` | `FAILED`、`DEAD_LETTERED` 且影响当前 visit | blocking | `PROCESSED` 或 `SKIPPED_OLD_VERSION`；人工跳过不改写为未定义状态，只通过 `manualSkip=true`、`skipReason`、`archiveImpact`、`skippedBy`、`skippedAt` 表达 | 管理端重放或标记跳过 | `ops.event.dlq` | 未处理前不允许归档；人工跳过是否解除 blocking 只看 `archiveImpact` |
| AI | `ai-service` | `AiInteractionRecord.degraded`、`parseStatus`、`ragRefs` | `degraded=true`、`DEGRADED_COMPLETED`、RAG 未命中 | warning | 业务人员人工确认 | 医生确认人工判断 | `ai.record.detail` | AI 降级不阻塞，但需保留人工确认说明 |
| 通知 | `notification-service` | `NotificationDelivery.status` | 投递失败 | warning | REST 可补拉或通知非事实源 | REST 补拉或忽略通知失败 | `notification.detail` | 通知失败不阻塞，记录失败摘要 |

## Spring AI 集成设计

`ai-service` 使用 Spring AI 管理模型提供商、Prompt、Embedding、VectorStore 和流式输出。`SpringAiConfig` 从配置中心或 `application.yml` 读取 provider、model、base-url、api-key、timeout、temperature、stream-enabled、rag-enabled、profile、embedding-model、vector-store。业务服务只调用 `ai-service` 的 REST 或 Feign API，不使用裸 HTTP Client 调模型。

分诊、辅助诊断、医嘱建议、处方审核、病历生成、检查初步报告、检验初步报告、影像分析和排班建议都通过场景化 `AiScenarioService` 组织。每个场景先加载已发布的 Prompt 模板版本，再按配置执行 RAG 检索，随后调用 Spring AI `ChatClient` 或 `ChatModel`，最后进行结构化输出解析和记录落库。

结构化输出优先使用 Spring AI 的结构化输出能力或项目内 JSON schema 校验。解析失败时保留原始文本、parseStatus 和 degraded 标记，前端展示可读文本并允许人工继续。模型超时、限流或不可用时，`ChatModelAdapter` 生成可演示的降级结果，业务主流程不被 AI 故障阻断。

RAG 链路由知识文档导入、切分、Embedding、向量索引、检索测试和命中展示组成。`KnowledgeDocument` 保存原始文档，`KnowledgeChunk` 保存片段和元数据，`EmbeddingJob` 负责批处理状态，`VectorIndexMetadata` 记录向量库版本。AI 调用记录保存 knowledgeBaseVersion、chunkRefs、score、promptVersion 和 ragContextSnapshotRef。

流式调用时，`ai-service` 将 Spring AI streaming token 映射为 SSE 事件并持久化 `AiStreamFragment`。模型不支持真实 streaming 时，模拟流式适配器按段拆分完整结果，仍输出相同事件模型。前端 `aiStore` 按 sessionId、aiRecordId 和 sequence 缓存分段，支持取消、重连后补齐最终结果和手动降级继续。

## WebSocket 通知设计

通知统一落在 `notification-service`。业务服务不直接维护 WebSocket session，而是发布 `NotificationRequestedEvent` 或被通知服务订阅的业务事件。`NotificationRequestedEvent.payload` 使用 `NotificationRequestedPayload` 值对象承载来源事件或来源动作、通知类型、幂等键、目标用户、角色、科室或 visitCase 信息；通知服务据此生成 `NotificationRecord`，再向在线会话推送。

`NotificationRequestedPayload` 的最小可编码示例如下：`AI_HIGH_RISK` 必须由 `ai-service` 以事件来源发布，payload 至少包含 `sourceEventId={AiHighRiskDetectedEvent.eventId}`、`sourceEventType=AiHighRiskDetectedEvent`、`sourceService=ai-service`、`notificationType=AI_HIGH_RISK`、`dedupeKey={sourceEventId}:AI_HIGH_RISK`、`targetUsers` 或 `targetRoles`、`payload.aiRecordId/scene/riskLevel/businessObjectRef`，且不得包含 `sourceActionId/sourceCommandId`；`CASE_ARCHIVE_READY` 必须由 `medical-record-service` 以动作来源发布，payload 至少包含 `sourceService=medical-record-service`、`sourceActionId=archive-check:{visitCaseId}:{checkVersion}` 或等价 `sourceCommandId`、`notificationType=CASE_ARCHIVE_READY`、`dedupeKey=medical-record-service:{sourceActionId}:CASE_ARCHIVE_READY`、`targetUsers/targetRoles`、`payload.visitCaseId/blockingCount/warningCount`，且不得包含 `sourceEventId/sourceEventType`；`AI_SCHEDULE_DRAFT_COMPLETED` 必须由 `catalog-service` 以动作来源发布，payload 至少包含 `sourceService=catalog-service`、`sourceActionId=schedule-draft-final:{draftId}:{finalVersion}`、`notificationType=AI_SCHEDULE_DRAFT_COMPLETED`、`dedupeKey=catalog-service:{sourceActionId}:AI_SCHEDULE_DRAFT_COMPLETED`、`targetUsers/targetRoles`、`payload.draftId/generationStatus/conflictCount`，且不得包含 `sourceEventId/sourceEventType`；`MEDICAL_RECORD_DRAFT_COMPLETED` 必须使用 `sourceActionId=medical-record-draft-final:{draftId}:{finalVersion}`；`IMAGE_ANALYSIS_COMPLETED` 必须使用 `sourceActionId=image-analysis-final:{analysisId}:{finalVersion}`。AI completion 通知的默认 `dedupeKey` 均由固定 `sourceActionId` 派生。契约测试必须构造缺来源、非法 producer、事件来源和动作来源冲突三类失败样例，并断言生产方进入可重试失败或死信、`notification-service` 不落表。

权限变化不属于普通通知体系。`PermissionChangedEvent` 只由 `api-gateway` 和各业务服务消费，用于权限缓存失效、旧 token 拒绝或权限快照刷新；`notification-service` 不订阅该事件，不写 `NotificationRecord` 或 `NotificationDelivery`，不影响未读数，也不进入 REST 通知补拉列表。若需要在线前端立即响应，网关在独立会话控制通道 `/ws/session-control` 发送 `AUTH_PERMISSION_REFRESH` 控制消息，目标账号优先来自 `affectedAccountIds`，缺失时由网关按 `roleId + permissionsVersion` 向 `auth-service` 查询受影响账号或仅依赖下一次接口权限版本校验兜底；控制消息幂等键为 `permission:{roleId}:{permissionsVersion}:{accountId}`。前端收到后由 `authStore` 和 `permissionStore` 调用 `GET /api/auth/me` 或 `GET /api/auth/permissions` 刷新权限，必要时再调用 refresh 获取新 token；该控制消息不展示在通知列表，不产生已读状态。

`/ws/session-control` 由 `api-gateway` 本地 WebSocket handler 承载，不转发到 `notification-service`，部署端口与网关 HTTP 端口一致。握手 URL 固定为 `/ws/session-control?access_token=...`，也允许浏览器支持时通过 `Authorization` 或 `Sec-WebSocket-Protocol` 传 token；网关必须校验 JWT 签名、过期时间、tokenVersion、permissionsVersion 和账号状态，并把 session 绑定到 `accountId + clientSessionId`。该通道只发送会话控制消息，不接收业务命令，不落 `NotificationRecord`，只写网关运行审计或安全审计。消息 schema 固定为 `type`、`messageId`、`accountId`、`permissionsVersion`、`tokenVersion` 可选、`reason`、`issuedAt`、`dedupeKey`、`traceId`、`payload`；`AUTH_PERMISSION_REFRESH` 的 payload 至少包含 `roleId`、`changedPermissions` 摘要、`requiredAction=REFRESH_PERMISSIONS/REFRESH_TOKEN/RELOGIN`。心跳使用 WebSocket ping/pong 或应用层 `{type=PING/PONG}`，默认 30 秒一次，连续 2 次失败关闭。断线重连由 `sessionControlStore` 使用指数退避重建连接；重连后先调用 `GET /api/auth/me?includePermissions=true` 获取最新 `permissionsVersion/tokenVersion`，若本地版本落后则触发权限刷新或 refresh，避免控制消息丢失。`/ws/session-control` 与 `/ws/notifications` 并存：前者归 `sessionControlStore` 和 `authStore/permissionStore` 管理，只处理会话与权限；后者归 `notificationStore` 管理，只处理业务通知、未读数和 REST 补拉。

通知类型包括候诊叫号、过号、队列变化、支付成功、退款状态变化、检查检验结果完成、处置任务创建、处置完成、AI 高风险审核、处方待支付、发药完成、退药退款、病案可归档、AI 排班草案完成、日结生成完成。payload 只包含跳转所需的业务 id 和摘要，不传递敏感完整病历。

`/ws/notifications` 握手阶段校验 JWT。订阅 topic 包括 `user:{id}`、`role:{role}`、`department:{id}`、`visit:{visitCaseId}`。服务端维护心跳和断线清理。前端断线后用最后收到的 eventId 或 cursor 调用通知补拉接口，避免丢消息。

通知幂等以 `dedupeKey + target` 为准。事件触发通知的 `dedupeKey` 默认由 `{sourceEventId}:{notificationType}` 组成；非事件触发通知默认由 `{sourceService}:{sourceActionId 或 sourceCommandId}:{notificationType}` 组成。`dedupeKey` 是通知请求级去重键，不包含 target、角色、风险等级、标题或业务展示字段；`notification-service` 只在展开投递时用 `dedupeKey + target` 建立用户维度唯一约束。`NotificationRecord` 必须落 `sourceEventId/sourceEventType/sourceService/sourceActionId/sourceCommandId/notificationType/dedupeKey` 中适用的来源字段，并保存 `sourceKind=EVENT/ACTION` 便于补拉、审计和重复请求去重。同一来源同一通知类型对同一用户只生成一条有效通知。已读状态按用户维度保存，角色广播通知按接收用户展开 `NotificationDelivery`。

### 通知触发矩阵

同一业务事件只能有一条通知生成路径：若矩阵规定由 `notification-service` 直接消费业务事件生成通知，业务服务不得再为同一动作发布 `NotificationRequestedEvent`；若矩阵规定业务服务显式发布 `NotificationRequestedEvent`，`notification-service` 不再直接从同源业务事件生成同类型通知，只消费请求事件落表和推送。通知触发矩阵是唯一通知生成清单，事件目录覆盖矩阵中“通知投递=是”的事件必须在本矩阵逐项出现；若某个事件不独立生成通知，覆盖矩阵必须标为“否”或在本矩阵说明“仅读模型/被同类通知合并覆盖”。所有需要补拉、审计或未读数统计的通知必须落 `NotificationRecord` 和用户维度 `NotificationDelivery`。

| 通知类型 | source event | 生成路径 | 目标用户/角色计算 | 幂等键 | 落表 | WebSocket | REST 补拉展示字段 |
|---|---|---|---|---|---|---|---|
| 挂号创建待缴费合并提醒 | `RegistrationCreatedEvent` | 不独立生成普通通知；若挂号收费单已创建，由 `ChargeBillCreatedEvent(businessType=REGISTRATION)` 的待缴费提醒合并覆盖；若挂号进入 `WAIT_PAY_BILL_PENDING`，只刷新患者挂号读模型和前端待补偿状态 | 患者账号 | 合并到 `PAY_PENDING` 或仅读模型 | 否，合并覆盖时由收费单通知落表 | 否，合并覆盖时由收费单通知推送 | `registrationId`、`chargeBillPending` 只在挂号详情展示 |
| 挂号支付/候诊创建合并提醒 | `RegistrationPaidEvent` | 不独立生成普通通知；支付成功由 `PaymentSucceededEvent(REGISTRATION)` 通知覆盖，候诊变化由 `QueueChangedEvent` 覆盖 | 患者账号、医生队列 topic | 合并到 `PAY_SUCCEEDED` 或队列通知 | 否，合并覆盖 | 否，合并覆盖 | `registrationId`、`queueTicketId` 在候诊详情展示 |
| 挂号取消 | `RegistrationCancelledEvent` | `notification-service` 直接消费业务事件 | 患者账号、接诊医生账号或收费员负责人按 cancelPath | `registrationId + cancelPath + target` | 是 | 是 | `registrationId`、`cancelPath`、`refundRecordId` 可选、`manualReviewId` 可选 |
| 待缴费提醒 | `ChargeBillCreatedEvent` | `notification-service` 直接消费业务事件 | `patientId` 对应患者账号；收费员工作台按角色查询不展开个人通知 | `chargeBillId + patientAccountId + PAY_PENDING` | 是 | 是 | `chargeBillId`、`businessType`、`amount`、`createdAt`、`jumpRef=billing.pay` |
| 收费单取消 | `ChargeBillCancelledEvent` | `notification-service` 直接消费业务事件 | 患者账号、来源业务操作者；未支付撤回场景通知接诊医生或收费员按业务类型可选 | `chargeBillId + businessType + target + CANCELLED` | 是 | 是 | `chargeBillId`、`businessType`、`businessId`、`cancelReason` |
| 支付成功 | `PaymentSucceededEvent` | `notification-service` 直接消费业务事件 | 患者账号；若 businessType 为检查/检验/处置/处方，同时通知接诊医生工作台 topic | `paymentRecordId + target + PAY_SUCCEEDED` | 是 | 是 | `paymentRecordId`、`businessType`、`amount`、`paidAt` |
| 候诊叫号/过号/重叫 | `QueueChangedEvent` | `notification-service` 直接消费业务事件 | 患者账号、当前医生账号、科室候诊屏 topic | `queueTicketId + newStatus + target` | 是 | 是 | `queueTicketId`、`queueNo`、`newStatus`、`doctorName`、`departmentName` |
| 就诊创建/接诊授权 | `VisitCaseCreatedEvent` | `notification-service` 直接消费业务事件 | 接诊医生账号、患者账号 | `visitCaseId + target + VISIT_CREATED` | 是 | 是 | `visitCaseId`、`registrationId`、`doctorName`、`departmentName` |
| 医嘱待缴费 | `MedicalOrderConfirmedEvent` | `notification-service` 直接消费业务事件 | 患者账号；收费员不展开通知，只通过费用列表查看 | `orderId + orderType + patientAccountId + ORDER_WAIT_PAY` | 是 | 是 | `orderId`、`orderType`、`amount`、`clinicalPurpose` |
| 医技任务创建 | `MedicalTechTaskCreatedEvent` | `notification-service` 直接消费业务事件 | 执行科室角色 topic、可执行医技人员账号；患者账号可选显示待检查/检验 | `taskId + target + MEDICAL_TECH_TASK` | 是 | 是 | `taskId`、`orderType`、`itemName`、`patientName`、`jumpRef=medical-tech.task` |
| 医技结果完成/取消 | `MedicalTechTaskCompletedEvent`、`MedicalTechTaskCancelledEvent` | `notification-service` 直接消费业务事件 | 接诊医生账号、患者账号 | `taskId + eventType + target` | 是 | 是 | `taskId`、`orderType`、`resultId` 可选、`status` |
| 处置任务创建/完成/取消 | `TreatmentTaskCreatedEvent`、`TreatmentCompletedEvent`、`TreatmentCancelledEvent` | `notification-service` 直接消费业务事件 | 处置人员角色 topic、接诊医生账号、患者账号 | `treatmentTaskId + eventType + target` | 是 | 是 | `taskId`、`treatmentOrderId`、`status`、`itemName` |
| 处置执行记录更正 | `TreatmentExecutionRecordCorrectedEvent` | `notification-service` 直接消费业务事件 | 接诊医生账号、患者账号、病案管理员角色按归档状态可选 | `correctionId + newRecordId + target + TREATMENT_RECORD_CORRECTED` | 是 | 是 | `correctionId`、`taskId`、`treatmentOrderId`、`newRecordId`、`voidedRecordId`、`correctedAt`、`jumpRef=treatment.execution-record` |
| 处置人工处理闭合 | `TreatmentManualReviewResolvedEvent` | `notification-service` 直接消费业务事件 | 接诊医生、收费员负责人、患者账号按结论可选 | `manualReviewId + version + target` | 是 | 是 | `manualReviewId`、`conclusion`、`allowArchive`、`jumpRef=treatment.manual-review` |
| 处方待支付/撤回 | `PrescriptionConfirmedEvent`、`PrescriptionWithdrawnEvent` | `notification-service` 直接消费业务事件 | 患者账号、接诊医生账号 | `prescriptionId + eventType + target` | 是 | 是 | `prescriptionId`、`status`、`amount` 可选、`jumpRef=prescription.detail` |
| 处方已支付待发药 | `PrescriptionPaidEvent` | `notification-service` 直接消费业务事件 | 药房角色 topic、患者账号 | `prescriptionId + paymentRecordId + target + DISPENSE_PENDING` | 是 | 是 | `prescriptionId`、`paymentRecordId`、`patientName`、`jumpRef=pharmacy.dispense` |
| 处方退款闭合 | `PrescriptionRefundCompletedEvent` | `notification-service` 直接消费业务事件 | 患者账号、接诊医生账号、收费员负责人按 businessType 可选 | `prescriptionId + refundRecordId + target + PRESCRIPTION_REFUND_COMPLETED` | 是 | 是 | `prescriptionId`、`refundRecordId`、`chargeBillId`、`dispenseRecordId` 可选、`status=REFUNDED`、`jumpRef=prescription.detail` |
| 发药完成/取消 | `DispenseCompletedEvent`、`DispenseCancelledEvent` | `notification-service` 直接消费业务事件 | 患者账号、接诊医生账号 | `dispenseId + eventType + target` | 是 | 是 | `dispenseId`、`prescriptionId`、`status`、`dispensedAt` 可选 |
| 退款申请与退款进度 | `RefundAppliedEvent`、`RefundSucceededEvent`、`RefundRejectedEvent`、`RefundManuallyClosedEvent` | `notification-service` 直接消费业务事件 | 患者账号、收费员负责人、来源业务岗位按 businessType | `sourceEventId + target + REFUND_STATUS` | 是 | 是 | `refundRecordId`、`businessType`、`status`、`amount`、`allowArchive` 可选 |
| 退药进度 | `PharmacyReturnRequestedEvent`、`PharmacyReturnCompletedEvent` | `notification-service` 直接消费业务事件 | 患者账号、药房人员、接诊医生账号 | `sourceEventId + target + PHARMACY_RETURN` | 是 | 是 | `returnRecordId`、`dispenseId`、`status`、`amount` 可选 |
| AI 高风险提醒 | `AiHighRiskDetectedEvent` | `ai-service` 内部通知请求生成器显式发布 `NotificationRequestedEvent`，`notification-service` 不从普通 AI completion 或 `AiHighRiskDetectedEvent` 重复生成 | 业务对象所属医生/医技人员/药师/管理员按场景配置计算；患者默认不直接接收高风险模型原文 | 事件来源通知请求 `dedupeKey={sourceEventId}:AI_HIGH_RISK`；投递展开再按 `dedupeKey + target` 去重 | 是 | 是 | `aiRecordId`、`scene`、`riskLevel`、`businessObjectRef`、脱敏摘要 |
| AI 流式完成提示 | `AiStreamCompletedEvent` | 默认不自动通知；只有下方 AI completion 通知子矩阵列明的场景允许业务服务在 final 已写回本地记录后显式发布 `NotificationRequestedEvent` | 以子矩阵为准 | 以子矩阵为准 | 仅显式请求时 | 可选 | `sessionId`、`aiRecordId`、`scene`、`finalStatus` |
| 病案可归档/已归档 | `CaseArchivedEvent` 或归档检查业务动作 | 可归档提醒是 `medical-record-service` 归档检查达到 `READY` 后的非事件业务动作，显式发布 `NotificationRequestedEvent(notificationType=CASE_ARCHIVE_READY)`，payload 使用 `sourceActionId` 或 `sourceCommandId`、`sourceService=medical-record-service` 和稳定 `dedupeKey`，不得要求 `sourceEventId/sourceEventType`；已归档由 `notification-service` 消费 `CaseArchivedEvent` | 接诊医生、患者账号、病案管理员角色 | 可归档提醒为动作来源通知请求 `dedupeKey=medical-record-service:{sourceActionId 或 sourceCommandId}:CASE_ARCHIVE_READY`，投递展开再按 `dedupeKey + target` 去重；已归档由 `CaseArchivedEvent` 生成，投递去重按业务事件通知规则 | 是 | 是 | `caseArchiveId`、`visitCaseId`、`status`、`blockingCount` 可选 |
| AI 排班草案完成/应用 | `AiStreamCompletedEvent(scene=SCHEDULE_SUGGESTION)`、`ScheduleSuggestionAppliedEvent` | 生成完成只能由 `catalog-service` 在草案 final 解析并更新 `ScheduleSuggestionDraft` 后显式发布 `NotificationRequestedEvent(notificationType=AI_SCHEDULE_DRAFT_COMPLETED)`，幂等键和 payload 以 AI completion 通知子矩阵为准；应用完成由 `notification-service` 消费应用事件 | 发起管理员、排班管理员角色 topic | 生成完成固定为动作来源：`sourceActionId=schedule-draft-final:{draftId}:{finalVersion}`，`dedupeKey={sourceService}:{sourceActionId}:{notificationType}`，投递去重再叠加 target；应用完成为 `draftId + applyVersion + target + SCHEDULE_APPLIED` | 是 | 是 | `draftId`、`generationStatus`、`applyStatus`、`conflictCount` |
| 日结生成/锁定/调整/导出 | `SettlementGeneratedEvent`、`SettlementLockedEvent`、`SettlementAdjustmentConfirmedEvent`、`SettlementExportedEvent` | `notification-service` 直接消费业务事件 | 对应收费员、收费主管角色 | `settlementId/adjustmentId/exportId + eventType + target` | 是 | 是 | `settlementId`、`adjustmentId` 可选、`status`、`dateRange`、`amountSummary` |
| 权限变化 | `PermissionChangedEvent` | 不生成普通通知；`api-gateway` 和业务服务消费事件刷新权限缓存，网关可通过 `/ws/session-control` 发送 `AUTH_PERMISSION_REFRESH` 控制消息 | 受影响账号优先取 `affectedAccountIds`；缺失时按角色查询受影响账号或等待接口版本校验兜底 | `permission:{roleId}:{permissionsVersion}:{accountId}` | 否 | 仅控制消息，不走普通通知 topic | 不进入通知列表、不计未读、不支持通知已读，只触发 `authStore/permissionStore` 刷新 |

### AI completion 通知子矩阵

AI completion 默认只驱动业务读模型、草稿、建议或分析记录写回，不产生普通通知。只有本子矩阵声明的场景可以在业务服务完成本地 final 写回后显式发布 `NotificationRequestedEvent`；未列入的 `TRIAGE`、`DIAGNOSTIC_ASSIST`、`ORDER_SUGGESTION`、`PRESCRIPTION_REVIEW`、`EXAMINATION_REPORT_ASSIST` 和 `LAB_REPORT_ASSIST` 只刷新业务页面或风险读模型，不生成完成提示。高风险仍走 `AI_HIGH_RISK` 唯一路径，不得用 completion 通知替代。

| scene | notificationType | 合法 producer | 触发前置 | 目标用户/角色 | dedupeKey | payload 最小字段 | 落表 |
|---|---|---|---|---|---|---|---|
| `MEDICAL_RECORD_DRAFT` | `MEDICAL_RECORD_DRAFT_COMPLETED` | `medical-record-service` | 已消费 `AiStreamCompletedEvent` 并把 final 幂等写入 `MedicalRecordDraft`，草稿状态为 `AI_DRAFT`、`EDITING` 或 `READY_FOR_CONFIRM` | 创建草稿的医生账号，必要时通知病案管理员角色 | `medical-record-service:medical-record-draft-final:{draftId}:{finalVersion}:MEDICAL_RECORD_DRAFT_COMPLETED`；投递去重再叠加 target | `sourceActionId=medical-record-draft-final:{draftId}:{finalVersion}`、`draftId`、`visitCaseId`、`aiRecordId`、`sessionId`、`finalVersion`、`draftStatus`、`degraded`、`jumpRef=medical-record.editor` | 是 |
| `IMAGE_ANALYSIS` | `IMAGE_ANALYSIS_COMPLETED` | `medical-tech-service` | 已消费 `AiStreamCompletedEvent` 并写回 `ImageAiAnalysisRecord`，overlay JSON 可展示或进入可复核失败态 | 发起医技人员、检查医生或执行科室角色 topic | `medical-tech-service:image-analysis-final:{analysisId}:{finalVersion}:IMAGE_ANALYSIS_COMPLETED`；投递去重再叠加 target | `sourceActionId=image-analysis-final:{analysisId}:{finalVersion}`、`analysisId`、`imageId`、`taskId`、`aiRecordId`、`sessionId`、`finalVersion`、`reviewStatus`、`overlayStatus`、`jumpRef=medical-tech.image-analysis` | 是 |
| `SCHEDULE_SUGGESTION` | `AI_SCHEDULE_DRAFT_COMPLETED` | `catalog-service` | 已消费 `AiStreamCompletedEvent` 并更新 `ScheduleSuggestionDraft.generationStatus`，草案可编辑或可校验 | 发起管理员、排班管理员角色 topic | `catalog-service:schedule-draft-final:{draftId}:{finalVersion}:AI_SCHEDULE_DRAFT_COMPLETED`；投递去重再叠加 target | `sourceActionId=schedule-draft-final:{draftId}:{finalVersion}`、`draftId`、`aiRecordId`、`sessionId`、`finalVersion`、`generationStatus`、`conflictCount`、`adoptableCount`、`jumpRef=catalog.schedule-suggestion` | 是 |

本子矩阵中的 `NotificationRequestedEvent` 均使用动作来源而非事件来源：`sourceService` 等于合法 producer，`sourceEventId/sourceEventType` 必须为空，`sourceActionId` 必须按 notificationType 固定模板生成：`AI_SCHEDULE_DRAFT_COMPLETED=schedule-draft-final:{draftId}:{finalVersion}`、`MEDICAL_RECORD_DRAFT_COMPLETED=medical-record-draft-final:{draftId}:{finalVersion}`、`IMAGE_ANALYSIS_COMPLETED=image-analysis-final:{analysisId}:{finalVersion}`。默认 `dedupeKey` 由 `{sourceService}:{sourceActionId}:{notificationType}` 派生，`notification-service` 再按 `dedupeKey + target` 展开投递去重；不得再使用 `{业务对象}:{finalVersion}` 这类无法区分通知类型和 producer 的模板。这样避免同一个 `AiStreamCompletedEvent` 同时被多个业务服务作为事件来源生成完成提示；幂等只绑定业务服务已经写回的本地 final 版本。

## 前端结构设计

前端部署为独立 Vue 3 应用，开发环境通过 Vite proxy 指向网关，演示或生产环境由 Nginx 托管静态资源并把 `/api`、`/ws` 反向代理到 `api-gateway`。AI SSE 使用 `/api/ai/stream-sessions/{id}/events`，不需要单独 `/sse` 代理。前端不直连任何内部微服务。

路由按角色工作台组织：患者端包含预问诊、挂号、候诊、缴费、处方、取药、电子病历和通知；医生端包含队列、就诊工作台、预问诊摘要、AI 辅助、医嘱确认、处方、病历和病案；医技端包含检查检验任务、AI 初步报告、影像分析叠加展示和结果录入；处置端包含处置待办、接收、执行记录和退款取消提示；药房端包含待发药、发药和退药；收费员端包含费用、退款、发票和日结；管理端包含基础资料、角色权限、Prompt 模板、知识库、AI 排班和质量统计。

Pinia stores 包括 `authStore`、`patientStore`、`preConsultationStore`、`registrationStore`、`visitStore`、`orderStore`、`medicalTechStore`、`treatmentStore`、`prescriptionStore`、`billingStore`、`pharmacyStore`、`medicalRecordStore`、`caseArchiveStore`、`aiStore`、`notificationStore`、`sessionControlStore`、`catalogStore`、`scheduleStore`、`permissionStore`。Store 只缓存 UI 状态和读模型，不作为业务事实源。

`aiStore` 维护流式会话、分段内容、citation、partial-json、final、error、cancelled、degraded、lastSequence、lastEventId、streamAccessToken 和 tokenExpiresAt。用户切换页面后先从业务详情或建议/草稿详情恢复 `aiStreamSessionId`、`streamStatusUrl` 和 `finalResultUrl`；若本地 `streamAccessToken` 缺失或过期，统一调用 `POST /api/ai/stream-sessions/{id}/read-token` 续签，再按 lastSequence 补拉片段或重连 SSE。取消操作调用 AI 流式取消接口，不只关闭浏览器连接。

`medicalTechStore` 对 AI 初步报告保存 `reportId`、`aiRecordId`、`aiStreamSessionId`、`streamStatusUrl`、`finalResultUrl`、`reviewStatus`、`parseStatus`、`draftText`、`riskLevel`、`ragRefs`、`adoptedResultDraftId` 和 `availableActions`。流式返回 `reviewStatus=GENERATING` 时页面只展示片段、状态和取消/恢复动作，不允许显示采纳按钮；收到 final 写回或详情刷新为 `READY_FOR_REVIEW` 后才允许 `ADOPT/MODIFY/REJECT`；`PARSE_FAILED_REVIEWABLE` 只允许修改采纳或拒绝。

影像分析页面读取图片和 overlay JSON，以 canvas 或前端组件叠加 box、mask、heatmap 和发现文本。医技人员复核后才能把结论写入最终检查报告。

`notificationStore` 维护 WebSocket 连接、心跳、未读数、最近通知、断线状态和补拉游标。收到通知后仅刷新相关读模型，不在前端推断跨服务状态。断线重连后先调用 `/api/notifications/pull` 补齐缺失通知，再恢复 WebSocket 订阅。

`sessionControlStore` 维护 `/ws/session-control` 连接、心跳、重连退避、最后处理的 control `messageId/dedupeKey` 和最后已知 `permissionsVersion/tokenVersion`。它在登录、refresh、角色切换成功后建连，在 logout、refresh 失败、账号切换或浏览器关闭时主动关闭。收到 `AUTH_PERMISSION_REFRESH` 后只调用 `authStore` 和 `permissionStore` 刷新认证与权限快照，不写通知列表；若刷新返回 `TOKEN_REVOKED`、`ROLE_DISABLED` 或 requiredAction 为 `RELOGIN`，则清理会话并进入登录页。页面启动时若已有 token，`sessionControlStore` 先补偿查询 `GET /api/auth/me?includePermissions=true`，再建立 WebSocket，避免离线期间权限变化遗漏。

收费员工作台使用 `billingStore` 管理收费单、费用明细、支付、退款、发票、补打历史和日结查询。支付成功响应必须按 `invoiceStatus`、`invoiceIssueMode` 和 `availableActions` 渲染：`AUTO_ISSUED` 才展示发票详情并使用可选 `invoiceId`；`MANUAL_AVAILABLE` 展示手动开票入口并调用 `POST /api/billing/charge-bills/{id}/invoices`；`NOT_AVAILABLE` 只展示支付成功和不可开票原因，不把缺失 `invoiceId` 当作错误。`pharmacyStore` 保存 `returnRecordId`、`refundRecordId`、`refundApplyStatus`、`refundStatus`、`dispenseReturnStatus` 和 `availableActions`；退药申请同步退款失败时展示重试退药申请或联系收费员，不把 `PharmacyReturnRequestedEvent` 重放作为前端可选补偿动作。管理端基础资料页面使用 `catalogStore` 管理科室、员工、排班、项目、药品和处方模板；排班建议页面使用 `scheduleStore` 管理 AI 草案、冲突、部分采纳和应用结果；Prompt/RAG 管理页面通过 `aiStore` 或独立 `aiAdminStore` 管理模板版本、知识文档、EmbeddingJob、向量索引和检索测试。

## 错误处理策略

参数错误和业务状态冲突分开处理。参数错误返回 400，权限错误返回 401 或 403，状态版本冲突、重复消费、已支付重复支付、已发药重复发药、排班冲突等返回 409。跨服务不可用返回 503，并在响应中给出可重试、可手动继续或等待事件恢复的建议。

AI 错误分为配置错误、模板错误、RAG 错误、模型超时、模型限流、结构化解析失败、流式连接中断和内容安全失败。可降级场景返回 degraded 结果并记录 `AiInteractionRecord`；不可降级场景返回可解释错误，不创建正式业务对象。

异步事件失败不直接回滚上游本地事务。消费者记录失败原因、重试次数和死信状态。管理端可以查看失败事件并重放。病案归档检查必须把未处理失败事件视为 warning 或 blocking item。

收费错误按费用创建失败、支付失败、退款失败、发票失败和日结失败分类。支付失败不推进下游任务；退款失败不取消已执行状态；日结失败不影响原始支付和退款事实。日结锁定后的退款和发票补打必须归属发生日或生成调整项，禁止静默改写已锁定汇总。

## 并发设计

服务内使用数据库唯一约束、乐观锁版本号和状态条件更新控制并发。号源扣减、叫号当前票、支付状态推进、医技任务接收、处置任务接收、处方确认、发药确认、发票号生成、日结生成和排班应用都必须具备唯一约束或状态条件更新。

跨服务并发通过事件版本和幂等键控制。相同业务对象的重复事件不会重复创建任务、通知、费用或读模型。前端收到 409 后重新拉取 `VisitOverview` 或对应详情，不自行合并状态。

WebSocket 会话是运行时状态，不作为业务事实。SSE 流式输出按 sequence 排序，前端发现缺号时请求片段补拉、最终结果或重新连接，不拼接未知片段。

排班应用以医生、科室、日期、时段建立唯一约束。AI 草案应用前必须重新校验冲突，避免草案生成后人工新增排班导致重复号源。

## 微服务工程蓝图与部署设计

### Docker Compose 服务清单

本地联调最小服务包括：`mysql`、`redis`、`rabbitmq` 或教学版 outbox-poller、`minio` 或本地文件服务、可选向量库、`auth-service`、`catalog-service`、`patient-service`、`registration-service`、`outpatient-service`、`medical-tech-service`、`treatment-service`、`prescription-service`、`billing-service`、`pharmacy-service`、`medical-record-service`、`ai-service`、`notification-service`、`ops-service`、`api-gateway`、`frontend-nginx`。

本地开发端口建议：前端 Vite `5173`，网关 `8080`，auth `8101`，catalog `8102`，patient `8103`，registration `8104`，outpatient `8105`，medical-tech `8106`，treatment `8107`，prescription `8108`，billing `8109`，pharmacy `8110`，medical-record `8111`，ai `8112`，notification `8113`，ops `8114`。

### 微服务最小独立部署清单

架构设计以微服务作为实际落地形态，最终交付、最终验收和 P0 可验收档位都必须按需求明确拆分的核心业务服务独立运行。P0 不是模块化单体、合并运行时或“未来可拆分”的替代说法；它只表示在全部核心服务独立部署前提下选择最短业务脚本完成联调验收。为了方便本地开发，可以额外提供单进程 debug profile、内存 broker、local-ai 或测试替身，但这些只能用于开发调试和自动化测试，不作为交付拓扑、验收拓扑或部署档位。

| 档位 | 独立部署要求 | 允许的开发调试便利 | 阶段能力口径 | 最短端到端演示 |
|---|---|---|---|---|
| P0 最小独立微服务可验收 | `api-gateway`、`auth-service`、`catalog-service`、`patient-service`、`registration-service`、`outpatient-service`、`billing-service`、`medical-tech-service`、`treatment-service`、`prescription-service`、`pharmacy-service`、`medical-record-service`、`ai-service`、`notification-service`、`ops-service` 和 `frontend-nginx/Vite` 均独立运行；每个后端服务有独立进程、独立健康检查、独立 API 前缀、独立 Knife4j 分组、独立 schema 或库、独立 Outbox/Inbox 和独立 service token audience；网关路由和服务间 Feign/base-url 指向真实服务实例 | 可使用 RabbitMQ 或 HTTP outbox-poller；可使用 local-ai profile、模拟向量索引和本地文件存储；可使用脚本一键启动所有独立进程；单进程 debug profile 只允许开发者本机调试，不进入 P0 验收 | 只要求 P0 矩阵中标记为 `FULL_FLOW_REQUIRED` 的业务闭环完整跑通；标记为 `API_AVAILABLE_ONLY` 的能力只做入口、DTO、鉴权、Knife4j、真实数据或空列表可用性断言；标记为 `NOT_IN_P0_BUT_REQUIRED_IN_FINAL` 的能力不得从最终交付范围删除 | 患者经 `POST /api/patient/login` 登录，`GET /api/patient/info` 取资料，创建预问诊并完成 AI 分诊，挂号后支付，候诊叫号接诊；医生同时确认一个检查或检验医嘱、一个处置医嘱，并按“创建处方草稿 -> `POST /api/prescriptions/{id}/ai-review` 非流式或流式生成与当前处方版本匹配且 `reviewStatus=READY_FOR_CONFIRM` 的 `PrescriptionAiReviewRecord` -> 确认处方时传入 `aiReviewRecordId`”完成处方；脚本必须断言确认后审核记录进入 `CONFIRMED_BOUND` 或等价绑定态，且未传或传入无效审核记录时确认接口返回 `AI_REVIEW_REQUIRED` 或等价业务错误；医技服务消费支付事实创建并完成医技任务，处置服务消费支付事实创建并完成处置任务；处方支付后药房发药；AI 病历流式生成 final 入草稿；WebSocket 或 REST 补拉可见关键通知；病案检查必须达到 `READY`，随后调用归档接口并断言 `CaseArchivedEvent`；事件断言覆盖 P0 事件清单 |
| P1 完整演示验收 | P0 全部独立服务继续保持独立运行，RabbitMQ、MinIO 或本地文件服务、可选向量库按 Compose 独立容器运行；所有服务 `/actuator/health` 可由网关或运维脚本检查 | 真实模型、真实向量库、对象存储高可用和注册中心仍可作为增强项；profile 不得遮蔽 API、状态机或事件副作用 | 覆盖医技、处置、处方、发药、退款、发票、日结、病案、影像 AI、AI 排班、Prompt/RAG、WebSocket、权限变更和运维死信重放；退款能力至少覆盖一个未开始医技或处置任务的退款成功路径，并断言 `RefundSucceededEvent` 及对应取消事件 | 在 P0 双链路基础上增加退款、发票补打/重打、日结锁定后调整、影像 overlay、Prompt/RAG 管理、AI 排班应用和死信重放演示 |
| P2 答辩增强 | P1 全部独立，加集中日志、可观测性、RabbitMQ DLQ、MinIO、可选向量库和安全增强 | 仅生产级 mTLS、注册中心、灰度发布和多副本高可用可作为生产增强 | 展示跨服务追踪、死信治理、权限版本刷新、日结调整审计、影像 overlay、RAG 命中审计和 AI 排班应用审计 | 展示从业务操作到事件、通知、读模型、归档资料和运维审计的完整链路 |

P0 最小独立部署时，每个逻辑服务必须使用独立 Controller 包、Application Service 包、Domain 包、Repository 包和 `springdoc` 分组；数据库使用 `his_patient`、`his_registration`、`his_outpatient` 等独立 schema 或独立库；服务间调用必须经过 HTTP/Feign 或事件投递并校验 service token/scope。事件仍写各自 Outbox/Inbox，再由 RabbitMQ 或 HTTP poller 投递，禁止用直接方法调用替代跨服务事件副作用。任何合并为同一 JVM、同一 Node 进程或同一业务运行时的方案都只能命名为本地开发调试 profile，不得进入最终交付包、答辩部署图、验收脚本或 P0 通过条件。

验收口径分为 P0 验收矩阵和最终完整交付验收矩阵，不能混用。P0 验收矩阵只说明 P0 必须完整跑通的业务闭环、必须可调用的接口入口和不进入 P0 的最终能力；最终完整交付验收矩阵单独说明需求声明的全部主流程和拓展能力，属于 P1/P2 验收和答辩演示范围，不能因为未进入 P0 最短脚本而裁剪实现。

P0 验收矩阵固定如下：

| 能力 | P0 口径 | P0 触发接口或动作 | P0 断言重点 | 最终交付约束 |
|---|---|---|---|---|
| 全服务独立运行 | `FULL_FLOW_REQUIRED` | 启动所有核心后端服务、网关和前端；访问 `/actuator/health` 与网关 `/doc.html` | 独立进程、独立 schema、独立 Knife4j 分组、service token audience、网关 route、Outbox/Inbox 基础表均存在 | 最终交付继续保持独立部署，不允许回退为合并运行时 |
| 患者登录、资料、预问诊分诊 | `FULL_FLOW_REQUIRED` | `POST /api/patient/login`、`GET /api/patient/info`、预问诊会话和 AI 分诊 | JWT 可用、患者资料可读、AI 分诊记录落库，可用 AI | 完整交付保留流式/非流式分诊和患者端历史 |
| 挂号、收费、候诊、接诊 | `FULL_FLOW_REQUIRED` | `POST /api/registrations`、支付、队列叫号/接诊 | 同步创建挂号收费单、支付事件、候诊事件、`VisitCaseCreatedEvent`、队列状态闭合 | 完整交付覆盖退号、退款和人工处理 |
| 检查或检验链路 | `FULL_FLOW_REQUIRED` | 医嘱确认、支付、医技任务创建、结果保存 | 至少一类检查或检验完成，断言 `MedicalTechTaskCreatedEvent`、`MedicalTechTaskCompletedEvent` | 完整交付覆盖医技取消、结果更正、AI 初步报告、影像附件 |
| 处置链路 | `FULL_FLOW_REQUIRED` | 处置医嘱确认、支付、任务创建，并按 `accept -> start -> complete` 完成执行 | 断言 `TreatmentTaskCreatedEvent`、`TreatmentCompletedEvent`，并断言完成接口前置为 `IN_PROGRESS` | 完整交付覆盖退款取消、执行记录更正、人工处理闭合 |
| 处方与药房发药 | `FULL_FLOW_REQUIRED` | 创建处方草稿、`POST /api/prescriptions/{id}/ai-review`、处方确认、支付、`PrescriptionPaidEvent`、药房发药 | P0 必须先生成与当前处方版本匹配的 `PrescriptionAiReviewRecord(reviewStatus=READY_FOR_CONFIRM)`，确认接口必须传入该 `aiReviewRecordId`；断言审核记录版本匹配、确认后审核记录进入 `CONFIRMED_BOUND` 或等价绑定态、未传或传入无效审核记录时确认接口返回 `AI_REVIEW_REQUIRED` 或等价业务错误；默认不启用人工 AI 旁路；药房只消费 `PrescriptionPaidEvent` 建待发药，断言 `DispenseCompletedEvent` | 完整交付覆盖未发药退款、已发药退药、高风险人工说明和解析失败人工旁路配置 |
| AI 病历草稿与病案归档 | `FULL_FLOW_REQUIRED` | `POST /api/medical-records/drafts/generate`、正式病历保存、归档检查、`POST /api/case-archives/archive` | `AiStreamCompletedEvent(scene=MEDICAL_RECORD_DRAFT)` 写回草稿，归档检查 `READY`，断言 `CaseArchivedEvent` | 完整交付覆盖 blocking、warning、ready、归档后补充 |
| WebSocket/REST 通知 | `FULL_FLOW_REQUIRED` | 高风险 AI 或病案可归档提醒，WebSocket 或 REST 补拉 | `NotificationRequestedEvent` 来源 XOR、通知落表、在线或补拉可见 | 完整交付覆盖在线推送、断线补拉、已读、通知矩阵全部场景 |
| 权限变化即时刷新 | `FULL_FLOW_REQUIRED` | 角色权限变更、员工账号绑定成功或停用 | `PermissionChangedEvent`、permissionsVersion 递增、旧 token 拒绝或刷新成功；不生成普通通知 | 完整交付覆盖角色、菜单、操作权限和控制通道 |
| AI 流式通用能力 | `API_AVAILABLE_ONLY` | `/api/ai/stream-sessions`、SSE、状态、片段补拉、final 查询 | 接口、DTO、token、文档和 流式会话可用；P0 完整流只要求病历草稿场景 | 完整交付覆盖取消、补拉、状态、final 和所有声明流式场景 |
| Prompt/RAG | `API_AVAILABLE_ONLY` | Prompt 模板列表/发布、知识文档导入或模拟索引、RAG 检索测试 | 入口、Knife4j、权限、DTO、本地索引或命中记录可用 | `NOT_IN_P0_BUT_REQUIRED_IN_FINAL`，最终必须覆盖模板版本、索引启停、命中引用和 AI 调用记录 |
| 医技 AI 初步报告 | `API_AVAILABLE_ONLY` | `POST /api/medical-tech/tasks/{taskId}/ai-preliminary-report` | 非流式或流式入口字段、`reportId/aiRecordId`、流式恢复字段和复核接口可用；不要求 P0 采纳入正式结果 | `NOT_IN_P0_BUT_REQUIRED_IN_FINAL`，最终必须覆盖双模式、final 写回、解析失败和复核采纳 |
| 影像 AI | `API_AVAILABLE_ONLY` | 影像上传/示例图片、`POST /api/medical-tech/images/{imageId}/analysis` | 入口、overlay DTO、分析、复核接口可用 | `NOT_IN_P0_BUT_REQUIRED_IN_FINAL`，最终必须覆盖 overlay JSON、复核和最终结果关联 |
| AI 排班 | `API_AVAILABLE_ONLY` | `POST /api/catalog/schedule-suggestions` | 草案生成入口、流式字段、详情恢复和 草案可用 | `NOT_IN_P0_BUT_REQUIRED_IN_FINAL`，最终必须覆盖编辑、冲突校验、应用和 `ScheduleSuggestionAppliedEvent` |
| 退款、退药、发票、日结 | `API_AVAILABLE_ONLY` | 退款申请、退药申请、手动开票、日结生成入口 | 入口、DTO、鉴权、幂等、空列表或 真实响应可用；不进入 P0 成功 visit | `NOT_IN_P0_BUT_REQUIRED_IN_FINAL`，最终必须覆盖退款成功、退药唯一建单路径、发票补打/重打、日结锁定与调整 |
| 运维死信 | `API_AVAILABLE_ONLY` | `/api/ops/events/...` 查询、重放或跳过入口 | `ops-service` 独立运行，空死信列表、scope、聚合超时字段可用 | `NOT_IN_P0_BUT_REQUIRED_IN_FINAL`，最终必须覆盖死信、重放、跳过审计和归档 blocking |

最终完整交付验收矩阵固定为完整闭包。它继承 P0 主流程基线且必须持续通过，不能只覆盖增强能力；完整交付验收先断言全服务独立运行、患者登录与预问诊分诊、挂号收费候诊、叫号接诊、检查/检验/处置、处方 AI 审核前置与确认、支付发药、正式病历保存、权限刷新、通知与归档基础闭环，再追加 Prompt/RAG、影像 AI、AI 排班、退款、退药、发票日结和运维死信等增强能力。

最终完整交付验收矩阵固定如下：

| 能力 | 最终验收口径 | 关键断言 |
|---|---|---|
| P0 主流程基线 | `FULL_FLOW_REQUIRED` | P0 验收矩阵中所有 `FULL_FLOW_REQUIRED` 项持续通过；全部核心服务独立运行且健康检查为 `UP`；患者登录、预问诊分诊、挂号收费候诊、叫号接诊、检查或检验、处置、处方 AI 审核前置、确认处方、支付发药、正式病历保存、权限刷新、通知补拉和病案归档基础闭环均可重复执行 |
| Prompt/RAG | `FULL_FLOW_REQUIRED` | 模板编辑发布、版本查询、知识文档导入或模拟索引、索引启停、检索测试、AI 调用记录命中引用 |
| 医技 AI 初步报告 | `FULL_FLOW_REQUIRED` | 非流式和流式双模式、`AiStreamCompletedEvent` 写回 `AiPreliminaryReport`、解析失败可复核、采纳生成结果草稿 |
| 影像 AI | `FULL_FLOW_REQUIRED` | 图片/附件读取、非流式或流式分析、overlay JSON、医技人员复核、最终结果关联 |
| AI 排班 | `FULL_FLOW_REQUIRED` | 草案生成、明细编辑、冲突校验、部分应用或全部应用、`ScheduleSuggestionAppliedEvent` |
| 退款 | `FULL_FLOW_REQUIRED` | 至少一个未开始医技或处置任务退款成功路径，断言 `RefundSucceededEvent` 和对应取消事件 |
| 已发药退药 | `FULL_FLOW_REQUIRED` | `pharmacy-service` 同步调用退款申请 API 创建 `RefundRecord`，`PharmacyReturnRequestedEvent` 不建单，退款成功后发布 `PharmacyReturnCompletedEvent` |
| 发票与日结 | `FULL_FLOW_REQUIRED` | 支付响应按 `invoiceIssueMode` 展示自动/手动开票，开票、补打/重打、日结生成、锁定、锁定后调整或导出均有事件/审计 |
| 病案归档 | `FULL_FLOW_REQUIRED` | blocking、warning、ready、归档成功、归档后补充和死信 blocking 口径均可演示 |
| 运维死信 | `FULL_FLOW_REQUIRED` | 查询、重放、跳过审计、handler 级投递明细、归档影响字段 |
| WebSocket/REST 通知 | `FULL_FLOW_REQUIRED` | 在线推送、断线补拉、已读、producer 矩阵、来源 XOR 和非法 producer 契约测试 |

### 服务发现与配置策略

教学实现默认不引入注册中心，采用 Docker Compose 服务名 + Spring Cloud Gateway 静态 routes + Feign/base-url 静态配置。`api-gateway` 使用 `http://auth-service:8101`、`http://catalog-service:8102` 等 Compose 服务名路由；本地单服务调试可通过环境变量覆盖为 `http://host.docker.internal:810x` 或 `http://localhost:810x`。Nacos、Eureka 或 Consul 作为可选扩展，不是默认必需组件。

每个服务在 `application.yml` 中声明 `spring.application.name`、`server.port`、`spring.datasource.url`、服务间 `services.{name}.base-url`、JWT 公钥、`SERVICE_TOKEN_SECRET`、service token TTL、消息模式和 actuator 暴露范围。健康检查路径统一为 `/actuator/health`，Docker Compose `depends_on` 只保证启动顺序，不代表业务就绪；网关和前端需要容忍下游短暂不可用。

### profile 与环境变量

每个服务至少支持 `dev`、`demo`、`local-ai`、`prod-like` profile。通用环境变量包括 `SERVER_PORT`、`SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD`、`JWT_PUBLIC_KEY`、`JWT_PRIVATE_KEY` 或公钥地址、`SERVICE_TOKEN_SECRET`、`MESSAGE_MODE`、`RABBITMQ_HOST`、`REDIS_HOST`、`MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE`。

`ai-service` 额外配置 `SPRING_AI_PROVIDER`、`SPRING_AI_MODEL`、`SPRING_AI_BASE_URL`、`SPRING_AI_API_KEY`、`SPRING_AI_EMBEDDING_MODEL`、`AI_STREAM_ENABLED`、`AI_RAG_ENABLED`、`AI_PROFILE`、`VECTOR_STORE_TYPE`。没有真实模型时使用 `local-ai` profile，但业务服务调用边界仍然是 Spring AI 场景接口。

### 数据库与初始化

每个服务使用独立 schema，例如 `his_auth`、`his_catalog`、`his_patient`、`his_registration`、`his_outpatient`、`his_medical_tech`、`his_treatment`、`his_prescription`、`his_billing`、`his_pharmacy`、`his_medical_record`、`his_ai`、`his_notification`、`his_ops`。初始化脚本按 `schema.sql`、`data.sql` 或 Flyway/Liquibase migration 管理，禁止一个服务初始化另一个服务的业务表。

种子数据包括角色权限、科室、医生、排班、药品、检查项目、检验项目、处置项目、处方模板、知识库文档、Prompt 模板版本、演示患者和员工账号。

### 联调工程约定

每个后端服务使用独立 Maven/Gradle 子工程或独立仓库目录，migration 目录固定为 `{service}/src/main/resources/db/migration`。Flyway 文件命名采用 `V{major}_{minor}_{patch}__{service}_{purpose}.sql`，例如 `V1_0_0__billing_schema.sql`、`V1_1_0__billing_seed_demo.sql`；若使用 Liquibase，则根 changelog 位于 `{service}/src/main/resources/db/changelog/db.changelog-master.yaml`。禁止在 `billing-service` 的 migration 中创建 `his_outpatient` 表，也禁止通过 migration 写入其他服务 schema。

工程实施里程碑按可运行切片推进，但不改变最终微服务独立部署要求。第一阶段起所有最终核心服务都必须至少具备独立可启动骨架、独立健康检查、独立 Knife4j 分组、空 schema 或基础 schema、service token audience 校验、标准错误响应、基础 Outbox/Inbox 或 `/internal/ops` 运维端点、网关 route 和 Feign/base-url 配置；“未接入”只能表示某个业务能力尚未进入当前阶段，不表示服务进程、文档分组、schema、运维入口或服务间鉴权可以缺失。未进入当前阶段的业务接口可以返回 `NOT_IMPLEMENTED_FOR_STAGE` 或 `CAPABILITY_NOT_READY`，但必须返回统一错误结构并出现在对应服务文档中。

每一阶段都必须保持所有核心服务独立进程、独立 schema、独立 Knife4j 分组和 service token 校验；允许替代实现的只能是尚未进入该阶段的下游业务能力或模型内容，不能替代已声明阶段的事件副作用、状态机或持久化。

| 阶段 | 服务骨架优先级 | 必须可运行 API | 必须可运行事件/schema/seed | 前端页面 | 允许替代边界 |
|---|---|---|---|---|---|
| 第一阶段：入口与主链路骨架 | 所有最终核心服务均独立可启动；业务优先实现 `api-gateway`、`auth-service`、`catalog-service`、`patient-service`、`registration-service`、`billing-service`、`outpatient-service`、`ai-service`、`notification-service` | 登录/refresh/me/permissions、患者兼容登录与资料、目录医生和排班查询、预问诊分诊、挂号创建、挂号收费单创建与支付、候诊叫号/接诊、门诊 visit 查询、AI stream 创建/状态/final、通知列表/补拉/已读、`/ws/notifications`、`/ws/session-control`；未进入阶段的业务接口统一返回 `CAPABILITY_NOT_READY` | 所有服务至少有空 schema 或基础 schema、Outbox/Inbox 或运维端点、幂等表或幂等占位、service audience、Knife4j 分组和健康检查；主链路事件至少覆盖 `RegistrationCreatedEvent`、`ChargeBillCreatedEvent`、`PaymentSucceededEvent(REGISTRATION)`、`RegistrationPaidEvent`、`VisitCaseCreatedEvent`、`QueueChangedEvent`、`PermissionChangedEvent` | 登录、患者资料、预问诊、挂号、候诊/医生队列、基础门诊工作台、通知中心、权限刷新验证页 | 医技、处置、处方、药房、病历归档的业务能力可返回 `CAPABILITY_NOT_READY`，但对应服务进程、文档分组、schema、基础运维和网关入口必须存在；AI 可使用本地模型实现；不得替代已接入服务的支付和事件 |
| 第二阶段：P0 医疗闭环 | 接入 `medical-tech-service`、`treatment-service`、`prescription-service`、`pharmacy-service`、`medical-record-service` | 医嘱确认、医技任务创建/完成、处置任务创建/完成、处方确认/支付读模型、药房待发药/发药、AI 病历草稿生成、正式病历保存、归档检查与归档、病案可归档通知 | 增加各服务业务 schema 和 seed；事件覆盖 `MedicalOrderConfirmedEvent`、`MedicalTechTaskCreatedEvent`、`MedicalTechTaskCompletedEvent`、`TreatmentTaskCreatedEvent`、`TreatmentCompletedEvent`、`PrescriptionConfirmedEvent`、`PrescriptionPaidEvent`、`DispenseCompletedEvent`、`AiStreamCompletedEvent`、`NotificationRequestedEvent`、`CaseArchivedEvent`；P0 READY 数据条件可脚本化构造 | 医嘱、医技任务、处置执行、处方、药房、病历编辑、病案归档页面 | 退款、退药、发票日结、影像 overlay、AI 排班、运维死信可只做接口可用性；不得替代 P0 事件和病案 READY 判定 |
| 第三阶段：完整交付能力 | 接入并完善 `ops-service`、退款/发票/日结、影像 AI、AI 排班、Prompt/RAG 完整能力 | 运维事件查询/重放/跳过、退款申请/处理、发票开具/补打/重打、日结生成/锁定/调整/导出、影像附件与 AI overlay 复核、Prompt 模板编辑发布、知识文档导入/索引/RAG 检索测试、AI 排班草案生成/编辑/应用 | 完整 schema、索引或本地向量 seed、影像示例数据、日结和退款 seed；事件覆盖退款、医技取消、处置人工处理、更正、退药、日结、排班、Prompt/RAG 和运维重放相关事件 | 运维台、退款/发票/日结、影像分析、Prompt/RAG 管理、AI 排班、完整病案资料追踪 | 模型内容可继续使用本地模型实现，但业务状态、事件、副作用、通知、归档 warning/blocking 和审计必须真实持久化 |

服务公共表约定包括 `outbox_event`、`inbox_event`、`idempotency_record`、HTTP poller 模式需要的 `outbox_delivery` 或等价投递明细表，以及可选 `operation_audit`。`outbox_event` 至少包含 `id`、`event_id`、`event_type`、`event_version`、`topic`、`routing_key`、`aggregate_type`、`aggregate_id`、`aggregate_version`、`payload_json`、`headers_json`、`status`、`retry_count`、`next_retry_at`、`published_at`、`created_at`、`updated_at`、`trace_id`。`outbox_delivery` 至少包含 `id`、`event_id`、`subscriber_service`、`handler_name`、`delivery_status`、`attempt_count`、`last_error`、`last_attempt_at`、`next_retry_at`、`delivered_at`、`created_at`、`updated_at`，并以 `event_id + subscriber_service + handler_name` 建唯一约束。`inbox_event` 至少包含 `id`、`event_id`、`event_type`、`handler_name`、`source_service`、`aggregate_id`、`aggregate_version`、`status`、`retry_count`、`last_error`、`processed_at`、`created_at`、`trace_id`。`idempotency_record` 至少包含 `idempotency_key`、`action`、`business_key`、`request_hash`、`response_snapshot`、`status`、`expires_at` 和唯一约束。

消息命名默认采用 RabbitMQ topic exchange：exchange 为 `{domain}.events`，topic/routing key 为 `{domain}.{aggregate}.{action}.v{version}`，死信 exchange 为 `{domain}.events.dlx`，死信队列为 `{service}.{handler}.dlq`，重试队列为 `{service}.{handler}.retry.{delay}`。例如支付成功 routing key 为 `billing.payment.succeeded.v1`，医技任务完成为 `medical-tech.task.completed.v1`。消费者队列命名为 `{consumer-service}.{event-name}.q`，例如 `treatment-service.billing.payment.succeeded.q`。

教学环境若不启用 RabbitMQ，使用 HTTP poller 模式：每个服务的 outbox publisher 从 `NEW` 状态读取待发布事件，抢占投递时置为 `PUBLISHING`，再通过内部 HTTP broker 或直接调用订阅服务的 `/internal/events/{eventType}` 投递，消费者仍写 `inbox_event` 去重。HTTP poller 与 RabbitMQ 的事件信封、幂等键、Inbox 处理、死信表结构保持一致；差异只在传输层。RabbitMQ 模式下 Outbox 发布到 exchange 后状态转 `PUBLISHED`。HTTP poller 模式下必须为每个订阅方或 handler 记录投递结果，建议使用 `outbox_delivery` 或等价明细表保存 `eventId`、`subscriberService`、`handlerName`、`deliveryStatus`、`attemptCount`、`lastError`、`lastAttemptAt`、`deliveredAt` 和 `nextRetryAt`；所有订阅方返回成功后 Outbox 总状态才转 `PUBLISHED`，部分失败时总状态为 `PARTIAL_FAILED` 并只重试失败订阅方，超过阈值后相应明细和总状态进入 `FAILED` 或 `DEAD_LETTERED`。禁止用单一总状态覆盖 handler 级失败原因。

种子数据加载顺序为：`auth-service` 角色权限和演示账号基础；`catalog-service` 科室、员工、医生、药品、检查、检验、处置、处方模板、正式排班；`ai-service` Prompt 模板、知识库文档、Embedding/向量索引或 本地索引；`patient-service` 演示患者；其余业务服务只加载必要状态枚举、演示空数据或本服务字典。跨服务引用的种子数据只保存上游公开 id 和快照，不直接插入上游表。

最小验收脚本按独立微服务边界执行：所有后端服务必须以独立进程启动且 `/actuator/health` 为 `UP`；网关 `/doc.html` 可看到各服务 Knife4j 分组；`auth-service` 登录返回 JWT 并支持 refresh、角色切换、退出和权限读取；`catalog-service` 可查询可挂号排班、正式排班和基础资料快照；`patient-service` 可创建预问诊并触发 真实 AI 分诊；`registration-service` 可创建挂号、候诊并通过 `/api/registrations/queue/...` 完成叫号/接诊；`billing-service` 创建挂号收费单并发布 `ChargeBillCreatedEvent`，模拟支付并发布 `PaymentSucceededEvent`。医生坐诊后必须同时创建一个检查或检验医嘱、一个处置医嘱和一个处方：医技链路由 `medical-tech-service` 消费支付事实创建任务并完成结果，断言 `MedicalTechTaskCreatedEvent` 和 `MedicalTechTaskCompletedEvent`；处置链路由 `treatment-service` 消费支付事实创建任务后按 `POST /api/treatment/tasks/{taskId}/accept -> POST /api/treatment/tasks/{taskId}/start -> POST /api/treatment/tasks/{taskId}/complete` 完成执行，断言每步状态分别为 `ACCEPTED`、`IN_PROGRESS`、`COMPLETED`，并断言 `TreatmentTaskCreatedEvent` 和 `TreatmentCompletedEvent`；处方链路固定为创建处方草稿、调用 `POST /api/prescriptions/{id}/ai-review`、获得当前处方版本匹配且 `reviewStatus=READY_FOR_CONFIRM` 的 `PrescriptionAiReviewRecord`、确认处方时传入 `aiReviewRecordId`、支付、发药。脚本必须断言审核记录的 `prescriptionVersion` 与当前处方版本一致，确认成功后该审核记录进入 `CONFIRMED_BOUND` 或等价绑定态；还必须执行两个负例：不传 `aiReviewRecordId` 确认处方、传入不存在/非当前版本/已 `SUPERSEDED` 的审核记录确认处方，确认接口均返回 `AI_REVIEW_REQUIRED` 或等价业务错误。处方支付后由 `prescription-service` 消费处方支付事实并发布 `PrescriptionPaidEvent`，`pharmacy-service` 消费该派生事件创建发药记录并完成发药。随后 `medical-record-service` 启动 AI 病历草稿生成并由 `AiStreamCompletedEvent(scene=MEDICAL_RECORD_DRAFT)` 写回草稿，医生保存正式病历，归档检查必须返回 `READY`，再调用 `POST /api/case-archives/archive` 完成归档并断言 `CaseArchivedEvent`。P0 脚本必须通过病案可归档提醒或 高风险 AI 场景触发一次 `NotificationRequestedEvent`：选择 高风险 AI 场景时断言事件来源 XOR，必须有 `sourceEventId/sourceEventType/sourceService=ai-service`、`notificationType=AI_HIGH_RISK`、`dedupeKey` 和通知落表，且 `sourceActionId/sourceCommandId` 为空；选择病案可归档提醒时断言动作来源 XOR，必须有 `sourceActionId` 或 `sourceCommandId`、`sourceService=medical-record-service`、`notificationType=CASE_ARCHIVE_READY`、`dedupeKey` 和通知落表，且 `sourceEventId/sourceEventType` 为空；两条路径都必须通过 WebSocket 或 REST 补拉读到通知，并额外执行缺来源、非法 producer、事件/动作来源冲突三类契约负例。还必须由管理员执行一次真实角色权限变更、员工账号绑定重试成功或员工停用动作，断言 `PermissionChangedEvent`、`permissionsVersion` 递增、网关和业务服务权限缓存失效，以及旧 token 被拒绝或前端成功刷新到新权限快照；不得断言该动作产生普通通知、通知落表、未读数变化或 REST 通知补拉记录。病案 blocking 展示只作为 P1 或 P0 附加负向用例，不作为 P0 成功路径通过条件。P0 矩阵中 `API_AVAILABLE_ONLY` 的 Prompt/RAG、医技 AI 初步报告、影像 AI、AI 排班、退款、退药、发票、日结和运维死信只断言入口、DTO、鉴权、Knife4j、网关 route、真实接口或空列表可用；它们的完整业务断言必须放入最终完整交付验收矩阵。失败时优先检查 service token、消息队列、Outbox/Inbox、Prompt/RAG 种子、AI profile 和网关 route。

P0 `READY` 数据条件必须由脚本显式构造，不能依赖随机种子或人工后台修表。最短成功路径只覆盖一个完整就诊 visit，不进入退款、退药、人工处理、医技取消、更正、死信 blocking 或日结调整分支；这些能力保留为 P1/P2 或附加负向用例。P0 允许检查或检验二选一完成，但处置和处方链路必须同时完成。

| 资料项 | P0 必须存在 | P0 必须不存在 | 允许 warning | `READY` 判定 |
|---|---|---|---|---|
| 挂号与候诊 | 已支付挂号、`Registration.status=COMPLETED`、`QueueTicket.status=FINISHED`、`VisitCaseCreatedEvent` 已处理 | 未支付挂号、退号、退款中、人工处理 | 无 | blocking 全部通过 |
| 预问诊摘要 | 已创建并绑定 visit 的预问诊摘要或明确记录“无预问诊” | 未授权给接诊医生的摘要 | 摘要缺失但医生已人工记录主诉 | warning 不阻止归档 |
| 初诊与诊断 | 初诊记录已保存，至少一个当前有效诊断 | 诊断草稿未确认 | 无 | blocking 通过 |
| 检查或检验 | 检查订单或检验订单至少一类存在，已支付、任务已创建、最终结果 `COMPLETED` | 医技任务取消、结果更正、退款中、死信未处理 | 附件或影像元数据缺失但结果文本可读 | 至少一条医技链路完成即可满足 P0；另一类可不存在 |
| 处置 | 一个处置订单已确认、已支付、任务已创建、执行记录 `CONFIRMED` 或任务 `COMPLETED` | 处置退款、人工处理、材料差异未闭合 | 无 | blocking 通过 |
| 处方与发药 | 一个处方已确认、已支付，确认前存在当前处方版本匹配且 `reviewStatus=READY_FOR_CONFIRM` 的 `PrescriptionAiReviewRecord`，确认后该审核记录为 `CONFIRMED_BOUND` 或等价绑定态，`Prescription.status=DISPENSED`，`DispenseRecord.status=DISPENSED` | 未经 AI 审核确认的处方、审核记录缺失/无效/版本不匹配、未支付处方、未发药、退药、退款中 | 无 | blocking 通过；P0 默认不允许人工 AI 旁路 |
| 收费支付 | 挂号、医技、处置、处方收费单均已支付或按 P0 不存在的项目不建单 | `RefundRecord`、退款申请、失败退款人工关闭 | 发票未开具、日结未生成 | 支付 blocking 通过；发票日结不是 P0 READY 前置 |
| 正式病历 | 医生已保存 `MedicalRecord.status=CONFIRMED`；AI 草稿 final 已写回或医生手工确认正式病历 | 只有 `MedicalRecordDraft`、正式病历 `VOIDED` | AI 生成降级但医生人工确认正式病历 | blocking 通过 |
| AI 与 RAG | P0 相关 AI 调用有 `AiInteractionRecord`，流式病历有 `AiStreamCompletedEvent` | AI final 死信未处理且正式病历缺失 | local-ai、AI 降级、RAG 未命中、非阻塞解析失败 | 医生确认后只作为 warning |
| 通知 | 至少一次 `NotificationRequestedEvent` 成功落表，WebSocket 或 REST 补拉可见 | 通知来源字段非法、通知请求死信 | 通知在线推送失败但 REST 可补拉 | 通知失败不阻塞医疗归档，但 P0 通知断言必须通过 |
| Outbox | 当前 visit 相关 P0 事件的 `outbox_event.status=PUBLISHED`；HTTP poller 多订阅方下，影响当前 visit 的相关 `outbox_delivery.deliveryStatus` 全部成功或带 `manualSkip=true` 且 `archiveImpact=NON_BLOCKING/BLOCKING_ACCEPTED` | 影响当前 visit 的 `outbox_event.status=FAILED/DEAD_LETTERED`，或相关 `outbox_delivery.deliveryStatus` 失败且未被可编码跳过 | 与当前 visit 无关的死信 | 当前 visit 无 blocking Outbox 或投递明细失败 |
| Inbox | 当前 visit 相关 P0 消费记录均为 `PROCESSED` 或明确 `SKIPPED_OLD_VERSION`；人工跳过只能通过 `manualSkip/skipReason/archiveImpact/skippedBy/skippedAt` 辅助判定 | 影响当前 visit 的 `FAILED`、`DEAD_LETTERED` 未处理；`archiveImpact=BLOCKING_ACCEPTED` 但缺少归档风险说明 | 与当前 visit 无关的死信 | 当前 visit 无 blocking Inbox 失败 |

归档检查返回 `READY` 时，若存在 warning，P0 脚本必须传 `confirmWarnings=true` 调用归档接口，并断言 warning 被写入归档快照；若 warning 只来自通知在线投递失败、AI 降级或 RAG 未命中，允许归档。任何 blocking 项存在时不得通过 P0 成功路径。

### 网关 routes 与 Feign 配置

网关 routes 使用路径前缀路由：`/api/auth/**` 到 auth，`/api/catalog/**` 到 catalog，`/api/patient/**` 到 patient，`/api/registrations/**` 到 registration，`/api/outpatient/**` 到 outpatient，`/api/medical-tech/**` 到 medical-tech，`/api/treatment/**` 到 treatment，`/api/prescriptions/**` 到 prescription，`/api/billing/**` 到 billing，`/api/pharmacy/**` 到 pharmacy，`/api/medical-records/**` 和 `/api/case-archives/**` 到 medical-record，`/api/ai/**` 到 ai，`/api/notifications/**` 和 `/ws/notifications` 到 notification，`/ws/session-control` 到网关本地 handler，`/api/ops/**` 到 ops。需求兼容路径也必须显式配置网关 route：`/api/doctor/**` 到 `catalog-service`，`/api/registration/**` 到 `registration-service`，`/api/triage/**` 到 `patient-service`，`/api/prescription/**` 到 `prescription-service`，`/api/medical-record/**` 到 `medical-record-service`。兼容路径与正式路径共享同一 JWT 认证、角色授权、`Idempotency-Key` 处理、`X-Trace-Id` 传递、统一错误码、事件副作用和 Knife4j 兼容分组；只允许在 Controller/BFF 边界做旧字段别名和 DTO 同构适配。`/api/ops/**` 只暴露聚合运维入口，业务服务的 `/internal/ops/**` 不经公网网关直接暴露。`/ws/session-control` 不进入服务发现或 Feign 配置，不允许 `notification-service` 承载或订阅控制消息；网关消费 `PermissionChangedEvent` 后按在线 session 索引推送，离线用户依靠下一次 `auth/me` 或接口权限版本校验补偿。

Feign 或 REST client base-url 由配置注入，例如 `services.catalog.base-url`、`services.billing.base-url`、`services.ai.base-url`，本地默认指向 Docker Compose 服务名，单服务调试可覆盖为 `localhost` 端口。服务间调用必须由 Feign 拦截器自动附带 service token、traceId、callerService 和调用 scope；目标服务使用统一 `ServiceTokenVerifier` 校验签名、audience、过期时间和 scope。默认 scope 由调用客户端显式声明，不允许用通配 scope 覆盖所有接口。

### Outbox 默认实现

教学环境默认可使用数据库 Outbox 轮询：业务事务写入 outbox 表，后台任务按 `NEW`、`PUBLISHING`、`PUBLISHED`、`PARTIAL_FAILED`、`FAILED`、`DEAD_LETTERED` 状态投递到消息队列或 HTTP broker；消费者写 inbox 表并处理。若引入 RabbitMQ，Outbox 仍作为本地事务保障，RabbitMQ 只负责传输。

Outbox 状态统一为 `NEW`、`PUBLISHING`、`PUBLISHED`、`PARTIAL_FAILED`、`FAILED`、`DEAD_LETTERED`；Inbox 状态统一为 `RECEIVED`、`PROCESSING`、`PROCESSED`、`RETRYING`、`SKIPPED_OLD_VERSION`、`FAILED`、`DEAD_LETTERED`，不定义通用 `SKIPPED` 状态。HTTP poller 多订阅方场景必须保留 handler 级投递明细，`ops-service` 查询 outbox 时同时展示总状态和订阅方明细，重放可选择整个事件或指定失败 handler。管理端可以查询失败事件、查看 payload、按 handler 重放或标记跳过；人工跳过通过 `manualSkip=true`、`skipReason`、`archiveImpact=NON_BLOCKING/BLOCKING_ACCEPTED`、`skippedBy`、`skippedAt` 写入 `inbox_event`、`outbox_delivery` 或运维审计，不通过未定义状态表达。归档检查只在 `archiveImpact=NON_BLOCKING` 或 `BLOCKING_ACCEPTED` 且归档快照记录风险接受说明时解除 blocking。重放必须保留原 `eventId`，不能生成新业务事实。

### Knife4j 与前端代理

每个服务暴露 `/v3/api-docs` 和 `/doc.html`，网关聚合为 `/doc.html` 或 `/docs/{service}`。Knife4j 分组名必须包含服务名和版本，接口文档标明角色、幂等头、状态机副作用和事件。

Vite 开发代理：`/api`、`/ws` 均代理到 `http://localhost:8080`，其中 `/ws/notifications` 由网关转发到 `notification-service`，`/ws/session-control` 由网关本地处理。Nginx 演示部署把前端静态资源托管在根路径，并反向代理 `/api`、`/ws` 到网关；`/ws` 需要开启 HTTP/1.1 upgrade、保留 `Connection/Upgrade` 头并设置长连接超时。SSE 连接走 `/api/ai/stream-sessions/{id}/events`，需要关闭代理缓冲并保持长连接超时大于单次 AI 生成上限。

### 启动与健康检查

启动顺序为基础设施、auth、catalog、ai、notification、核心业务服务、gateway、frontend。每个服务提供 `/actuator/health`，网关健康检查聚合下游状态。联调前检查 MySQL schema、消息队列、AI profile、Prompt 模板和知识库种子数据是否就绪。

## 设计决策

选择微服务作为实际架构，是因为需求明确要求服务边界、数据归属、服务间协作、JWT 传播、API 文档和微服务部署。若继续以模块化单体为主，会无法表达跨服务一致性、通知、AI 能力隔离和部署拓扑。

选择 `ai-service` 统一封装 Spring AI，是为了让业务服务依赖稳定场景契约，而不是依赖模型供应商、裸 HTTP、Prompt 拼接或向量库细节。Spring AI 负责模型、Embedding、VectorStore、Prompt 和 streaming 的技术边界，业务服务只处理 AI 结果是否被人工采纳。

选择 REST/OpenFeign 加事件协作，是为了在教学复杂度内平衡可理解性和微服务一致性。同步接口保证页面即时交互，事件保证支付、医技、处置、药房、通知和病案读模型可以最终一致地推进。

选择 `billing-service` 作为支付和退款唯一事实源，是为了避免处方、药房、处置和医技服务各自制造支付事实造成重复任务或任务缺失。`PrescriptionPaidEvent` 是本轮完整交付固定采用的处方支付派生事件，只能由 `prescription-service` 消费支付事实后产生。

选择 `outpatient-service` 作为检查、检验和处置订单事实源，是因为这些订单来自医生坐诊决策，必须与初诊、诊断、医嘱确认和就诊主索引保持一致。医技和处置服务只拥有执行事实，避免同一医嘱在多个服务中出现事实源竞争。

选择独立 `treatment-service` 和独立处置状态机，是因为处置链路存在支付后执行、退款取消、执行中人工处理和已执行后财务调整等差异，不能简单复用检查/检验任务状态。

选择 SSE 承载 AI 流式输出、WebSocket 承载业务通知，是因为两者状态模型不同。AI 流式是一条请求的连续生成过程，适合 SSE、sequence 和片段补拉；通知是多业务事件主动推送，适合 WebSocket topic 和 REST 补拉。

选择独立影像 AI 分析模型，是因为影像展示需要 overlay、置信度、复核状态和报告引用，不能只作为一段医技报告文本保存。

选择 `catalog-service` 保存 AI 排班草案而不是由 `ai-service` 保存，是因为排班草案需要校验医生、科室、号源和正式排班唯一约束。`ai-service` 只负责生成建议，`catalog-service` 才是目录和排班事实源。

选择 Docker Compose 服务名 + 静态网关 routes + 静态 Feign/base-url 作为默认服务发现策略，是为了降低教学项目落地复杂度，同时保留注册中心作为可选扩展。

## 修订说明（v2）

| 审查意见 | 修改措施 |
|---|---|
| 挂号列表正式接口缺失，兼容入口无法落到可编码契约 | 在挂号 API 表中补充 `GET /api/registrations`，明确患者、医生、收费员、管理员的查询权限，定义筛选字段、分页响应、queue/charge/refund 摘要和 `GET /api/registration/list` 的旧字段别名映射。 |
| 预问诊多轮 AI 对话缺少业务入口和状态闭环 | 增加 `PreConsultationAiChatPolicy`、`PRE_CONSULTATION_CHAT` 场景、`POST /api/patient/pre-consultations/{sessionId}/ai-chat` 契约、AI 追问消息写入规则、sequence 规则、`AI_CHAT_RUNNING/TRIAGE_READY` 状态、final 写回会话摘要与 `canEnterTriage` 的闭环，并明确降级后允许手工挂号。 |
| 门诊 AI 诊断/医嘱建议返回建议 id 但缺少业务侧资源和 final 写回契约 | 增加 `DiagnosisSuggestion` 与 `OrderSuggestion` 业务资源、状态机、详情/列表接口、流式 final 幂等写回键、采纳/修改采纳/拒绝审计和正式诊断/医嘱确认绑定规则；接口返回统一收敛为 `diagnosisSuggestionId` 与 `orderSuggestionId`。 |
| 流式访问令牌过期后的重新授权契约不完整 | 增加 `POST /api/ai/stream-sessions/{id}/read-token`，要求业务 JWT 或 service token 重新校验 session owner、scene、业务对象和授权快照后签发短期读取 token；同步更新读取授权规则、业务详情恢复锚点和前端 `aiStore` 续签流程。 |
| `MEDICATION_SUGGESTION` 场景枚举未与接口矩阵和落库确认关系对齐 | 将用药建议固定归入 `PRESCRIPTION_REVIEW.medicationSuggestions`，移除独立公开 `AiScene`、独立 API 入口和独立通知 producer，并在处方 AI 审核 DTO、`PrescriptionAiReviewRecord`、高风险 producer 矩阵和 AI 场景入口矩阵中保持一致。 |
