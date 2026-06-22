# docs/1_requirements.md 全流程补测记录

- createdAt: 2026-06-22
- sourceRequirement: `docs/1_requirements.md`
- gateway: `http://127.0.0.1:18080`
- frontend: `http://127.0.0.1:15173`
- result: `docs/1_requirements.md` 全部 18 类流程已完成顺序接口验收、服务健康检查、后端测试、前端构建、真实账号登录与真实浏览器来源 WebSocket 通知长连验证。

## docs/1_requirements.md 中的全部流程

1. 环境与工程初始化：Spring Boot 3、Vue 3、Element Plus、Axios、Router、Pinia、JWT、CORS、Swagger/Knife4j、MySQL。
2. 角色与权限：患者、门诊医生、检查/检验医生、药房人员、管理员、挂号收费员的登录、菜单、权限和角色边界。
3. 患者基础流程：注册/登录、个人资料、AI 预问诊、症状描述、智能分诊、推荐科室/医生。
4. 挂号候诊流程：选医生/排班、线上挂号、模拟支付、候诊队列、叫号、接诊、退号/取消兼容接口。
5. 门诊医生初诊流程：查看患者和预问诊摘要、初诊记录、诊断、AI 辅助诊断/建议、医生确认医嘱。
6. 检查/检验流程：检查或检验医嘱、缴费、医技任务创建、采样/接收、执行、AI 初步报告、影像 AI 分析、人工最终结果、结果回流。
7. 处置流程：处置医嘱、缴费、处置任务创建、接收、开始、执行记录、完成、执行记录更正、人工处理闭合。
8. 处方与模板流程：处方模板查询/使用、处方草稿、AI 处方审核、审核记录绑定、处方确认、兼容创建/检查/列表接口、未付撤回分支。
9. 支付收费流程：挂号/检查/检验/处置/处方模拟支付、费用查询、发票开具/重打、退款 approve/reject/manual-close、日结/调整/导出。
10. 药房流程：待发药队列、配药、发药、患者取药状态、退药申请、退药终态/冲突分支。
11. 病历与病案归档流程：AI 病历流式生成、草稿回填、医生保存正式病历、病历列表/详情兼容接口、病案检查与归档。
12. WebSocket/通知流程：通知生成、通知列表、补拉、已读、关键事件可见；前端通知中心需要展示连接/补偿状态。
13. AI 流式响应流程：AI scene invoke、stream session、chunk append、final chunk、SSE events、状态补拉。
14. Prompt/RAG/知识库流程：Prompt 模板、知识文档 CRUD/启停、chunks、Embedding job、向量索引启用/激活、RAG 查询。
15. AI 排班流程：排班建议生成、详情、冲突/部分应用分支。
16. 管理端基础数据流程：科室、员工、医生、排班、药品、检查/检验/处置项目、处方模板维护。
17. 运维治理流程：outbox/inbox/dead-letter 聚合、replay、skip。
18. 前后端联调与部署：后端微服务、API Gateway、前端、健康检查、构建测试和角色页面登录。

## 本轮补测前未单独点穿的项目

- 基础资料与目录 CRUD：`/api/catalog/departments`、`/api/catalog/staff`、`/api/catalog/staff/doctors`、`/api/catalog/schedules`、`/api/catalog/schedule-suggestions`、`/api/catalog/medicines`、`/api/catalog/medical-items`、`/api/catalog/prescription-templates`。
- 兼容接口：`/api/doctor/list`、`/api/doctor/detail`、`/api/registration/cancel`、`/api/prescription/list`、`/api/medical-record/list`、`/api/medical-record/detail`。
- 知识库与向量索引生命周期：知识文档、chunks、embedding job、vector index enable/activate。
- 分支型边界：排班建议应用冲突、退款三分支、药房退药终态、医技/处置重复或状态冲突、ops replay/skip。
- WebSocket 真实长连：已用真实前端 origin 建立 `/ws/notifications`，验证 PING/PONG 和内部通知发布后的实时推送接收。

## 修复记录

- 修复 `scripts/staged_acceptance.sh`：医技、处置、药房接口改用 `exam_doctor_demo`、`treatment_demo`、`pharmacy_demo` 对应岗位 token。
- 修复 `scripts/remaining_api_acceptance.sh`：临床补测、AI 重试、处方药房、退药接口改用对应岗位 token。
- 清理 `deliverables/acceptance/remaining_api_state.env` 中运行时 JWT/refresh token 字段，避免提交会话令牌。
- 修复 `frontend/src/stores/auth.ts`：`EXAM_DOCTOR`、`LAB_DOCTOR` 在后端只返回医技菜单/任务权限时，前端补全医技兼容权限与 `notifications:view`，避免检查/检验医生访问 `/notifications` 被路由守卫拦截。
- 修复 `backend-services/api-gateway/src/main/resources/application.yml`：通知 WebSocket 路由 URI 从带路径的 `ws://notification-service:8113/ws/notifications` 调整为服务根 `ws://notification-service:8113`，由 `Path=/ws/notifications` 谓词保留原始路径转发，避免网关拼接成错误下游路径。
- 同步修复 `backend-services/api-gateway/src/test/java/com/neusoft/cloudclinic/gateway/RouteConfigurationTest.java` 的路由断言。
- 未写入 `DEEPSEEK_API_KEY`、API key、密码或其他密钥。

## 顺序测试结果

| 顺序 | 范围 | 命令 | 结果 | 记录 |
|---:|---|---|---|---|
| 1 | 基础资料、兼容接口、AI 排班冲突、挂号队列 | `STAGE=foundation bash scripts/remaining_api_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 2 | 收费、发票、退款、日结、药房退药 | `bash scripts/billing_pharmacy_finance_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 3 | 医技与处置主闭环 | `STAGE=medtech-treatment bash scripts/staged_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 4 | 医技 AI、影像 AI、处置更正/人工处理 | `STAGE=clinical bash scripts/remaining_api_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 5 | 医技 AI 重试/降级 | `STAGE=clinical-ai-retry bash scripts/remaining_api_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 6 | 处方兼容接口、药房队列、配药发药、退药、撤方 | `STAGE=prescription-pharmacy bash scripts/remaining_api_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 7 | 归档前置：检查/处置完成 | `STAGE=record-ai-clinical-prereq bash scripts/staged_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 8 | 归档前置：处方支付与药房发药 | `STAGE=record-ai-rx-prereq bash scripts/staged_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 9 | AI 病历、病历兼容接口、归档、知识库、向量索引 | `STAGE=record-ai-knowledge bash scripts/remaining_api_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 10 | 通知补拉/已读、ops replay/skip | `STAGE=notification-ops-extra bash scripts/remaining_api_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |

## 失败重跑说明

- 医技与处置阶段初次失败：原因是测试脚本使用医生 token 调用医技/处置岗位接口，已修复并重跑通过。
- 医技 AI 重试/降级阶段初次失败：原因是缺少 `clinical` 阶段生成的 `medicalTaskId` 前置状态，补跑前置阶段后通过。
- 归档处方前置阶段初次失败：原因是缺少 `record-ai-clinical-prereq` 前置状态，补跑后通过。
- 处方药房阶段初次失败：原因是测试脚本使用患者 token 调用退药接口，已改为药房岗位 token 并通过。

## 结论

`docs/1_requirements.md` 中要求的主流程、拓展能力和剩余接口面已完成脚本化验收；前端真实账号登录、通知中心权限和真实浏览器来源 WebSocket 推送也已补测通过。

## 2026-06-22 继续顺序重测计划

本节用于记录用户要求“把这些写到一个文档里面去，然后依次进行完整的测试”的继续执行结果。测试口径仍以 `docs/1_requirements.md` 的全部流程为准，不写入 `DEEPSEEK_API_KEY`、JWT、refresh token、服务器密码或任何密钥。

| 顺序 | 范围 | 命令 | 当前状态 | 记录 |
|---:|---|---|---|---|
| 1 | 基础资料、兼容接口、AI 排班冲突、挂号队列 | `STAGE=foundation bash scripts/remaining_api_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 2 | 收费、发票、退款、日结、药房退药 | `bash scripts/billing_pharmacy_finance_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 3 | 医技与处置主闭环 | `STAGE=medtech-treatment bash scripts/staged_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 4 | 医技 AI、影像 AI、处置更正/人工处理 | `STAGE=clinical bash scripts/remaining_api_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 5 | 医技 AI 重试/降级 | `STAGE=clinical-ai-retry bash scripts/remaining_api_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 6 | 处方兼容接口、药房队列、配药发药、退药、撤方 | `STAGE=prescription-pharmacy bash scripts/remaining_api_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 7 | 归档前置：检查/处置完成 | `STAGE=record-ai-clinical-prereq bash scripts/staged_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 8 | 归档前置：处方支付与药房发药 | `STAGE=record-ai-rx-prereq bash scripts/staged_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 9 | AI 病历、病历兼容接口、归档、知识库、向量索引 | `STAGE=record-ai-knowledge bash scripts/remaining_api_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |
| 10 | 通知补拉/已读、ops replay/skip | `STAGE=notification-ops-extra bash scripts/remaining_api_acceptance.sh` | PASS | 已汇总，单次运行报告已清理 |

## 2026-06-22 环境与运行方式

| 项目 | 结果 |
|---|---|
| Git | `git version 2.39.5` |
| Docker CLI | `Docker version 29.6.0, build fb59821` |
| Docker Compose | `Docker Compose version v5.1.4` |
| Docker daemon | 未连接：`/var/run/docker.sock` 不存在，无法执行 `docker compose up -d --build` 容器验收 |
| JDK | OpenJDK `17.0.19` |
| Maven | Apache Maven `3.8.7` |
| Node.js | `v20.20.2` |
| npm | `10.8.2` |

本轮实际运行方式为本地 Java 微服务进程 + API Gateway + Vite 前端。已验证端口：网关 `18080`、前端 `15173`、服务端口 `8101` 至 `8114`。

## 2026-06-22 服务健康检查

| 服务 | 端口 | 结果 |
|---|---:|---|
| auth-service | 8101 | HTTP 200 `UP` |
| catalog-service | 8102 | HTTP 200 `UP` |
| patient-service | 8103 | HTTP 200 `UP` |
| registration-service | 8104 | HTTP 200 `UP` |
| outpatient-service | 8105 | HTTP 200 `UP` |
| medical-tech-service | 8106 | HTTP 200 `UP` |
| treatment-service | 8107 | HTTP 200 `UP` |
| prescription-service | 8108 | HTTP 200 `UP` |
| billing-service | 8109 | HTTP 200 `UP` |
| pharmacy-service | 8110 | HTTP 200 `UP` |
| medical-record-service | 8111 | HTTP 200 `UP` |
| ai-service | 8112 | HTTP 200 `UP` |
| notification-service | 8113 | HTTP 200 `UP` |
| ops-service | 8114 | HTTP 200 `UP` |
| api-gateway | 18080 | HTTP 200 `UP`，含 liveness/readiness |
| frontend | 15173 | HTTP 200 |

## 2026-06-22 构建与自动化测试

| 范围 | 命令/方式 | 结果 |
|---|---|---|
| 网关路由与鉴权测试 | `cd backend-services && mvn -pl api-gateway -am test -DskipITs` | PASS，3 个 Maven 模块成功 |
| 后端全模块测试 | `cd backend-services && mvn test -DskipITs` | PASS，18 个 Maven 模块成功 |
| 前端构建 | `cd frontend && npm run build` | PASS；仅有第三方 `@vueuse/core` PURE 注释与 chunk size 警告 |
| 前端单元测试 | `cd frontend && npm test -- --run` | PASS；当前配置未发现 `src/**/*.{test,spec}.ts` 测试文件 |
| 真实账号登录路由 | Playwright 临时探针，不 mock API | PASS |
| 通知 WebSocket 长连 | 真实前端 origin + 网关 `/ws/notifications` + 内部通知发布 | PASS |

## 2026-06-22 前端真实登录结果

| 账号 | 已验证页面 |
|---|---|
| `admin_demo` | `/workspace`、`/admin`、`/notifications` |
| `doctor_demo` | `/doctor`、`/workspace`、`/notifications` |
| `13800000000` | `/patient`、`/notifications` |
| `exam_doctor_demo` | `/medical-tech`、`/notifications` |
| `lab_doctor_demo` | `/medical-tech`、`/notifications` |
| `treatment_demo` | `/treatment`、`/notifications` |
| `pharmacy_demo` | `/pharmacy`、`/notifications` |
| `cashier_demo` | `/cashier`、`/notifications` |

## 2026-06-22 最终结论

- `docs/1_requirements.md` 的 18 类流程均已测试覆盖，没有剩余未测试业务流程。
- 业务顺序验收的 10 个阶段全部 PASS；其中报告内出现的 HTTP 409 均为脚本预期的状态冲突分支，不是失败。
- 已发现并修复的问题：医技/处置/药房验收脚本岗位 token 使用不准确、验收状态文件保存运行时令牌、检查/检验医生通知权限缺失、网关通知 WebSocket 路由 URI 错误。
- 受环境限制，Docker Compose 容器模式未能执行；原因是 Docker daemon/socket 不可用。源码、服务、网关、前端和全流程业务在本地进程运行方式下已验证通过。
