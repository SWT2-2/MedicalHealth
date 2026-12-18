# T4-1 AI 导诊助手 API 接口文档

> 对齐代码：`backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/controller/AiAgentController.java`、
> `agent/TriageAgentService.java`、`dto/TriageChatRequest.java`、`dto/TriageConfirmRequest.java`、
> `agent/AiAgentResponse.java`、`tool/ToolCallTrace.java`、`application/AiPendingActionService.java`。
> 本文档所有路径、字段、状态码、工具名均以当前 `403a863` 工作区代码为准。

## 1. 接口清单

| # | 方法 | 路径 | 鉴权角色 | 幂等要求 | 作用 |
| --- | --- | --- | --- | --- | --- |
| 1 | `POST` | `/api/ai/agent/triage/chat` | `PATIENT` / `DOCTOR` / `NURSE` / `REGISTRATION_CLERK` / `ADMIN` | 无 | 多轮导诊对话：真实读取科室与排班，返回推荐科室、可用号源、追问与 Tool Calling 审计 |
| 2 | `POST` | `/api/ai/agent/triage/confirm` | `PATIENT`（本人）或 `ADMIN`（发起该待办的管理员） | 必填 `Idempotency-Key` | 消费一次性 `confirmationToken`，通过 `createRegistration` 工具完成真实挂号 |

- 网关前缀：`http://127.0.0.1:8080`（`api-gateway` 将 `/api/ai/**` 转发到 `ai-service:8112`）。
- 直连服务（仅本机调试）：`http://127.0.0.1:8112/api/ai/agent/...`。
- 所有响应均为统一 `Result` 包装：

```json
{
  "code": "SUCCESS",
  "message": "操作成功",
  "data": { "...": "AiAgentResponse" },
  "traceId": "1f0a6d9e-...",
  "timestamp": "2026-12-18T05:30:00Z",
  "error": null
}
```

- `traceId` 为服务端生成的 UUID；请求头 `X-Trace-Id` 可选，仅用于跨服务日志串联。

## 2. 认证（JWT）与角色边界

### 2.1 获取 Token

`POST /api/auth/login` 受图形验证码保护，必须先取挑战：

```bash
BASE_URL=http://127.0.0.1:8080

CAPTCHA=$(curl -s "$BASE_URL/api/auth/captcha")
CAPTCHA_ID=$(jq -r '.data.captchaId' <<<"$CAPTCHA")
jq -r '.data.imageDataUri' <<<"$CAPTCHA" \
  | sed 's#^data:image/[a-z]*;base64,##' \
  | base64 -d > /tmp/cloudclinic-captcha.png
# 打开 /tmp/cloudclinic-captcha.png，输入图片中的 4 位字符
read -r -p "captcha: " CAPTCHA_CODE

LOGIN=$(curl -s -X POST "$BASE_URL/api/auth/login" \
  -H 'Content-Type: application/json' \
  -d "{\"username\":\"patient_demo\",\"password\":\"password\",
       \"loginType\":\"PATIENT\",\"activeRole\":\"PATIENT\",
       \"captchaId\":\"$CAPTCHA_ID\",\"captcha\":\"$CAPTCHA_CODE\"}")
PATIENT_TOKEN=$(jq -r '.data.accessToken' <<<"$LOGIN")
[ "$PATIENT_TOKEN" != "null" ] || { echo "$LOGIN" >&2; exit 1; }
```

医生/管理员同理：`username=doctor_resp_demo`、`loginType=STAFF`、`activeRole=DOCTOR`（管理员用
`admin_demo`、`activeRole=ADMIN`）。

### 2.2 角色与数据范围

| 角色 | chat | confirm | 数据范围 |
| --- | --- | --- | --- |
| `PATIENT` | ✅ | ✅ | 只能使用本人 `patientId`；`targetPatientId` 与本人不一致直接 403 |
| `DOCTOR` / `NURSE` / `REGISTRATION_CLERK` | ✅ | ❌ | 只读对话；不落预问诊会话、不产生 `pendingAction` |
| `ADMIN` | ✅ | ✅ | 必须显式传 `targetPatientId` 才有写权限；confirm 时还必须是该待办的原发起管理员 |

- Header：`Authorization: Bearer <accessToken>`。
- 缺失/过期/签名错误：HTTP `401`，`code=AUTH_REQUIRED`。
- 角色不在上表：HTTP `403`，`code=FORBIDDEN`，消息形如 `role PHARMACY cannot access the AI triage agent`。

## 3. 两阶段 `pendingAction` 交互时序

T4-1 严格区分“只读导诊”和“受控写挂号”，模型永远不能直接写库：

```text
患者/管理员                          ai-service                          下游业务
    |  POST /triage/chat                  |                                   |
    |------------------------------------>| RAG + 真实 listDepartments/       |
    |                                     | listAvailableDoctorSchedules      |
    |                                     | （Spring AI Tool Calling）        |
    |<------------------------------------| reply + structuredData +          |
    |                                     | toolCalls[] + pendingAction?      |
    |                                     |                                   |
    |  POST /triage/confirm               |                                   |
    |  Idempotency-Key: <唯一值>           | 1) 校验 JWT/角色/owner             |
    |  pendingActionId + confirmationToken| 2) token 哈希比对（一次性）         |
    |------------------------------------>| 3) PENDING -> EXECUTING(60s 租约)  |
    |                                     | 4) createRegistration 工具 ------->| registration-service
    |                                     |    幂等键 agent:{id}:reg            | 真实创建挂号
    |                                     | 5) EXECUTING -> CONSUMED           |
    |<------------------------------------| stage=TRIAGE_CONFIRMED +           |
    |                                     | registrationId/registrationNo      |
```

关键规则：

1. `chat` 只有在 `PATIENT` 或带 `targetPatientId` 的 `ADMIN` 下才会写预问诊会话并有机会签发
   `CREATE_REGISTRATION` 待办；其他角色即使模型返回了 `selectedScheduleId` 也不会产生待办。
   待办的触发条件是“请求带 `selectedScheduleId`，或模型/号源推荐中解析出可用的 `selectedScheduleId`”。
2. 待办签发时服务端生成随机 `pendingActionId`（UUID）和 32 字节 `confirmationToken`；数据库只存
   `sha256(tokenSalt + token)`，`payload` 同时保存规范化 JSON 与 `payloadSha256`。
3. 待办有效期 **15 分钟**（`AiPendingActionService.CONFIRMATION_TTL`）；执行租约 **60 秒**。
4. `confirm` 必须同时带 `Idempotency-Key`（1–128 字符）。待办的一次性 token 才是防重放的核心；
   同一 key 重复提交不会创建第二条挂号，而是因待办已 `CONSUMED` 返回 `409 STATE_CONFLICT`。
5. `createRegistration` 工具的入参被**刻意忽略**，挂号使用的 `scheduleId`、`patientId`、医生信息全部来自服务端
   已验签的 payload 快照，客户端无法在确认阶段替换就诊人或号源。
6. 失败时待办被标记 `FAILED` 并记录失败原因；同一 token 不能重试，需要重新 `chat` 生成新待办。

## 4. 请求字段

### 4.1 `POST /api/ai/agent/triage/chat`

| 字段 | 类型 | 必填 | 约束 | 说明 |
| --- | --- | --- | --- | --- |
| `sessionId` | `Long` | 否 | — | 预问诊会话 ID；已存在时必须属于当前患者，否则下游拒绝 |
| `targetPatientId` | `Long` | 否 | `> 0` | 仅 `ADMIN` 生效；`PATIENT` 传其他患者 ID 会 403 |
| `message` | `String` | 是 | `@NotBlank`，`≤ 2000` | 本轮患者主诉/追问原文 |
| `chiefComplaint` | `String` | 否 | `≤ 255` | 主诉；缺省时服务端截取 `message` 前 255 字符写入预问诊会话 |
| `symptomDescription` | `String` | 否 | `≤ 4000` | 症状描述；缺省时取 `message` |
| `medicalHistory` | `String` | 否 | `≤ 4000` | 既往史 |
| `visitPurpose` | `String` | 否 | `≤ 255` | 就诊目的 |
| `departmentId` | `Long` | 否 | `> 0` | 指定科室；会驱动 `listAvailableDoctorSchedules` 工具 |
| `selectedScheduleId` | `Long` | 否 | `> 0` | 患者已选号源；传值后会签发 `CREATE_REGISTRATION` 待办 |

示例：

```json
{
  "sessionId": 1024,
  "message": "最近三天活动后胸闷气短，想确认应该挂哪个科室。",
  "chiefComplaint": "活动后胸闷气短 3 天",
  "symptomDescription": "活动后加重，休息后缓解，无发热。",
  "medicalHistory": "高血压 5 年，规律服药。",
  "visitPurpose": "初次就诊",
  "departmentId": 2,
  "selectedScheduleId": 88
}
```

### 4.2 `POST /api/ai/agent/triage/confirm`

| 字段 | 类型 | 必填 | 约束 | 说明 |
| --- | --- | --- | --- | --- |
| `pendingActionId` | `String` | 是 | `@NotBlank`，`≤ 64` | `chat` 返回的待办 ID |
| `confirmationToken` | `String` | 是 | `@NotBlank`，`≤ 128` | 一次性确认令牌，失焦/丢失后只能重新发起对话 |

Header：

| Header | 必填 | 约束 |
| --- | --- | --- |
| `Authorization` | 是 | `Bearer <JWT>` |
| `Idempotency-Key` | 是 | 非空白，`≤ 128`；建议 `agent-triage-<业务流水/时间戳>` |
| `X-Trace-Id` | 否 | 任意字符串，透传到下游 |

## 5. 响应字段

`data` 为 `AiAgentResponse`：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `recordId` | `Long` | `ai_interaction_record.id`，AI 交互审计记录 ID（非挂号 ID） |
| `scenario` | `String` | 固定 `TRIAGE_AGENT` |
| `stage` | `String` | `TRIAGE_CHAT` 或 `TRIAGE_CONFIRMED` |
| `reply` | `String` | 面向患者的自然语言回复 |
| `structuredData` | `Map<String,Object>` | 机器可读结果，字段见 5.1/5.2 |
| `pendingAction` | `Object\|null` | 两阶段待办视图，字段见 5.3 |
| `toolCalls` | `ToolCallTrace[]` | 本轮所有 Tool Calling 审计，永不为 `null` |
| `ragHits` | `Array` | RAG 命中的知识片段；confirm 阶段为空数组 |
| `mode` | `String` | `SPRING_AI`（真实模型）或 `DEGRADED`（确定性降级） |

`ToolCallTrace`：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `toolName` | `String` | 工具名 |
| `argumentsSummary` | `String` | PII 脱敏后的入参摘要，最长 512 字符 |
| `resultSummary` | `String` | PII 脱敏后的结果摘要，最长 512 字符 |
| `success` | `boolean` | 工具是否成功 |
| `durationMs` | `long` | 工具执行耗时 |

### 5.1 `TRIAGE_CHAT` 的 `structuredData`

| 字段 | 说明 |
| --- | --- |
| `extractedInfo` | 主诉/症状/既往史/就诊目的/科室等抽取结果 |
| `followUpQuestions` | 追问列表（模型未给出时服务端按缺失信息生成） |
| `recommendedDepartments` | `[{departmentId, departmentName, reason?, triageKeywords?}]` |
| `availableSchedules` | 真实号源：`scheduleId/doctorProfileId/staffId/doctorName/departmentId/departmentName/scheduleDate/timeSlot/remainingQuota/registrationFee/status` |
| `ragHit` / `ragHits` | 是否命中知识库及命中片段 |
| `degraded` | 是否降级 |
| `toolWarnings` | 可选，工具不可用时的告警 |
| `preConsultationSessionId` / `preConsultationSessionNo` / `preConsultationStatus` / `conversationSummary` | 患者角色落预问诊会话后的真实返回值 |
| `pendingActionId` / `pendingActionType` / `pendingActionExpiresAt` / `pendingActionPayloadSummary` | 有人工待办时出现；`pendingActionType=CREATE_REGISTRATION` |

### 5.2 `TRIAGE_CONFIRMED` 的 `structuredData`

| 字段 | 说明 |
| --- | --- |
| `pendingActionId` | 本次消费的待办 ID |
| `actionType` | `CREATE_REGISTRATION` |
| `scheduleId` | 服务端快照中的号源 ID |
| `preConsultationSessionId` | 可选，关联的预问诊会话 |
| `registrationId` | **真实挂号 ID**（下游 `registration-service`） |
| `registrationNo` | 真实挂号单号 |
| `status` | 挂号状态，例如 `WAITING_PAYMENT`/`WAITING` |
| `registrationFee` | 挂号费 |
| `chargeBillId` | 可选，计费单 ID |

### 5.3 `pendingAction` 视图

| 字段 | 说明 |
| --- | --- |
| `pendingActionId` | 待办 UUID |
| `confirmationToken` | 一次性明文 token，仅返回给发起者；服务端只存加盐哈希 |
| `actionType` | `CREATE_REGISTRATION` |
| `expiresAt` | 过期时间（ISO-8601，签发后 15 分钟） |
| `payloadSummary` | 例如 `CREATE_REGISTRATION scheduleId=88 department=心血管内科 doctor=... date=... timeSlot=... fee=... sessionId=...` |

## 6. Tool Calling 工具 Schema 与行为

| 工具 | 输入 Schema | 触发时机 | 行为/脱敏 |
| --- | --- | --- | --- |
| `listDepartments` | `{"type":"object","properties":{}}` | 模型选择或服务端兜底 | 调用 `catalog-service` 真实科室列表；记录 `count/departments` |
| `listAvailableDoctorSchedules` | `{"type":"object","properties":{"departmentId":{"type":"integer","description":"科室ID"},"doctorProfileId":{"type":"integer","description":"医生档案ID"},"startDate":{"type":"string","description":"开始日期 yyyy-MM-dd"},"endDate":{"type":"string","description":"结束日期 yyyy-MM-dd"}}}` | 模型选择，或在已知科室后兜底 | 调用真实排班查询；记录 `count/departmentId/schedules` |
| `createRegistration` | `{"type":"object","properties":{}}` | **仅 confirm 阶段**；模型未调用时服务端强制调用一次 | 入参忽略；使用验签 payload 的 `scheduleId/preConsultationSessionId` 调 `registration-service`，幂等键 `agent:{pendingActionId}:reg` |

- 所有工具均由 `AgentToolFactory` 包装为 `AuditingToolCallback`，因此 `toolCalls[]` 一定包含真实耗时、成功标记与
  脱敏摘要；模型“说调用了”但没有真实 trace 不会被接受。
- DEGRADED 模式下，编排器按固定计划真实调用同一批工具，写操作仍真实发生；差异仅在自然语言推理，
  `data.mode=DEGRADED`、`structuredData.degraded=true`，报告/演示必须注明。

## 7. PII 脱敏与数据最小化

- `AuditingToolCallback` 对工具入参/结果摘要做两层脱敏：
  - JSON key 命中姓名（`name/fullName/patientName/doctorName/姓名/患者姓名...`）、手机号
    （`phone/mobile/手机号...`）、证件号（`idCard/idNumber/身份证...`）时按 key 掩码；
  - 非 JSON 文本按正则掩码 11 位手机号、18/15 位身份证号；摘要硬截断 512 字符（末尾 `...`）。
- 模型输入不包含 `patientId`、患者姓名、手机号、证件号；T4-1 只发送对话文本、主诉/症状/既往史/科室/号源意向。
- `confirmationToken` 只出现在响应体，绝不写入日志/审计记录；日志只打印 `pendingActionId` 与业务单号。
- 异常信息截断 240 字符后才落库/返回，避免把下游堆栈或连接串带出。
- `structuredData` 中的号源包含医生姓名，这是前端选择医生所必需的业务字段；接口文档/截图对外展示时建议使用演示数据。

## 8. 错误码表

| HTTP | `code` | 触发场景（真实代码位置） |
| --- | --- | --- |
| 400 | `VALIDATION_FAILED` | `message` 为空/超长；`targetPatientId` 非正；`Idempotency-Key` 缺失或超过 128；请求体 JSON 非法 |
| 400 | `CAPTCHA_INVALID` | 获取 token 时验证码缺失/错误/过期（`/api/auth/login`，非 Agent 端点） |
| 401 | `AUTH_REQUIRED` | 未带/无效/过期 JWT；`CurrentUserInfo` 为空 |
| 403 | `FORBIDDEN` | 角色不在 chat/confirm 白名单；患者替他人导诊；待办不属于当前患者/账号；`confirmationToken` 哈希不匹配；待办 payload 签名不匹配 |
| 404 | `NOT_FOUND` | `pendingActionId` 不存在；下游号源/挂号资源不存在 |
| 409 | `STATE_CONFLICT` | 待办已 `CONSUMED/FAILED/EXPIRED`；过期；正在执行且租约未到期；并发 claim 冲突；payload 缺少 `scheduleId`；下游挂号状态冲突 |
| 503 | `DOWNSTREAM_UNAVAILABLE` | `registration-service`/`catalog-service`/模型不可用且降级也无法完成；`createRegistration` 未返回挂号 |
| 500 | `INTERNAL_ERROR` | 未预期异常（工具未注册、序列化失败等） |

> `IDEMPOTENCY_REPLAY (409)` 可能由下游计费/挂号服务在相同 `Idempotency-Key` 但请求体不同时抛出；
> T4-1 自身以一次性 `confirmationToken` 为准。

## 9. 可直接运行的 curl 示例

以下示例假设已按第 2 节取得 `PATIENT_TOKEN`，并已启动完整栈（MySQL/Redis/网关/各服务）。

```bash
BASE_URL=http://127.0.0.1:8080
PATIENT_TOKEN="<粘贴 patient_demo 的 accessToken>"
TS=$(date +%s)
AUTH=(-H "Authorization: Bearer $PATIENT_TOKEN" -H 'Content-Type: application/json')
```

### 9.1 第一轮导诊（读取科室/排班）

```bash
curl -s -X POST "$BASE_URL/api/ai/agent/triage/chat" "${AUTH[@]}" \
  -H "X-Trace-Id: doc-triage-${TS}" \
  -d "{\"message\":\"doc_${TS} 最近三天活动后胸闷气短，想确认挂哪个科室\",
       \"chiefComplaint\":\"doc_${TS} 活动后胸闷气短\",
       \"symptomDescription\":\"活动后加重，休息后缓解，无发热\"}" \
  | tee /tmp/triage-chat-1.json | jq '{code,stage:.data.stage,mode:.data.mode,tools:[.data.toolCalls[].toolName],schedules:.data.structuredData.availableSchedules}'
```

### 9.2 第二轮选择号源（产生待办）

```bash
SESSION_ID=$(jq -r '.data.structuredData.preConsultationSessionId // empty' /tmp/triage-chat-1.json)
SCHEDULE_ID=$(jq -r '[.data.structuredData.availableSchedules[]? | select((.remainingQuota // 0)>0)][0].scheduleId
  // .data.structuredData.availableSchedules[0].scheduleId // empty' /tmp/triage-chat-1.json)
DEPARTMENT_ID=$(jq -r --argjson sid "${SCHEDULE_ID:-0}" \
  '[.data.structuredData.availableSchedules[]? | select(.scheduleId==$sid)][0].departmentId // empty' /tmp/triage-chat-1.json)
[ -n "$SCHEDULE_ID" ] || { echo "无可用号源，请先执行 catalog 种子数据" >&2; exit 1; }

curl -s -X POST "$BASE_URL/api/ai/agent/triage/chat" "${AUTH[@]}" \
  -d "{\"sessionId\":${SESSION_ID:-null},\"message\":\"doc_${TS} 我选这个号源\",
       \"chiefComplaint\":\"doc_${TS} 活动后胸闷气短\",\"departmentId\":${DEPARTMENT_ID:-null},
       \"selectedScheduleId\":$SCHEDULE_ID}" \
  | tee /tmp/triage-chat-2.json \
  | jq '{code,stage:.data.stage,pendingAction:.data.pendingAction,tools:[.data.toolCalls[]|{toolName,success}]}'
```

### 9.3 确认挂号（真实写入）

```bash
PENDING_ID=$(jq -r '.data.pendingAction.pendingActionId' /tmp/triage-chat-2.json)
CONFIRM_TOKEN=$(jq -r '.data.pendingAction.confirmationToken' /tmp/triage-chat-2.json)
[ -n "$PENDING_ID" ] && [ "$PENDING_ID" != "null" ] \
  || { echo "未生成待办，检查号源是否有效" >&2; exit 1; }

curl -s -X POST "$BASE_URL/api/ai/agent/triage/confirm" "${AUTH[@]}" \
  -H "Idempotency-Key: agent-triage-${TS}" \
  -d "{\"pendingActionId\":\"$PENDING_ID\",\"confirmationToken\":\"$CONFIRM_TOKEN\"}" \
  | tee /tmp/triage-confirm.json \
  | jq '{code,stage:.data.stage,registrationId:.data.structuredData.registrationId,
         registrationNo:.data.structuredData.registrationNo,tools:[.data.toolCalls[]|{toolName,success}]}'
```

### 9.4 清理本次测试挂号

```bash
REGISTRATION_ID=$(jq -r '.data.structuredData.registrationId' /tmp/triage-confirm.json)
curl -s -X POST "$BASE_URL/api/registrations/${REGISTRATION_ID}/cancel" "${AUTH[@]}" \
  -H "Idempotency-Key: agent-smoke-cancel-${TS}" \
  -d "{\"reason\":\"doc smoke cleanup ${TS}\"}" \
  | jq '{code,status:.data.status}'
```

## 10. 失败示例（真实返回）

```bash
curl -s -X POST "$BASE_URL/api/ai/agent/triage/chat" "${AUTH[@]}" -d '{"message":""}' | jq .
```

```json
{
  "code": "VALIDATION_FAILED",
  "message": "message: 不能为空",
  "data": null,
  "traceId": "…",
  "timestamp": "…",
  "error": null
}
```

重复使用同一 `pendingActionId + confirmationToken` 再调 confirm：

```json
{
  "code": "STATE_CONFLICT",
  "message": "pending action already consumed",
  "data": null
}
```

## 11. Knife4j / OpenAPI

1. 在启动环境设置 `OPENAPI_ENABLED=true`（`docker-compose.yml` 已把该变量注入全部后端服务；
   也可在 `.env`/shell 中导出后 `docker compose up -d`）。
2. 重启 `api-gateway` 与 `ai-service`。
3. 聚合入口：`http://127.0.0.1:8080/doc.html`（Knife4j 文档首页，选择“AI 服务”）。
4. 直连 AI 服务：`http://127.0.0.1:8112/doc.html`；OpenAPI JSON：
   `http://127.0.0.1:8112/v3/api-docs`。
5. `/api/internal/**` 通过 `springdoc.paths-to-exclude` 排除，不会出现在公开文档中。
6. 网关对 `/doc.html`、`/swagger-ui/**`、`/v3/api-docs/**` 放行；Agent 端点仍要求 JWT。

## 12. 代码对照速查

| 契约点 | 代码 |
| --- | --- |
| 路径/方法 | `AiAgentController#triageChat`、`#triageConfirm` |
| 两阶段实现 | `TriageAgentService#chat`、`#confirm` |
| 请求 DTO | `TriageChatRequest`、`TriageConfirmRequest` |
| 统一响应 | `AiAgentResponse`、`ToolCallTrace` |
| 待办 TTL/租约 | `AiPendingActionService.CONFIRMATION_TTL/EXECUTION_LEASE` |
| 工具 Schema | `TriageAgentService.SCHEDULE_INPUT_SCHEMA`、`AgentToolFactory.EMPTY_OBJECT_SCHEMA` |
| PII 脱敏 | `AuditingToolCallback#summarize/sanitize` |
| 错误码 | `common-lib-core` `ErrorCode` + `GlobalExceptionHandler` |
