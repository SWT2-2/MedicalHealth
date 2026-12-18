# MedicalHealth CloudClinic Web 前端

基于 **Vue 3.5 + TypeScript 6 + Vite 8 + Pinia 3 + Vue Router 4 + Element Plus 2.14 + Apache ECharts 5.6** 构建的智慧门诊医疗平台前端应用。

## 核心特性

- **多角色动态工作台**：覆盖患者、收费员、门诊医生、检查/检验医生、处置医生、药房药师、系统管理员 8 类角色与 15+ 业务工作台页面。
- **AI 智能体交互组件**（`src/components/ai/`）：
  - `TriageAgentPanel.vue`：患者 AI 分诊导诊、LangGraph 节点轨迹展示与两阶段挂号确认；
  - `PrescriptionAgentPanel.vue`：医生处方 AI 安全审核、DDI/过敏拦截与复核确认；
  - `MedicalRecordAgentPanel.vue`：门诊病历 AI 聚合生成与归档确认；
  - `AiToolTracePanel.vue`：Spring AI Tool Calling 审计轨迹可视化。
- **AI 运营驾驶舱**（`src/components/workspaces/AiOpsDashboard.vue`）：
  - 按需按模块引入 Apache ECharts 5.6，渲染 6 大 KPI 指标卡与 4 张响应式图表（场景分布、处方风险分布、科室分布、AI 模式与降级率）；
  - 实时展示 Resilience4j 熔断/限流状态、Spring AI MCP Server 工具清单，支持切换“演示预览”模式。
- **实时通信**：支持 WebSocket（`/ws/notifications`）站内通知推送与 SSE（`EventSource`）AI 流式输出。

## 目录结构

```text
frontend/
├── src/
│   ├── api/                 Axios 封装（http.ts）与全业务 API 契约（services.ts）
│   ├── components/
│   │   ├── ai/              三大 AI Agent 交互面板
│   │   ├── common/          表格、患者摘要、证据抽屉、通知中心、AI 工具轨迹面板
│   │   └── workspaces/      各角色业务工作台（含 AiOpsDashboard.vue）
│   ├── config/menu.ts       角色、权限码与路由菜单配置
│   ├── router/index.ts      路由与权限守卫
│   ├── stores/              Pinia 状态（auth、workflow、notification）
│   ├── views/               登录页、主壳布局、无权限页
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
```
