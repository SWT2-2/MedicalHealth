# 东软智慧云脑诊疗平台技术方案（v2）

## 1. 方案边界

本技术方案基于 `/root/work/docs/1_requirements.md` 与 `/root/work/docs/2_design.md`。需求文档是功能范围、角色、交付成果、答辩和非功能要求的规范来源；架构级 OOD 是服务边界、数据所有权、事件协作、核心抽象、接口与部署边界的规范来源。

本方案只确定编码实现前必须明确的技术选型和技术路径，不重复 OOD 中所有 DTO 字段、状态枚举和事件矩阵。编码时以本方案确定的工程技术路线为准，以 `docs/2_design.md` 的接口、状态机、事件 payload、归档资料映射、通知触发矩阵和验收矩阵作为详细契约来源。

最终交付必须采用实际微服务落地，不以模块化单体替代。已有 `/root/work/medicalhealth/backend` 单体骨架仅作为基础配置和代码风格参考；最终工程应拆分为独立后端服务、独立 schema、独立进程、独立 Knife4j 分组、独立 Outbox/Inbox 和独立 service token audience。

AI 能力必须经 `ai-service` 统一封装 Spring AI。业务服务不得直接裸 HTTP 调用模型，不得直接依赖模型 provider、Prompt 拼接、Embedding 或 VectorStore 细节。所有 AI 输出只作为建议、草稿、初步报告、风险提示或排班草案，必须经医生、医技人员、药师或管理员确认后才进入正式业务状态。

## 2. 技术事实与版本决策

### 2.1 已确认技术事实

- Spring Cloud 官方项目页的兼容矩阵标明：Spring Cloud `2025.0.x` 对应 Spring Boot `3.5.x`，Spring Cloud `2025.1.x` 对应 Spring Boot `4.0.x`。本项目固定 Spring Boot 3，因此不采用 `2025.1.x`。
- Maven Central 元数据确认：Spring Boot `3.5.15`、Spring Cloud Dependencies `2025.0.3`、Spring AI BOM `1.1.8`、Knife4j OpenAPI3 Jakarta starter `4.5.0` 均已发布。
- Spring Cloud Gateway 文档把 Gateway Server WebFlux 和 Gateway Server Web MVC 作为不同 starter；Gateway Server WebFlux starter 为 `spring-cloud-starter-gateway-server-webflux`，Gateway Server Web MVC starter 为 `spring-cloud-starter-gateway-server-webmvc`。
- Spring Cloud Gateway 参考文档首页只明确 Gateway Server WebFlux 与 Gateway Server Web MVC 两类能力，并把 WebSocket、HTTP client、超时、全局过滤器等长连接相关配置放在 WebFlux Gateway 章节；上一版采用 Gateway Server Web MVC 统一透传 WebSocket 的方案缺少可验证依据。
- Spring AI 文档确认 `ChatClient`、结构化输出、Embedding、VectorStore、ETL、Streaming 能覆盖本项目 Chat、RAG、知识库导入、流式生成和结构化结果解析的技术路径。

### 2.2 后端父工程版本

后端父工程固定以下版本组合：

| 项 | 决策 |
|---|---|
| JDK | Java 17。禁止使用 Java 21/25 专属 API，保证课程环境可运行。 |
| Spring Boot | `3.5.15`。所有服务统一继承同一 parent 或 BOM。 |
| Spring Cloud | `2025.0.3` BOM。原因是该 release train 对应 Spring Boot `3.5.x`。 |
| Spring AI | `1.1.8` BOM。原因是本项目固定 Spring Boot 3；Spring AI `2.0.0` 只作为未来 Boot 4 升级路线，不进入默认实现。 |
| API 网关 | `api-gateway` 使用 Spring Cloud Gateway Server WebFlux，依赖 `spring-cloud-starter-gateway-server-webflux`。 |
| 业务 Web 栈 | 除 `api-gateway` 外，所有业务服务继续使用 Spring MVC，依赖 `spring-boot-starter-web`。 |
| WebSocket 服务 | `notification-service` 使用 Spring MVC/Servlet WebSocket，依赖 `spring-boot-starter-websocket`；`api-gateway` 本地 `/ws/session-control` 使用 WebFlux WebSocketHandler。 |
| OpenFeign | 使用 Spring Cloud OpenFeign，由 Spring Cloud BOM 管理版本。 |
| API 文档 | `knife4j-openapi3-jakarta-spring-boot-starter:4.5.0`。每个服务独立文档，网关聚合。 |
| 数据库 | MySQL 8.x；测试可用 H2/Testcontainers，但验收数据库必须是 MySQL。 |
| 迁移 | Flyway，由 Boot BOM 管理；每服务独立 migration。 |
| 消息 | RabbitMQ topic exchange 为默认传输；HTTP outbox-poller 可作为教学 fallback，但事件信封和 Inbox/Outbox 表结构一致。 |
| JWT | `jjwt` 0.12.x 或等价 JOSE/JWT 库统一封装在 common 安全模块，用户 token 与 service token 分离。 |
| 前端 | Vue 3、TypeScript、Vite、Element Plus、Axios、Vue Router、Pinia、`vue-tsc`。 |

Spring AI `2.0.0`、Spring Cloud `2025.1.x`、Spring Boot 4.x 不进入本项目默认版本线。若未来升级，必须整体迁移 Boot/Cloud/AI BOM 并重新验证 Gateway、OpenFeign、Knife4j、Spring AI provider starter 和 Java 版本。

### 2.3 Maven 收敛规则

根 `pom.xml` 使用统一 `dependencyManagement` 导入 Spring Cloud BOM 与 Spring AI BOM。所有子服务禁止声明不同 Spring Boot、Spring Cloud、Spring AI 版本。Maven Enforcer 必须开启：

- `requireJavaVersion=[17,18)`
- `dependencyConvergence`
- `requireUpperBoundDeps`
- 禁止除 `api-gateway` 外的服务引入 `spring-cloud-starter-gateway-*`
- 禁止除 `api-gateway` 外的服务引入 `spring-boot-starter-webflux`
- 禁止除 `ai-service` 外的服务引入 Spring AI model、embedding、vector store starter
- 禁止业务服务直接引入模型 provider SDK 或裸 HTTP model client

`api-gateway` 只引入 Gateway Server WebFlux，不引入 `spring-boot-starter-web` 和 Gateway Server Web MVC。业务服务只引入 Spring MVC，不引入 WebFlux。这个隔离是为了让长连接统一入口可落地，同时保持需求中的 Spring MVC 业务开发模型。

## 3. 工程组织

后端采用 Maven 多模块仓库：

```text
backend-services/
  pom.xml
  common-lib/
  api-gateway/
  auth-service/
  catalog-service/
  patient-service/
  registration-service/
  outpatient-service/
  medical-tech-service/
  treatment-service/
  prescription-service/
  billing-service/
  pharmacy-service/
  medical-record-service/
  ai-service/
  notification-service/
  ops-service/
```

`common-lib` 只放通用技术组件：统一响应、错误码、traceId、幂等、Outbox/Inbox 基础类型、service token、审计工具、OpenAPI 公共配置、分页 DTO、事件信封和公共安全工具。禁止放业务实体、Repository、跨服务领域对象或状态机。

每个业务服务内部固定分层：

```text
{service}
  controller
  application
  domain
  repository
  infrastructure
  event
  dto
  config
```

- `controller` 只处理 HTTP 边界、参数校验、Knife4j 标注、当前用户解析和 DTO 适配。
- `application` 负责用例编排、事务边界、幂等记录、跨服务调用、Outbox 写入。
- `domain` 保存聚合、值对象、状态机 Policy 和业务规则。
- `repository` 只访问本服务 schema。
- `infrastructure` 放 Feign client、RabbitMQ publisher/consumer、文件存储、Redis、JWT、外部适配器。
- `event` 放事件发布、事件消费 handler、Outbox/Inbox 映射和 payload 类型。

前端保持单一 Vue 应用，按角色工作台拆路由、API client 和 Pinia store，不拆多个前端工程。所有浏览器请求只访问统一前端域名；由 Nginx 和 `api-gateway` 完成 `/api`、`/ws/notifications`、`/ws/session-control`、SSE 和文档入口的代理。

## 4. 微服务职责与数据所有权

服务划分沿用 OOD，不允许实现阶段重新合并事实源：

| 服务 | 实现重点 |
|---|---|
| `api-gateway` | 统一 HTTP/WebSocket/SSE 边界、CORS、JWT 初校验、路由、限流、traceId、REST/SSE/WebSocket 代理、Knife4j 聚合、本地 `/ws/session-control`。只使用 WebFlux Gateway。 |
| `auth-service` | 账号、JWT、refresh、角色切换、权限点、权限版本、员工绑定导致的 `PermissionChangedEvent`。 |
| `catalog-service` | 科室、员工/医生档案、排班、药品、检查/检验/处置项目、处方模板、AI 排班草案和正式排班事实。 |
| `patient-service` | 患者档案、预问诊会话、多轮 AI 追问、分诊结果、预问诊与挂号/就诊绑定、医生摘要授权。 |
| `registration-service` | 挂号、退号、候诊、叫号、过号、重叫、接诊、队列事件。 |
| `outpatient-service` | `VisitCase`、初诊、诊断、AI 诊断建议、AI 医嘱建议、检查/检验/处置订单事实源、`VisitOverview`。 |
| `medical-tech-service` | 检查/检验执行任务、最终结果、结果更正、附件、AI 初步报告复核、影像 AI 分析复核。 |
| `treatment-service` | 处置执行任务、执行记录、更正、退款后取消、执行中人工处理闭合。 |
| `prescription-service` | 处方草稿、模板套用记录、AI 审核记录、处方确认、撤回、支付读模型、发药/退药读模型。 |
| `billing-service` | 收费单、模拟支付、退款、发票、补打/重打、日结、差异调整、支付和退款事实唯一来源。 |
| `pharmacy-service` | 待发药、配药、发药、未发药取消、已发药退药、模拟库存变动。 |
| `medical-record-service` | AI 病历草稿、正式病历、病案完整性检查、归档、补充资料。 |
| `ai-service` | Spring AI、Prompt、RAG、Embedding、VectorStore、AI 记录、流式会话、模型适配和降级。 |
| `notification-service` | `/ws/notifications`、通知落表、已读、游标补拉、topic 展开。 |
| `ops-service` | 聚合各服务 Outbox/Inbox/死信、重放、跳过、归档死信影响查询。 |

每个服务使用独立 MySQL schema，例如 `his_auth`、`his_catalog`、`his_patient`。服务间共享只传 id、快照和事件 payload，不共享 JPA 实体，不跨 schema join，不跨服务直接写表。

## 5. 网关、实时通道、认证与授权

### 5.1 网关最终选型

`api-gateway` 最终采用 Spring Cloud Gateway Server WebFlux，而不是 Gateway Server Web MVC。该决策只影响网关服务；其他业务服务继续使用 Spring MVC。

选择 WebFlux Gateway 的原因：

- 需要一个可验证的统一入口同时承载 REST、SSE 和 WebSocket。
- `/ws/notifications` 是 P0 和最终交付能力，必须可靠代理 WebSocket upgrade、长连接生命周期、心跳和断线重连。
- `/api/ai/stream-sessions/{id}/events` 是 SSE 长连接，不能被普通阻塞式代理缓冲或提前超时。
- `/ws/session-control` 是网关本地 WebSocket handler，WebFlux 可在同一网关服务内以 WebSocketHandler 实现。

明确不采用的方案：

- 不使用 Gateway Server Web MVC 代理 WebSocket。上一版方案缺少官方可验证依据，已废弃。
- 不让业务服务直接暴露给浏览器。Nginx 对外仍只暴露统一前端域名，所有 `/api` 和 `/ws` 都进入 `api-gateway`。
- 不让 `notification-service` 承载 `/ws/session-control`。权限控制消息仍由 `api-gateway` 本地通道发送。

### 5.2 网关路由归属

REST 和 SSE route：

| 路径 | 目标 |
|---|---|
| `/api/auth/**` | `auth-service` |
| `/api/catalog/**`、`/api/doctor/**` | `catalog-service` |
| `/api/patient/**`、`/api/triage/**` | `patient-service` |
| `/api/registrations/**`、`/api/registration/**` | `registration-service` |
| `/api/outpatient/**` | `outpatient-service` |
| `/api/medical-tech/**` | `medical-tech-service` |
| `/api/treatment/**` | `treatment-service` |
| `/api/prescriptions/**`、`/api/prescription/**` | `prescription-service` |
| `/api/billing/**` | `billing-service` |
| `/api/pharmacy/**` | `pharmacy-service` |
| `/api/medical-records/**`、`/api/medical-record/**`、`/api/case-archives/**` | `medical-record-service` |
| `/api/ai/**` | `ai-service`，包含 SSE `/api/ai/stream-sessions/{id}/events` |
| `/api/notifications/**` | `notification-service` |
| `/api/ops/**` | `ops-service` |

WebSocket route：

| 路径 | 入口归属 | 代理方式 |
|---|---|---|
| `/ws/notifications` | `notification-service` | `api-gateway` WebFlux route，目标 URI 使用 `ws://notification-service:8113/ws/notifications`；Nginx 只代理到网关。 |
| `/ws/session-control` | `api-gateway` 本地 | WebFlux WebSocketHandler，不转发、不落通知表、不进入服务发现。 |

WebSocket route 必须显式优先于普通 `/api` route。`/ws/session-control` 本地 handler 的 mapping 优先级高于任何 gateway route，避免被误转发。

### 5.3 REST、SSE 与 WebSocket 认证

REST 认证：

- 网关校验用户 JWT 签名、过期、tokenVersion、permissionsVersion 和基础角色路由。
- 下游服务继续做方法级授权和资源归属校验。
- 网关向下游透传 `Authorization`、`X-Trace-Id`、`X-Account-Id`、`X-Active-Role`、`X-Tenant`、`X-Permissions-Version`；下游不能只信任这些 header，仍需校验 token 或网关签名 header。

SSE 认证：

- 前端创建流式会话时走业务服务或 `ai-service`，返回 `aiStreamSessionId`、`sseUrl`、`streamAccessToken`、`streamStatusUrl`、`finalResultUrl`。
- 浏览器 EventSource 访问 `/api/ai/stream-sessions/{id}/events?streamAccessToken=...`，读取授权以 `streamAccessToken` 为准。
- 网关仅做 trace、限流和路径路由，不把普通用户 JWT 当作 SSE 读取授权。
- `ai-service` 校验 `streamAccessToken` 的 session、owner、scene、businessObject 和只读 scope。

`/ws/notifications` 认证：

- 前端连接 `/ws/notifications?access_token=...`，也允许通过 `Authorization` 或 `Sec-WebSocket-Protocol` 传 token。
- 网关 WebFlux filter 做初步 JWT 校验、traceId 注入和连接限流；`notification-service` 在握手阶段再次校验 JWT 和账号状态。
- 网关可把校验后的 `X-Account-Id`、`X-Active-Role`、`X-Tenant`、`X-Trace-Id` 作为握手 header 透传，但通知服务不得只信任 header。
- 通知服务维护 topic：`user:{id}`、`role:{role}`、`department:{id}`、`visit:{visitCaseId}`，断线后前端使用 REST 补拉。

`/ws/session-control` 认证：

- 由网关本地 handler 校验 JWT 签名、过期、tokenVersion、permissionsVersion、账号状态和 `clientSessionId`。
- session 绑定到 `accountId + clientSessionId`。
- 只发送 `AUTH_PERMISSION_REFRESH` 等会话控制消息，不接收业务命令，不写 `NotificationRecord` 或 `NotificationDelivery`。
- 消息幂等键为 `permission:{roleId}:{permissionsVersion}:{accountId}`。

### 5.4 长连接配置

`api-gateway`：

- Gateway WebFlux route 对 `/ws/notifications` 使用 `ws://` URI。
- `/api/ai/stream-sessions/*/events` 禁用会修改响应体的 filter，保留 `text/event-stream`。
- 网关级连接超时默认 5 秒；SSE 和 WebSocket response/read timeout 配置为 30 分钟或更高。
- 对 SSE route 禁止响应压缩和缓冲，保留 `Cache-Control: no-cache`。
- 对 WebSocket route 保留 `Upgrade`、`Connection`、`Sec-WebSocket-*` 头。

Nginx：

- `/api/ai/stream-sessions/` 设置 `proxy_buffering off`、`proxy_cache off`、`proxy_read_timeout 1800s`、`proxy_send_timeout 1800s`。
- `/ws/` 设置 `proxy_http_version 1.1`、`proxy_set_header Upgrade $http_upgrade`、`proxy_set_header Connection "upgrade"`、`proxy_read_timeout 1800s`。
- `/api` 普通 REST 可使用默认缓冲，但统一传递 `X-Request-Id` 或 `X-Trace-Id`。

Vite dev proxy：

- `/api` 代理到 `http://localhost:8080`。
- `/ws` 代理到 `ws://localhost:8080` 并设置 `ws: true`。

### 5.5 用户 JWT

`auth-service` 是唯一用户 JWT 签发方。JWT claims 至少包含：

- `accountId`
- `activeRole`
- `roles`
- `patientId`
- `staffId`
- `departmentId`
- `profileId`
- `tenant`
- `permissionsVersion`
- `tokenVersion`
- `expiresAt`

多角色账号通过 `POST /api/auth/switch-role` 切换角色并获得新 access token 和权限快照。患者只能访问本人数据；医生只能访问接诊、授权科室或被转诊授权的数据；医技、药房、收费、管理员按岗位权限访问对应工作台。

### 5.6 Service Token

服务间调用使用短期 HMAC JWT service token。claims 包含 `iss`、`sub=callerService`、`aud=targetService`、`scope`、`traceId`、`tenant`、`iat`、`exp`，默认 TTL 5 分钟。

Feign 拦截器统一附带：

- `Authorization: Bearer {serviceToken}`
- `X-Trace-Id`
- `X-Caller-Service`
- `X-Service-Scope`

目标服务校验 audience、scope、过期时间和 traceId。scope 采用 `服务.资源.动作`，例如 `billing.charge.create`、`ai.scene.invoke`、`medical-record.draft.ai-final.write`、`notification.publish`。

## 6. 通用 API、错误模型与兼容入口

所有前端接口返回统一结构：

```json
{
  "code": "SUCCESS",
  "message": "ok",
  "data": {},
  "traceId": "trace-id",
  "timestamp": "2026-06-16T00:00:00Z"
}
```

错误响应额外包含：

```json
{
  "code": "STATE_CONFLICT",
  "message": "当前状态不允许操作",
  "traceId": "trace-id",
  "timestamp": "2026-06-16T00:00:00Z",
  "error": {
    "service": "prescription-service",
    "stage": "confirm",
    "reason": "AI_REVIEW_REQUIRED",
    "retryable": false,
    "requiredAction": "RUN_AI_REVIEW"
  }
}
```

通用错误码沿用 OOD：`AUTH_REQUIRED`、`TOKEN_EXPIRED`、`TOKEN_REVOKED`、`PERMISSION_VERSION_EXPIRED`、`ROLE_SWITCH_REQUIRED`、`FORBIDDEN`、`SERVICE_AUTH_REQUIRED`、`SERVICE_SCOPE_DENIED`、`VALIDATION_FAILED`、`NOT_FOUND`、`STATE_CONFLICT`、`IDEMPOTENCY_REPLAY`、`DOWNSTREAM_UNAVAILABLE`、`AI_DEGRADED`、`EVENT_PENDING`。

原始需求中显式给出的兼容入口必须保留整个教学项目周期，例如 `/api/patient/login`、`/api/patient/info`、`/api/doctor/list`、`/api/registration/create`、`/api/triage/consult`、`/api/prescription/check`、`/api/medical-record/generate`。兼容入口只在 Controller/BFF 边界做字段别名和 DTO 同构适配，不复制业务流程，不改变事实源、状态机或事件副作用。

创建、确认、支付、退款、发药、归档、AI 调用、AI 流式会话、通知请求和排班应用接口必须要求 `Idempotency-Key`。服务端使用 `idempotency_record` 保存业务键、请求 hash、响应快照和过期时间。

## 7. 持久化与迁移

每个服务使用独立 Flyway migration。命名：

```text
V1_0_0__{service}_schema.sql
V1_1_0__{service}_seed_demo.sql
```

每个服务都必须有以下公共表或等价表：

- `outbox_event`
- `outbox_delivery`，HTTP poller 模式必须记录订阅方/handler 级投递状态；RabbitMQ 模式也建议保存投递审计
- `inbox_event`
- `idempotency_record`
- `operation_audit`

所有业务表统一包含 `id`、`created_at`、`updated_at`、`created_by`、`updated_by`、`version`。JPA 使用 `@Version` 做乐观锁，列表查询通过 DTO 投影或读模型查询，避免跨聚合深层级联。

历史业务记录保存名称、价格、医生、科室、项目、模板版本、药品规格等快照，不依赖当前目录表。JSON 字段只用于 AI raw 摘要、RAG 引用、overlay JSON、扩展快照；状态、金额、业务 id、时间、版本、当前有效标识必须拆列。

## 8. 事件可靠性与 Saga

### 8.1 事件传输

默认使用 RabbitMQ topic exchange：

- exchange：`{domain}.events`
- routing key：`{domain}.{aggregate}.{action}.v{version}`
- dead-letter exchange：`{domain}.events.dlx`
- consumer queue：`{consumer-service}.{event-name}.q`

每个跨服务事件必须使用统一信封：

- `eventId`
- `eventType`
- `eventVersion`
- `producer`
- `occurredAt`
- `traceId`
- `tenant`
- `operatorId`
- `operatorRole`
- `businessType`
- `businessId`
- `aggregateVersion`
- `idempotencyKey`
- `payload`

业务事务内先写业务表和 `outbox_event`，由 publisher 异步发布。消费者先写 `inbox_event` 去重，再执行业务处理。重复事件按 `eventId` 和业务唯一键跳过；落后版本记录 `SKIPPED_OLD_VERSION`；依赖对象缺失进入重试，耗尽后死信。

### 8.2 必须保持的单源路径

- 挂号费用创建：`registration-service` 同步调用 `billing-service` 创建挂号收费单；`RegistrationCreatedEvent` 不触发建单。
- 支付事实：只有 `billing-service` 发布 `PaymentSucceededEvent`。
- 退款事实：只有 `billing-service` 发布 `RefundSucceededEvent`。
- 处方发药：`billing-service -> PaymentSucceededEvent(PRESCRIPTION) -> prescription-service -> PrescriptionPaidEvent -> pharmacy-service`，药房不直接消费处方支付事件建单。
- 退药退款建单：`pharmacy-service` 同步调用 `billing-service` 创建 `RefundRecord`；`PharmacyReturnRequestedEvent` 不触发退款建单。
- AI 高风险通知：只有 `ai-service` 内部通知请求生成器从 `AiHighRiskDetectedEvent` 派生 `NotificationRequestedEvent(AI_HIGH_RISK)`。
- 权限变化：`PermissionChangedEvent` 只用于权限缓存和 `/ws/session-control` 控制消息，不进入普通通知表。

### 8.3 P0 必测事件

P0 最小联调必须断言以下事件出现在 Outbox/Inbox 并成功消费：`RegistrationCreatedEvent`、`ChargeBillCreatedEvent`、`PaymentSucceededEvent`、`RegistrationPaidEvent`、`VisitCaseCreatedEvent`、`QueueChangedEvent`、`MedicalOrderConfirmedEvent`、`MedicalTechTaskCreatedEvent`、`MedicalTechTaskCompletedEvent`、`TreatmentTaskCreatedEvent`、`TreatmentCompletedEvent`、`PrescriptionConfirmedEvent`、`PrescriptionPaidEvent`、`DispenseCompletedEvent`、`AiStreamCompletedEvent(MEDICAL_RECORD_DRAFT)`、`CaseArchivedEvent`、`NotificationRequestedEvent`、`PermissionChangedEvent`。

## 9. Spring AI、RAG 与流式实现

### 9.1 `ai-service` 内部结构

`ai-service` 内部拆为：

- `scenario`：`TRIAGE`、`PRE_CONSULTATION_CHAT`、`DIAGNOSTIC_ASSIST`、`ORDER_SUGGESTION`、`PRESCRIPTION_REVIEW`、`MEDICAL_RECORD_DRAFT`、`EXAMINATION_REPORT_ASSIST`、`LAB_REPORT_ASSIST`、`IMAGE_ANALYSIS`、`SCHEDULE_SUGGESTION`
- `prompt`：Prompt 模板、版本、发布、回滚、禁用、变量校验和输出 schema
- `rag`：知识库、chunk、EmbeddingJob、检索、引用快照
- `model`：Spring AI `ChatClient`、`ChatModel`、provider adapter、provider 配置
- `streaming`：`AiStreamSession`、`AiStreamFragment`、SSE、取消、read-token、final-result
- `record`：`AiInteractionRecord`、风险、解析状态、降级、人工确认状态
- `notification`：AI 高风险通知请求生成器

业务服务只能调用场景 API 或 Feign client，不依赖 `ChatClient`、`EmbeddingModel`、`VectorStore`。

### 9.2 AI 场景落库规则

每次 AI 调用必须写 `AiInteractionRecord`，保存 scene、业务对象、请求摘要、响应摘要、raw 引用、Prompt 版本、模型配置、RAG 命中、流式状态、解析状态、风险等级、降级状态和人工确认状态。

`MEDICATION_SUGGESTION` 不作为独立公开场景。用药建议固定为 `PRESCRIPTION_REVIEW.medicationSuggestions` 结构化字段，随 `PrescriptionAiReviewRecord` 的审核状态、确认绑定和病案归档引用闭合。

### 9.3 非流式调用

非流式调用通过 `POST /api/ai/scenes/{scene}/invoke` 或业务服务 Feign 封装完成。调用流程：

1. 业务服务准备输入快照和授权上下文。
2. `ai-service` 加载已发布 Prompt 模板和模型配置。
3. 按场景执行 RAG 检索并保存 `ragRefs`。
4. 使用 Spring AI `ChatClient` 或 `ChatModel` 调用模型。
5. 使用 Spring AI 结构化输出或项目 JSON schema 校验解析结果。
6. 写 `AiInteractionRecord`，返回 `aiRecordId`、`parsedResult`、`ragRefs`、`riskLevel`、`degraded`。

模型不可用、超时或限流时，允许按场景启用 degraded 结果，但必须记录 `degraded=true`、错误摘要和人工确认要求。

### 9.4 流式调用

流式创建接口返回统一字段：

- `aiStreamSessionId`
- `aiRecordId`
- `sseUrl=/api/ai/stream-sessions/{id}/events`
- `streamAccessToken`
- `streamStatusUrl=/api/ai/stream-sessions/{id}`
- `finalResultUrl=/api/ai/stream-sessions/{id}/final-result`

SSE 规则：

- `sequence` 从 1 递增，SSE `id` 等于 sequence。
- 客户端断线重连时优先传 `Last-Event-ID`，服务端从下一 sequence 继续发送。
- `final`、`error`、`cancelled` 后必须发送 `done`。
- 完成终态为 `COMPLETED` 或 `DEGRADED_COMPLETED`；取消为 `CANCELLED`；错误为 `FAILED`。

`AiStreamCompletedEvent` 由 `ai-service` 发布。业务服务消费 completion 后只写回建议、草稿、审核记录、AI 消息或影像分析记录，不自动推进正式医疗状态。各场景幂等键固定：

| 场景 | 写回服务 | 幂等键 |
|---|---|---|
| `PRE_CONSULTATION_CHAT` | `patient-service` | `preConsultationChat:{messageId}:{sessionId}:final:{finalVersion}` |
| `TRIAGE` | `patient-service` | `triage:{sessionId}:{aiStreamSessionId}:final:{finalVersion}` |
| `DIAGNOSTIC_ASSIST` | `outpatient-service` | `diagnosisSuggestion:{diagnosisSuggestionId}:{sessionId}:final:{finalVersion}` |
| `ORDER_SUGGESTION` | `outpatient-service` | `orderSuggestion:{orderSuggestionId}:{sessionId}:final:{finalVersion}` |
| `PRESCRIPTION_REVIEW` | `prescription-service` | `prescriptionAiReview:{reviewRecordId}:{sessionId}:final:{finalVersion}` |
| `MEDICAL_RECORD_DRAFT` | `medical-record-service` | `medicalRecordDraft:{draftId}:{sessionId}:final:{finalVersion}` |
| `EXAMINATION_REPORT_ASSIST`、`LAB_REPORT_ASSIST` | `medical-tech-service` | `aiPreReport:{reportId}:{sessionId}:final:{finalVersion}` |
| `IMAGE_ANALYSIS` | `medical-tech-service` | `imageAnalysis:{analysisId}:{sessionId}:final:{finalVersion}` |
| `SCHEDULE_SUGGESTION` | `catalog-service` | `scheduleSuggestion:{draftId}:{sessionId}:final:{finalVersion}` |

读取 token 过期后，前端调用 `POST /api/ai/stream-sessions/{id}/read-token` 续签。该接口只签发短期读取 token，不创建新会话，不推进业务状态。

### 9.5 RAG 与知识库

RAG 链路由 `KnowledgeDocument`、`KnowledgeChunk`、`EmbeddingJob`、`VectorIndexMetadata` 和 `VectorStore` 组成。P0 可使用 SimpleVectorStore；最终完整交付默认使用 Redis VectorStore，MySQL 保存知识库、chunk、EmbeddingJob 和索引元数据。

知识库内容包括科室知识、常见病知识、药品说明、处方模板说明、处置项目说明、检查项目说明和检验项目说明。分诊、辅助诊断、处方审核、病历生成、影像说明和排班建议都应记录 RAG 命中引用，便于答辩说明 AI 输出依据。

## 10. 核心业务实现路径

### 10.1 患者预问诊、分诊、挂号

`patient-service` 负责 `PreConsultationSession` 和 `PreConsultationMessage`。预问诊支持多轮 AI 追问，AI final 必须作为普通会话消息落库，不能只停留在流式片段或 AI raw 记录中。

会话状态固定为 `CREATED`、`COLLECTING`、`AI_CHAT_RUNNING`、`TRIAGE_READY`、`TRIAGE_RUNNING`、`TRIAGE_COMPLETED`、`DEGRADED_COMPLETED`、`BOUND_REGISTRATION`、`BOUND_VISIT`、`CLOSED`。

患者挂号时携带 `preConsultationSessionId` 和可选 `triageResultId`。`registration-service` 校验排班快照并创建挂号，随后同步调用 `billing-service` 创建挂号收费单。支付成功后，`registration-service` 创建候诊票并发布 `RegistrationPaidEvent`，`outpatient-service` 消费该事件创建 `VisitCase`。

### 10.2 医生坐诊、AI 诊断与医嘱

候诊票写入唯一归属 `registration-service`。若保留 outpatient 前端入口，只能作为 BFF 以 service token 调用队列接口，不在本地写 `QueueTicket`。

医生保存初诊后，可调用：

- `POST /api/outpatient/visits/{visitCaseId}/ai-diagnosis`
- `POST /api/outpatient/visits/{visitCaseId}/ai-order-suggestions`

AI 结果先保存为 `DiagnosisSuggestion` 或 `OrderSuggestion`。正式诊断由 `POST /api/outpatient/diagnoses/confirm` 创建；正式检查、检验、处置医嘱由 `POST /api/outpatient/orders` 和 `/confirm` 创建。AI 建议不得直接发布 `MedicalOrderConfirmedEvent`。

### 10.3 检查、检验、处置

检查、检验和处置订单事实源属于 `outpatient-service`。`MedicalOrderConfirmedEvent` 由门诊服务发布，payload 用 `orderType` 区分 `EXAMINATION`、`LAB_TEST`、`TREATMENT`。

检查/检验支付成功后，`medical-tech-service` 创建 `MedicalTechTask`。医技人员可调用 AI 初步报告或影像 AI 分析；AI 结果必须经过复核后才能生成结果草稿或写入最终结果。

处置支付成功后，`treatment-service` 创建 `TreatmentExecutionTask`。P0 执行路径固定为 `accept -> start -> complete`，完成后发布 `TreatmentCompletedEvent`。退款取消、执行记录更正、执行中人工处理闭合进入完整交付范围。

### 10.4 处方、处方模板、药房

处方模板归属 `catalog-service`，处方草稿、审核和确认归属 `prescription-service`。医生可从公共、科室或个人模板生成处方草稿，套用记录保存 `PrescriptionTemplateApplication`。

处方确认前必须存在与当前处方版本匹配的 `PrescriptionAiReviewRecord(reviewStatus=READY_FOR_CONFIRM)`。P0 默认不启用人工 AI 旁路；缺少审核记录、审核记录不存在、版本不匹配、旧记录已 `SUPERSEDED` 时确认接口返回 `AI_REVIEW_REQUIRED` 或等价业务错误。

处方支付后的唯一发药路径为：

```text
billing-service
  -> PaymentSucceededEvent(businessType=PRESCRIPTION)
  -> prescription-service 更新支付读模型
  -> PrescriptionPaidEvent
  -> pharmacy-service 创建 DispenseRecord
```

药房只消费 `PrescriptionPaidEvent` 创建待发药记录，不直接消费处方支付的 `PaymentSucceededEvent` 建单。

### 10.5 病历、病案与归档

AI 病历生成先创建或复用 `MedicalRecordDraft(AI_GENERATING)`。流式 final 由 `medical-record-service` 消费 `AiStreamCompletedEvent(scene=MEDICAL_RECORD_DRAFT)` 幂等写回草稿。医生编辑并确认后，才保存 `MedicalRecord(CONFIRMED)`。

病案归档正式动作必须对 blocking 资料实时调用事实源服务校验。未完成支付、退款处理中、检查/检验结果未完成、处置未执行、处方未发药或正式病历缺失是 blocking；通知失败、AI 降级、RAG 未命中是 warning，可由医生确认后归档。

### 10.6 收费、退款、发票、日结

`billing-service` 是支付、退款、发票、日结唯一事实源。支付成功事件 payload 必须区分 `REGISTRATION`、`EXAMINATION`、`LAB_TEST`、`TREATMENT`、`PRESCRIPTION`。

发票可配置自动生成或手动生成。日结只汇总已完成支付和已处理退款，不修改支付事实。日结锁定后禁止静默改写已锁定汇总；跨日退款、补打、差异调整按 OOD 的 `SettlementAdjustment` 规则处理。

退款成功、退款驳回、退款失败人工关闭都通过 `billing-service` 事件表达，业务服务只消费事实更新本地读模型或推进人工处理。

## 11. 通知与 WebSocket

通知统一落在 `notification-service`。业务服务不直接维护 WebSocket session，而是发布 `NotificationRequestedEvent` 或被通知服务订阅的业务事件。`NotificationRequestedEvent` 必须满足来源 XOR：

- 事件来源：必须包含 `sourceEventId`、`sourceEventType`、`sourceService`，不得包含 `sourceActionId/sourceCommandId`。
- 动作来源：必须包含 `sourceService` 和 `sourceActionId` 或 `sourceCommandId`，不得包含 `sourceEventId/sourceEventType`。

`notification-service` 按 producer 矩阵校验 `notificationType` 的合法 producer。`AI_HIGH_RISK` 只能由 `ai-service` 发布；`CASE_ARCHIVE_READY` 只能由 `medical-record-service` 发布；`AI_SCHEDULE_DRAFT_COMPLETED` 只能由 `catalog-service` 发布；`MEDICAL_RECORD_DRAFT_COMPLETED` 只能由 `medical-record-service` 发布；`IMAGE_ANALYSIS_COMPLETED` 只能由 `medical-tech-service` 发布。

普通业务通知走 `/ws/notifications`：

- Nginx `/ws/notifications` -> `api-gateway` -> `notification-service`
- 握手校验 JWT
- 心跳默认 30 秒
- 断线后前端用 `/api/notifications/pull` 按 cursor 补拉
- 已读状态按用户维度保存

权限控制消息走 `/ws/session-control`：

- Nginx `/ws/session-control` -> `api-gateway` 本地 handler
- 只发送会话控制消息，不落通知表
- 前端收到 `AUTH_PERMISSION_REFRESH` 后调用 `GET /api/auth/me` 或 `GET /api/auth/permissions` 刷新权限，必要时 refresh token

AI 流式完成默认不生成普通通知。只有 OOD 的 AI completion 通知子矩阵列明的 `MEDICAL_RECORD_DRAFT`、`IMAGE_ANALYSIS`、`SCHEDULE_SUGGESTION` 可在业务服务完成本地 final 写回后显式发布 `NotificationRequestedEvent`。

## 12. 前端实现策略

前端部署为单一 Vue 3 应用。路由按角色工作台组织：

- 患者端：预问诊、挂号、候诊、缴费、处方、取药、电子病历、通知
- 医生端：队列、就诊工作台、预问诊摘要、AI 辅助、医嘱确认、处方、病历、病案
- 医技端：检查检验任务、AI 初步报告、影像分析叠加展示、结果录入
- 处置端：处置待办、接收、执行记录、退款取消提示
- 药房端：待发药、发药、退药
- 收费员端：费用、退款、发票、日结
- 管理端：基础资料、角色权限、Prompt 模板、知识库、AI 排班、质量统计

Pinia stores：

- `authStore`
- `permissionStore`
- `sessionControlStore`
- `notificationStore`
- `aiStore`
- `patientStore`
- `preConsultationStore`
- `registrationStore`
- `visitStore`
- `orderStore`
- `medicalTechStore`
- `treatmentStore`
- `prescriptionStore`
- `billingStore`
- `pharmacyStore`
- `medicalRecordStore`
- `caseArchiveStore`
- `catalogStore`
- `scheduleStore`

Store 只缓存 UI 状态和读模型，不作为业务事实源。

`aiStore` 维护 `aiStreamSessionId`、`aiRecordId`、片段、citation、partial-json、final、error、cancelled、degraded、lastSequence、lastEventId、`streamAccessToken` 和 `tokenExpiresAt`。页面恢复时先从业务详情拿恢复锚点；token 缺失或过期时调用 read-token；发现缺号时先补拉 fragments，再重连 SSE。

`notificationStore` 维护 `/ws/notifications` 连接、心跳、未读数、最近通知、断线状态和补拉游标。收到通知后只刷新后端读模型，不在前端推断跨服务状态。

`sessionControlStore` 维护 `/ws/session-control` 连接、心跳、重连退避、最后处理的 `messageId/dedupeKey` 和最后已知 `permissionsVersion/tokenVersion`。登录、refresh、角色切换后建连；logout、refresh 失败、账号切换时主动关闭。

## 13. 并发与一致性

服务内使用数据库唯一约束、乐观锁版本号和状态条件更新控制并发。号源扣减、叫号当前票、支付状态推进、医技任务接收、处置任务接收、处方确认、发药确认、发票号生成、日结生成和排班应用都必须具备唯一约束或状态条件更新。

跨服务并发通过事件版本和幂等键控制。相同业务对象的重复事件不会重复创建任务、通知、费用或读模型。前端收到 409 后重新拉取 `VisitOverview` 或对应详情，不自行合并状态。

WebSocket 会话是运行时状态，不作为业务事实。SSE 流式输出按 sequence 排序，前端发现缺号时请求片段补拉、最终结果或重新连接，不拼接未知片段。

## 14. 安全、隐私与审计

患者只能读取本人资料、挂号、费用、处方、发药和已确认病历。医生只能读取本人接诊或授权科室数据。医技、药房、收费、管理员按角色、岗位和 service scope 授权。

AI raw 文本、Prompt 输入、RAG 命中和病历内容按最小可见原则返回。患者默认不读取模型 raw 文本；医生和管理员读取 raw 引用时必须经过业务授权和审计。

所有关键操作写 `operation_audit`：登录、角色切换、权限变更、挂号、退号、支付、退款、医嘱确认、处方确认、发药、退药、病历确认、病案归档、AI 调用、Prompt 发布、知识库导入、排班应用、事件重放和人工跳过。

密钥通过环境变量注入：`JWT_SIGNING_SECRET`、`SERVICE_TOKEN_SECRET`、模型 API key、数据库密码、RabbitMQ 密码、MinIO 密钥。禁止写入代码仓库。

## 15. 部署方案

### 15.1 Docker Compose 服务清单

本地联调最小服务包括：

- `mysql`
- `redis`
- `rabbitmq` 或教学版 outbox-poller
- `minio` 或本地文件服务
- 可选向量库
- `auth-service`
- `catalog-service`
- `patient-service`
- `registration-service`
- `outpatient-service`
- `medical-tech-service`
- `treatment-service`
- `prescription-service`
- `billing-service`
- `pharmacy-service`
- `medical-record-service`
- `ai-service`
- `notification-service`
- `ops-service`
- `api-gateway`
- `frontend-nginx`

默认端口：

| 服务 | 端口 |
|---|---:|
| gateway | 8080 |
| auth | 8101 |
| catalog | 8102 |
| patient | 8103 |
| registration | 8104 |
| outpatient | 8105 |
| medical-tech | 8106 |
| treatment | 8107 |
| prescription | 8108 |
| billing | 8109 |
| pharmacy | 8110 |
| medical-record | 8111 |
| ai | 8112 |
| notification | 8113 |
| ops | 8114 |
| frontend dev | 5173 |

### 15.2 Nginx 入口

演示和生产类部署中，浏览器只访问 `frontend-nginx` 所在域名：

- `/` 托管 Vue 静态资源
- `/api/` 代理到 `api-gateway:8080`
- `/api/ai/stream-sessions/` 仍代理到 `api-gateway:8080`，但关闭 buffering 并延长 read timeout
- `/ws/notifications` 代理到 `api-gateway:8080`
- `/ws/session-control` 代理到 `api-gateway:8080`

不允许 Nginx 直接把 `/ws/notifications` 暴露到 `notification-service`，否则会绕过网关统一 trace、限流和入口安全策略。`notification-service` 只在 Compose 内网可见。

### 15.3 Profiles

- `dev`：本地 MySQL/RabbitMQ/Redis，AI 可开。
- `local-ai`：真实业务状态和事件，模型内容由 provider adapter 生成。
- `demo`：Docker Compose 完整演示。
- `prod-like`：关闭 ddl-auto，启用 Flyway，限制调试端点，使用真实模型或课程代理。

每个服务暴露 `/actuator/health`。网关健康检查聚合下游状态。联调前检查 MySQL schema、消息队列、AI profile、Prompt 模板和知识库种子是否就绪。

## 16. 测试与验收

测试分层：

- 单元测试：状态机 Policy、幂等、金额计算、权限判断、Notification XOR、AI 结构化解析。
- Repository 测试：唯一约束、乐观锁、分页和状态筛选。
- 服务集成测试：Feign service token、Outbox/Inbox、RabbitMQ 消费、Flyway migration。
- Gateway 集成测试：REST route、SSE 透传、WebSocket upgrade、`/ws/session-control` 本地 handler、JWT 初校验、traceId 透传。
- API 契约测试：Knife4j 分组、必填字段、错误码、幂等重放、兼容入口。
- 前端测试：Axios refresh、路由守卫、SSE 重连、read-token 续签、WebSocket 补拉、按钮 `availableActions`。
- E2E 脚本：按 P0 和最终完整验收矩阵执行。

P0 必须完整跑通：

1. 患者登录、资料读取、预问诊和 AI 分诊。
2. 挂号、同步建挂号收费单、支付、候诊、叫号、接诊、VisitCase 创建。
3. 医生确认一个检查或检验医嘱并完成医技任务。
4. 医生确认一个处置医嘱，并按 `accept -> start -> complete` 完成处置任务。
5. 创建处方草稿，调用 AI 审核，确认处方时传入当前版本匹配的 `aiReviewRecordId`，并验证缺失或无效审核记录被拒绝。
6. 处方支付后经 `PrescriptionPaidEvent` 创建药房待发药并完成发药。
7. AI 病历流式 final 写回草稿，医生保存正式病历。
8. 病案检查达到 `READY`，确认 warning 后归档并断言 `CaseArchivedEvent`。
9. 通过 高风险 AI 或病案可归档提醒触发 `NotificationRequestedEvent`，验证来源 XOR 和通知落表/补拉。
10. 执行真实权限变更或员工账号绑定/停用，断言 `PermissionChangedEvent`、`permissionsVersion` 递增和旧 token/权限刷新行为，不生成普通通知。
11. 验证入口层：`/ws/notifications` WebSocket 经网关成功 upgrade 并能收到或补拉通知；`/ws/session-control` 经网关本地 handler 收到权限刷新控制消息；`/api/ai/stream-sessions/{id}/events` 能持续接收 SSE、断线后用 `Last-Event-ID` 或 fragments 补拉。

最终完整交付还必须覆盖 Prompt/RAG、医技 AI 初步报告、影像 AI overlay、AI 排班、退款、退药、发票、日结、运维死信、归档 blocking/warning/补充和通知矩阵负例。

## 17. 实施里程碑

| 阶段 | 技术目标 |
|---|---|
| 第一阶段 | 所有服务独立启动、schema、health、Knife4j、WebFlux 网关 route、service token、Outbox/Inbox 基础表；完成认证、患者、预问诊、挂号、收费、候诊、VisitCase、通知基础和两条 WebSocket 通道。 |
| 第二阶段 | 完成 P0 医疗闭环：医技、处置、处方 AI 审核、药房、AI 病历、正式病历和病案归档。 |
| 第三阶段 | 完成退款、退药、发票、日结、影像 AI、医技 AI 报告、AI 排班、Prompt/RAG、ops 死信治理和完整前端页面。 |
| 第四阶段 | 补齐自动化验收、演示脚本、部署文档、数据库设计文档、答辩材料和异常场景截图。 |

每一阶段都保持所有核心服务独立运行。未进入当前阶段的业务接口可返回 `CAPABILITY_NOT_READY`，但必须有统一错误结构、Knife4j 文档、网关入口和服务鉴权。

## 18. 关键技术决策汇总

| 决策点 | 最终决策 |
|---|---|
| 主架构 | 实际微服务，非模块化单体。 |
| 后端版本 | Spring Boot `3.5.15`、Spring Cloud `2025.0.3`、Spring AI `1.1.8`、Java 17。 |
| 网关 | `api-gateway` 使用 Spring Cloud Gateway Server WebFlux；不使用 Gateway Server Web MVC 代理 WebSocket。 |
| 业务 Web 栈 | 除网关外全部业务服务继续使用 Spring MVC。 |
| WebSocket 通知 | `/ws/notifications` 经 WebFlux Gateway 代理到 `notification-service`。 |
| 权限控制通道 | `/ws/session-control` 由 `api-gateway` 本地 WebFlux WebSocketHandler 承载。 |
| AI 流式 | SSE：`/api/ai/stream-sessions/{id}/events`，经 WebFlux Gateway 代理到 `ai-service`。 |
| 服务调用 | REST/OpenFeign + service token + traceId。 |
| 状态推进 | 本地事务 + Outbox + RabbitMQ + Inbox；禁止跨库事务。 |
| AI 集成 | 仅 `ai-service` 使用 Spring AI；业务服务通过场景 API 调用。 |
| RAG | Spring AI EmbeddingModel + VectorStore；最终默认 Redis VectorStore，MySQL 保存元数据。 |
| 支付事实 | `billing-service` 单源。 |
| 处方发药 | 必经 `PrescriptionPaidEvent`，药房不直接消费处方支付事件建单。 |
| 病案归档 | blocking 资料实时查事实源，warning 可确认归档。 |
| 权限变化 | `PermissionChangedEvent` + `/ws/session-control`，不进入普通通知。 |
| 前端事实源 | 后端详情和读模型，Pinia 只缓存 UI 状态。 |

## 19. 参考依据

- `/root/work/docs/1_requirements.md`
- `/root/work/docs/2_design.md`
- Spring Cloud project compatibility table: https://spring.io/projects/spring-cloud
- Spring Cloud Gateway Server WebFlux starter: https://docs.spring.io/spring-cloud-gateway/reference/4.3/spring-cloud-gateway-server-webflux/starter.html
- Spring Cloud Gateway Server Web MVC starter: https://docs.spring.io/spring-cloud-gateway/reference/spring-cloud-gateway-server-webmvc/starter.html
- Spring AI Getting Started: https://docs.spring.io/spring-ai/reference/getting-started.html
- Spring AI ChatClient Reference: https://docs.spring.io/spring-ai/reference/api/chatclient.html
- Spring AI Structured Output Converter: https://docs.spring.io/spring-ai/reference/api/structured-output-converter.html
- Spring AI VectorStore Reference: https://docs.spring.io/spring-ai/reference/api/vectordbs.html
- Spring AI Embedding Model API: https://docs.spring.io/spring-ai/reference/api/embeddings.html
- Maven Central metadata for Spring Boot, Spring Cloud Dependencies, Spring AI BOM and Knife4j starter.

## 修订说明（v2）

| 审查意见 | 修改措施 |
|---|---|
| `api-gateway` 使用 Spring Cloud Gateway Server Web MVC 但承担 WebSocket/SSE 统一入口，缺少可验证的 WebSocket 代理与长连接实现方案。 | 将 `api-gateway` 明确改为 Spring Cloud Gateway Server WebFlux，依赖 `spring-cloud-starter-gateway-server-webflux`；业务服务继续使用 Spring MVC。补充 `/ws/notifications` 经 WebFlux Gateway 以 `ws://notification-service:8113/ws/notifications` 代理、`/ws/session-control` 由网关本地 WebFlux WebSocketHandler 承载、`/api/ai/stream-sessions/{id}/events` 作为 SSE route 代理到 `ai-service`。同步补充握手认证、JWT/read-token 规则、traceId 透传、心跳、断线补拉、Nginx/Vite 代理、长连接超时、禁止 MVC Gateway 代理 WebSocket等决策。 |
| 网关/实时通道问题影响 WebSocket 实时通知、权限刷新控制消息和 AI 流式响应的完整交付闭环。 | 增加入口归属表，分别明确 `/ws/notifications`、`/ws/session-control`、`/api/ai/stream-sessions/{id}/events` 的目标服务、代理方式、认证方式和恢复策略。P0 验收新增三项入口层断言：通知 WebSocket upgrade、session-control 本地控制消息、AI SSE 持续传输与断线恢复。 |
| 后端依赖版本没有收敛到可执行 BOM 组合。 | 固定父工程版本为 Java 17、Spring Boot `3.5.15`、Spring Cloud `2025.0.3`、Spring AI `1.1.8`、Knife4j `4.5.0`。说明官方兼容矩阵中 Spring Cloud `2025.0.x` 对应 Boot `3.5.x`，不采用对应 Boot 4 的 `2025.1.x`。补充 Maven Enforcer 规则，禁止业务服务引入 WebFlux/Gateway/Spring AI provider 依赖，禁止除 `ai-service` 外直接依赖模型和向量库 starter。 |
| v1 仍保留“Spring Cloud Gateway Server Web MVC”作为关键决策。 | 在关键技术决策汇总、部署方案、测试验收和参考依据中全部改为 WebFlux Gateway 统一入口方案；同时说明 Gateway Server Web MVC 不再作为本项目默认网关选型，避免实现者继续按 v1 搭建不可验证的长连接入口。 |
