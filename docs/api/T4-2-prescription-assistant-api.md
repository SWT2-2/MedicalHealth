# T4-2 AI 处方助手 API 接口文档

> 对齐代码：`AiAgentController.java`、`agent/PrescriptionAgentService.java`、
> `dto/PrescriptionAssistRequest.java`、`dto/PrescriptionConfirmRequest.java`、`dto/PrescriptionItemRequest.java`、
> `agent/AiAgentResponse.java`、`tool/ToolCallTrace.java`、`application/AiPendingActionService.java`。
> 中医药 RAG 融合另对齐：`controller/TcmRagController.java`、`client/RagSidecarClient.java`、
> `application/PrescriptionReviewEnricher.java`、`application/AiApplicationService.java`、
> `dto/RagMonographResponse.java`、`dto/RagSidecarStatusResponse.java` 与 `ai-rag-sidecar/`（`GET /health`、
> `POST /v1/rag/*`，端口 `8121`）。
> 下游写入使用 `prescription-service` 的内部接口 `/api/internal/prescription/ai-save-draft|ai-save-review|ai-confirm`，
> 这些内部接口不暴露给浏览器，只允许 `ai-service` 的服务令牌调用。

## 1. 接口清单

| # | 方法 | 路径 | 鉴权角色 | 幂等要求 | 作用 |
| --- | --- | --- | --- | --- | --- |
| 1 | `POST` | `/api/ai/agent/prescription/assist` | `DOCTOR`（本人接诊）/ `ADMIN`（指定接诊医生） | 无 | Phase A：读取真实就诊临床资料、检索药品、复核 DDI/过敏，生成处方草案与 `SAVE_PRESCRIPTION` 待办 |
| 2 | `POST` | `/api/ai/agent/prescription/confirm` | `DOCTOR` / `ADMIN`（且为待办发起者） | 必须 `Idempotency-Key` | Phase B：消费待办，Tool Calling 执行 `ai-save-draft → ai-save-review → ai-confirm`；高风险时生成 `CONFIRM_PRESCRIPTION_OVERRIDE` 续接待办 |
| 3 | `GET` | `/api/ai/rag/medicines/{medicineId}/monograph` | `DOCTOR` / `PHARMACY` / `PHARMACIST` / `ADMIN` / `ROOT` | 无 | 只读药典专论：按角色返回差异化《中国药典》章节；非映射中药饮片 404，侧车不可用 200 `available=false` |
| 4 | `GET` | `/api/ai/rag/status` | `ADMIN` / `ROOT` | 无 | 中医药药典 RAG 侧车状态：`enabled`/`status`/`retrievalMode`/`corpusVersion`/`herbCount`/`sectionCount`/`bgeLoaded` |

- 网关：`http://127.0.0.1:8080`；直连：`http://127.0.0.1:8112`。
- 响应统一 `Result` 包装（`code/message/data/traceId/timestamp/error`）。

## 2. 认证与角色/归属边界

- `Authorization: Bearer <accessToken>`，医生账号示例：`doctor_resp_demo / password`。
- 只允许 `DOCTOR` 和 `ADMIN`；其他角色返回 `403 FORBIDDEN`，消息如
  `role PATIENT cannot access the AI prescription assistant`。
- **不接受任何 `patientId` 字段**：患者、接诊医生、科室全部由真实 `visitCaseId` 反查
  `outpatient-service`，防止客户端或模型把处方指向其他患者。
- `DOCTOR`：JWT 的 `staffId` 必须等于 `visitCase.doctorStaffId`，否则 403
  `doctor can only use the AI prescription assistant for their own visit case`。
- `ADMIN`：`targetDoctorStaffId` 必填且必须等于该就诊的实际接诊医生，否则 400/403。

获取 token 的验证码流程见 [T4-1 文档第 2 节](T4-1-ai-triage-api.md#2-认证jwt与角色边界)；
医生登录时 `loginType=STAFF`、`activeRole=DOCTOR`、`username=doctor_resp_demo`。

### 2.1 `Idempotency-Key` 与一次性 `confirmationToken`

- `assist` 不需要幂等键：每次调用都是新一轮受审计的只读分析，真实写操作只发生在 `confirm`。
- `confirm` 必须带 `Idempotency-Key`：非空白、`≤ 128` 字符，建议 `agent-rx-<visitCaseId>-<时间戳>`。
  该 key 进入服务端工具执行上下文用于审计；真正写下游使用服务端派生键
  `agent:{pendingActionId}:rx:draft|review|confirm`，客户端不能覆盖。
- `confirmationToken` 才是防重放的核心：一次性、绑定发起医生/待办/服务端签名 payload，服务端只保存加盐哈希。
  同一个 token 第二次提交返回 `409 STATE_CONFLICT`；token 错误返回 `403 FORBIDDEN`。
- 待办 15 分钟过期、执行租约 60 秒；过期/已消费/并发执行冲突均为 `409`。

## 3. 两阶段 `pendingAction` 时序

```text
医生                                ai-service                          prescription-service
 | POST /prescription/assist              |                                     |
 |--------------------------------------->| getVisitClinicalBundle (真实门诊)    |
 |                                        | searchMedicines (真实药品目录)      |
 |                                        | checkDrugInteractions (DDI/过敏)    |
 |<---------------------------------------| reply + draftItems + riskLevel      |
 |                                        | + SAVE_PRESCRIPTION 待办(15min)     |
 | POST /prescription/confirm             |                                     |
 | Idempotency-Key + pendingActionId      | 1) owner/role/token/actionType 校验  |
 | + confirmationToken (+ items/override) | 2) PENDING -> EXECUTING (60s 租约)  |
 |--------------------------------------->| 3) 重算 DDI/过敏（绝不沿用旧风险）    |
 |                                        | 4) ai-save-draft ----------------->| DRAFT
 |                                        | 5) ai-save-review ---------------->| CONFIRMED + AI 审核记录
 |                                        | 6) ai-confirm -------------------->| CONFIRMED
 |                                        | 7) EXECUTING -> CONSUMED            |
 |<---------------------------------------| PRESCRIPTION_CONFIRMED              |
 |                                        | + prescriptionId/prescriptionNo     |
```

关键规则：

1. Phase A 只有生成至少一条**真实目录药品**草案时才签发 `SAVE_PRESCRIPTION` 待办；否则返回
   `structuredData.draftUnavailableReason=NO_CATALOG_MEDICINE_MATCHED`，绝不编造处方行。
2. Phase B 如果客户端带 `items`，服务端用其替换快照行并重新执行确定性 DDI/过敏规则；不带则使用服务端
   签名快照。`itemsChanged` 表示两者是否不同。
3. 风险等级取“规则引擎最高风险”与“模型自报风险”的较大者；**DEGRADED 模式强制至少 `HIGH`**，
   此时未带 `manualOverrideReason` 不会直接确认，而是返回
   `PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE`（但仍真实保存了 DRAFT + AI 审核记录）并签发
   `CONFIRM_PRESCRIPTION_OVERRIDE` 续接待办。
4. 续接待办确认时 `manualOverrideReason` 必须 ≥ 4 个字符；否则在消费 token 之前返回 400，token 不会被烧掉。
5. `ai-save-draft` / `ai-save-review` / `ai-confirm` 的幂等键分别由服务端派生：
   `agent:{pendingActionId}:rx:draft|review|confirm`，客户端不能覆盖。
6. 待办 TTL 15 分钟，执行租约 60 秒；重放/过期/失败一律 409，需重新 assist。

## 4. 请求字段

### 4.1 `POST /api/ai/agent/prescription/assist`

| 字段 | 类型 | 必填 | 约束 | 说明 |
| --- | --- | --- | --- | --- |
| `visitCaseId` | `Long` | 是 | `@NotNull @Positive`，`> 0` | 真实就诊病例 ID；患者/医生/科室由此反查 |
| `targetDoctorStaffId` | `Long` | `ADMIN` 必填 | `@Positive` | 接诊医生 staffId；`DOCTOR` 传了也会被忽略并锁定本人 |
| `doctorIntent` | `String` | 否 | `≤ 2000` | 医生本轮意图，同时作为药品检索兜底关键词 |
| `templateId` | `Long` | 否 | `@Positive` | 处方模板 ID；服务端校验真实模板 |

示例：

```json
{
  "visitCaseId": 123,
  "doctorIntent": "结合胸闷待查，复核心血管常用药与相互作用",
  "templateId": 7
}
```

### 4.2 `POST /api/ai/agent/prescription/confirm`

| 字段 | 类型 | 必填 | 约束 | 说明 |
| --- | --- | --- | --- | --- |
| `pendingActionId` | `String` | 是 | `@NotBlank`，`≤ 64` | Phase A 返回的待办 |
| `confirmationToken` | `String` | 是 | `@NotBlank`，`≤ 128` | 一次性 token |
| `manualOverrideReason` | `String` | 高风险最终确认/续接时必填 | `≤ 500`；`trim().length() ≥ 4` | 医生书面复核理由；风险为 HIGH/CRITICAL/UNKNOWN 时必须提供 |
| `items` | `PrescriptionItemRequest[]` | 否 | 每项见下表 | 医生调整后的最终处方行；不传则沿用快照 |

`PrescriptionItemRequest`：

| 字段 | 类型 | 必填 | 约束 |
| --- | --- | --- | --- |
| `drugId` | `Long` | 否 | `@Positive`；必须是 Phase A 目录返回的真实药品 |
| `drugName` | `String` | 是 | `@NotBlank ≤ 200` |
| `dosage` | `String` | 否 | `≤ 100` |
| `usageMethod` | `String` | 否 | `≤ 100` |
| `frequency` | `String` | 否 | `≤ 100` |
| `durationDays` | `Integer` | 否 | `@Positive @Max(365)` |
| `quantity` | `Integer` | 是 | `@NotNull @Positive @Max(10000)` |
| `remarks` | `String` | 否 | `≤ 500` |

> 价格永远由 `prescription-service` 用目录价覆盖，客户端/模型传入的价格字段会被忽略（DTO 中也没有该字段）。

Header：

| Header | 必填 | 约束 |
| --- | --- | --- |
| `Authorization` | 是 | `Bearer <DOCTOR/ADMIN JWT>` |
| `Idempotency-Key` | 是 | 非空白，`≤ 128`；建议 `agent-rx-<visitCaseId/时间戳>` |
| `X-Trace-Id` | 否 | 透传到下游与工具审计 |

## 5. 响应字段

| 字段 | 说明 |
| --- | --- |
| `recordId` | AI 交互审计记录 ID |
| `scenario` | 固定 `PRESCRIPTION_ASSISTANT` |
| `stage` | `PRESCRIPTION_ASSIST` / `PRESCRIPTION_CONFIRMED` / `PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE` |
| `reply` | 面向医生的自然语言说明；高风险时明确提示需书面复核 |
| `structuredData` | 见 5.1 / 5.2 / 5.3 |
| `pendingAction` | Phase A 与高风险续接时返回；字段同 T4-1（`actionType` 为 `SAVE_PRESCRIPTION` 或 `CONFIRM_PRESCRIPTION_OVERRIDE`） |
| `toolCalls` | 所有工具审计轨迹 |
| `ragHits` | Phase A 的 RAG 命中；confirm 为空 |
| `mode` | `SPRING_AI` / `DEGRADED` |

### 5.1 Phase A `PRESCRIPTION_ASSIST` 的 `structuredData`

| 字段 | 说明 |
| --- | --- |
| `visitCaseId` | 真实就诊 ID |
| `patientName` / `departmentName` | 业务需要的最小患者/科室信息（来自就诊病例） |
| `diagnosisSummary` | 诊断摘要 |
| `diagnosisSuggestions` | 诊断建议数组 |
| `recommendedMedicines` | 真实目录药品：`drugId/medicineCode/genericName/tradeName/specification/dosageForm/unit/price` |
| `draftItems` | 草案行：`drugId/drugName/dosage/usageMethod/frequency/durationDays/quantity/remarks` |
| `drugSafetyFindings` | 全部 DDI/过敏发现：`ruleCode/ruleType/riskLevel/warningMessage/clinicalAdvice/matchedMedicineCodes/matchedGenericNames` |
| `ddiFindings` / `allergyFindings` | 按 `ruleType=ALLERGY` 过滤后的子集 |
| `riskLevel` | `LOW/MEDIUM/HIGH/CRITICAL/UNKNOWN` |
| `highRisk` | 是否 `HIGH/CRITICAL/UNKNOWN`（`null/空白`按高风险处理） |
| `degraded` | 是否降级；降级强制至少 HIGH |
| `medicationSuggestions` / `interactionWarnings` | 用药建议与相互作用提示 |
| `allergyHistory` / `pastMedicalHistory` | 就诊临床资料中的过敏史/既往史（可选） |
| `ragHit` / `toolWarnings` | RAG 命中与工具告警 |
| `draftUnavailableReason` | 仅在无目录药品匹配时出现 |
| `pendingActionId/pendingActionType/pendingActionExpiresAt/pendingActionPayloadSummary` | 存在待办时出现 |

### 5.2 `PRESCRIPTION_CONFIRMED` 的 `structuredData`

| 字段 | 说明 |
| --- | --- |
| `pendingActionId` / `actionType` | 已消费待办 |
| `visitCaseId` / `patientId` / `doctorStaffId` | 服务端快照中的真实归属 |
| `prescriptionId` | **真实处方 ID** |
| `prescriptionNo` | 处方单号 |
| `status` | 处方状态（如 `CONFIRMED`） |
| `confirmedAiReviewId` | 绑定的 AI 审核记录 ID |
| `totalAmount` | 目录价汇总 |
| `chargeBillId` | 计费单 ID（若已生成） |
| `prescriptionVersion` | 乐观锁版本 |
| `riskLevel` | 最终重算风险 |
| `itemsChanged` | 是否使用医生调整行 |
| `manualOverrideReason` | 医生书面理由（若提供） |
| `itemCount` / `items` | 最终行数与明细 |
| `saved` | 固定 `true` |

### 5.3 `PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE` 的 `structuredData`

| 字段 | 说明 |
| --- | --- |
| `code` / `status` | 固定 `DRAFT_REQUIRES_OVERRIDE` |
| `pendingActionId` / `actionType` | 原待办 ID；`actionType=SAVE_PRESCRIPTION`。注意响应顶层 `data.pendingAction` 是续接待办（`CONFIRM_PRESCRIPTION_OVERRIDE`），两者不要混用 |
| `prescriptionId` / `prescriptionNo` / `prescriptionVersion` | 已真实保存的 DRAFT |
| `aiReviewRecordId` | AI 审核记录 ID |
| `riskLevel` / `degraded` / `itemsChanged` / `itemCount` / `items` | 风险与最终行 |
| `followUpPendingActionId` | 续接待办 ID |
| `overrideReasonRequired` | 固定 `true` |
| `saved` | 固定 `false`（指未完成最终确认，但 DRAFT 已落库） |
| `pendingActionType/pendingActionExpiresAt` | 续接 `CONFIRM_PRESCRIPTION_OVERRIDE` 信息 |

### 5.4 Phase A 中医药 RAG 字段（仅中药相关处方出现）

当医生意图命中中医/中药关键词、选用饮片模板（`TPL-TCM-COUGH` / `TPL-TCM-HEAT`，模板 ID `3101` / `3102`）或药单/候选药品含中药饮片（`dosage_form='中药饮片'`、`MED-TCM-*` 或映射表中命中的 `drugId`）时，`assist` 会额外调用 `ai-rag-sidecar`；**纯西药处方直接跳过侧车，以下字段不会出现（零污染）**。

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `externalCitations` | `string[]` | 去重后的药典 `citationId`（语料 `chunk_id`，如 `section-0048-008`），来自配伍证据与药典检索命中；与 `ragHits` 的数字 `chunkId` 相互隔离 |
| `itemReasons` | `object[]` | 逐条草案行的依据：`drugId`/`drugName`/`herbName`/`variant`/`reason`/`citationIds`；`reason` 为药典原文片段，检索不可用时为人工核对提示 |
| `compatibilityEvidences` | `object[]` | 饮片两两配伍证据：`herbA`/`herbB`/`severity`/`citationId`/`source`/`section`/`page`/`snippet` |

- 配伍证据的 `severity` 会并入 `riskLevel`（`CRITICAL > UNKNOWN > HIGH > MEDIUM > LOW`），只抬高不降低既有规则/模型风险。
- 侧车被禁用、不可达或超时：`externalCitations` 为空数组、`itemReasons` 仍逐行返回（`reason` 提示人工核对）、`compatibilityEvidences` 为空数组；不会 500，也不会阻断 assist。
- 这些字段只出现在 Phase A；`confirm` 响应不携带中医药字段。

## 6. Tool Calling 工具 Schema 与 PII

| 工具 | 输入 Schema | 阶段 | 行为 |
| --- | --- | --- | --- |
| `getVisitClinicalBundle` | `{"type":"object","properties":{}}` | A | 读取真实门诊病历/诊断/医嘱/过敏史/既往史/检查检验结果；不可用则 503，因为安全复核不能无依据 |
| `searchMedicines` | `{"type":"object","properties":{"keyword":{"type":"string","description":"药品通用名/商品名/编码关键词"},"dosageForm":{"type":"string","description":"剂型，可选"},"limit":{"type":"integer","description":"返回条数上限"}}}` | A | 真实药品目录检索，默认 5 条、上限 20 |
| `checkDrugInteractions` | `{"type":"object","properties":{"medicineCodes":{"type":"array","items":{"type":"string"},"description":"本次草案药品编码"},"genericNames":{"type":"array","items":{"type":"string"},"description":"本次草案药品通用名"}}}` | A | 使用 DDI/过敏规则库复核；无参时用草案默认药品 |
| `ai-save-draft` | `{"type":"object","properties":{}}` | B | 保存 DRAFT；行/价格由服务端快照与目录决定 |
| `ai-save-review` | `{"type":"object","properties":{}}` | B | 保存 AI 审核记录并绑定处方 |
| `ai-confirm` | `{"type":"object","properties":{}}` | B | 最终确认处方；高风险必须有书面理由 |

- 全部工具由 `AuditingToolCallback` 记录 `toolName/argumentsSummary/resultSummary/success/durationMs`；
  入参/结果摘要按姓名、手机号、身份证 key/正则脱敏并截断 512 字符。
- 模型输入 `assistModelInput` **不包含** `patientId`、患者姓名、医生 ID；模型必须通过工具获取临床事实。
- 同步到 `prescription-service` 的 `actor` 为内部服务令牌 + actor envelope，患者/医生归属由服务端快照固定。

## 7. 错误码表

| HTTP | `code` | 触发场景 |
| --- | --- | --- |
| 400 | `VALIDATION_FAILED` | `visitCaseId` 缺失/非正；`ADMIN` 未传 `targetDoctorStaffId`；`items[].drugName` 空、`quantity` 缺失/非正；`manualOverrideReason` 不足 4 字；`Idempotency-Key` 缺失/超 128；药典专论 `role` 非 `DOCTOR`/`PHARMACIST` |
| 401 | `AUTH_REQUIRED` | JWT 缺失/过期/无效 |
| 403 | `FORBIDDEN` | 非 `DOCTOR/ADMIN`；医生操作他人病例；`ADMIN` 指定的医生与病例不符；待办不属于当前账号/角色/医生；`confirmationToken` 不匹配；payload 签名不匹配；药典专论角色不在 `DOCTOR/PHARMACY/PHARMACIST/ADMIN/ROOT`；药典状态角色非 `ADMIN/ROOT` |
| 404 | `NOT_FOUND` | `visitCaseId` 对应病例不存在；`pendingActionId` 不存在；药品/模板/审核资源不存在；药典专论 `medicineId` 非映射中药饮片 |
| 409 | `STATE_CONFLICT` | 待办已消费/失败/过期/正在执行；payload 与目标就诊不一致；下游处方状态冲突；就诊状态不允许开方；重复确认 |
| 503 | `DOWNSTREAM_UNAVAILABLE` | 门诊临床资料不可用（Phase A 强制依赖）；处方/药品/模型下游不可用；`ai-confirm` 未返回处方 |
| 500 | `INTERNAL_ERROR` | 工具未注册、序列化失败等内部异常 |

> Phase A 的临床资料是**硬依赖**：拿不到真实 bundle 返回 503，而不是生成没有依据的处方。
> Phase B 的高风险未提供理由不会报 400，而是返回可续接的 `PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE`（HTTP 200）。

## 8. 可直接运行的 curl 示例

```bash
BASE_URL=http://127.0.0.1:8080
DOCTOR_TOKEN="<doctor_resp_demo 的 accessToken>"
VISIT_CASE_ID="<医生名下真实 visitCaseId>"
TS=$(date +%s)
AUTH=(-H "Authorization: Bearer $DOCTOR_TOKEN" -H 'Content-Type: application/json')
```

### 8.1 Phase A：处方草案

```bash
curl -s -X POST "$BASE_URL/api/ai/agent/prescription/assist" "${AUTH[@]}" \
  -H "X-Trace-Id: doc-rx-${TS}" \
  -d "{\"visitCaseId\":${VISIT_CASE_ID},
       \"doctorIntent\":\"doc_${TS} 结合胸闷待查复核处方草案\"}" \
  | tee /tmp/rx-assist.json \
  | jq '{code,stage:.data.stage,mode:.data.mode,riskLevel:.data.structuredData.riskLevel,
         highRisk:.data.structuredData.highRisk,items:.data.structuredData.draftItems,
         pendingAction:.data.pendingAction,tools:[.data.toolCalls[]|{toolName,success}]}'
```

### 8.2 Phase B：确认（含高风险续接）

```bash
PENDING_ID=$(jq -r '.data.pendingAction.pendingActionId' /tmp/rx-assist.json)
CONFIRM_TOKEN=$(jq -r '.data.pendingAction.confirmationToken' /tmp/rx-assist.json)
ITEMS=$(jq -c '[.data.structuredData.draftItems[]? | {drugId:(.drugId // null),drugName,dosage,
  usageMethod,frequency,durationDays,quantity,remarks}]' /tmp/rx-assist.json)
HIGH_RISK=$(jq -r '.data.structuredData.highRisk // false' /tmp/rx-assist.json)
REASON="doc_${TS} 医生已阅读相互作用与过敏提示并人工复核"
[ -n "$PENDING_ID" ] && [ "$PENDING_ID" != "null" ] || { echo "无待办，检查目录药品" >&2; exit 1; }

if [ "$HIGH_RISK" = "true" ]; then
  BODY=$(jq -nc --arg id "$PENDING_ID" --arg t "$CONFIRM_TOKEN" --arg r "$REASON" --argjson items "$ITEMS" \
    '{pendingActionId:$id,confirmationToken:$t,manualOverrideReason:$r,items:$items}')
else
  BODY=$(jq -nc --arg id "$PENDING_ID" --arg t "$CONFIRM_TOKEN" --argjson items "$ITEMS" \
    '{pendingActionId:$id,confirmationToken:$t,items:$items}')
fi

curl -s -X POST "$BASE_URL/api/ai/agent/prescription/confirm" "${AUTH[@]}" \
  -H "Idempotency-Key: agent-rx-${TS}" -d "$BODY" \
  | tee /tmp/rx-confirm.json \
  | jq '{code,stage:.data.stage,prescriptionId:.data.structuredData.prescriptionId,
         prescriptionNo:.data.structuredData.prescriptionNo,pendingAction:.data.pendingAction,
         tools:[.data.toolCalls[]|{toolName,success}]}'
```

如果上一步 `stage=PRESCRIPTION_DRAFT_REQUIRES_OVERRIDE`，用续接待办再次确认：

```bash
PENDING_ID=$(jq -r '.data.pendingAction.pendingActionId' /tmp/rx-confirm.json)
CONFIRM_TOKEN=$(jq -r '.data.pendingAction.confirmationToken' /tmp/rx-confirm.json)
[ -n "$PENDING_ID" ] && [ "$PENDING_ID" != "null" ] \
  || { echo "续接待办缺失" >&2; exit 1; }

curl -s -X POST "$BASE_URL/api/ai/agent/prescription/confirm" "${AUTH[@]}" \
  -H "Idempotency-Key: agent-rx-override-${TS}" \
  -d "{\"pendingActionId\":\"$PENDING_ID\",\"confirmationToken\":\"$CONFIRM_TOKEN\",
       \"manualOverrideReason\":\"$REASON\"}" \
  | jq '{code,stage:.data.stage,prescriptionId:.data.structuredData.prescriptionId,
         prescriptionNo:.data.structuredData.prescriptionNo,riskLevel:.data.structuredData.riskLevel}'
```

### 8.3 清理本次测试处方（未支付、已确认）

```bash
PRESCRIPTION_ID=$(jq -r '.data.structuredData.prescriptionId' /tmp/rx-confirm.json)
curl -s -X POST "$BASE_URL/api/prescriptions/${PRESCRIPTION_ID}/withdraw" "${AUTH[@]}" \
  -H "Idempotency-Key: doc-rx-withdraw-${TS}" \
  -d "{\"reason\":\"doc smoke cleanup ${TS}\"}" \
  | jq '{code,status:.data.status}'
```

> 已支付处方不能走该接口，必须走退费流程；测试请使用未支付病例。

### 8.4 药典专论与 RAG 侧车状态

```bash
# 医生视角：默认「注意」「用法与用量」
curl -s "$BASE_URL/api/ai/rag/medicines/1101/monograph" "${AUTH[@]}" \
  | jq '{code,available:.data.available,herb:.data.herbName,sections:.data.requestedSections,
         mode:.data.retrievalMode,items:[.data.items[]|{section,citationId}]}'

# 药师视角：默认「贮藏」「性状」「鉴别」，也可显式指定章节
curl -s "$BASE_URL/api/ai/rag/medicines/1101/monograph?role=PHARMACIST" "${AUTH[@]}" \
  | jq '{role:.data.role,sections:.data.requestedSections}'

# 管理员查看侧车状态（613 味饮片 / 7408 章节）
curl -s "$BASE_URL/api/ai/rag/status" -H "Authorization: Bearer $ADMIN_TOKEN" \
  | jq '{enabled:.data.enabled,status:.data.status,mode:.data.retrievalMode,
         herbs:.data.herbCount,sections:.data.sectionCount,bge:.data.bgeLoaded}'
```

> 侧车默认关闭（`RAG_SIDECAR_ENABLED=false`）。未启用时 `status=DISABLED`，专论返回
> `available=false` 而非报错；启用需 `--profile sidecar` 启动 `ai-rag-sidecar:8121`。

## 9. 失败示例

`ADMIN` 未传 `targetDoctorStaffId`：

```json
{"code":"VALIDATION_FAILED","message":"targetDoctorStaffId is required for ADMIN actors","data":null}
```

患者 token 调用 assist（真实返回）：

```json
{"code":"FORBIDDEN","message":"role PATIENT cannot access the AI prescription assistant","data":null}
```

重复使用已消费待办：

```json
{"code":"STATE_CONFLICT","message":"pending action already finalized: CONSUMED","data":null}
```

## 10. Knife4j / OpenAPI

同 T4-1：设置 `OPENAPI_ENABLED=true` 后重启，访问网关 `http://127.0.0.1:8080/doc.html`，
或直连 `http://127.0.0.1:8112/doc.html` / `/v3/api-docs`。选择“AI 服务”即可看到
`AiAgentController` 下的两组 T4-2 端点；内部 `prescription-service` 端点不在公开文档中。

## 11. 中医药药典 RAG 融合（T4-2）

### 11.1 `GET /api/ai/rag/medicines/{medicineId}/monograph`

只读药典专论，供医生开方、AI 处方助手与药房药库的 `HerbMonographDrawer.vue` 抽屉使用（药品目录页展示“药典关联”标签，管理员 AI 工作台展示侧车状态卡片）。

- 角色：`DOCTOR`、`PHARMACY`、`PHARMACIST`、`ADMIN`、`ROOT`；其他角色返回
  `403 FORBIDDEN`，消息 `only DOCTOR/PHARMACIST/ADMIN/ROOT roles can read TCM pharmacopoeia monographs`。
- 查询参数：

| 参数 | 必填 | 说明 |
| --- | --- | --- |
| `role` | 否 | `DOCTOR` 或 `PHARMACIST`（其他值 400 `role must be DOCTOR or PHARMACIST`）；缺省按当前账号角色推断：`PHARMACIST`/`PHARMACY` → `PHARMACIST`，其余 → `DOCTOR` |
| `sections` | 否 | 可重复的药典章节名；缺省时医生为「注意」「用法与用量」，药师为「贮藏」「性状」「鉴别」 |

前端 `HerbMonographDrawer.vue` 会显式传 `sections`：临床审方预设为「注意」「用法与用量」「功能与主治」，药房养护预设为「贮藏」「性状」「鉴别」「注意」。

- 仅收录目录中已映射的 16 味中药饮片（`MED-TCM-001..016`，`medicineId` `1101..1116`）；其他 `medicineId`
  返回 `404 NOT_FOUND`，消息 `非中药饮片，未收录《中国药典》药典正文：{medicineId}`。
- 响应 `data`：

| 字段 | 说明 |
| --- | --- |
| `medicineId` / `medicineCode` / `genericName` / `tradeName` | 目录药品信息 |
| `herbName` / `variant` | 药典规范药名与炮制规格 |
| `specification` / `dosageForm` / `unit` | 规格、剂型、计价单位 |
| `role` / `requestedSections` | 实际生效的视图角色与章节列表 |
| `available` / `message` | 侧车可用性与不可用提示；不可用时仍为 200 |
| `retrievalMode` / `elapsedMs` | 侧车检索模式（`BM25_ONLY` / `HYBRID_RRF`）与耗时；不可用时为空 |
| `items` | 章节数组：`citationId`/`source`/`herbName`/`variant`/`part`/`section`/`page`/`snippet` |

- 侧车被禁用或不可达时返回 `available=false`、`message=中医药 RAG 侧车暂不可用，药典原文暂无法查询`、`items=[]`，
  不会让抽屉报 500。

### 11.2 `GET /api/ai/rag/status`

- 角色：仅 `ADMIN` / `ROOT`；其他角色 `403 FORBIDDEN`，消息
  `only ADMIN or ROOT roles can read the TCM RAG sidecar status`。
- 响应 `data`：

| 字段 | 说明 |
| --- | --- |
| `enabled` | `ai-service` 的 `RAG_SIDECAR_ENABLED` 开关值 |
| `status` | `DISABLED`（未启用）、`UP`（`/health` 可达）或 `DOWN`（启用但不可达） |
| `baseUrl` | 当前 `RAG_SIDECAR_URL` |
| `retrievalMode` | 侧车 `/health` 返回的 `BM25_ONLY` / `HYBRID_RRF`；未启用或不可达时为 `null` |
| `corpusVersion` | 语料版本，当前为 `中国药典 2025 年版一部` |
| `herbCount` / `sectionCount` | 当前语料为 `613` / `7408` |
| `bgeLoaded` | 本地 BGE 模型是否已加载（`HYBRID_RRF` 为 `true`） |
| `message` | `DISABLED` / `DOWN` 时的原因说明 |

### 11.3 统一普通处方审查（`PRESCRIPTION_REVIEW`）的确定性注入

普通处方审方链路（`prescription-service` 的 `POST /api/prescriptions/{id}/ai-review` → `ai-service` 内部场景
`PRESCRIPTION_REVIEW`）在 `AiApplicationService.doInvoke()` 持久化前，由 `PrescriptionReviewEnricher` 统一注入：

- 用真实 `InternalActorEnvelope` 向 `patient-service` 读取过敏史；无可信 actor 时跳过并置
  `allergyHistoryChecked=false`，不伪造角色，下游失败不阻断审方；
- 通过 `TcmCatalogMappingRegistry` 补全 `medicineCode`，再用 `DrugSafetyRuleService` 执行确定性 DDI/过敏规则，
  写入 `drugSafetyFindings` / `ddiFindings` / `allergyFindings`，并以 `deterministicRiskLevel` 记录规则最高风险；
- 仅当处方中存在映射中药饮片时才调用 `ai-rag-sidecar` 的 `compatibility-evidence`，写入
  `compatibilityEvidences` 与 `externalCitations`（失败降级为无证据）；
- 最终 `riskLevel` 取模型风险与规则/药典风险的较大者（`CRITICAL > UNKNOWN > HIGH > MEDIUM > LOW`）。

中医药十八反规则（`TCM-DDI-001` 川贝母+炮附片、`TCM-DDI-002` 法半夏+炮附片，均 `CRITICAL`）以 Java
`ai_drug_safety_rule` + `DrugSafetyRuleService` 为唯一真相源，`ai-rag-sidecar` 只提供原文出处。合并发生在
`resultJson` 持久化之前，因此返回响应与落库 `raw_result` 一致；`prescription_ai_review_record.raw_result`
已是 `LONGTEXT`（`V9_2_0__prescription_ai_review_raw_result_longtext.sql`）。

### 11.4 门诊初诊辅助（`DIAGNOSTIC_ASSIST`）的受限 `ragEvidences`

当 `scenario=DIAGNOSTIC_ASSIST` 且知识库 RAG 命中时，`AiApplicationService.doInvoke()` 在响应
`structuredData` 中写入 `ragEvidences`：

- 最多 **3 条**（`DIAGNOSTIC_RAG_EVIDENCE_LIMIT = 3`）；
- 每条仅含 `chunkId`、`documentTitle`、`content`，`content` 由服务端截断到 **≤ 600 字符**
  （`DIAGNOSTIC_RAG_EVIDENCE_CONTENT_LIMIT = 600`），避免撑破 `ai_suggestion_draft.content_json` 的 `TEXT` 容量；
- 前端 `DoctorRecord.vue` 从已有 `latestAiResult.ragEvidences` 展开“参考临床依据”。

### 11.5 测试基线（中医药 RAG 融合）

`ai-service` 148 tests（含 `TcmRagControllerTest`、`RagSidecarClientTest`、`PrescriptionAgentRagTest`、
`PrescriptionReviewEnricherTest`）、`ai-rag-sidecar` 42 pytest、`prescription-service` 34 tests；
`scripts/e2e-business-verify.mjs` 的 29 项 0-Mock 校验覆盖药典专论、十八反统一审查与 T4-2 中医药引证。

## 12. 代码对照速查

| 契约点 | 代码 |
| --- | --- |
| 路径 | `AiAgentController#prescriptionAssist/Confirm` |
| 两阶段 | `PrescriptionAgentService#assist/confirm/saveDraftAndConfirm/confirmOverride` |
| 请求 DTO | `PrescriptionAssistRequest`、`PrescriptionConfirmRequest`、`PrescriptionItemRequest` |
| 风险合并 | `resolveRisk`（规则最高风险 ∪ 模型风险；DEGRADED 强制 HIGH） |
| 工具名 | `GET_VISIT_CLINICAL_BUNDLE/SEARCH_MEDICINES/CHECK_DRUG_INTERACTIONS/SAVE_DRAFT/SAVE_REVIEW/CONFIRM` |
| 幂等派生键 | `agent:{pendingActionId}:rx:draft|review|confirm` |
| 下游内部写入 | `AiPrescriptionClient` → `/api/internal/prescription/ai-*` |
| 药典专论 / 状态 | `TcmRagController#monograph/status` |
| 中医药 RAG 客户端 | `RagSidecarClient`（Resilience4j `ragSidecar`，`RAG_SIDECAR_ENABLED` / `RAG_SIDECAR_URL`） |
| 普通审方注入 | `PrescriptionReviewEnricher#enrich`（由 `AiApplicationService#doInvoke` 调用） |
| 中医药字段 | `PrescriptionAgentService#enrichTcmPharmacopoeia` → `externalCitations`/`itemReasons`/`compatibilityEvidences` |
| 药典侧车 | `ai-rag-sidecar/`（`app/main.py` 五个只读端点，端口 `8121`，`profiles: ["sidecar"]`） |
| 确定性 CDSS & 24h 排程 | `PrescriptionCdssController`、`PrescriptionCdssApplicationService`、`PrescriptionCdssCatalog`、`PrescriptionCdssEngine`、`ChronopharmacologyScheduleService`、`PatientServiceClient` |

## 13. 实时合理用药 CDSS 引擎与时间药理学 24h 自动排程

为补充大模型审方之外的 **0 LLM Token 确定性安全校验与患者择时用药指导**，`prescription-service` 新增两个独立只读/无副作用接口（零 DB 迁移，不改动既有 `PrescriptionController`/`PrescriptionApplicationService` 构造器）：

1. **`POST /api/prescriptions/cdss/preview`**（限 `DOCTOR` / `ADMIN`；`PATIENT` / `PHARMACY` 返回 `403`）
   - 入参：`visitCaseId`（可选，提供时经 `outpatient-service` 校验医生归属并经 `patient-service` 内部摘要读取可信 `gender`/`birthDate`/`allergyHistory`，严禁前端上传伪造人群字段）、`diagnosisSummary`、`items`（1–50 条）。
   - 输出：`PrescriptionCdssResponse`（`advisoryOnly: true`、`catalogVersion: "CDSS-T42-CATALOG-V1"`、`ruleVersion: "CDSS-T42-RULES-2026.12"`），含：
     - **四态模型**：逐维与逐药输出 `PASS / WARN / FAIL / UNASSESSABLE`，`UNASSESSABLE` 维度雷达分为 `null`（绝不默认给 100 分），并在 `limitations` 显式披露未采集妊娠/哺乳/体重/肝肾功能或缺失剂量项；
     - **5 维校验**：西药 DDI（对齐 `DS-DDI-001..010` 及 `CAT-DDI-001..005`）、中药十八反（显式炮制映射表，防“复方甘草片”误报）、同类重复用药、西药/中药双轨日剂量（`1袋(3g)+每日一剂分二次温服` 日剂量按 `3g/日` 不翻倍）、过敏史三态解析（`ALLERGY_RECORDED`/`EXPLICITLY_DENIED`/`NOT_RECORDED`）与参考日年龄分段；
     - **固定坐标安全关系图**（`layout: "none"`）与 **24h 择时服药排程**（`06:00–23:30` 自动错峰 `≥120` 分钟，当日无法满足时返回 `scheduleStatus: "UNRESOLVED"` 而绝不静默折返 `00:xx`）。
2. **`GET /api/prescriptions/{prescriptionId}/cdss`**（允许 `ADMIN`、开方本人 `DOCTOR`、`PHARMACY` 只读审方及所属本人 `PATIENT`）
   - 年龄严格锚定至处方创建日期（或就诊日期），历史处方永不随查看日期漂移；
   - 当调用方为 `PATIENT` 时，返回物理字段隔离的 `PatientCdssTimelineResponse`（仅含 24h 时间轴、按需说明、纯文本服药时间表与免责声明，物理上不含诊断、备注、雷达分、关系图与医生内部告警）。
