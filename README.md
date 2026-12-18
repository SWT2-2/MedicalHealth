# MedicalHealth CloudClinic 项目文档说明

开源仓库完整地址：https://github.com/SWT2-2/MedicalHealth

本文档面向课程评审和项目交接，基于当前代码仓库整理项目简介、功能说明、安装部署指南与使用说明。

相关文档：

- 修复记录：[FIXES_APPLIED.md](FIXES_APPLIED.md)
- 待处理清单：[PENDING_FIXES.md](PENDING_FIXES.md)

## 1. 项目简介

MedicalHealth CloudClinic 是一个面向门诊诊疗全流程的智慧医疗平台。系统围绕“患者挂号前预问诊、窗口挂号/收费、医生接诊、检查检验、处置治疗、处方审核、药房发药、病历生成归档、运营管理”构建完整业务链路，并引入 AI 分诊、AI 病历生成、AI 处方审核、AI 排班建议、知识库 RAG 与流式响应能力。

项目采用前后端分离和微服务架构：

- 后端使用 Spring Boot 3、Spring Cloud Gateway、Spring Data JPA、Flyway、MySQL，按业务域拆分为多模块 Maven 工程。
- 前端使用 Vue 3、Vite、TypeScript、Pinia、Vue Router、Element Plus，按角色动态展示工作台菜单。
- 移动端补充 HarmonyOS ArkTS 患者挂号模块，展示患者端在鸿蒙生态中的接入方式。
- 数据库补充 KingbaseES 适配示例，展示国产数据库场景下的患者预问诊与挂号记录维护。
- 部署层提供 Docker Compose 一键启动，网关统一暴露 API 和 Knife4j/OpenAPI 文档。

## 2. 技术架构

### 2.1 总体结构

```text
MedicalHealth
├── backend-services/        Spring Boot 3 微服务后端
│   ├── common-lib-core/     通用响应、异常、安全、OpenAPI、通知客户端
│   ├── common-lib/          JPA、幂等、outbox/inbox 事件、运维事件模型
│   ├── api-gateway/         统一网关、路由、鉴权、OpenAPI 聚合
│   ├── database/kingbase/   KingbaseES SQL 与示例服务
│   └── *-service/           各业务微服务
├── frontend/                Vue 3 Web 前端
│   └── harmony/             HarmonyOS ArkTS 患者挂号模块
├── .github/                 GitHub 配置
├── docker-compose.yml       根目录一键部署入口
└── .env.example             部署环境变量模板
```

### 2.2 后端微服务

| 模块 | 端口 | 职责 |
| --- | --- | --- |
| `api-gateway` | 8080 | 统一入口、路由转发、公共路径放行、OpenAPI 聚合、`/doc.html` 文档入口 |
| `auth-service` | 8101 | 账号登录、验证码、JWT/刷新令牌、角色绑定、细粒度 RBAC 权限 |
| `catalog-service` | 8102 | 科室、医生、排班、药品/项目字典、处方模板、AI 排班建议 |
| `patient-service` | 8103 | 患者注册、患者资料、预问诊会话、AI 分诊结果与推荐医生 |
| `registration-service` | 8104 | 患者/窗口挂号、退号、候诊队列、叫号、跳过、重呼、接诊、完成 |
| `outpatient-service` | 8105 | 门诊病例、初诊、诊断、AI 建议草稿、检查/检验/处置医嘱确认 |
| `medical-tech-service` | 8106 | 检查/检验任务、采样/执行、AI 初步报告、影像 AI 分析、结果回流 |
| `treatment-service` | 8107 | 处置任务、接收/开始/完成、执行记录、纠错、人工复核 |
| `prescription-service` | 8108 | 处方创建、AI 审核、高风险覆盖、确认、撤回、退款状态同步 |
| `billing-service` | 8109 | 收费单、支付、退费审批/拒绝/关闭、发票、日结、结算导出 |
| `pharmacy-service` | 8110 | 药房发药、备药、退药、库存维护、药房交易记录 |
| `medical-record-service` | 8111 | 病历草稿生成、病历保存、归档前检查、病案归档、归档状态同步 |
| `ai-service` | 8112 | AI 场景调用、Prompt 版本、知识库/RAG、Embedding、向量索引、流式会话 |
| `notification-service` | 8113 | 通知生成、通知补拉、已读状态、通知事件处理 |
| `ops-service` | 8114 | outbox/inbox/dead-letter 运维聚合、事件重放与跳过 |

### 2.3 关键后端机制

- 统一响应：`Result`、`PageResult`、`BusinessException`、全局异常处理。
- 统一安全：JWT 用户认证、`CurrentUser` 参数解析、服务间 token 和 scope 校验。
- 幂等控制：前端对关键写操作传递 `Idempotency-Key`，后端通过 `IdempotencyService` 防止重复提交。
- 事件可靠性：公共 `OutboxEvent`、`InboxEvent`、`OutboxDelivery`、dead-letter 与运维重放能力。
- 数据迁移：各服务使用 Flyway 维护独立 schema、初始数据、扩展数据和修复脚本。
- API 文档：各服务提供 OpenAPI，网关聚合后通过 `http://localhost:8080/doc.html` 查看。
- AI 可治理：Prompt 模板支持创建、发布、回滚、禁用；知识库支持文档导入、chunk、embedding job、向量索引启停和 RAG 查询。

## 3. 功能说明

### 3.1 认证与权限

- 支持验证码挑战、账号密码登录、患者兼容登录、刷新令牌。
- 支持多角色账号，包含患者、收费员、门诊医生、检查医生、检验医生、药房管理员、处置医生、管理员等。
- 支持细粒度菜单权限和操作权限，例如 `menu.doctor.queue`、`prescription.ai-review`、`ai.knowledge.maintain`。
- 管理端可维护账号角色绑定和角色权限绑定，权限版本随接口返回用于前端刷新菜单。

### 3.2 患者端

- 患者注册、手机号登录、资料查看与维护。
- AI 预问诊：患者填写主诉、症状等信息后调用 AI 分诊，生成建议科室、紧急程度、建议医生与问诊摘要。
- 患者挂号：按科室、医生和排班选择号源，提交挂号后生成挂号单、候诊票和收费单。
- 患者缴费与记录查看：查看待支付挂号/诊疗费用，模拟支付后进入后续流程。
- 查看处方、取药状态、处置记录、病历归档等就诊资料。

### 3.3 挂号收费

- 窗口创建患者档案并办理挂号，支持按关键字检索患者。
- 支持退号，退号会触发收费、候诊队列等状态联动。
- 收费员可查看收费单、完成支付、发起退费、审批/拒绝退费、退款失败人工关闭。
- 支持发票开具、发票补打、门诊日结、日结调整确认和结算导出。

### 3.4 门诊医生工作站

- 患者队列：查看本人可接诊候诊票，支持叫号、跳过、重呼、接诊和完成。
- 病历首页：展示患者摘要、预问诊结果、挂号信息、诊疗状态、检查检验结果、费用和归档状态。
- 初诊与诊断：保存初诊记录、主诉、现病史、体征、诊断记录。
- AI 建议：根据患者上下文生成辅助诊疗建议草稿，由医生确认后使用。
- 检查/检验/处置申请：医生创建医嘱并确认，系统生成对应收费单和后续执行任务。
- 处方：开立处方、调用 AI 处方审核、确认高风险审核意见、撤回未支付处方。
- 病历归档：生成病历草稿、保存正式病历、执行归档前检查，并将归档状态回写门诊。

### 3.5 检查检验与处置

- 检查医生和检验医生分别处理 `EXAMINATION` 与 `LAB_TEST` 任务。
- 支持任务查看、患者录入、采样/接收、开始执行、完成任务。
- 支持 AI 初步报告、影像 AI 分析、人工复核和最终结果回流给医生端。
- 处置模块支持处置任务接收、开始、记录执行过程、纠错、人工复核和完成。

### 3.6 药房

- 根据已支付且已确认的处方生成发药订单。
- 支持备药、发药、退药、退药完成和库存恢复。
- 支持库存新增、修改、停用和药房交易记录查询。
- 对发药、退药等操作提供幂等保护，降低重复点击导致的状态错乱。

### 3.7 AI 与知识库

- AI 场景包括预问诊分诊、病历生成、处方审核、医技报告辅助、影像分析、排班建议等。
- 支持 Prompt 模板的版本化管理：创建、修改、发布、回滚、禁用。
- 支持知识文档导入、chunk 管理、embedding job 执行、向量索引启停和激活。
- RAG 查询会记录命中摘要，AI 模型调用可携带知识库上下文并保留调用记录。
- 支持流式会话：创建 session、追加 chunk、查询状态、读取最终结果、取消生成和 SSE 事件流。

### 3.8 通知与运维

- 通知服务消费业务事件后生成用户通知，前端可按 cursor 补拉通知。
- 运维端聚合 outbox、inbox、dead-letter 事件，支持查看目标服务、重放事件和跳过异常事件。
- 该能力用于展示微服务间最终一致性和故障补偿过程。

### 3.9 HarmonyOS 患者挂号模块

`frontend/harmony/CloudClinicHarmonyModule` 是患者挂号场景的鸿蒙端示例，覆盖：

- 患者登录入口。
- AI 预问诊与智能分诊。
- 推荐科室、推荐医生、号源和挂号费展示。
- 提交挂号、查看挂号编号、候诊号和队列状态。
- 挂号费支付状态与候诊提醒。
- 万能卡片展示挂号时段、候诊号、挂号费和通知提醒。

### 3.10 KingbaseES 国产数据库适配

`backend-services/database/kingbase` 用于展示患者预问诊与挂号记录维护在 KingbaseES 中的落地：

- `mh_kb_patient`：患者档案。
- `mh_kb_triage_session`：预问诊和分诊会话。
- `mh_kb_registration`：挂号记录。
- `mh_kb_operation_audit`：操作审计。

示例服务提供 `/api/kingbase/visit-records` 接口和 `kingbase-visit-records.html` 页面，可完成挂号记录查询、新增、状态修改和删除。

## 4. 安装部署指南

### 4.1 环境要求

推荐环境：

- JDK 17
- Maven 3.9+
- Node.js 20+
- Docker 24+ 与 Docker Compose v2
- Git
- 可选：DevEco Studio，用于运行 HarmonyOS 模块
- 可选：KingbaseES V8，用于运行国产数据库适配示例

### 4.2 获取源码

```bash
git clone https://github.com/SWT2-2/MedicalHealth.git
cd MedicalHealth
```

### 4.3 配置环境变量

复制环境变量模板：

```bash
cp .env.example .env
```

Windows PowerShell：

```powershell
Copy-Item .env.example .env
```

`.env.example` 中的 `JWT_SIGNING_SECRET` / `SERVICE_TOKEN_SECRET` 默认留空，需要用随机值填写，例如：

```bash
openssl rand -hex 32   # 分别生成两个不同的值
```

至少需要关注以下配置：

| 变量 | 说明 |
| --- | --- |
| `MYSQL_ROOT_PASSWORD` | MySQL root 密码 |
| `MYSQL_USERNAME` / `MYSQL_PASSWORD` | 后端服务连接 MySQL 的账号密码 |
| `MYSQL_BIND_ADDRESS` / `MYSQL_PORT` | MySQL 暴露地址和端口，默认仅绑定 `127.0.0.1:3306` |
| `REDIS_BIND_ADDRESS` / `REDIS_PORT` | Redis 暴露地址和端口，默认仅绑定 `127.0.0.1:6379` |
| `REDIS_PASSWORD` | Redis 访问密码；默认 `cloudclinic_redis`，生产环境请替换为强密码 |
| `REDIS_ENABLED` | 是否启用 Redis 缓存，默认 `true` |
| `GATEWAY_BIND_ADDRESS` / `GATEWAY_PORT` | API 网关暴露地址和端口，默认 `127.0.0.1:8080` |
| `FRONTEND_BIND_ADDRESS` / `FRONTEND_PORT` | 前端 Nginx 容器暴露地址和端口，默认 `127.0.0.1:5173` |
| `OPENAPI_ENABLED` | 是否开启网关及各服务 OpenAPI/Knife4j 文档，默认 `false`（生产关闭） |
| `JWT_SIGNING_SECRET` | **必填**：JWT 签名密钥，随机且至少 32 字节；留空或使用示例值会导致服务启动失败（`openssl rand -hex 32`） |
| `SERVICE_TOKEN_SECRET` | **必填**：服务间调用 token 密钥，随机且至少 32 字节；留空或使用示例值会导致服务启动失败 |
| `CLOUDCLINIC_AI_DEEPSEEK_ENABLED` | 是否启用 DeepSeek AI 调用 |
| `DEEPSEEK_API_KEY` | DeepSeek API Key；不配置时可走降级/演示逻辑 |

不要提交 `.env`、本机密钥或个人 IDE 配置。

### 4.4 Docker Compose 一键部署

在项目根目录执行：

```bash
docker compose up -d --build
```

查看容器状态：

```bash
docker compose ps
```

查看日志：

```bash
docker compose logs -f api-gateway
docker compose logs -f frontend
```

访问入口：

- Web 前端：http://localhost:5173
- API 网关：http://localhost:8080
- API 文档：http://localhost:8080/doc.html（默认关闭，需设置 `OPENAPI_ENABLED=true` 后启用）

停止服务：

```bash
docker compose down
```

清空 MySQL volume 并重新初始化：

```bash
docker compose down -v
docker compose up -d --build
```

### 4.5 后端本地运行与构建

构建全部后端模块：

```bash
cd backend-services
mvn clean test
```

Windows PowerShell：

```powershell
cd backend-services
mvn clean test
```

如果只希望编译打包、不运行测试：

```bash
cd backend-services
mvn -DskipTests package
```

后端本地运行单个服务时，需要先准备 MySQL 和相关服务地址。推荐先用 Docker Compose 启动 MySQL 和依赖服务，再运行目标服务的 Spring Boot 主类。

本地直接运行（不经过 Docker Compose）时必须显式注入签名密钥，否则服务会按安全策略拒绝启动：

```bash
export JWT_SIGNING_SECRET=$(openssl rand -hex 32)
export SERVICE_TOKEN_SECRET=$(openssl rand -hex 32)
```

> 说明：`auth-service` 的 Flyway 演示迁移会创建 `admin` 与 `*_demo` 账号（密码为文档中的统一口令）。对外部可访问的部署请启用 `prod` profile（`SPRING_PROFILES_ACTIVE=prod`），该 profile 会在启动时锁定这些演示账号并吊销其已签发 token；演示/答辩环境才保留默认开启。

### 4.6 前端本地运行

```bash
cd frontend
npm install
npm run dev -- --host 0.0.0.0 --port 5173
```

前端构建：

```bash
cd frontend
npm run build
```

前端默认请求同源 `/api` 和 `/ws`。开发环境由 Vite 代理到 `http://localhost:8080`；Docker 环境由 Nginx 代理到 `api-gateway:8080`。

### 4.7 HarmonyOS 模块运行

1. 使用 DevEco Studio 打开 `frontend/harmony/CloudClinicHarmonyModule`。
2. 安装或配置 HarmonyOS SDK。
3. 打开页面 `Index`、`PatientLogin`、`TriageConsult`、`VisitTimeline`、`WidgetDesign`、`MultiDevicePreview` 进行预览。
4. 万能卡片代码位于 `entry/src/main/ets/widget/pages/ClinicCardWidget.ets`。

本模块默认带本地演示数据；如需连接后端，可在 `entry/src/main/ets/service/CloudClinicApi.ets` 中配置网关地址并对接真实接口。

### 4.8 KingbaseES 示例运行

1. 创建 KingbaseES 数据库 `cloudclinic`。
2. 依次执行：

```text
backend-services/database/kingbase/sql/V1__cloudclinic_kingbase_schema.sql
backend-services/database/kingbase/sql/V2__cloudclinic_kingbase_seed.sql
backend-services/database/kingbase/sql/V3__cloudclinic_kingbase_crud_examples.sql
```

3. 如 Maven 无法解析 Kingbase JDBC 驱动，请从课程环境或 Kingbase 安装目录安装驱动到本地仓库：

```powershell
mvn install:install-file `
  -Dfile="D:\Kingbase\ES\V8\jdbc\kingbase8.jar" `
  -DgroupId=cn.com.kingbase `
  -DartifactId=kingbase8 `
  -Dversion=8.6.0 `
  -Dpackaging=jar
```

4. 启动示例服务：

```powershell
cd backend-services\database\kingbase\demo-service
mvn spring-boot:run -Dspring-boot.run.profiles=kingbase
```

5. 访问页面：

```text
http://localhost:8188/kingbase-visit-records.html
```

## 5. 使用说明

### 5.1 登录入口和演示账号

访问 `http://localhost:5173` 进入登录页。前端登录页支持选择角色，默认密码为 `password`。

| 角色 | 账号 | 密码 | 主要入口 |
| --- | --- | --- | --- |
| 患者端 | 患者手机号，或先在患者端注册 | `password` | 患者门户 |
| 挂号收费员 | `cashier_demo` | `password` | 窗口挂号、退号、收费、退费、费用记录 |
| 门诊医生 | `doctor_resp_demo` | `password` | 患者队列、病历首页、检查/检验/处置申请、处方、费用查询 |
| 检查医生 | `exam_doctor_demo` | `password` | 检查申请、患者录入、检查结果录入、检查管理 |
| 检验医生 | `lab_doctor_demo` | `password` | 检验申请、患者录入、检验结果录入、检验管理 |
| 药房管理员 | `pharmacy_demo` | `password` | 药房发药、药房退药、药库管理、交易记录 |
| 处置医生 | `treatment_demo` | `password` | 处置申请、患者录入、处置录入、处置管理 |
| 管理员 | `admin_demo` | `password` | 基础资料、医生/排班、权限账号、处方模板、知识库/RAG、Prompt、AI 排班、运维事件 |

### 5.2 患者自助挂号流程

1. 进入患者端，注册患者或使用已有手机号登录。
2. 在患者门户维护基础资料。
3. 发起 AI 预问诊，填写症状、主诉和持续时间。
4. 系统返回建议科室、紧急程度、摘要和医生推荐。
5. 选择可用排班号源并提交挂号。
6. 在费用列表中完成挂号费支付。
7. 查看候诊队列、通知、处方、发药状态和病历记录。

### 5.3 窗口挂号与收费流程

1. 使用 `cashier_demo` 登录。
2. 在“窗口挂号”中检索患者；如不存在，创建窗口患者档案。
3. 选择科室、医生和排班，创建挂号单。
4. 在“收费”中查看收费单并完成支付。
5. 如需退号或退费，进入“窗口退号”或“退费”处理。
6. 在“费用记录查询”查看支付记录、退款记录、发票和日结。

### 5.4 门诊医生诊疗流程

1. 使用 `doctor_resp_demo` 登录。
2. 在“患者队列”中查看候诊患者，执行叫号、接诊。
3. 进入“病历首页”，查看患者摘要、预问诊和挂号上下文。
4. 填写初诊记录和诊断。
5. 可调用 AI 建议草稿，医生确认后转化为诊疗参考。
6. 根据需要开立检查、检验或处置申请。
7. 开立处方，调用 AI 处方审核，确认后等待收费和药房发药。
8. 查看检查检验结果与费用状态。
9. 生成病历草稿、保存正式病历，完成归档前检查和病案归档。

### 5.5 检查检验流程

1. 检查医生或检验医生登录。
2. 在对应“申请”页面查看已缴费任务。
3. 录入患者到检/采样信息，接收或开始任务。
4. 完成执行后录入结果。
5. 可触发 AI 初步报告或影像 AI 分析，再由人工复核。
6. 最终结果回流到门诊医生端“检查结果/检验结果”。

### 5.6 处置流程

1. 使用 `treatment_demo` 登录。
2. 查看已缴费处置任务。
3. 接收任务、开始处置、填写执行记录。
4. 如记录有误，可进行纠错或进入人工复核。
5. 完成处置后状态回流到门诊医生和病历归档检查。

### 5.7 药房流程

1. 使用 `pharmacy_demo` 登录。
2. 在“药房发药”查看已支付处方生成的发药订单。
3. 执行备药和发药。
4. 如需退药，进入“药房退药”完成退药和库存恢复。
5. 在“药库管理”维护库存，在“交易记录”查看发药/退药流水。

### 5.8 管理员流程

1. 使用 `admin_demo` 登录。
2. 在“基础资料”维护科室、药品、检查检验项目、处置项目。
3. 在“医生/排班”维护医生资料与排班。
4. 在“权限账号/岗位管理”维护账号角色和权限绑定。
5. 在“处方模板”维护公共处方模板。
6. 在“知识库/RAG”导入知识文档、执行 embedding、管理向量索引并测试 RAG 查询。
7. 在“Prompt 模板”维护 AI 场景提示词版本。
8. 在“AI 排班”生成排班建议、检查冲突并应用。
9. 在“运维事件”查看 outbox、inbox、dead-letter，并执行重放或跳过。

## 6. 项目验证建议

提交前建议至少执行以下检查：

```bash
cd backend-services
mvn clean test
```

```bash
cd frontend
npm install
npm run build
```

```bash
docker compose up -d --build
docker compose ps
```

验收时建议重点演示三条主线：

1. 患者注册/预问诊/挂号/缴费/候诊。
2. 医生接诊/诊断/检查检验/处方/病历归档。
3. 管理端知识库 RAG/Prompt 版本/AI 排班/运维事件重放。

## 7. 注意事项

- `.env` 中的密钥和 API Key 请通过环境变量注入。
- `frontend/node_modules`、`frontend/dist`、`backend-services/**/target`、`frontend/harmony/**/build` 等构建产物不应进入源码提交。
- 若 DeepSeek API Key 未配置，AI 场景可能使用降级结果或演示结果，演示真实模型调用前需检查 `.env`。
- 若 Docker 首次启动慢，可先查看 MySQL 健康检查和各服务 Flyway 迁移日志。
- 如果评审直接访问 GitHub 仓库，请确保远程仓库已推送最新文档和代码。
