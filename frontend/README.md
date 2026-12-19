# MedicalHealth CloudClinic Web 前端

基于 **Vue 3.5 + TypeScript 6 + Vite 8 + Pinia 3 + Vue Router 4 + Element Plus 2.14 + Apache ECharts 5.6 + Three.js 0.187** 构建的智慧门诊医疗平台前端应用。

## 核心特性

- **多角色动态工作台**：覆盖患者、收费员、门诊医生、检查/检验医生、处置医生、药房药师、系统管理员 8 类角色与 15+ 业务工作台页面。
- **AI 智能体交互组件**（`src/components/ai/`）：
  - `TriageAgentPanel.vue`：患者 AI 分诊导诊、LangGraph 节点轨迹展示与两阶段挂号确认；
  - `PrescriptionAgentPanel.vue`：医生处方 AI 安全审核、DDI/过敏拦截、中医药药典引证（`externalCitations` / `itemReasons` / `compatibilityEvidences`）与复核确认；
  - `MedicalRecordAgentPanel.vue`：门诊病历 AI 聚合生成、规则选择与冲突确认、字段依据/质控提示、差异对比复核与归档确认；
  - `MedicalRecordReviewDialog.vue`：病历草稿差异对比复核弹窗（AI 草稿 vs 医生修改，逐字段展示）；
  - `medicalRecordResponse.ts`：病历响应解析工具（区分全空/部分草稿/损坏正文、只提交修改与明确清除项、校验正式病历标识与归档阶段）；
  - `AiToolTracePanel.vue`：Spring AI Tool Calling 审计轨迹可视化。
- **中医药药典专论抽屉**（`src/components/common/HerbMonographDrawer.vue`）：
  - 供医生开方、AI 处方助手与药房药库复用的多角色视窗：临床审方预设「注意」「用法与用量」「功能与主治」，药房养护预设「贮藏」「性状」「鉴别」「注意」，可随时切换；
  - 展示 `GET /api/ai/rag/medicines/{medicineId}/monograph` 返回的章节原文、`citationId`、检索模式（`BM25_ONLY` / `HYBRID_RRF`）与耗时；侧车不可用时展示 `available=false` 提示而非报错。
- **AI 运营驾驶舱**（`src/components/workspaces/AiOpsDashboard.vue`）：
  - 按需按模块引入 Apache ECharts 5.6，渲染 6 大 KPI 指标卡与 4 张响应式图表（场景分布、处方风险分布、科室分布、AI 模式与降级率）；
  - 实时展示 Resilience4j 熔断/限流状态、Spring AI MCP Server 工具清单，支持切换“演示预览”模式。
- **院内 3D 智能导航与数字孪生**（`src/components/navigation/` & `src/components/workspaces/AdminHospitalTwinDashboard.vue` & `src/views/NavDemoView.vue`，完整设计见 `../docs/HOSPITAL_3D_NAVIGATION_DESIGN.md`）：
  - **患者端第一人称 3D 导航（`/nav-demo` & `PatientPortal.vue` 子模块调用）**：基于北京协和医院东单院区 B1–8F（64 节点 / 82 条边）建筑级 Three.js 建模，支持虚拟摇杆 + 惯性墙体滑动 + 可行走扶梯斜坡物理 + 恒速平滑自动步行；内置临床硬约束（空腹优先/憋尿穿插/造影互斥）、「我很忙 / 我很累」双模式、防过号预警、无障碍纯直梯 + 中文语音播报、顺路找（卫生间/饮水处/取报告机/轮椅）、扫码报到零误差锚点纠偏与家属陪诊同步；
  - **管理员端实景透视 3D 数字孪生（`/app/admin-hospital-twin` & `/nav-demo?tab=admin`）**：采用与全系统一致的浅色青蓝医疗日光风格，以 3D 建筑人形标记实时追踪 52 患者 + 24 医护（支持点击人物查看账号、当前任务并高亮无穿墙路线），支持 08:30 / 10:15 / 11:30 潮汐推演、楼层热力层、急救绿色通道一键清道、Before/After 量化对比与跨标签实时联动；
  - **家属陪诊实时同步页（`/nav-demo?companion=1`）**：基于 `BroadcastChannel` + `localStorage` 实时只读同步患者当前楼层、下一站与预计耗时。
- **实时通信**：支持 WebSocket（`/ws/notifications`）站内通知推送与 SSE（`EventSource`）AI 流式输出。

## 目录结构

```text
frontend/
├── src/
│   ├── api/                 Axios 封装（http.ts）与全业务 API 契约（services.ts）
│   ├── components/
│   │   ├── ai/              三大 AI Agent 交互面板、病历差异复核弹窗、响应解析与 Vitest 单测
│   │   ├── common/          表格、患者摘要、证据抽屉、药典专论抽屉、通知中心、AI 工具轨迹面板
│   │   ├── navigation/      院内 3D 智能导航与数字孪生子系统（拓扑模型、A* 与临床 AI 调度、Three.js 建模与仿真）
│   │   └── workspaces/      各角色业务工作台（含 AiOpsDashboard.vue、AdminHospitalTwinDashboard.vue）
│   ├── config/menu.ts       角色、权限码与路由菜单配置
│   ├── router/index.ts      路由与权限守卫
│   ├── stores/              Pinia 状态（auth、workflow、notification）
│   ├── views/               登录页、主壳布局、无权限页、院内 3D 导航演示页（NavDemoView.vue）
│   └── types.ts             全局 TypeScript 契约定义
├── harmony/                 HarmonyOS ArkTS 患者挂号与万能卡片模块
├── nginx.conf               容器内静态托管、SPA fallback 与 /api、/ws 反向代理
└── Dockerfile               多阶段构建镜像
```

## 本地开发与构建

```bash
# 安装依赖（锁定 package-lock.json）
npm ci

# 启动开发服务器（默认代理 /api 与 /ws 到 http://127.0.0.1:8080）
npm run dev -- --host 0.0.0.0 --port 5173

# TypeScript 类型检查 + Vite 生产构建
npm run build

# Vitest 单测（happy-dom 环境 + @vue/test-utils，当前 9 tests）
npm test
```

## 测试基线

- `npm test` 等价于 `vitest run`，当前 **2 个测试文件 / 9 tests** 全部通过：
  `src/components/ai/MedicalRecordAgentPanel.test.ts`（6）与 `src/components/ai/medicalRecordResponse.test.ts`（3）；
- `npm run build` 等价于 `vue-tsc -b && vite build`，需先 `npm ci` 安装锁定依赖。
