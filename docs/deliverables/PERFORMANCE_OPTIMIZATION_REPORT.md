# MedicalHealth CloudClinic 性能优化与压测报告

> 交付物 2/5 · 代码基线：`e65708e` · 压测脚本：`scripts/perf/swt3-load-test.js`、`scripts/perf/webrunner-scenarios.md`
>
> 本报告区分三类内容：**仓库已落地代码/配置**、**可复现的压测方法**、**仍需实测填充的基线数据**。未实际执行的压测不写数值结论。

## 1. 性能测试方法

### 1.1 工具与脚本

| 工具 | 位置 | 用途 |
| :--- | :--- | :--- |
| k6 | `scripts/perf/swt3-load-test.js` | 混合场景并发压测，输出 TPS、P50/P95/P99、错误率与 `deliverables/perf-k6-summary.md` |
| WebRunner 导入清单 | `scripts/perf/webrunner-scenarios.md` | 与 k6 同口径的 8 个采样器、Header、参数化、并发梯度与截图位 |
| E2E 校验 | `scripts/e2e-business-verify.mjs`、`scripts/smoke-swt3-agents.sh` | 功能正确性回归；确认接口为一次性令牌，由 Smoke 覆盖，不纳入并发压测 |

### 1.2 k6 采样端点与断言

| 指标名 | 端点 | 期望 HTTP/业务码 | 说明 |
| :--- | :--- | :--- | :--- |
| `auth_me` | `GET /api/auth/me` | 200 / `SUCCESS` | 持续验证 JWT 鉴权与 Redis 账号版本快路径 |
| `auth_login_guard` | `POST /api/auth/login`（错误验证码） | 400 / `CAPTCHA_INVALID` | 登录安全防护拒绝路径 |
| `catalog_departments` | `GET /api/catalog/departments` | 200 / `SUCCESS` | 科室字典热读（Redis Cache-Aside） |
| `catalog_schedules` | `GET /api/catalog/schedules/available` | 200 / `SUCCESS` | 排班可用号源热读（MySQL 复合索引） |
| `triage_chat` | `POST /api/ai/agent/triage/chat` | 200 / `SUCCESS`，`scenario=TRIAGE_AGENT` | T4-1 导诊，动态时间戳消息 |
| `prescription_assist` | `POST /api/ai/agent/prescription/assist` | 200 / `SUCCESS`，`scenario=PRESCRIPTION_ASSISTANT` | T4-2 处方助手，需医生 Token 与真实 `VISIT_CASE_ID` |
| `medical_record_assist` | `POST /api/ai/agent/medical-record/assist` | 200 / `SUCCESS`，`scenario=MEDICAL_RECORD_ASSISTANT` | T4-3 病历助手 |
| `auth_login_setup` | `POST /api/auth/login`（成功） | 200 / `SUCCESS`，返回 `accessToken` | 仅在 `setup()` 执行一次；需人工获取验证码 |

- 环境变量：`BASE_URL`、`PATIENT_TOKEN`、`DOCTOR_TOKEN`、`VISIT_CASE_ID`、`AI_MODE`（`DEGRADED`/`SPRING_AI`）、`LOAD_PROFILE`（`standard`/`quick`/`stress`）、`VUS_GRADIENT`、`VUS`、`HOLD_SECONDS`、`RAMP_SECONDS`。
- 阈值（脚本 `thresholds`）：`auth_me` 错误率 <1%；科室/排班 <2%；T4-1/T4-2/T4-3 <5%。
- 并发梯度：默认 `10 → 30 → 50 → 100` VU，每档保持 120 秒；`quick` 档保持 30 秒；WebRunner 章节建议 100 并发阶段保持 3 分钟。
- 登录验证码是安全控制，脚本不在压测中硬编码验证码；需要人工获取 `captchaId`/验证码后单独跑一次成功登录。
- 确认接口（`*/confirm`）不进入并发组：每个 `confirmationToken` 一次性消费，压测会产生大量无效 409；两阶段确认链路由 `scripts/smoke-swt3-agents.sh` 验证。

### 1.3 结果采集口径

1. 每档并发至少稳定运行后采集 P50/P95/P99、TPS、错误率；
2. 同时采集网关/`ai-service` 的 CPU、内存、GC，MySQL 连接数与慢查询，Redis 连接数；
3. `AI_MODE=DEGRADED` 与 `SPRING_AI` 必须分开标记，不能把降级时延当作真实大模型时延；
4. 有外部限流（如 DeepSeek 429）时单独标注，不计入系统缺陷。

## 2. 已落地的性能优化

### 2.1 MySQL 索引与查询治理

各服务通过 Flyway 迁移维护复合索引，查询条件与索引列顺序对齐。代表性索引：

| 服务 / 表 | 索引 | 对应查询场景 | 迁移脚本示例 |
| :--- | :--- | :--- | :--- |
| `catalog-service` / `doctor_schedule` | `idx_doctor_schedule_available(department_id, schedule_date, status)` | 按科室与日期查询 `OPEN` 且有余量的排班 | `V1_0_0__catalog_schema.sql` |
| `catalog-service` / `doctor_schedule` | `idx_doctor_schedule_doctor_date(doctor_profile_id, schedule_date)` | 医生维度排班查询 | `V1_0_0__catalog_schema.sql` |
| `catalog-service` / `department` | `idx_department_status_sort(status, sort_order)` | 启停状态过滤 + 排序展示 | `V1_0_0__catalog_schema.sql` |
| `billing-service` / `charge_bill` | `idx_charge_bill_patient_status(patient_id, status)`、`idx_charge_bill_business_status(business_type, business_id, status)` | 患者费用列表、按业务来源查账单 | `V1_0_0__billing_schema.sql` |
| `medical-record-service` / `medical_record` | `idx_medical_record_patient(patient_id)`、`idx_medical_record_status(status)` | 患者病历列表与状态筛选 | `V1_0_0__medical_record_schema.sql` |
| `ai-service` / `ai_interaction_record` | `idx_ai_record_business(business_type, business_id)`、`idx_ai_record_scenario(scenario)` | AI 调用记录按业务/场景聚合 | `V1_0_0__ai_schema.sql` |
| 各服务 / `outbox_event` | `idx_outbox_event_status(status)`、`idx_outbox_event_next_retry_at(status, next_retry_at)` | Outbox 待派发与重试扫描 | 各服务 `V1_0_0` 初始迁移 |
| `auth-service` / `refresh_token` | `idx_refresh_token_account_revoked(account_id, revoked)` | 登出/切换角色吊销 Refresh Token | `V1_0_0__auth_schema.sql` |

分域独立 Schema（`his_auth`、`his_catalog`、`his_billing`、`his_ai` 等）避免跨域大事务和单库锁竞争；跨服务数据通过内部接口或 Outbox 事件同步，不直接跨库 join。

### 2.2 连接池、JPA 与线程池治理

- 14 个业务服务统一使用 Spring Boot 自动配置的 **HikariCP**，并关闭 `spring.jpa.open-in-view`（所有业务服务均为 `open-in-view: false`），避免请求结束后仍占用数据库连接。
- JPA 使用 `ddl-auto: validate`，表结构变更统一由 Flyway 迁移执行，运行期不做隐式 DDL。
- `api-gateway` 的 WebFlux HTTP Client 连接池配置：`max-idle-time: 5s`、`max-life-time: 30s`、`eviction-interval: 10s`，响应超时 1800 秒以适配 SSE 长连接。
- AI 流式/SSE 使用有界守护线程池（核心 4、最大 16），线程池饱和时返回明确业务错误，避免无界线程导致内存与 CPU 抖动。
- **容量提示**：仓库没有覆盖 HikariCP 默认池大小（默认每个数据源最大 10 连接）；按 14 个业务数据源粗算理论上限约 140，接近 MySQL 8 默认 `max_connections=151`。压测峰值时应结合 Grafana `hikaricp_connections_active` 观察，必要时通过 `SPRING_DATASOURCE_HIKARI_MAXIMUM_POOL_SIZE` 等环境变量下调每服务池大小或调整 MySQL 配置。

### 2.3 Redis 7 缓存优化

缓存状态由 `REDIS_ENABLED` 控制：`.env.example` 与 `backend-services/docker-compose.yml` 默认注入 `true`，服务 `application.yml` 在未配置时的代码缺省值为 `false`（本地直跑未接 Redis 时自动关闭缓存）。所有 Redis 读写均为 best-effort，失败打 WARN 并回源 MySQL，不阻塞主链路。Redis 容器配置 `--maxmemory 256mb --maxmemory-policy allkeys-lru`。

| 缓存内容 | 键（前缀） | TTL | 失效 / 回源 |
| :--- | :--- | :--- | :--- |
| 登录验证码 | `cloudclinic:auth:captcha:{captchaId}` | 300 秒 | 校验时 `GETDEL` 一次性消费；Redis 不可用回退数据库 |
| 账号认证快照 | `cloudclinic:auth:account-version:{accountId}` | 300 秒 + 0~30 秒随机抖动 | 登录/登出/角色切换/改权限后提交后失效；网关优先读 Redis，未命中回源 `auth-service` |
| 角色权限列表 | `cloudclinic:auth:role-perms:{roleCode}` | 900 秒 + 0~90 秒随机抖动 | 角色权限变更后失效 |
| 科室列表 | `cloudclinic:catalog:departments:{ALL/ENABLED/DISABLED}` | 1800 秒 + 0~180 秒随机抖动 | 科室新增/修改/停用后失效 |
| 药品详情 | `cloudclinic:catalog:medicine:{medicineId}` | 900 秒 + 0~90 秒随机抖动 | 药品修改后失效；空值写 60 秒 `__NULL__` 占位防穿透 |
| 诊疗项目详情 | `cloudclinic:catalog:medical-item:{itemId}` | 900 秒 + 0~90 秒随机抖动 | 项目修改后失效；空值 60 秒占位 |
| 登录失败计数 | `auth:login:fail:{username}` | 首次失败 / 达阈值时设置 5 分钟 | 登录成功删除；Redis 异常时放行 |

优化要点：

1. **TTL 随机抖动**：降低同一时刻批量过期造成的缓存雪崩风险；
2. **空值占位**：对不存在实体写短 TTL 占位，减少缓存穿透；
3. **提交后失效**：关键写操作通过 `AfterCommitExecutor` 在事务提交后清理缓存，避免脏读；
4. **版本快路径**：网关用 300ms 超时读取 Redis 账号快照，超时/异常自动回退 `auth-service` HTTP 校验；
5. **故障降级**：Redis 关闭或不可达时缓存层返回 miss/空操作，认证与目录查询回源 MySQL。

**关于排班与号源的说明**：当前代码中排班查询（`ScheduleApplicationService.findAvailableSchedules`）与号源预占/释放直接访问 MySQL，使用 `idx_doctor_schedule_available` 等复合索引和 `findWithLockById` 悲观行锁保证并发不超卖，**没有把排班/号源放进 Redis 缓存**。这是为一致性做的主动取舍；后续若压测确认排班读热点明显，可新增只读缓存并在预约/释放事务提交后按 `scheduleId` 精确失效，但必须避免缓存与行锁双写不一致。

### 2.4 Resilience4j 熔断与限流

配置位于 `backend-services/ai-service/src/main/resources/application.yml`：

| 实例 | 类型 | 滑窗/阈值 | 打开后等待 | 限流 |
| :--- | :--- | :--- | :--- | :--- |
| `deepseekAi` | DeepSeek 模型调用 | 10 次计数窗，最少 5 次，失败率 50% | 30 秒 | 30 次/分钟，等待 500ms |
| `langchainSidecar` | T4-1 导诊 LangGraph 侧车 | 10 次计数窗，最少 3 次，失败率 50% | 20 秒 | 20 次/分钟，等待 500ms |
| `langchainSidecarPrescription` | T4-2 处方 LangGraph 侧车 | 同上 | 20 秒 | 20 次/分钟，等待 500ms |
| `ragSidecar` | 中医药药典 RAG 侧车 | 同上 | 20 秒 | 20 次/分钟，等待 500ms |

- 熔断分组隔离：导诊侧车、处方侧车、药典 RAG 各有独立实例，任一外部依赖故障不会联动熔断其他能力。
- 降级：AI 调用失败/熔断时走确定性降级链路（`DEGRADED`），仍按工具计划读取真实业务数据；药典侧车不可用时返回 `available=false` 而非 500。
- `RequestNotPermitted` 与 `CancellationException` 从失败率统计中排除，避免用户取消或限流误伤健康提供方。

### 2.5 Prometheus + Grafana 可观测性

- 6 个业务服务（`auth-service:8101`、`catalog-service:8102`、`registration-service:8104`、`prescription-service:8108`、`medical-record-service:8111`、`ops-service:8114`）与 `ai-service:8112` 暴露 `/actuator/prometheus`，由 Prometheus 每 15 秒抓取。
- `/actuator/prometheus` 只在 Docker 内网可达；API 网关不路由 `/actuator/**`，宿主机不暴露该路径。
- Grafana 预置大盘 `CloudClinic AI Observability Overview`（`monitoring/grafana/dashboards/cloudclinic-overview.json`），包含 10 个面板：
  - HTTP QPS、P95、P99；
  - JVM Heap；
  - HikariCP 活跃/最大连接数；
  - Resilience4j 熔断状态、限流可用许可、熔断调用结果；
  - `cloudclinic_ai_calls_total` 按 `scenario/mode/status` 的调用量；
  - AI 降级率。
- `ai-service` 同时暴露 `/actuator/circuitbreakers`、`/actuator/ratelimiters`，并支持管理端 AI 运营驾驶舱展示实时状态。

## 3. 优化前后效果说明

### 3.1 结构性对比（已落地、可复核）

| 优化项 | 优化前 | 优化后 | 复核方式 |
| :--- | :--- | :--- | :--- |
| 科室/药品/诊疗项目热读 | 每次请求查询 MySQL | Redis Cache-Aside，TTL 900~1980 秒，空值占位，写后失效，Redis 故障回源 | 观察 `GET /api/catalog/departments` 响应时间与 Redis key；k6 `catalog_departments` |
| 鉴权版本校验 | 每次请求 HTTP 调 `auth-service` | 网关优先读 Redis 账号快照，未命中/失败回源；账号/权限变更后版本递增并清理缓存 | k6 `auth_me`；日志中的回源 WARN 计数 |
| 排班可用号源查询 | 条件过滤依赖全表/单列索引 | 复合索引 `(department_id, schedule_date, status)` + 医生日期索引；号源并发用行锁 | `EXPLAIN` + k6 `catalog_schedules` |
| 密码爆破防护 | 仅数据库失败计数 | Redis 失败计数 10 次/5 分钟 + 数据库 5 次锁定 | `LoginLockServiceTest` 等单元测试 |
| AI 下游故障 | 调用失败直接影响请求 | 4 组 Resilience4j 熔断/限流 + 确定性降级 + 有界 SSE 线程池 | `AiObservabilityAndResilienceIntegrationTest`、驾驶舱/异常检测 |
| 病历完整性校验 | 无接口 | O(8 字段) 本地 MD5 计算，无额外存储/网络调用 | 单测与前端按钮 |
| 检验趋势图 | 仅结果表格 | 前端本地解析结果文本并聚合时间序列，ECharts 渲染，无额外后端查询 | `labTrend.test.ts` 6 项 |

### 3.2 压测结果填写模板（不虚构数值）

仓库**未保存**一套统一的前后对比压测原始数据；下表用于现场复测后填写，禁止用推测数字替代：

| 场景 | 并发 | TPS | P50(ms) | P95(ms) | P99(ms) | 错误率 | 门限 | 结论 |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | :--- | :--- |
| 认证鉴权 `/api/auth/me` | 10/30/50/100 | 待实测 | 待实测 | 待实测 | 待实测 | 待实测 | P95≤300ms，错误率<1% | 待实测 |
| 科室热读 | 10/30/50/100 | 待实测 | 待实测 | 待实测 | 待实测 | 待实测 | P95≤200ms，错误率<2% | 待实测 |
| 排班热读 | 10/30/50/100 | 待实测 | 待实测 | 待实测 | 待实测 | 待实测 | P95≤300ms，错误率<2% | 待实测 |
| T4-1 导诊对话 | 10/30/50/100 | 待实测 | 待实测 | 待实测 | 待实测 | 待实测 | P95≤5s，错误率<5% | 待实测 |
| T4-2 处方助手 | 10/30/50/100 | 待实测 | 待实测 | 待实测 | 待实测 | 待实测 | P95≤6s，错误率<5% | 待实测 |
| T4-3 病历助手 | 10/30/50/100 | 待实测 | 待实测 | 待实测 | 待实测 | 待实测 | P95≤6s，错误率<5% | 待实测 |

### 3.3 已实测的环境与功能基线

以下为本次交付时实际执行结果，用于确认压测前置环境与功能回归正常（不是性能数值）：

```text
GET http://127.0.0.1:8120/health
{"status":"UP","engine":"langgraph","llmEnabled":true}

GET http://127.0.0.1:8121/health
{"status":"UP","retrievalMode":"BM25_ONLY","corpusVersion":"中国药典 2025 年版一部","herbCount":613,"sectionCount":7408,"bgeLoaded":false}

GET http://127.0.0.1:9090/api/v1/query?query=up
8 个目标全部为 1：6 个业务服务 + ai-service + prometheus

GET http://127.0.0.1:3000/api/health
{"database":"ok","version":"11.3.1"}

npm --prefix frontend test
Test Files 9 passed (9) / Tests 71 passed (71)
```

## 4. 压测执行步骤

```bash
# 0. 先启动完整演示栈（含 sidecar + monitoring）
LANGCHAIN_SIDECAR_ENABLED=true RAG_SIDECAR_ENABLED=true MCP_SERVER_ENABLED=true \
  docker compose --profile monitoring --profile sidecar up -d --build

# 1. 获取验证码并人工识别后登录，取得 PATIENT_TOKEN / DOCTOR_TOKEN
curl -s http://127.0.0.1:8080/api/auth/captcha
curl -s -X POST http://127.0.0.1:8080/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"username":"patient_demo","password":"password","loginType":"PATIENT",
       "activeRole":"PATIENT","captchaId":"<captchaId>","captcha":"<CODE>"}'

# 2. 取得医生名下真实 visitCaseId（GET /api/outpatient/doctor/visit-overviews）

# 3. 运行 k6（需本机安装 k6）
BASE_URL=http://127.0.0.1:8080 AI_MODE=DEGRADED \
  PATIENT_TOKEN="$PATIENT_TOKEN" DOCTOR_TOKEN="$DOCTOR_TOKEN" VISIT_CASE_ID=123 \
  k6 run scripts/perf/swt3-load-test.js

# 4. 或按 scripts/perf/webrunner-scenarios.md 在 WebRunner 中录入同一口径
```

`handleSummary` 会同时向标准输出与 `deliverables/perf-k6-summary.md` 输出汇总；若目录不存在需先创建。压测产生的动态业务数据应结合 Smoke/E2E 的清理流程处理，避免污染演示环境。

## 5. 调优与观测建议

1. **连接池**：压测时优先看 `hikaricp_connections_active` 与等待时间，避免 14 个业务数据源默认池上限逼近 MySQL `max_connections`。
2. **慢查询**：对 `schedule_date`、`charge_bill`、`ai_interaction_record` 等核心查询做 `EXPLAIN`，确保命中复合索引前导列。
3. **Redis 内存**：当前 256MB `allkeys-lru`，缓存均为小对象；如引入大文档/向量结果需重新评估容量与淘汰策略。
4. **AI 侧车**：`DEGRADED` 与 `SPRING_AI` 分开压测；侧车超时时间（导诊 1.5s/5s、药典 RAG 1s/2s、下游 3s/8s）是延迟上限的重要来源。
5. **可观测性**：将 P95/P99 与错误率结合 Grafana 面板定位，不以单次平均值作为优化结论。
