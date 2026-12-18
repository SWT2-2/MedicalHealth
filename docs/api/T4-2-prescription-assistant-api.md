# T4-2 AI 处方助手 API 接口文档

> 对齐代码：`AiAgentController.java`、`agent/PrescriptionAgentService.java`、
> `dto/PrescriptionAssistRequest.java`、`dto/PrescriptionConfirmRequest.java`、`dto/PrescriptionItemRequest.java`、
> `agent/AiAgentResponse.java`、`tool/ToolCallTrace.java`、`application/AiPendingActionService.java`。
> 下游写入使用 `prescription-service` 的内部接口 `/api/internal/prescription/ai-save-draft|ai-save-review|ai-confirm`，
> 这些内部接口不暴露给浏览器，只允许 `ai-service` 的服务令牌调用。

## 1. 接口清单

| # | 方法 | 路径 | 鉴权角色 | 幂等要求 | 作用 |
| --- | --- | --- | --- | --- | --- |
| 1 | `POST` | `/api/ai/agent/prescription/assist` | `DOCTOR`（本人接诊）/ `ADMIN`（指定接诊医生） | 无 | Phase A：读取真实就诊临床资料、检索药品、复核 DDI/过敏，生成处方草案与 `SAVE_PRESCRIPTION` 待办 |
| 2 | `POST` | `/api/ai/agent/prescription/confirm` | `DOCTOR` / `ADMIN`（且为待办发起者） | 必须 `Idempotency-Key` | Phase B：消费待办，Tool Calling 执行 `ai-save-draft → ai-save-review → ai-confirm`；高风险时生成 `CONFIRM_PRESCRIPTION_OVERRIDE` 续接待办 |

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
| 400 | `VALIDATION_FAILED` | `visitCaseId` 缺失/非正；`ADMIN` 未传 `targetDoctorStaffId`；`items[].drugName` 空、`quantity` 缺失/非正；`manualOverrideReason` 不足 4 字；`Idempotency-Key` 缺失/超 128 |
| 401 | `AUTH_REQUIRED` | JWT 缺失/过期/无效 |
| 403 | `FORBIDDEN` | 非 `DOCTOR/ADMIN`；医生操作他人病例；`ADMIN` 指定的医生与病例不符；待办不属于当前账号/角色/医生；`confirmationToken` 不匹配；payload 签名不匹配 |
| 404 | `NOT_FOUND` | `visitCaseId` 对应病例不存在；`pendingActionId` 不存在；药品/模板/审核资源不存在 |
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

## 11. 代码对照速查

| 契约点 | 代码 |
| --- | --- |
| 路径 | `AiAgentController#prescriptionAssist/Confirm` |
| 两阶段 | `PrescriptionAgentService#assist/confirm/saveDraftAndConfirm/confirmOverride` |
| 请求 DTO | `PrescriptionAssistRequest`、`PrescriptionConfirmRequest`、`PrescriptionItemRequest` |
| 风险合并 | `resolveRisk`（规则最高风险 ∪ 模型风险；DEGRADED 强制 HIGH） |
| 工具名 | `GET_VISIT_CLINICAL_BUNDLE/SEARCH_MEDICINES/CHECK_DRUG_INTERACTIONS/SAVE_DRAFT/SAVE_REVIEW/CONFIRM` |
| 幂等派生键 | `agent:{pendingActionId}:rx:draft|review|confirm` |
| 下游内部写入 | `AiPrescriptionClient` → `/api/internal/prescription/ai-*` |
