# MedicalHealth CloudClinic 全仓深度代码审查报告

> [!CAUTION]
> 本次审查覆盖全仓库 **15 个后端微服务、2 个公共库、Vue 3 前端、HarmonyOS 模块、KingbaseES 适配模块以及 Docker / Nginx / CI 基础设施**。所有缺陷均直接核验源码与行号，未做任何代码修改（纯只读审查模式）。项目目前存在大量 **P0/P1 级别的跨服务主链路断裂、权限/越权漏洞（IDOR/PHI 泄露）、财务/库存一致性缺陷与临床安全绕过问题**，不建议直接用于生产或正式答辩演示。

---

## 一、全局健康度总览

| 严重级别 | 数量 | 核心风险领域 |
| --- | :---: | --- |
| **P0 Critical（阻断/严重安全与资金/医疗安全）** | **21** | 跨服务事件同步必然失败（`traceId=null` / 顺序颠倒 / 事务内发 HTTP）、退款与发药状态脱节、客户篡改药价与退费目标、AI 审方 fail-open 绕过、验证码事务回滚重放 + 明文自解、未鉴权/跨用户 PHI 越权泄露、存储型 XSS、窗口建档串号误关联他人病历 |
| **P1 High（高危逻辑/并发/权限/配置缺陷）** | **30** | Outbox 死信与 10/13 运维服务缺失、排班号源永久泄漏、队列号并发碰撞、药库锁定量可被清零且初始迁移残留锁定量、幂等组件并发竞态与永久 `PROCESSING` 锁死、Nginx 截断 SSE 与破坏 `/doc.html`、前端角色绑定覆盖 `profileId` 锁死医生、多单就诊归档误判 |
| **P2 Medium（中危缺陷与健壮性问题）** | **22** | 金额精度/舍入漂移、字段截断导致 500、无超时 `RestClient` 阻塞连接池、WebSocket 并发写/断线重连死循环、Prompt 编辑草稿直接令线上失活、分页先截断后鉴权、前端路由每次跳转强制双请求、运维页漏 `onMounted` |
| **P3 Low（低危与工程整洁度）** | **11** | 11 个僵尸 Pinia Store、提交临时脚本与本机 `local.properties`、README/路径漂移（无 `mvnw`、`harmony/` 与 `database/` 目录已迁移）、CI 仅监听遗留分支 `meilingluo-fix`、测试覆盖率严重不足（17 模块仅 16 个测试文件） |

### 系统性架构病根（跨服务级联故障链）

```mermaid
flowchart LR
    A["事务内同步发 HTTP / 立即 Dispatch Outbox"] --> B["本地回滚时远端已落库<br/>(幽灵已支付/发药单/收费单)"]
    C["ServiceToken 强校验 traceId 非空<br/>多处调用方漏传/传 null"] --> D["跨服务同步 401 永久失败<br/>(支付/补偿/员工账号/运维)"]
    E["仅 3/14 服务有 Outbox Dispatcher<br/>其余仅写 NEW 不消费"] --> F["Outbox 无限堆积 +<br/>跨服务最终一致失效"]
    G["IdempotencyService 无锁先查后插<br/>且非事务调用无异常清理"] --> H["并发 500 / 重复扣号扣费 /<br/>异常后永久 409 锁死"]
    I["通知按 role/dept OR 广播<br/>且携带明文临床结论"] --> J["全院/全科室 PHI 越权泄露"]
```

---

## 二、P0 Critical（严重缺陷，共 21 项）

### 2.1 认证、网关与安全越权

#### [P0-01] 验证码事务回滚可无限重放 + 明文 SVG + 前端代码自动解析绕过
- **位置**：
  - [CaptchaService.java](file:///home/rinderleboney/MedicalHealth/backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/application/CaptchaService.java#L48-L96)
  - [AuthApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/application/AuthApplicationService.java#L109-L116)
  - [PatientInternalLoginService.java](file:///home/rinderleboney/MedicalHealth/backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/application/PatientInternalLoginService.java#L54-L61)
  - [LoginView.vue](file:///home/rinderleboney/MedicalHealth/frontend/src/views/LoginView.vue#L65-L156)
- **根因**：
  1. `CaptchaService.verify()` 使用 `@Transactional(noRollbackFor = BusinessException.class)` 但传播级别为默认 `REQUIRED`。调用方 `login()` 标注 `@Transactional`（遇到 `BusinessException extends RuntimeException` 全量回滚），导致密码错误或验证码错误时 `challengeRepository.delete(challenge)` 被回滚撤销。
  2. `toImageDataUri()` 直接在 SVG `<text>` 中嵌入明文验证码且使用非加密 `ThreadLocalRandom`，`UserAccount.lock()` 全仓从未调用（无爆破锁定）。
  3. 前端 `LoginView.vue` 的 `readCaptchaCode()` 甚至直接对 SVG Base64 解码提取明文显示在 DOM 中，并在注册后自动填充登录（修复后端明文 SVG 会同步打断该注册自动登录流程）。
- **修复建议**：`CaptchaService.verify()` 改为 `Propagation.REQUIRES_NEW`；改用 `SecureRandom` 与扭曲路径/位图验证码；增加登录失败计数与锁定；注册接口直接签发登录态而非前端“自动解验证码再登录”。

#### [P0-02] 退出登录不吊销 Access Token（长达 12 小时持续有效），且前端从未调用后端登出接口
- **位置**：
  - [AuthApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/application/AuthApplicationService.java#L217-L220)
  - [auth-service/application.yml](file:///home/rinderleboney/MedicalHealth/backend-services/auth-service/src/main/resources/application.yml#L25)
  - [auth.ts](file:///home/rinderleboney/MedicalHealth/frontend/src/stores/auth.ts#L282-L296)
  - [ShellLayout.vue](file:///home/rinderleboney/MedicalHealth/frontend/src/views/ShellLayout.vue#L39-L44)
- **根因**：`logout()` 仅吊销 `refresh_token`，未调用 `account.increaseTokenVersion()`（尽管网关已做 `tokenVersion` 校验），导致已登出的 12 小时 Access Token 仍可全权访问所有接口。前端 `services.ts` 甚至未定义 `authApi.logout()`，`ShellLayout.vue` 仅清本地存储。
- **修复建议**：`logout()` 递增 `tokenVersion`；缩短 Access Token TTL（如 15–30 分钟）；前端登出调用 `POST /api/auth/logout` 并重置所有关联 Store。

#### [P0-03] 全部微服务硬编码弱签名密钥 & Flyway 无条件植入已知密码管理员账号
- **位置**：
  - [api-gateway/application.yml](file:///home/rinderleboney/MedicalHealth/backend-services/api-gateway/src/main/resources/application.yml#L99-L103)（及所有业务服务 `application.yml`）
  - [V1_1_0__auth_seed_demo.sql](file:///home/rinderleboney/MedicalHealth/backend-services/auth-service/src/main/resources/db/migration/V1_1_0__auth_seed_demo.sql#L73-L88) / [V1_3_0__auth_demo_acceptance_contract.sql](file:///home/rinderleboney/MedicalHealth/backend-services/auth-service/src/main/resources/db/migration/V1_3_0__auth_demo_acceptance_contract.sql#L1-L7)
- **根因**：所有 `application.yml` 均硬编码默认 `JWT_SIGNING_SECRET:change-me-change-me-change-me-change-me`、`SERVICE_TOKEN_SECRET:change-me-service-token-secret-32-bytes` 与 `root/root` 数据库密码；Flyway 种子迁移未区分环境 Profile，任何部署都会创建已知默认密码的 `admin_demo` 等约 40 个活跃账号。
- **修复建议**：移除密钥默认值（未配置则 fail-fast 启动失败）；将演示账号迁移拆入独立 `dev/demo` profile。

#### [P0-04] `POST /api/triage/consult` 未鉴权/跨角色 IDOR，任意调用方可窃取并篡改他人预问诊会话（PHI 泄露）
- **位置**：
  - [PatientSecurityConfig.java](file:///home/rinderleboney/MedicalHealth/backend-services/patient-service/src/main/java/com/neusoft/cloudclinic/patient/config/PatientSecurityConfig.java#L30-L32)
  - [PreConsultationApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/patient-service/src/main/java/com/neusoft/cloudclinic/patient/application/PreConsultationApplicationService.java#L179-L221)
- **根因**：`/api/triage/consult` 为 `permitAll()`。在 `compatConsult()` 中，只要 `patientId == null`（未登录直连或任意非患者角色如收费员/药房经网关调用），传入任意受害者的 `sessionId` 即跳过归属校验，进入 `triageAnonymous(session)`，直接返回对方病情 AI 摘要，并把对方会话状态覆写为 `DEGRADED_COMPLETED` 且插入伪造消息。
- **修复建议**：匿名调用严禁指定已有 `sessionId`；有 `sessionId` 时强制校验登录态与归属权；修复 `triageAnonymous` 硬编码 `DEGRADED_COMPLETED` 的逻辑错误。

#### [P0-05] 通知系统 OR 主题广播 & `accountId/patientId` 混用导致跨用户/全院患者 PHI 实时泄露
- **位置**：
  - [NotificationApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/notification-service/src/main/java/com/neusoft/cloudclinic/notification/application/NotificationApplicationService.java#L195-L221) & [#L274-L316](file:///home/rinderleboney/MedicalHealth/backend-services/notification-service/src/main/java/com/neusoft/cloudclinic/notification/application/NotificationApplicationService.java#L274-L316)
  - [MedicalTechApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/medical-tech-service/src/main/java/com/neusoft/cloudclinic/medicaltech/application/MedicalTechApplicationService.java#L685-L710)
  - [TreatmentApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/treatment-service/src/main/java/com/neusoft/cloudclinic/treatment/application/TreatmentApplicationService.java#L445-L470)
- **根因**：
  1. `resolveTopics()` 将 `patient:<id>`、`role:<role>`、`department:<deptId>` 全部作为独立主题用 **OR** 匹配。任何附带 `recipientDepartmentId` 的患者私密通知（如病历归档通知）会被推送给该科室全体员工。
  2. `medical-tech-service` 和 `treatment-service` 发通知时将 `recipientAccountId/recipientDepartmentId` 均设 `null`，只填 `recipientRole = "DOCTOR"` 且直接拼接临床检查结论/处置摘要，导致**全院所有医生**实时收到其他医生的患者检查/处置结果。
  3. `resolveRecipientPatientId()` 在 `recipientRole=PATIENT` 且 `recipientPatientId==null` 时直接把 `recipientAccountId` 当作 `patientId` 使用，易投递给错误患者。
- **修复建议**：区分点对点通知与广播通知（定向通知禁止附加 `role:`/`department:` 宽泛主题）；检查/处置回流通知严格定向到开单医生账号/ID，不在推送文案暴露完整临床结论。

#### [P0-06] KingbaseES 演示页存在存储型 XSS，且全部 CRUD 接口完全无鉴权
- **位置**：
  - [kingbase-visit-records.html](file:///home/rinderleboney/MedicalHealth/backend-services/database/kingbase/demo-service/src/main/resources/static/kingbase-visit-records.html#L277-L289)
  - [KingbaseVisitRecordController.java](file:///home/rinderleboney/MedicalHealth/backend-services/database/kingbase/demo-service/src/main/java/com/neusoft/cloudclinic/kingbase/controller/KingbaseVisitRecordController.java#L22-L56)
- **根因**：前端直接将接口返回的 `registrationNo`、`realName`、`chiefComplaint`、`departmentName`、`doctorName` 拼入 `tbody.innerHTML`，无任何 HTML 转义；后端控制器未引入 Spring Security，任何人可直接查改删患者挂号数据。
- **修复建议**：改用 `textContent`/DOM API 渲染，接入认证鉴权并对不存在的 ID 返回 404 而非 500/204。

---

### 2.2 跨服务事件同步与分布式事务断裂

#### [P0-07] 4 处跨服务调用漏传 `traceId` 回退值，导致支付同步、挂号补偿、员工建号与运维治理 100% 触发 401
- **位置**：
  - [BillingOutboxDispatcher.java](file:///home/rinderleboney/MedicalHealth/backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/application/BillingOutboxDispatcher.java#L124-L155)（`dispatchPaymentSucceeded` 第 129 行）
  - [PrescriptionOutboxDispatcher.java](file:///home/rinderleboney/MedicalHealth/backend-services/prescription-service/src/main/java/com/neusoft/cloudclinic/prescription/application/PrescriptionOutboxDispatcher.java#L72-L91)
  - [RegistrationApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/application/RegistrationApplicationService.java#L350) + [BillingServiceClient.java](file:///home/rinderleboney/MedicalHealth/backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/infrastructure/billing/BillingServiceClient.java#L36-L55)
  - [AuthServiceClient.java](file:///home/rinderleboney/MedicalHealth/backend-services/catalog-service/src/main/java/com/neusoft/cloudclinic/catalog/infrastructure/auth/AuthServiceClient.java#L46-L104)
  - [OpsDownstreamClient.java](file:///home/rinderleboney/MedicalHealth/backend-services/ops-service/src/main/java/com/neusoft/cloudclinic/ops/infrastructure/OpsDownstreamClient.java#L33-L72)
- **根因**：`ServiceTokenProvider.validateTraceId()` 强校验 `traceId` 非空，但以上调用点在请求未显式带 `traceId` 时直接传入 `null`（签发 `traceId=null` 的 Service JWT + 发送空头 `X-Trace-Id: ""`），全部被下游 `ServiceTokenGuard` 以 `401 SERVICE_AUTH_REQUIRED` 拒绝：
  - 支付请求未传可选 `PayChargeBillRequest.traceId` -> 收费支付成功事件永久 `PARTIAL_FAILED`，处方/医技/挂号永远不同步；
  - 挂号 `CREATE_CHARGE_BILL` 补偿重试固定传 `null` -> 无限 401 重试死循环；
  - 员工建号/停用/运维查重放未带 `X-Trace-Id` 时全部 401/DEGRADED。
- **修复建议**：在 `ServiceTokenProvider` 与各客户端统一对空白 `traceId` 兜底生成 UUID / `eventId`。

#### [P0-08] 挂号支付成功 Outbox 事件顺序颠倒，每次支付必先 404 失败
- **位置**：
  - [RegistrationApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/application/RegistrationApplicationService.java#L240-L262)
  - [OutpatientApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/outpatient-service/src/main/java/com/neusoft/cloudclinic/outpatient/application/OutpatientApplicationService.java#L114-L121)
- **根因**：`applyPaymentSucceeded()` 在第 252 行先写入 `QueueChangedEvent(QUEUE_CREATED)`，第 259 行才写入 `RegistrationPaidEvent`，随后立刻派发。下游 `outpatient-service` 先收到 `QueueChangedEvent` 时 `VisitCase` 尚未创建，直接返回 `404 NOT_FOUND`，每次挂号支付必定先打成 `PARTIAL_FAILED` 延迟 1 分钟以上重试。
- **修复建议**：先发布 `RegistrationPaidEvent` 再发布 `QueueChangedEvent`（或将建队列状态合并入 `RegistrationPaidEvent`），并在 `afterCommit` 后按序异步派发。

#### [P0-09] 多个核心服务在未提交的 `@Transactional` 内部执行远端 HTTP 写请求与 Outbox 立即派发，产生“幽灵已支付/发药/收费单”
- **位置**：
  - [BillingApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/application/BillingApplicationService.java#L182-L207) / [#L366-L493](file:///home/rinderleboney/MedicalHealth/backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/application/BillingApplicationService.java#L366-L493)
  - [PrescriptionApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/prescription-service/src/main/java/com/neusoft/cloudclinic/prescription/application/PrescriptionApplicationService.java#L267-L366) / [#L422-L449](file:///home/rinderleboney/MedicalHealth/backend-services/prescription-service/src/main/java/com/neusoft/cloudclinic/prescription/application/PrescriptionApplicationService.java#L422-L449)
  - [PharmacyApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/pharmacy-service/src/main/java/com/neusoft/cloudclinic/pharmacy/application/PharmacyApplicationService.java#L306-L336)
  - [RegistrationApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/application/RegistrationApplicationService.java#L260)
  - [OutpatientApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/outpatient-service/src/main/java/com/neusoft/cloudclinic/outpatient/application/OutpatientApplicationService.java#L325-L374)
  - [MedicalRecordApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/medical-record-service/src/main/java/com/neusoft/cloudclinic/medicalrecord/application/MedicalRecordApplicationService.java#L512-L545)
- **根因**：上述方法均在 `@Transactional` 提交前调用 `outboxDispatcher.dispatchNewEvents()` 或外部 POST 接口。一旦本地事务在 flush/commit 时因乐观锁/唯一约束回滚，远端服务已提交发药单、已支付处方、退费单或归档状态，造成严重资损与数据分裂。
- **修复建议**：使用 `TransactionSynchronizationManager.registerSynchronization` 的 `afterCommit()` 触发 Outbox 异步派发；将远端写调用移出数据库事务或统一改为 Outbox 驱动。

#### [P0-10] `ai-service` 创建流式会话事务提交前即启动异步线程，必然偶发 `NOT_FOUND` 永久卡死 `OPEN`
- **位置**：[AiApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/application/AiApplicationService.java#L457-L546)
- **根因**：`createStreamSession()` 为 `@Transactional`，内部在提交前就将 `startModelStream()` 提交到 `streamExecutor`。异步线程立即在新事务中查询 `ai_stream_session`，因外层事务尚未 commit 读不到记录而抛 `NOT_FOUND`，`catch` 分支再次写入降级片段同样失败并抛未捕获异常，会话永久卡死 `OPEN`。
- **修复建议**：改在 `afterCommit` 回调中向线程池提交 `startModelStream()`。

#### [P0-11] 挂号补偿重试 `APPLY_PAID_REGISTRATION_REFUND` 未实现 + 同类自调用事务死循环
- **位置**：[RegistrationApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/application/RegistrationApplicationService.java#L182-L225) & [#L338-L396](file:///home/rinderleboney/MedicalHealth/backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/application/RegistrationApplicationService.java#L338-L396)
- **根因**：已支付退号申请退款失败时写入 `compensationAction = "APPLY_PAID_REGISTRATION_REFUND"`，但 `retryCompensation()` 仅支持 `CREATE_CHARGE_BILL` 与 `CANCEL_UNPAID_CHARGE_BILL`，直接抛 `STATE_CONFLICT`；而外层 `@Transactional` 定时任务 `retryDueCompensations()` 捕获异常却不推迟 `nextCompensationRetryAt`，每 30 秒死循环空转。同时失败提前返回未保存 `cancelReason` 且被 `IdempotencyService` 缓存为已完成。
- **修复建议**：补全 `APPLY_PAID_REGISTRATION_REFUND` 补偿分支，持久化退号原因并在失败时退避 `nextCompensationRetryAt`。

#### [P0-12] 员工建号/绑号失败状态被事务回滚吞掉，且本地回滚后在 `auth-service` 遗留活跃孤儿账号；空白停用原因导致员工停用但账号仍可登录
- **位置**：
  - [StaffApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/catalog-service/src/main/java/com/neusoft/cloudclinic/catalog/application/StaffApplicationService.java#L78-L258)
  - [StaffController.java](file:///home/rinderleboney/MedicalHealth/backend-services/catalog-service/src/main/java/com/neusoft/cloudclinic/catalog/controller/StaffController.java#L63-L69)
- **根因**：`createAuthAccount()` 捕获失败写入 `ACCOUNT_BIND_FAILED` 后又重新 `throw ex` 导致事务回滚，失败状态丢失；本地 DB 提交失败时已在 `auth-service` 创建的账号成为孤儿。`disable()` 缺少 `@Valid`，未传 `reason` 时 `auth-service` 返回 400 被吞掉，导致员工在目录侧 `INACTIVE` 但仍可正常登录系统。
- **修复建议**：记录失败状态使用 `REQUIRES_NEW`；为 `DisableStaffRequest.reason` 加 `@NotBlank` 与 `@Valid`；对停用同步失败增加补偿重试队列。

---

### 2.3 财务、处方、药房与临床医疗安全

#### [P0-13] 患者退费接口信任客户端传入的 `businessType`、`businessId`、`operatorId`（跨业务伪造退费事件）
- **位置**：
  - [ApplyRefundRequest.java](file:///home/rinderleboney/MedicalHealth/backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/dto/ApplyRefundRequest.java#L9-L16)
  - [BillingApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/application/BillingApplicationService.java#L821-L861)
  - [PrescriptionApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/prescription-service/src/main/java/com/neusoft/cloudclinic/prescription/application/PrescriptionApplicationService.java#L452-L499)
- **根因**：`applyRefundToBill()` 直接落库客户端提交的 `businessType`/`businessId`/`operatorId`，而非从 `ChargeBill` 与 `CurrentUserInfo` 派生；下游 `prescription-service` 的 `applyRefundTerminal()` 也未校验 `chargeBillId` 是否匹配该处方。患者可用低价挂号单退费，指定 `businessType=PRESCRIPTION` 指向其他高价处方，伪造跨服务退费状态并篡改操作员审计字段。
- **修复建议**：退费的 `businessType`/`businessId` 必须强制取自 `ChargeBill`，`operatorId` 必须取自 JWT `CurrentUserInfo`；下游所有 `applyRefundTerminal` 强校验 `chargeBillId` 匹配。

#### [P0-14] 处方直接退费不取消药房发药单（退钱还能领药），药房退药不回写处方状态
- **位置**：
  - [BillingOutboxDispatcher.java](file:///home/rinderleboney/MedicalHealth/backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/application/BillingOutboxDispatcher.java#L259-L273)
  - [DispenseStatus.java](file:///home/rinderleboney/MedicalHealth/backend-services/pharmacy-service/src/main/java/com/neusoft/cloudclinic/pharmacy/domain/DispenseStatus.java#L1-L9)
  - [PharmacyServiceApplication.java](file:///home/rinderleboney/MedicalHealth/backend-services/pharmacy-service/src/main/java/com/neusoft/cloudclinic/pharmacy/PharmacyServiceApplication.java)
- **根因**：
  1. 患者可直接对 `PRESCRIPTION` 收费单发起退费，审核通过后 `BillingOutboxDispatcher` 只通知 `prescription-service`，不通知 `pharmacy-service`（且 `DispenseStatus` 根本没有 `CANCELLED`/`REFUNDED` 状态），药房仍可照常备药、发药。
  2. 经由药房发起的 `PHARMACY_RETURN` 退费仅通知 `pharmacy-service`，不通知 `prescription-service`；且 `pharmacy-service` 无 Outbox Dispatcher，其 `PharmacyReturnCompletedEvent` 永远停留在 `NEW`。
- **修复建议**：已备药/已发药处方禁止走直接退费（必须先走药房退药）；未发药处方退费同步取消发药单并释放锁定量；`PHARMACY_RETURN` 退费终态同步更新处方状态。

#### [P0-15] 药房 `RefundManuallyClosedEvent` 处理为不可达死代码，退药失败后永久锁死不可再退
- **位置**：[PharmacyApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/pharmacy-service/src/main/java/com/neusoft/cloudclinic/pharmacy/application/PharmacyApplicationService.java#L313-L315) & [#L371-L413](file:///home/rinderleboney/MedicalHealth/backend-services/pharmacy-service/src/main/java/com/neusoft/cloudclinic/pharmacy/application/PharmacyApplicationService.java#L371-L413)
- **根因**：`billing-service` 仅允许对 `FAILED` 退费执行 `manual-close`，而先到达的 `RefundFailedEvent` 已把药房 `record.status` 改为 `FAILED`；随后 `RefundManuallyClosedEvent` 到达时被第 373 行 `if (record.getStatus() != RETURN_REQUESTED) return` 静默丢弃，`MANUAL_CLOSED` 分支永不可达。且 `requestReturn()` 要求 `order.returnStatus == NONE`，失败或拒绝后永不能重新申请退药。
- **修复建议**：允许 `FAILED -> MANUAL_CLOSED` 状态转移；允许 `FAILED`/`REJECTED` 状态下重新发起退药。

#### [P0-16] 处方草稿信任客户端传入 `unitPrice`（任意改价）且允许 `0.00` / 空 `drugId` 破坏计费与发药
- **位置**：
  - [PrescriptionItemRequest.java](file:///home/rinderleboney/MedicalHealth/backend-services/prescription-service/src/main/java/com/neusoft/cloudclinic/prescription/dto/PrescriptionItemRequest.java#L9-L19)
  - [PrescriptionApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/prescription-service/src/main/java/com/neusoft/cloudclinic/prescription/application/PrescriptionApplicationService.java#L94-L116) & [#L283-L291](file:///home/rinderleboney/MedicalHealth/backend-services/prescription-service/src/main/java/com/neusoft/cloudclinic/prescription/application/PrescriptionApplicationService.java#L283-L291)
- **根因**：`createDraft()` 不校验目录药品价格与启用状态，直接采用客户端 `unitPrice`（允许 `0.00`，但 `billing-service` 要求 `@DecimalMin("0.01")` 导致确认时报错 503），且 `drugId` 可为空（确认缴费后发药单在药房必失败）。
- **修复建议**：服务端实时查询 `catalog-service` 获取权威药品单价与有效状态，`drugId` 加 `@NotNull`。

#### [P0-17] AI 处方安全审核存在多重临床安全绕过（AI 故障时 fail-open 放行、客户端伪造 `riskLevel`、覆盖理由形同虚设）
- **位置**：
  - [PrescriptionApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/prescription-service/src/main/java/com/neusoft/cloudclinic/prescription/application/PrescriptionApplicationService.java#L180-L246) & [#L696-L710](file:///home/rinderleboney/MedicalHealth/backend-services/prescription-service/src/main/java/com/neusoft/cloudclinic/prescription/application/PrescriptionApplicationService.java#L696-L710)
  - [workflow.ts](file:///home/rinderleboney/MedicalHealth/frontend/src/stores/workflow.ts#L1486)
- **根因**：
  1. `ai-service` 故障时 `invokeAiReviewWithFallback()` 将审核状态标为 `READY_FOR_CONFIRM`、风险级别默认 `"LOW"`（fail-open），未审高危处方无需任何覆盖说明即可直接确认。
  2. 客户端传入的 `riskLevel`、`medicationSuggestions`、`rawResult` 直接注入 AI 输入并在 AI 未返回 `riskLevel` 时被采信。
  3. 高风险覆盖校验仅要求 `manualOverrideReason != null || approvalReference != null`，而前端 `workflow.ts:1486` 对每张处方硬编码 `approvalReference: "DOCTOR_CONFIRMED_WEB"`，彻底架空理由必填校验；`isHighRisk` 也不识别中文 `"高风险"`/`"SEVERE"`。
  4. 传旧 `reviewRecordId` 不校验原状态，可复活已 `SUPERSEDED`/`FAILED` 审核记录。
- **修复建议**：AI 故障降级时应标为 `DEGRADED_MANUAL_REVIEW_REQUIRED` 并强制医生填写审核确认意见；移除客户端 `riskLevel` 覆盖；要求高风险处方必须填写实质性 `manualOverrideReason`。

#### [P0-18] 药房 `updateInventory()` 清零 `lockedQuantity`、允许绕过锁定直接停用、且 `consumeLockedInventory` 掩盖负库存
- **位置**：[PharmacyApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/pharmacy-service/src/main/java/com/neusoft/cloudclinic/pharmacy/application/PharmacyApplicationService.java#L189-L217) & [#L450-L502](file:///home/rinderleboney/MedicalHealth/backend-services/pharmacy-service/src/main/java/com/neusoft/cloudclinic/pharmacy/application/PharmacyApplicationService.java#L450-L502)
- **根因**：`updateInventory()` 调用 `applyInventory()`，请求省略 `lockedQuantity` 即重置为 0，不校验 `stockQuantity >= lockedQuantity`，且可直接传 `status="DISABLED"` 绕过 `disableInventory()` 的锁定量检查（导致已备药订单发药失败）；`consumeLockedInventory()` 用 `Math.max(0, ...)` 静默吞掉库存超卖；多药品备药未按 `drugId` 排序加悲观锁易触发死锁。
- **修复建议**：禁止编辑接口直接修改 `lockedQuantity`/`drugId`；停用前统一校验 `lockedQuantity == 0`；扣减库存使用原子条件 SQL 或按 `drugId` 排序 `SELECT ... FOR UPDATE`。

#### [P0-19] 窗口建档 `createWindowProfile()` 发生手机号/证件号输错时静默返回**其他患者**档案（严重医疗串号风险）
- **位置**：[PatientApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/patient-service/src/main/java/com/neusoft/cloudclinic/patient/application/PatientApplicationService.java#L122-L161)
- **根因**：工作人员窗口建档输入他人手机号或身份证号时，代码不校验姓名与证件一致性，直接以 HTTP 200 返回已存在的另一位患者档案，后续挂号、收费、开方与病历全部串入他人病历；同时还硬编码伪造紧急联系人 `"家属" / "13924000002"`（前端 `services.ts:120-121, 169-170` 同样硬编码）。
- **修复建议**：手机号/证件冲突时若姓名不一致必须返回 `409 STATE_CONFLICT` 提示核对，禁止静默返回他人档案；移除硬编码伪造紧急联系人。

#### [P0-20] 门诊并发挂号生成重复队列号 `queue_no`，且退号/异常永久泄漏排班号源
- **位置**：
  - [RegistrationApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/application/RegistrationApplicationService.java#L83-L133) & [#L240-L262](file:///home/rinderleboney/MedicalHealth/backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/application/RegistrationApplicationService.java#L240-L262)
  - [InternalScheduleController.java](file:///home/rinderleboney/MedicalHealth/backend-services/catalog-service/src/main/java/com/neusoft/cloudclinic/catalog/controller/InternalScheduleController.java#L41-L48)
- **根因**：
  1. `queue_no` 采用无锁 `COUNT(*) + 1` 且无唯一约束，并发支付必产生重复队列号。
  2. 全系统没有任何排班号源释放接口，退号/建单回滚后 `remaining_quota` 永久流失；`/reserve` 忽略 `Idempotency-Key`，重试会双扣号源；重复挂号检查无锁无唯一约束。
- **修复建议**：号源扣减改用原子条件 `UPDATE` + 幂等记录，并补充释放号源接口与补偿；`queue_no` 增加唯一索引并用独立序列表/悲观锁分配。

#### [P0-21] 前端已支付挂号退号先手动调退费再调退号导致双重退费冲突 + 弹窗泄露内部“主 Agent”开发提示语
- **位置**：
  - [BillingWorkspace.vue](file:///home/rinderleboney/MedicalHealth/frontend/src/components/workspaces/BillingWorkspace.vue#L782-L793)
  - [services.ts](file:///home/rinderleboney/MedicalHealth/frontend/src/api/services.ts#L487-L570)
- **根因**：
  1. 对已支付挂号点击退号时，前端先调用 `billingApi.refund()` 发起退费，紧接着再调用 `registrationApi.cancel()`——而后端 `registration-service` 的 `cancelRegistration()` 内部也会自动调用 `billing-service` 发起退费，导致重复申请或 409 报错！
  2. 确认弹窗第 783 行赫然写着 `"挂号退款终态仍需主 Agent 串行协调验证。"`。
  3. `services.ts` 中 7 个收费/退费/开票/日结接口全部硬编码 `operatorId: "cashier_demo"`，无视实际登录操作员。
- **修复建议**：已支付退号统一走 `registrationApi.cancel()` 由后端编排退费；清理内部调试文案；操作员由后端从 JWT 提取。

---

## 三、P1 High（高危缺陷，共 30 项）

### 3.1 网关、认证与公共库
- **[P1-01] 网关内部信任头清理不完整 & SSE 鉴权绕过边界漏洞**（[GatewayAuthenticationFilter.java](file:///home/rinderleboney/MedicalHealth/backend-services/api-gateway/src/main/java/com/neusoft/cloudclinic/gateway/filter/GatewayAuthenticationFilter.java#L46-L119)、[CorsConfig.java](file:///home/rinderleboney/MedicalHealth/backend-services/api-gateway/src/main/java/com/neusoft/cloudclinic/gateway/config/CorsConfig.java#L40-L48)）：公开路径、SSE 放行路径不剥离客户端伪造的 `X-Account-Id`/`X-Active-Role`/`X-Tenant`/`X-Caller-Service`/`X-Service-Scope`；空参数 `?streamAccessToken=` 即可绕过网关鉴权；CORS 允许浏览器发送内部头。
- **[P1-02] `/ws/session-control` WebSocket 跳过账号停用与 `tokenVersion` 吊销校验**（[SessionControlAuthWebFilter.java](file:///home/rinderleboney/MedicalHealth/backend-services/api-gateway/src/main/java/com/neusoft/cloudclinic/gateway/ws/SessionControlAuthWebFilter.java#L40-L70)）：未调用 `GatewayAuthVersionClient.validate()`，停用或权限变更账号仍可连接长达 12 小时。
- **[P1-03] `IdempotencyService` 并发竞态、异常永久锁死 `PROCESSING`、忽略 `expiresAt` 且跨用户键冲突**（[IdempotencyService.java](file:///home/rinderleboney/MedicalHealth/backend-services/common-lib/src/main/java/com/neusoft/cloudclinic/common/application/IdempotencyService.java#L20-L70)）：并发同 Key 双方均执行业务副作用后冲突报 500；在 `ops-service` 等非事务调用中抛异常后记录永久卡死 `PROCESSING`（7 天无法重试）；不检查 `expiresAt`；全局单列唯一键允许不同用户互相阻塞。
- **[P1-04] `auth-service` `bindAccountRoles()` 覆写 `tenant` 为 `null` 锁死账号；前端 `CatalogWorkspace` 错把 `staffId` 当 `profileId` 传参锁死医生**（[AuthApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/application/AuthApplicationService.java#L325-L341)、[CatalogWorkspace.vue](file:///home/rinderleboney/MedicalHealth/frontend/src/components/workspaces/CatalogWorkspace.vue#L573-L595)）：后端不保留原 `tenant`/身份 ID 直接置空（网关拒绝 `tenant=null` 导致账号报废）；前端 `bindRoles()` 把 `staff_profile.id` 错赋给 `profileId`（应为 `doctor_profile.id`），并且复用上次弹窗残留的 `form.roles`。
- **[P1-05] `auth-service` 种子迁移存在重复 `staff_id`（`1` 和 `121`），导致新建员工校验触发 `NonUniqueResultException` 500**（[V1_4_0__auth_cashier_treatment_demo_accounts.sql](file:///home/rinderleboney/MedicalHealth/backend-services/auth-service/src/main/resources/db/migration/V1_4_0__auth_cashier_treatment_demo_accounts.sql#L27-L34)、[V1_11_0__align_resp_demo_doctor_with_patient_flow.sql](file:///home/rinderleboney/MedicalHealth/backend-services/auth-service/src/main/resources/db/migration/V1_11_0__align_resp_demo_doctor_with_patient_flow.sql#L6-L22)、[UserAccountRepository.java](file:///home/rinderleboney/MedicalHealth/backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/repository/UserAccountRepository.java#L20-L22)）：且 `V1_11_0` 更新了不存在的用户名 `doctor_resp_linyuchen`。
- **[P1-06] `EventOpsApplicationService` 跨三表自增 ID 碰撞 & 无状态校验误操作**（[EventOpsApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/common-lib/src/main/java/com/neusoft/cloudclinic/common/application/EventOpsApplicationService.java#L83-L212)）：`outbox_event`、`outbox_delivery`、`inbox_event` 独立自增主键合并返回，按 `eventId` 重放/跳过可能命中错误表的同名 ID 记录，且可把已 `PUBLISHED` 事件重置回 `NEW`，且 `skipDeadLetter` 无法跳过 `OutboxEvent`。
- **[P1-07] `frontend/nginx.conf` 破坏 AI SSE 流式响应与 `/doc.html` 文档入口**（[nginx.conf](file:///home/rinderleboney/MedicalHealth/frontend/nginx.conf#L23-L51)）：`/api/` 未关 `proxy_buffering off` 且默认 60s 读超时（网关配置了 1800s），SSE 会被缓存或 60s 断连；未代理 `/swagger-ui/` 和 `/webjars/`，访问 5173 端口 `/doc.html` 落入 SPA 404/白屏。

### 3.2 目录、患者与挂号服务
- **[P1-08] 跨患者劫持他人预问诊会话绑定到自己挂号单（IDOR）**（[RegistrationApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/application/RegistrationApplicationService.java#L99-L131)、[PreConsultationApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/patient-service/src/main/java/com/neusoft/cloudclinic/patient/application/PreConsultationApplicationService.java#L318-L337)）：挂号不校验 `preConsultationSessionId` 归属当前患者，可直接覆写他人会话的 `registrationId` 并将对方病史挂到自己名下。
- **[P1-09] 任意登录患者可遍历全院员工手机号/工号及医生私有处方模板**（[StaffController.java](file:///home/rinderleboney/MedicalHealth/backend-services/catalog-service/src/main/java/com/neusoft/cloudclinic/catalog/controller/StaffController.java#L35-L46)、[CatalogItemController.java](file:///home/rinderleboney/MedicalHealth/backend-services/catalog-service/src/main/java/com/neusoft/cloudclinic/catalog/controller/CatalogItemController.java#L95-L114)）：未做角色/归属检查；医生详情接口亦直接返回私人手机号。
- **[P1-10] 排班/目录校验缺失：可挂过去日期号源、允许负数价格/挂号费、乐观锁并发报 500、0 元挂号费卡死 `WAIT_PAY_BILL_PENDING`**（[ScheduleApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/catalog-service/src/main/java/com/neusoft/cloudclinic/catalog/application/ScheduleApplicationService.java#L142-L156)、[StaffApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/catalog-service/src/main/java/com/neusoft/cloudclinic/catalog/application/StaffApplicationService.java#L270)）：新建医生默认 `registrationFee = 0.00`，而 `billing-service` 拒绝 `< 0.01`，导致挂号必卡死；未校验医生与排班科室匹配。
- **[P1-11] AI 排班建议：幂等重放绕过管理员鉴权、草稿内重复项导致 `apply()` 500、完全忽略 AI 返回结果**（[ScheduleSuggestionApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/catalog-service/src/main/java/com/neusoft/cloudclinic/catalog/application/ScheduleSuggestionApplicationService.java#L84-L307)）：`requireAdmin()` 写在 `IdempotencyService.execute()` Lambda 内部，非管理员重放已知 Key 可直接拿到管理员结果；`createScheduleSuggestion` 忽略 `ai.result()` 固定生成早/晚班。
- **[P1-12] 挂号状态机多处缺陷**（[RegistrationApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/application/RegistrationApplicationService.java#L150-L553)）：允许取消已在接诊（`IN_CONSULTATION`）的挂号；退费成功误将 `paymentStatus` 设为 `CANCELLED` 而非 `REFUNDED` 且存在 `chargeBillId` NPE；`completeRegistrationVisit` 强行把未付/退费中记录标为 `PAID`；`callNext`/`call` 漏调 `dispatchNewEvents()` 致叫号通知延迟 30s。
- **[P1-13] 患者修改手机号不同步 `auth-service` 导致旧手机号永久被占；改证件号漏重判 500；匿名会话可被任意已登录患者接管**（[PatientApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/patient-service/src/main/java/com/neusoft/cloudclinic/patient/application/PatientApplicationService.java#L52-L187)、[PreConsultationApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/patient-service/src/main/java/com/neusoft/cloudclinic/patient/application/PreConsultationApplicationService.java#L134-L177) & [#L375-L390](file:///home/rinderleboney/MedicalHealth/backend-services/patient-service/src/main/java/com/neusoft/cloudclinic/patient/application/PreConsultationApplicationService.java#L375-L390)）：且分诊拉取科室未过滤 `status=ENABLED` 与 `triageEnabled=true`，会推荐停用/非临床科室及跨科医生；`appendMessage` 无 LLM 降级且 `turn_no` 并发冲突。
- **[P1-14] `registration-service`、`patient-service`、`notification-service` 的 `outbox_delivery` Flyway 迁移遗留未映射的 `NOT NULL` 列（`consumer`/`status`）**（如 [V1_2_0__registration_idempotency_compensation.sql](file:///home/rinderleboney/MedicalHealth/backend-services/registration-service/src/main/resources/db/migration/V1_2_0__registration_idempotency_compensation.sql#L19-L44)）：MySQL 严格模式下任何 JPA 插入 `OutboxDelivery` 均直接 SQL 报错。

### 3.3 门诊、医技、处置、处方、收费与药房
- **[P1-15] 门诊确认 `PRESCRIPTION` 医嘱生成无法兑现的幽灵账单，且全部医嘱硬编码单价并忽略数量 `quantity`**（[OutpatientApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/outpatient-service/src/main/java/com/neusoft/cloudclinic/outpatient/application/OutpatientApplicationService.java#L350-L414)）：`PRESCRIPTION` 医嘱合成假 `businessId = visitCaseId * 1_000_000L + orderId` 传给计费，支付后回调 `prescription-service` 必然 404；所有医嘱按固定 68/28/36/12 元计费，无视 `quantity` 与目录价。
- **[P1-16] 门诊就诊状态机无守卫且忽略退号取消事件**（[OutpatientApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/outpatient-service/src/main/java/com/neusoft/cloudclinic/outpatient/application/OutpatientApplicationService.java#L114-L374)）：`applyQueueChanged()` 忽略 `CANCELLED`；初诊、诊断、开医嘱均不校验 `VisitCase.status`，甚至可将已归档 `COMPLETED` 病例反向改回 `ORDER_CONFIRMED`。
- **[P1-17] 医技 AI 报告/影像分析允许 `extraInput.putAll()` 覆盖服务端临床上下文并触发 Prompt 注入**（[MedicalTechApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/medical-tech-service/src/main/java/com/neusoft/cloudclinic/medicaltech/application/MedicalTechApplicationService.java#L518-L564)）：客户端可覆盖 `patientId`/`taskId`/`itemName`/`executionSummary` 等审计关键字段。
- **[P1-18] 日结汇总 `BETWEEN` 午夜双倍统计、计入已取消支付、已退费账单仍可开全额发票且并发可重复开票**（[BillingApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/application/BillingApplicationService.java#L528-L536) & [#L863-L917](file:///home/rinderleboney/MedicalHealth/backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/application/BillingApplicationService.java#L863-L917)）：`00:00:00` 交易会被连续两日重复统计；`findByPaidAtBetween` 未过滤 `status=SUCCEEDED`；`invoice_record` 无唯一索引防并发重复开票；退费不作废已开发票。
- **[P1-19] 生产退费审批接口无保护暴露 `simulateFailure: true`；患者查询账单静默丢弃全部筛选参数**（[BillingController.java](file:///home/rinderleboney/MedicalHealth/backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/controller/BillingController.java#L49-L62) & [#L97-L103](file:///home/rinderleboney/MedicalHealth/backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/controller/BillingController.java#L97-L103)）：任意收费员可在生产人工制造失败退费污染财务指标。
- **[P1-20] 处方部分退费直接作废整张处方、覆盖累计退费额、撤回失败却返回 200 且残留过期 `PENDING` 补偿**（[PrescriptionApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/prescription-service/src/main/java/com/neusoft/cloudclinic/prescription/application/PrescriptionApplicationService.java#L319-L499)）：且 `createDraft` 不校验就诊状态、`ADMIN` 开方时 `doctorStaffId=null` 导致主诊医生无法查看操作。
- **[P1-21] 药房 `V9_0_0` 清理演示数据时未清零 `locked_quantity`，导致全新部署即有 26/27 种药品永久锁定不可停用**（[V9_0_0__purge_demo_business_seed_data.sql](file:///home/rinderleboney/MedicalHealth/backend-services/pharmacy-service/src/main/resources/db/migration/V9_0_0__purge_demo_business_seed_data.sql#L1-L9)）。
- **[P1-22] Outbox 架构大面积未闭环 + `ops-service` 10/13 目标服务缺失 `/ops` 端点**（[ops-service/application.yml](file:///home/rinderleboney/MedicalHealth/backend-services/ops-service/src/main/resources/application.yml#L32-L60)）：`auth`、`catalog`、`patient`、`outpatient`、`medical-tech`、`treatment`、`pharmacy`、`medical-record`、`ai`、`notification` 等均缺少 Outbox Dispatcher，且仅 3 个服务实现了 `/ops` 控制器；同时 `billing`/`prescription`/`registration` 跳过的事件永留 `NEW`，每次定时扫描全表加载导致 O(N) 性能退化与并发重复投递。

### 3.4 病历归档、AI/RAG、通知与前端
- **[P1-23] 病历归档多项高危漏洞：跨就诊 `draftId` IDOR 篡改他人草稿、`/check` 将已归档降级回 `CHECKED` 且可重复归档、可绕过预检、多任务/多账单单笔完成即误标全就诊就绪**（[MedicalRecordApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/medical-record-service/src/main/java/com/neusoft/cloudclinic/medicalrecord/application/MedicalRecordApplicationService.java#L99-L589)、[workflow.ts](file:///home/rinderleboney/MedicalHealth/frontend/src/stores/workflow.ts#L1531-L1576)）：
  - `doSaveConfirmed` 不校验 `draftId` 归属；`generateDraft`/`applyAiFinal` 覆写已 `CONFIRMED` 草稿；
  - `billing`/`pharmacy`/`medical-tech`/`treatment` 均在单笔任务完成后立即向病历服务回报整次就诊就绪，但退款/人工关闭从不同步；
  - 前端 `workflow.ts:1558` 用 `status.includes("REFUND")` 判断退费中，导致已退费（`"REFUNDED"`）也被误判为 `refundInProgress: true` 阻断归档！
- **[P1-24] `ai-service` 默认无 `DEEPSEEK_API_KEY` 直接启动崩溃，无降级 `AiModelAdapter` Bean；Prompt 含 `{...}` JSON 大括号即渲染崩溃**（[ai-service/application.yml](file:///home/rinderleboney/MedicalHealth/backend-services/ai-service/src/main/resources/application.yml#L27-L32)、[DeepSeekSpringAiModelAdapter.java](file:///home/rinderleboney/MedicalHealth/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/model/DeepSeekSpringAiModelAdapter.java#L28-L45)、[SpringAiBoundary.java](file:///home/rinderleboney/MedicalHealth/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/model/SpringAiBoundary.java#L26-L28)）：与 README “不配置 Key 走降级” 描述矛盾。
- **[P1-25] `ai-service` 越权调用医生/管理 AI 场景（患者可伪造全院 `CRITICAL` 高危用药告警）& 任意患者可读 Prompt 模板与知识库片段**（[AiApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/application/AiApplicationService.java#L180-L210) & [#L1230-L1278](file:///home/rinderleboney/MedicalHealth/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/application/AiApplicationService.java#L1230-L1278)、[KnowledgeController.java](file:///home/rinderleboney/MedicalHealth/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/controller/KnowledgeController.java#L46-L112)）。
- **[P1-26] `ai-service` 流式取消竞态（不中止 DeepSeek 扣费）、无界线程池 + 断连后持续轮询 DB 120s、永不过期 `streamAccessToken` 泄露在 URL**（[AiController.java](file:///home/rinderleboney/MedicalHealth/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/controller/AiController.java#L52-L246)、[AiApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/application/AiApplicationService.java#L526-L546) & [#L1118-L1193](file:///home/rinderleboney/MedicalHealth/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/application/AiApplicationService.java#L1118-L1193)）。
- **[P1-27] `ai-service` 知识库 RAG 架构与算法失效：激活新文档索引会抹除原有全部知识库、中文分词失效、Hash/长度伪向量余弦相似度虚高（0.7–1.0）主导排序**（[KnowledgeApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/application/KnowledgeApplicationService.java#L149-L333) & [#L415-L482](file:///home/rinderleboney/MedicalHealth/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/application/KnowledgeApplicationService.java#L415-L482)）：同时任务失败被 `@Transactional` 回滚丢失 `FAILED` 状态，重复执行同一任务触唯一键 500；`GET /api/ai/records` 全表扫描后先 `limit(20)` 再按用户过滤，致普通用户常拿空列表 `[]`。
- **[P1-28] `notification-service` 并发已读插入重复回执，永久炸毁用户通知接口（`NonUniqueResultException` 500）+ WebSocket 并发写 `PONG` 与 `push` 冲突断连 & 事务提交前推送**（[NotificationApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/notification-service/src/main/java/com/neusoft/cloudclinic/notification/application/NotificationApplicationService.java#L158-L263)、[NotificationWebSocketHandler.java](file:///home/rinderleboney/MedicalHealth/backend-services/notification-service/src/main/java/com/neusoft/cloudclinic/notification/ws/NotificationWebSocketHandler.java#L30-L34)）：且 `AI_HIGH_RISK` 仅信请求体 `sourceService` 而非校验后的 JWT `sub`。
- **[P1-29] `ops-service` 运维操作员 `skipped_by` 信任客户端可伪造；`IdempotencyService` 缓存 `DEGRADED` 失败态且把 `traceId` 算入哈希破坏重试**（[OpsAggregationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/ops-service/src/main/java/com/neusoft/cloudclinic/ops/application/OpsAggregationService.java#L50-L87)、[OpsDownstreamClient.java](file:///home/rinderleboney/MedicalHealth/backend-services/ops-service/src/main/java/com/neusoft/cloudclinic/ops/infrastructure/OpsDownstreamClient.java#L59-L67)）。
- **[P1-30] 前端核心逻辑故障集合**：
  - [http.ts](file:///home/rinderleboney/MedicalHealth/frontend/src/api/http.ts#L92-L148)：401 刷新重试展开 Axios 1.x `AxiosHeaders` 实例丢方法/可能重复序列化，且非 `/api/auth/me` 返回 `AUTH_REQUIRED` 不触发刷新或登出；
  - [auth.ts](file:///home/rinderleboney/MedicalHealth/frontend/src/stores/auth.ts#L188-L296) + [router/index.ts](file:///home/rinderleboney/MedicalHealth/frontend/src/router/index.ts#L48-L68)：`ROOT` 角色首次跳转即被 `syncSession` 覆盖回 `ADMIN`；权限接口瞬断会清空 `permissions` 踢出用户；切号退出不重置业务 Pinia Store 残留上一用户数据；
  - [workflow.ts](file:///home/rinderleboney/MedicalHealth/frontend/src/stores/workflow.ts#L660-L737)：SSE `acceptChunk` 丢弃 `event.data` 不拼接流式正文，降级轮询上限仅 8 秒（20×400ms）面对真实 LLM 必超时；
  - [ShellLayout.vue](file:///home/rinderleboney/MedicalHealth/frontend/src/views/ShellLayout.vue#L28) + [NotificationCenter.vue](file:///home/rinderleboney/MedicalHealth/frontend/src/components/common/NotificationCenter.vue#L19-L20) + [notification.ts](file:///home/rinderleboney/MedicalHealth/frontend/src/stores/notification.ts#L117-L165)：工作人员端优先用 `workflow.patientToken` 导致订阅患者通知；列表写死 `.slice(0, 8)` 致“查看更多”失效；Token 过期后 WebSocket 用旧 Token 无限重连；
  - [OpsWorkspace.vue](file:///home/rinderleboney/MedicalHealth/frontend/src/components/workspaces/OpsWorkspace.vue#L2-L158)：导入了 `onMounted` 却**从未调用 `onMounted(load)`**，打开运维页永远空白。

---

## 四、P2 Medium（中危缺陷与健壮性问题，共 22 项）

1. **内部接口暴露在网关公共路由**：`InternalPatientAuthController` 挂在 `/api/auth/internal/patient` 被网关 `/api/auth/**` 暴露（[InternalPatientAuthController.java](file:///home/rinderleboney/MedicalHealth/backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/controller/InternalPatientAuthController.java#L19)）。
2. **`switchRole()` 不递增 `tokenVersion`**，切换角色后旧高权角色 Token 仍并行有效 12 小时（[AuthApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/application/AuthApplicationService.java#L168-L183)）。
3. **网关接受 URL Query `?access_token=` 覆盖 Header（所有 HTTP 路由）**，造成 JWT 泄露至访问日志与 Referer（[GatewayTokenExtractor.java](file:///home/rinderleboney/MedicalHealth/backend-services/api-gateway/src/main/java/com/neusoft/cloudclinic/gateway/auth/GatewayTokenExtractor.java#L20-L80)）。
4. **`JwtTokenProvider` 与 `ServiceTokenProvider` 均未校验 `iss` 签发者声明**，且空白服务 Token 抛未捕获 `IllegalArgumentException` 500（[ServiceTokenProvider.java](file:///home/rinderleboney/MedicalHealth/backend-services/common-lib-core/src/main/java/com/neusoft/cloudclinic/common/security/ServiceTokenProvider.java#L48-L68)）。
5. **网关 `GatewayAuthVersionClient` 无超时且未处理连接异常**，认证服务抖动返回原始 500 而非 503（[GatewayAuthVersionClient.java](file:///home/rinderleboney/MedicalHealth/backend-services/api-gateway/src/main/java/com/neusoft/cloudclinic/gateway/auth/GatewayAuthVersionClient.java#L32-L86)）。
6. **公共库 `CurrentUserArgumentResolver` 写 ThreadLocal 未配自动清理过滤器**，存在线程复用污染风险（[CurrentUserArgumentResolver.java](file:///home/rinderleboney/MedicalHealth/backend-services/common-lib-core/src/main/java/com/neusoft/cloudclinic/common/security/CurrentUserArgumentResolver.java#L34-L60)）。
7. **未校验 `X-Trace-Id` 长度**，超过 64 字符在下游 DB 触发 SQL 截断 500（[TraceIdWebFilter.java](file:///home/rinderleboney/MedicalHealth/backend-services/api-gateway/src/main/java/com/neusoft/cloudclinic/gateway/filter/TraceIdWebFilter.java#L20-L29)、[OpsAuditService.java](file:///home/rinderleboney/MedicalHealth/backend-services/ops-service/src/main/java/com/neusoft/cloudclinic/ops/application/OpsAuditService.java#L41-L88)）。
8. **CORS 硬编码 3 个临时公网 IP 且开启 `allowCredentials(true)`**，云主机 IP 回收后存在跨域劫持风险（[CorsConfig.java](file:///home/rinderleboney/MedicalHealth/backend-services/api-gateway/src/main/java/com/neusoft/cloudclinic/gateway/config/CorsConfig.java#L25-L38)）。
9. **WebSocket 会话注销竞态**：同 `clientSessionId` 快速重连时旧连接 `doFinally` 无条件 `remove(key)` 误删新连接（[SessionControlWebSocketHandler.java](file:///home/rinderleboney/MedicalHealth/backend-services/api-gateway/src/main/java/com/neusoft/cloudclinic/gateway/ws/SessionControlWebSocketHandler.java#L44-L49)）。
10. **Docker 安全与生命周期缺陷**：MySQL healthcheck 命令行明文 `-p` 密码；根目录 `docker-compose.yml` 前端绑定 `0.0.0.0`；14 个后端服务无 `healthcheck`；`Dockerfile` `sh -c` 未用 `exec` 无法优雅接收 `SIGTERM` 且以 `root` 运行（[backend-services/Dockerfile](file:///home/rinderleboney/MedicalHealth/backend-services/Dockerfile#L11-L18)、[backend-services/docker-compose.yml](file:///home/rinderleboney/MedicalHealth/backend-services/docker-compose.yml#L57)）。
11. **全仓几乎所有 `RestClient` 均未配置连接/读超时，且在 `@Transactional` 中执行 N+1 远程 HTTP 调用**（`billing`、`pharmacy`、`prescription`、`registration`、`outpatient`、`medical-tech`、`treatment`、`patient`、`medical-record`、`ops`），慢下游极易拖垮连接池。
12. **数据库时区配置分裂**：`registration-service`、`patient-service` 本地 `application.yml` 用 `serverTimezone=UTC`，而 `catalog-service` 与 Docker Compose 用 `Asia/Shanghai`，本地联调存在 8 小时日期错位。
13. **金额精度与舍入不一致**：处方单价与退费金额缺 `@Digits(integer=10, fraction=2)`，多行舍入后明细之和与总金额漂移（[PrescriptionItemRequest.java](file:///home/rinderleboney/MedicalHealth/backend-services/prescription-service/src/main/java/com/neusoft/cloudclinic/prescription/dto/PrescriptionItemRequest.java#L17)）。
14. **大量字段长度与 DB Schema 不匹配导致 500**：`charge_item.item_name(128)` < `charge_bill.item_name(256)`；`ai_suggestion_draft.content_json` / `ai_preliminary_report.report_content` 仅 `VARCHAR(4000)`；`medical_record_draft.chief_complaint(512)` 落库整段 AI 输出易截断；多数 DTO 缺少 `@Size`。
15. **医技/处置访问控制与状态机瑕疵**：`GET /tasks/{id}` 拒绝归属患者与开单医生；`treatment` 纠错不更新 `task.executionSummary`；`medical-tech` AI 报告复核忽略乐观锁 `version` 字段；`LAB_REPORT_ASSIST`/`IMAGE_ANALYSIS` 字段名映射错配丢弃 AI 结论且影像叠加框写死假肺野坐标（[MedicalTechApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/medical-tech-service/src/main/java/com/neusoft/cloudclinic/medicaltech/application/MedicalTechApplicationService.java#L608-L648)、[TreatmentApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/treatment-service/src/main/java/com/neusoft/cloudclinic/treatment/application/TreatmentApplicationService.java#L218-L270)）。
16. **Prompt 模板编辑草稿立即 `setActive(false)` 导致线上该场景直接 404**；回滚不关闭其他活跃模板；禁用不校验 `replacementTemplateId` 存在性（[AiApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/application/AiApplicationService.java#L320-L455)）。
17. **病历 AI 流式回流契约错配**：`ai-service` 降级读 `"doctorProvidedContext"` 而病历服务发 `"doctorProvidedContent"`；病历服务读 `aiDegraded` 字段而 `ai-service` 未发该键；晚到 AI 回流覆盖医生手动草稿；`doSaveManualDraft` 给手工草稿打 `ragHit=false` 误报 `RAG_MISSED`（[MedicalRecordApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/medical-record-service/src/main/java/com/neusoft/cloudclinic/medicalrecord/application/MedicalRecordApplicationService.java#L267-L351)）。
18. **`ai-service` 流式片段每次追加全量读取历史片段 O(N²)**，`hasMore` 硬编码 `false`，`BusinessAiStreamController` 漏 `@Valid`（[AiApplicationService.java](file:///home/rinderleboney/MedicalHealth/backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/application/AiApplicationService.java#L579-L910)）。
19. **未鉴权公开 Swagger/OpenAPI 文档（含 `/api/internal/**` 内部契约）**，全业务服务均 `permitAll()` 无生产开关。
20. **`catalog-service` 无界分页 `?size=1000000` DoS & 任意 `sortBy` 触发 500**（[PageSupport.java](file:///home/rinderleboney/MedicalHealth/backend-services/catalog-service/src/main/java/com/neusoft/cloudclinic/catalog/application/PageSupport.java#L12-L24)）。
21. **前端路由守卫每次切换页面强制 `syncSession(true)` 双重阻塞请求**，非 401 错返回 `false` 导致界面卡死无法导航；日结状态映射 `CREATED` 与后端 `GENERATED` 不符（[router/index.ts](file:///home/rinderleboney/MedicalHealth/frontend/src/router/index.ts#L48-L58)、[BillingWorkspace.vue](file:///home/rinderleboney/MedicalHealth/frontend/src/components/workspaces/BillingWorkspace.vue#L187-L195)）。
22. **HarmonyOS 模块为纯静态伪实现且硬编码明文公网 IP**（`http://162.243.120.49:15173`，[CloudClinicApi.ets](file:///home/rinderleboney/MedicalHealth/frontend/harmony/CloudClinicHarmonyModule/entry/src/main/ets/service/CloudClinicApi.ets#L30-L99)），登录按钮无网络校验直接跳主页，且 `kingbase-visit-records.html` 的医生筛选框未接入查询逻辑。

---

## 五、P3 Low（低危缺陷与工程维护问题，共 11 项）

1. **CI 仅监听遗留分支 `meilingluo-fix`**，`main` 分支推送和 PR 完全不跑构建测试（[.github/workflows/ci.yml](file:///home/rinderleboney/MedicalHealth/.github/workflows/ci.yml#L3-L10)）。
2. **文档与仓库目录打包整理后大面积失效**：[README.md](file:///home/rinderleboney/MedicalHealth/README.md) 引用的 `docs/development-guide.md`、`docs/user-guide.md`、`./mvnw`（仓库无 Maven Wrapper）、`harmony/CloudClinicHarmonyModule`（实际在 `frontend/harmony/...`）、`database/kingbase`（实际在 `backend-services/database/kingbase`）均已失效。
3. **遗留临时文件与本机路径被提交入库**：[frontend/_safearea_verify.mjs](file:///home/rinderleboney/MedicalHealth/frontend/_safearea_verify.mjs)（引用未安装的 `playwright`）与 [local.properties](file:///home/rinderleboney/MedicalHealth/frontend/harmony/CloudClinicHarmonyModule/local.properties)（泄露 `D:\DevEco Studio\sdk`，因目录迁移导致 [.gitignore](file:///home/rinderleboney/MedicalHealth/.gitignore#L27-L33) 规则失效）。
4. **前端存在 11 个完全未被引用的僵尸 Pinia Store**：`aiStatus`、`dispense`、`payment`、`prescription`、`prescriptionTemplate`、`queue`、`registration`、`role`、`treatment`、`user`、`visit`。
5. **身份证出生日期校验使用 `ResolverStyle.SMART`**，会把 `20000230` 静默修正为 `2000-02-29` 且接受未来日期（[ChineseResidentIdCardUtils.java](file:///home/rinderleboney/MedicalHealth/backend-services/common-lib-core/src/main/java/com/neusoft/cloudclinic/common/validation/ChineseResidentIdCardUtils.java#L16-L57)）。
6. **`GlobalExceptionHandler` 未映射 `ObjectOptimisticLockingFailureException` 与 `DataIntegrityViolationException`**，全系统并发冲突与约束冲突均暴露为 HTTP 500。
7. **`outpatient-service` `PatientClientProperties` 默认端口误写为 `8104`**（实为 `8103`）；`medical-tech`/`treatment` 的 `application.yml` 缺 `MEDICAL_RECORD_SERVICE_URL` 映射；`treatment-service` 的 `Knife4jConfig` 文案系复制粘贴自 `medical-tech-service`。
8. **`medical-tech-service` `V9_0_0` 清理脚本漏删 `image_ai_analysis_record`**；`outpatient-service` 生产代码残留 `"test"`/`"persist-test-"` 字符串过滤逻辑；允许同一就诊保存多个 `primaryDiagnosis=true`。
9. **`billing-service` `SettlementStatus.CONFIRMED` 为不可达死状态**（直接从 `GENERATED` 跳到 `LOCKED`）；`PharmacyAuthenticationToken`/`PrescriptionAuthenticationToken` 丢弃 Spring Security Authorities。
10. **缺失关键高频复合索引**：`knowledge_chunk(index_version, scenario, enabled)`、`ai_interaction_record(patient_id)` / `(operator_staff_id)`、`notification_delivery(notification_id, topic)` 唯一索引。
11. **自动化测试严重不足**：17 个后端 Maven 模块仅有 16 个单元测试文件，前端零单元测试，且核心并发/跨服务/安全回归场景基本缺失。

---

## 六、分阶段修复优先级建议

> [!IMPORTANT]
> 建议按以下 4 个批次有序推进修复，每批修复后补充对应集成/单元测试验收：

1. **第一批（止血主链路阻断 — 1~2 天）**
   - 统一 `ServiceTokenProvider` 与各客户端 `traceId` 兜底（P0-07）
   - 修复挂号支付 Outbox 事件顺序与 `afterCommit` 异步派发（P0-08、P0-09、P0-10）
   - 修复 `outbox_delivery` Flyway 迁移旧列、药房 `V9_0_0` 清零 `locked_quantity`、`ai-service` 无 Key 启动降级（P1-14、P1-21、P1-24）
   - 修复前端 `OpsWorkspace` 漏 `onMounted`、已支付退号双调用、归档 `REFUNDED` 误判与 Nginx SSE/`/doc.html` 代理（P0-21、P1-07、P1-23、P1-30）
2. **第二批（修复高危安全与医疗安全漏洞 — 2~3 天）**
   - 修复验证码 `REQUIRES_NEW` + 非明文验证码、登出递增 `tokenVersion`、移除硬编码默认密钥（P0-01、P0-02、P0-03）
   - 封堵 `/api/triage/consult` IDOR、挂号绑定他人预问诊 IDOR、病历跨就诊 `draftId` IDOR、通知全院/全科室 PHI 广播、Kingbase XSS 与鉴权（P0-04、P0-05、P0-06、P1-08、P1-23）
   - 修复处方查目录权威价、AI 审方 fail-closed、窗口建档冲突拒绝串号（P0-16、P0-17、P0-19）
3. **第三批（补齐财务/库存/分布式一致性闭环 — 2~3 天）**
   - 修复退费来源防篡改、处方退费与药房发药/退药双向联动、药房 `MANUAL_CLOSED` 与库存锁定原子化（P0-13、P0-14、P0-15、P0-18）
   - 修复号源释放与 `queue_no` 并发安全、挂号退款补偿、`IdempotencyService` 原子抢占与清理、日结时间窗与防重复开票（P0-11、P0-20、P1-03、P1-18）
4. **第四批（AI/RAG、运维治理与工程规范化 — 2 天）**
   - 修复 RAG 增量/全量索引与中文检索、Prompt 草稿编辑不致线上 404、流式取消与 SSE 断连清理（P1-26、P1-27、P2-16）
   - 补齐 `RestClient` 超时、缺失的 Outbox Dispatcher 与 `/ops` 端点、统一时区与字段校验、清理死代码/CI 分支与文档路径（P1-22、P2-11、P3-01~04）
