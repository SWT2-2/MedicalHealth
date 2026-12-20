# MedicalHealth CloudClinic AI 辅助提示词交互文档

> 交付物 3/5 · 记录周期：2026-12-18 至 2026-12-20 · 代码基线：`e65708e`
>
> 说明：本日志根据仓库提交记录、设计文档与自动化测试结果回溯整理，按天分节，逐条记录“提问/需求 → AI 回复要点 → 修改与取舍 → 最终验证方式”。对 AI 给出的未采纳建议与最终人工决策一并保留，便于答辩说明“AI 辅助、人工负责”。

## 2026-12-18

### 01 · 项目架构升级：从单体业务栈到“多技术栈全景”

- **提出的问题/需求**：在不破坏既有 Spring AI T4-1/T4-2/T4-3 闭环与 Redis 缓存的前提下，为项目补齐可展示、可回退的高级技术栈，重点覆盖 Spring Boot 3 / Spring Cloud Gateway / Spring Security + JWT / JPA + Flyway / MySQL 8 / Redis 7 / Outbox / Resilience4j / Spring AI + MCP / Knife4j，以及 Python 侧车、Vue 3 前端与监控栈。
- **AI 回复要点**：建议采用“轻量外挂、零侵入核心链路、全部可开关回退”的增量架构；将 Resilience4j、Prometheus/Grafana 作为 Phase 1，Python LangChain/LangGraph 侧车作为 Phase 2，MCP Server 作为 Phase 3，ECharts AI 运营驾驶舱作为 Phase 4；所有外部依赖默认关闭或优雅降级，保证无外部容器时 `mvn test` 与前端构建仍通过。
- **修改与取舍**：采纳分阶段方案，但拒绝把侧车/MCP 做成主链路强依赖；MCP 只暴露 4 个只读医疗工具（`listDepartments`、`searchMedicines`、`checkDrugInteractions`、`resolveClinicalRule`），不开放写库工具。落地 `docs/TECH_STACK_UPGRADE_PLAN.md`，对应提交 `c696259`、`cc34c8b`、`a8e6764`、`3a6bc4c`。
- **最终验证方式**：`mvn -B -f backend-services/pom.xml test` 全量通过；`scripts/e2e-business-verify.mjs` 29 项 0-Mock E2E 与 `scripts/smoke-swt3-agents.sh` 三分支冒烟；开启 `--profile monitoring --profile sidecar` 后核对 Prometheus `/actuator/prometheus` 目标与 Grafana 大盘。

### 02 · 数据层与缓存架构升级

- **提出的问题/需求**：认证、目录、排班和号源属于高频读、低写数据，如何在不引入跨服务数据不一致的情况下降低 MySQL 压力，并保证 Redis 故障时主链路可用？
- **AI 回复要点**：建议在 `common-lib-core` 增加统一 Redis 缓存契约；认证侧缓存账号快照与角色权限，目录侧缓存科室/药品/诊疗项目；采用 Cache-Aside、TTL 随机抖动、空值占位与事务提交后失效；排班/号源涉及配额一致性，不宜直接缓存，继续用 MySQL 复合索引 + 悲观行锁。
- **修改与取舍**：采纳“认证会话 + 目录缓存 + 排班/号源不走 Redis”的方案，未强行给号源加缓存，避免超卖与缓存/行锁双写不一致。落地提交 `82f3707`、`c62fe02`、`ad88dc4`、`7b5910d`。
- **最终验证方式**：`CatalogCacheService`、`AuthCacheService` 单测；网关 Redis 快路径与回源测试；k6 脚本的 `auth_me`、`catalog_departments`、`catalog_schedules` 采样器；Redis 故障场景通过日志降级与回源 MySQL 验证。

### 03 · T4-1/T4-2/T4-3 智能体能力与安全边界

- **提出的问题/需求**：三个临床 AI Agent 必须真实读取业务数据、通过 Tool Calling 完成查询与待确认写入，同时不能让模型直接落库，且处方高风险必须可追溯。
- **AI 回复要点**：建议采用两阶段 `PendingAction`：Phase A 只生成建议和一次性 `confirmationToken`，Phase B 由医生/PATIENT 显式确认后由 Java 确定性执行；所有写操作需要 `Idempotency-Key`；处方审方采用 `CRITICAL > UNKNOWN > HIGH > MEDIUM > LOW` fail-closed 风险门禁；DDI/过敏规则以数据库确定性规则为唯一真相源，模型只做解释。
- **修改与取舍**：采纳两阶段确认与 fail-closed，拒绝让模型直接调用写接口；Tool 审计记录入参/出参脱敏副本。落地提交 `bff9f72`、`9bdaba6`、`fff2446`、`403a863`、`e791643`、`8757b87`。
- **最终验证方式**：`ai-service` 单元/契约测试（Tool Calling、PendingAction、DDI、角色白名单）；`scripts/smoke-swt3-agents.sh` 三个分支的真实确认链；`docs/api/T4-1-ai-triage-api.md`、`T4-2-prescription-assistant-api.md`、`T4-3-medical-record-assistant-api.md` 契约回归。

### 04 · 安全基线与缺陷治理

- **提出的问题/需求**：代码审查发现网关伪造身份头、通知主题越权、待确认接口幂等、患者预问诊越权、密钥弱默认值等风险，需要在不改业务契约的前提下修复。
- **AI 回复要点**：优先在网关统一剥离 `X-Account-Id`、`X-Active-Role`、`X-Tenant`、`X-Permissions-Version` 等可伪造头；阻断外部访问 `/api/internal/**`；通知主题按患者/责任医生定向；写操作统一 Idempotency-Key；JWT/服务令牌启动期强制 32 字节以上随机密钥。
- **修改与取舍**：采纳纵深防御与 fail-closed；对历史迁移不做原地修改，新增修复脚本。对应安全修复贯穿 12-18 多批提交，详见 `FIXES_APPLIED.md` 与 `docs/deliverables/SECURITY_GOVERNANCE_REPORT.md`。
- **最终验证方式**：`api-gateway`、`auth-service`、`common-lib-core`、`patient-service`、`notification-service` 等模块测试；`SecuritySecretPolicyTest` 验证空值/短值/示例值拒绝；E2E 的认证、越权与脏输入断言。

### 05 · 中医药药典 RAG 侧车落地

- **提出的问题/需求**：在 T4-2 处方助手中引入《中国药典》2025 年版一部可引证原文，要求覆盖 613 味饮片 / 7,408 章节，且不能污染纯西药处方、不能因侧车故障影响主流程。
- **AI 回复要点**：独立 `ai-rag-sidecar`（FastAPI，端口 8121），默认纯 Python BM25，可选 BGE + RRF 混合检索；只读返回 `chunk_id` 引证；Java 侧通过 `ragSidecar` 独立熔断实例调用；中医药安全规则以确定性十八反（`TCM-DDI-001` 川贝母+炮附片、`TCM-DDI-002` 法半夏+炮附片）为唯一真相源；纯西药处方零调用。
- **修改与取舍**：采纳独立侧车与只读引证；未把 613/7,408 语料塞入 Java 服务内存；前端按医生/药师角色展示差异化药典章节，患者端不提供专论抽屉。落地提交 `9cfebc3`、`e82f093`、`70ca6db`、`ee3dbe6`、`e8ae61e`、`3575eb6`。
- **最终验证方式**：`pytest -q ai-rag-sidecar/tests`（42 项离线通过）；`/health` 返回 `herbCount:613`、`sectionCount:7408`；T4-2 单测与 29 项真环境 E2E 覆盖药典引证与纯西药零污染。

## 2026-12-19

### 01 · T4-3 病历助手证据链与归档复核

- **提出的问题/需求**：病历助手需要让医生看到每个字段的来源依据、质控问题与规则冲突，确认后按版本化流程归档；同时避免 AI 草稿覆盖已确认病历或超过字段限制。
- **AI 回复要点**：增加 `fieldEvidence` 与 `qualityIssues`，字段级来源缺失、报告未复核、处方已排除、否定语境/数值/单位冲突要显式标出；规则接口 `GET /api/ai/agent/medical-record/rules` 返回启用规则；草稿超长按码点截断并记录 `TOO_LONG`，确认阶段超限返回 400；审计副本保留 60KB UTF-8 守卫；已归档就诊跳过规则复核。
- **修改与取舍**：采纳“证据可追溯 + 医生确认 + 版本化归档”，拒绝让模型直接归档；前端新增差异对比复核弹窗 `MedicalRecordReviewDialog.vue` 与只读归档状态回查。落地提交 `fff8c1a`、`bebccbe`、`28574d0`。
- **最终验证方式**：`medical-record-service` 与 `ai-service` 相关测试；`npm --prefix frontend test` 中 `MedicalRecordAgentPanel.test.ts`、`medicalRecordResponse.test.ts`；`scripts/smoke-swt3-agents.sh` T4-3 分支；`docs/api/T4-3-medical-record-assistant-api.md` 同步更新。

### 02 · 文档与 API 契约同步（中医药 RAG）

- **提出的问题/需求**：TCM RAG 与 PR #4 合入后，README、使用说明、开发指南与 T4-2/T4-3 API 文档是否仍与代码一致？
- **AI 回复要点**：逐项核对角色、端口、环境变量、接口路径和表名；修正 `PHARMACY` 角色与药典状态接口说明、补充 `RAG_SIDECAR_ENABLED`/`RAG_SIDECAR_URL`/`RAG_BGE_MODEL_PATH`、说明纯西药零调用与侧车不可用返回 `available=false`。
- **修改与取舍**：以代码与真环境返回为准更新文档，不保留过时描述；未修改业务逻辑。落地提交 `28574d0`。
- **最终验证方式**：文档引用路径核对；`/api/ai/rag/status`、`/api/ai/rag/medicines/{medicineId}/monograph` 真环境返回与文档字段逐项比对。

## 2026-12-20

### 01 · 院内 3D 导航与数字孪生子系统优化

- **提出的问题/需求**：把 3D 导航从演示原型提升为可贯穿挂号、候诊、检查、检验、治疗、取药全流程的子系统，并解决穿墙、扶梯路径、WebGL 资源泄漏、陪诊同步码隔离与管理员大屏推演问题。
- **AI 回复要点**：采用可插拔 `useHospitalNavigation.ts`；A* 路径在无障碍模式下硬过滤扶梯边；临床硬约束（空腹优先、憋尿穿插、造影互斥）+ 双目标偏好 + 在途负荷预测；扫码报到作为绝对定位锚点；患者端克制展示、管理员端统一收口 52 患者 + 24 医护仿真、潮汐推演、热力层与急救绿道；跨端用 `BroadcastChannel` 作用域隔离 + `localStorage` 同步码隔离。
- **修改与取舍**：保留真实院区拓扑（B1–8F、64 节点 / 82 边）与 Three.js 日光实景；放弃“全端堆参数”的方案，患者/管理员界面分离；修复 WebGL dispose、走廊圆角、离院/绕行状态机与同步码轮换。落地提交 `bb4ce78`、`0308e99`、`6ec5fac`、`e655c02`、`aff7b1f`。
- **最终验证方式**：`navigation.test.ts` 30 项（含 4032 对可达节点零扶梯泄漏）、`navigation-3d.test.ts` 14 项；`npm --prefix frontend run build`；浏览器检查 `/nav-demo`、`/nav-demo?tab=admin`、`/nav-demo?companion=1` 与管理员入口 `/app/admin-hospital-twin`。

### 02 · 安全治理能力补齐

- **提出的问题/需求**：在不改动核心业务契约的前提下补齐可展示、可测试的安全治理：Redis 登录防爆破、敏感数据脱敏、病历 MD5 完整性、AES-256-GCM 工具、安全策略接口、医疗业务异常检测，以及可选 Nacos 基础设施。
- **AI 回复要点**：复用 `common-lib-core` 放置共享安全工具；`LoginLockService` 采用按用户名 Redis 计数、失败时 fail-open 并通过数据库账号锁定兜底；脱敏增加只读投影接口，不改变既有完整档案接口；病历完整性只读计算 MD5，权限与详情接口一致；异常检测只聚合现有 AI 调用记录与熔断器状态，空库返回 LOW；Nacos 以 `profiles: ["nacos"]` 可选启用，不改变默认启动。
- **修改与取舍**：采纳“只读/可选能力不侵入主链路”的方案；未把 AES-GCM 默认用于业务字段，未把排班/号源塞进 Redis；登录锁定按用户名实现，接受“可能被恶意触发锁定”的残余风险并登记；Nacos 只提供 2.3.2 standalone 容器与 profile，不强行给服务加客户端依赖。落地提交 `3cfe0d4`。
- **最终验证方式**：相关 5 个模块（common-lib-core / auth / patient / medical-record / ai）合计 356 项测试全部通过（`BUILD SUCCESS`）；新增测试覆盖脱敏、MD5、AES-GCM、登录锁定、安全策略接口、患者脱敏越权、病历完整性越权、异常检测空库/熔断；`GET /api/auth/security/policy` 仅需登录且不泄露密钥。

### 03 · 前端安全与临床辅助体验升级

- **提出的问题/需求**：把后端新增能力转化成医生/患者可感知的界面：患者摘要默认脱敏并可切换明文、病历 MD5 校验徽标、医技队列 AI 智能分诊排序、检验指标趋势图与 PDF 导出、管理员 AI 异常检测卡片。
- **AI 回复要点**：敏感字段展示层默认脱敏，切换仅作用于当前视图；MD5 校验放在病历首页操作区，校验结果同时显示标签、摘要和校验时间；检验趋势从结果文本解析指标（忽略参考范围/箭头/时间字段），按时间升序生成多序列并用 ECharts 折线图，PDF 通过独立打印窗口 + 安全转义 HTML 调起浏览器打印/另存为 PDF；分诊排序按急症 > 高优 > 空腹 > 常规，再按等待时长降序、原始顺序兜底，且不修改源数组；异常检测卡片展示总体风险与证据字段。
- **修改与取舍**：采纳纯前端计算，减少后端额外接口；严格转义打印 HTML，避免检验文本注入；分诊排序做成可开关按钮，默认保持原始队列顺序，避免改变既有工作习惯；脱敏切换是展示层行为，不改变后端接口返回的完整数据范围（授权仍由后端控制）。落地提交 `e65708e`。
- **最终验证方式**：`npm --prefix frontend test`：9 个测试文件、71 项全部通过（`triage.test.ts` 4、`labTrend.test.ts` 6、`printReport.test.ts` 2、`privacy.test.ts` 4 等）；`npm --prefix frontend run build` 类型检查与生产构建。

### 04 · 质量缺陷批次修复与交付文档整理

- **提出的问题/需求**：QA 缺陷台账（DEF-001~016）与 3D PR 后续审计发现若干前端/后端缺陷；同时需要整理实训交付文档与核心项目文档，确保文档与代码一致且可交付。
- **AI 回复要点**：先按批次收敛缺陷，修复 `visitCaseId` 透传、登录态/角色保持、`PageResult` 分页边界、`ai-save-draft` 的 `unitPrice` 校验占位等问题；再以“总览 + 5 份专项交付物 + 使用/开发指南”的结构统一文档入口，所有引用路径、端口、角色与接口以仓库代码为准。
- **修改与取舍**：拒绝通过弱化测试或跳过断言来“变绿”；保留“未实测的性能数值不虚构”的原则；交付文档与核心文档只增加/修正说明，不改动业务代码与禁区文件。落地提交 `5b42850`、`f9db77d`、`8e29f0a`、`055fc01`，并新增 `docs/deliverables/` 与 README/使用说明/开发指南更新。
- **最终验证方式**：后端相关模块测试与前端 71 项 Vitest；文档路径/链接核对与 `git status --short` 范围核对；按固定 4 行回执汇报真实命令输出。

## 复盘：AI 辅助的有效用法与人工守门

1. **先给约束再给方案**：要求“零侵入、可回退、可验证”，AI 才能给出可落地的增量方案，而不是推倒重来。
2. **让 AI 面向代码与测试回答**：要求列出文件路径、接口、测试类与失败用例，减少“听起来正确”的虚构实现。
3. **人工保留安全与业务决策**：两阶段确认、fail-closed、号源不缓存、AES-GCM 不默认启用、Nacos 不强制接入，均由人工根据真实风险拍板。
4. **把验证写进验收**：每条改动都必须能对应到真实命令、真实测试结果或真实 HTTP 返回，不以“已实现”代替证据。
