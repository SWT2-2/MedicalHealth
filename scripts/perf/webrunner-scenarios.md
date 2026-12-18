# T10 性能测试 · WebRunner 导入配置清单

> 配套脚本：`scripts/perf/swt3-load-test.js`（k6）。本文件用于 T10 指定的 **WebRunner** 工具逐项录入，
> 两者请求体、Header、并发梯度与断言口径保持一致。WebRunner 仅支持 x86 环境，试用包与操作视频见
> T10 任务资料：<http://113.57.95.23:8088/share/FW1kUvy1>、<http://113.57.95.23:8088/share/GH4lsb2g>。

## 1. 前置条件

| 项 | 要求 | 证据 |
| --- | --- | --- |
| 网关 | `http://127.0.0.1:8080` 可访问，`GET /actuator/health` 返回 200 | 健康检查截图 |
| 患者账号 | `patient_demo / password`（PATIENT） | `POST /api/auth/login` 返回 `data.accessToken` |
| 医生账号 | `doctor_resp_demo / password`（DOCTOR） | 同上，`data.activeRole=DOCTOR` |
| 就诊病例 | 医生名下真实 `visitCaseId`（`GET /api/outpatient/doctor/visit-overviews` 取 `data[0].visitCaseId`） | 响应截图 |
| AI 模式 | `DEGRADED`（未配置 `DEEPSEEK_API_KEY`）或 `SPRING_AI`（配置真实 Key） | `/api/ai/...` 响应 `data.mode` |
| Redis | `REDIS_ENABLED=true`，目录热读生效 | 科室/排班请求 P95 明显低于 MySQL 冷查 |

登录接口受图形验证码保护，**不要在压测脚本里硬编码验证码**。获取 token 的推荐做法：

```bash
# 1) 取验证码（人工识别 imageDataUri 中的 4 位字符）
curl -s http://127.0.0.1:8080/api/auth/captcha | jq .
# 2) 用验证码换 token（captchaId/captcha 填上一步的值）
curl -s -X POST http://127.0.0.1:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"patient_demo","password":"password","loginType":"PATIENT",
       "activeRole":"PATIENT","captchaId":"<captchaId>","captcha":"<CODE>"}'
# 3) 医生账号同理，loginType=STAFF、activeRole=DOCTOR、username=doctor_resp_demo
```

成功登录只在压测准备阶段做 1 次；负载阶段复用 `accessToken`，用 `GET /api/auth/me` 持续验证 JWT 鉴权链路。
WebRunner 的登录采样器可单独跑 1 次“登录（成功）”，其余并发组使用已注入的 Token。

## 2. 全局 Header 与参数化

| Header | 值 | 适用 |
| --- | --- | --- |
| `Authorization` | `Bearer ${PATIENT_TOKEN}` / `Bearer ${DOCTOR_TOKEN}` | 全部业务请求 |
| `Content-Type` | `application/json` | POST 请求 |
| `Accept` | `application/json` | 全部请求 |
| `X-Trace-Id` | `webrunner-${__VU}-${__ITER}-${__TIME}` | 全部请求，便于网关/服务日志串联 |
| `Idempotency-Key` | `webrunner-confirm-${__VU}-${__ITER}` | 仅确认类接口；本压测不压确认接口 |

参数化建议（WebRunner 变量/CSV）：

| 变量 | 示例 | 说明 |
| --- | --- | --- |
| `PATIENT_TOKEN` | 单值 | 由登录响应提取，线程组共享 |
| `DOCTOR_TOKEN` | 单值 | 同上 |
| `VISIT_CASE_ID` | `123` | 真实就诊病例，线程组共享只读 |
| `SMOKE_TS` | `${__TIME}` / CSV 预生成 | 动态消息前缀，避免相同 payload 命中缓存 |
| `MESSAGE` | `perf_${SMOKE_TS} 活动后胸闷，想确认挂哪个科室。` | T4-1 请求体 |
| `DEPARTMENT_ID` | 从科室响应提取或固定 | T4-1 可选字段 |

> WebRunner 若不支持 `${__TIME}`，用 CSV 预生成 500 行 `smoke_<epoch>_<seq>` 作为 `MESSAGE_PREFIX`，
> 或在脚本前置步骤里生成唯一值写入变量。不要使用固定字符串作为测试数据。

## 3. 采样器清单

每个采样器均新增“响应断言”：HTTP 状态码 + 业务 `code` + 关键字段存在性。

| 编号 | 名称 | 方法 | 路径 | 请求体/参数 | 期望 |
| --- | --- | --- | --- | --- | --- |
| WR-01 | 认证登录（成功，仅 1 次） | POST | `/api/auth/login` | 账号/密码/验证码 | 200，`code=SUCCESS`，`data.accessToken` 非空 |
| WR-02 | JWT 鉴权 | GET | `/api/auth/me` | Header 带患者 Token | 200，`code=SUCCESS`，`data.activeRole=PATIENT` |
| WR-03 | 登录防护（拒绝路径） | POST | `/api/auth/login` | `captchaId=invalid-captcha-id`、`captcha=0000` | 400，`code=CAPTCHA_INVALID` |
| WR-04 | 科室热读（Redis） | GET | `/api/catalog/departments` | — | 200，`code=SUCCESS`，`data` 非空 |
| WR-05 | 排班热读（Redis） | GET | `/api/catalog/schedules/available` | 可选 `departmentId` | 200，`code=SUCCESS` |
| WR-06 | T4-1 导诊对话 | POST | `/api/ai/agent/triage/chat` | `{"message":"${MESSAGE}","chiefComplaint":"perf_${SMOKE_TS} 活动后胸闷","departmentId":${DEPARTMENT_ID}}` | 200，`data.scenario=TRIAGE_AGENT`，`data.stage=TRIAGE_CHAT`，`data.toolCalls` 数组 |
| WR-07 | T4-2 处方助手 | POST | `/api/ai/agent/prescription/assist` | `{"visitCaseId":${VISIT_CASE_ID},"doctorIntent":"perf_${SMOKE_TS} 处方草案压测"}` | 200，`data.scenario=PRESCRIPTION_ASSISTANT`，`data.stage=PRESCRIPTION_ASSIST`，`data.toolCalls` 数组 |
| WR-08 | T4-3 病例助手 | POST | `/api/ai/agent/medical-record/assist` | `{"visitCaseId":${VISIT_CASE_ID},"clinicalRuleCode":"OUTPATIENT_FIRST_VISIT"}` | 200，`data.scenario=MEDICAL_RECORD_ASSISTANT`，`data.stage=MEDICAL_RECORD_ASSIST`，`data.toolCalls` 数组 |

断言补充：

- `data.mode` 必须等于本次压测声明的 `AI_MODE`（`DEGRADED` 或 `SPRING_AI`），否则计为错误率。
- `data.toolCalls` 至少包含一个 `success=true` 的调用；T4-1 应包含 `listDepartments`，T4-2 至少包含
  `getVisitClinicalBundle`/`searchMedicines`/`checkDrugInteractions`，T4-3 至少包含
  `resolveClinicalRule`/`getVisitClinicalBundle`/`getVisitPrescriptions`/`previewArchiveReadiness`。
- 确认接口（`*/confirm`）不进入并发组：每个 `confirmationToken` 一次性消费，压测会产生大量 409，属于错误口径污染。
  确认链路由 `scripts/smoke-swt3-agents.sh` 做单链路真实写入验证。

## 4. 并发梯度

| 阶段 | 目标并发 | 爬坡 | 保持 | 说明 |
| --- | ---: | --- | --- | --- |
| 1 | 10 | 30 s | 2 min | 基线，确认断言与数据准备正确 |
| 2 | 30 | 30 s | 2 min | 观察 Redis 热读命中与 AI 降级时延 |
| 3 | 50 | 30 s | 2 min | 观察下游连接池、网关线程 |
| 4 | 100 | 30 s | 3 min | 峰值，记录 P95/P99 与错误率 |

- 若 WebRunner 只支持“线程数 + 持续时间”，按上表分别建 4 个线程组或 4 次执行，保持请求比例一致。
- 建议请求比例（每轮）：`WR-02` 1 次 → `WR-04` 1 次 → `WR-05` 1 次 → `WR-06` 1 次 → `WR-07` 1 次 → `WR-08` 1 次；
  `WR-03` 每 10 轮 1 次。不要给 AI 接口设置固定 sleep 以外的等待，否则 TPS 不可比。
- 每阶段至少稳定运行 2 分钟后采样；切换阶段前清空上一阶段聚合结果。

## 5. 结果采集与截图位

按 T10 报告要求，以下位置必须截图（命名建议 `T10-perf-<序号>-<内容>.png`）：

| 截图位 | 内容 | 采集时机 |
| --- | --- | --- |
| S1 | WebRunner 场景/线程组配置（URL、Header、梯度） | 执行前 |
| S2 | 10 并发稳定期 TPS/响应时间曲线 | 阶段 1 末 |
| S3 | 30 并发稳定期 TPS/响应时间曲线 | 阶段 2 末 |
| S4 | 50 并发稳定期 TPS/响应时间曲线 | 阶段 3 末 |
| S5 | 100 并发峰值 TPS/P50/P95/P99/错误率汇总 | 阶段 4 末 |
| S6 | 网关/ai-service CPU、内存、GC 或容器监控 | 峰值期间 |
| S7 | MySQL/Redis 连接数与慢查询（可选） | 峰值期间 |
| S8 | `data.mode=DEGRADED` 或 `SPRING_AI` 的响应片段 | 任一次请求响应 |

汇总表模板（写入 T10 报告“性能测试”章节）：

| 场景 | 并发 | TPS | P50(ms) | P95(ms) | P99(ms) | 错误率 | 门限 | 结论 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | --- | --- |
| 认证鉴权 `/api/auth/me` | 10/30/50/100 | 待填 | 待填 | 待填 | 待填 | 待填 | P95≤300ms，错误率<1% | 待填 |
| 科室热读 | 10/30/50/100 | 待填 | 待填 | 待填 | 待填 | 待填 | P95≤200ms，错误率<2% | 待填 |
| 排班热读 | 10/30/50/100 | 待填 | 待填 | 待填 | 待填 | 待填 | P95≤300ms，错误率<2% | 待填 |
| T4-1 导诊对话 | 10/30/50/100 | 待填 | 待填 | 待填 | 待填 | 待填 | P95≤5s，错误率<5% | 待填 |
| T4-2 处方助手 | 10/30/50/100 | 待填 | 待填 | 待填 | 待填 | 待填 | P95≤6s，错误率<5% | 待填 |
| T4-3 病例助手 | 10/30/50/100 | 待填 | 待填 | 待填 | 待填 | 待填 | P95≤6s，错误率<5% | 待填 |

## 6. DEGRADED 与真实 API Key

**DEGRADED（默认、可离线复现）**

- 不配置 `DEEPSEEK_API_KEY`（或置空），重启 `ai-service`。`DeepSeekSpringAiModelAdapter` 保留 Bean，调用时失败，
  `DegradedAgentToolOrchestrator` 仍按确定性计划真实调用工具，响应 `data.mode="DEGRADED"`，`structuredData.degraded=true`。
- 适用于课堂/答辩网络不稳定场景：T4-1/T4-2/T4-3 的 Tool Calling 和真实业务写入仍然发生，性能数据可复现。
- 报告中必须写明“本次为 DEGRADED 模式”，不能把降级时延当成大模型时延。

**SPRING_AI（真实 Key）**

- 在 `.env` 设置 `DEEPSEEK_API_KEY=<真实 Key>`、`DEEPSEEK_MODEL=deepseek-chat`，重启 `ai-service`。
- 先跑 10 并发 1 分钟确认 `data.mode="SPRING_AI"` 且无 429/余额错误，再进入 30/50/100。
- 记录 token 消耗与费用；如触发供应商限流，错误率单独标注为“外部依赖限流”，不计入系统缺陷。
- 不要把 API Key 写进 WebRunner 脚本、报告截图或源码压缩包；`.env` 已被打包脚本排除。

## 7. 与 k6 脚本的对应关系

| WebRunner 采样器 | k6 指标 |
| --- | --- |
| WR-01 | `auth_login_setup` |
| WR-02 | `auth_me` |
| WR-03 | `auth_login_guard` |
| WR-04 | `catalog_departments` |
| WR-05 | `catalog_schedules` |
| WR-06 | `triage_chat` |
| WR-07 | `prescription_assist` |
| WR-08 | `medical_record_assist` |

k6 运行命令：

```bash
BASE_URL=http://127.0.0.1:8080 AI_MODE=DEGRADED \
PATIENT_TOKEN="$PATIENT_TOKEN" DOCTOR_TOKEN="$DOCTOR_TOKEN" VISIT_CASE_ID=123 \
k6 run scripts/perf/swt3-load-test.js
```

k6 的 `handleSummary` 会按端点输出 TPS、P50/P95/P99、错误率，并写入 `deliverables/perf-k6-summary.md`
（目录不存在时 k6 会报写入失败，可先 `mkdir -p deliverables`；该文件不进入源码包）。