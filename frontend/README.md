# 智慧云脑诊疗平台前端

Vue 3 + TypeScript + Vite + Element Plus 单页应用，覆盖患者端、门诊医生、检查检验、处置、药房、收费员、管理端、通知与 AI 流式工作台。

## 启动

默认使用演示读模型，不要求后端网关启动：

```bash
npm install
npm run dev
```

浏览器访问 Vite 输出的地址，通常是 `http://localhost:5173`。

## 真实网关联调

后端 `api-gateway` 启动在 `8080` 后，关闭演示模式即可让 Axios 请求真实 `/api` 路径：

```bash
$env:VITE_DEMO_MODE="false"
$env:VITE_API_BASE_URL=""
npm run dev
```

`vite.config.ts` 已配置 `/api -> http://localhost:8080` 和 `/ws -> ws://localhost:8080` 代理。

## 验证

```bash
npm run build
npm run screenshots
```

截图输出到 `../deliverables/frontend/screenshots/frontend_*.png`，Playwright 报告输出到 `../deliverables/frontend/playwright-report`。

## 页面范围

- `/patient`：预问诊、智能分诊、挂号、费用、处方、取药、电子病历。
- `/doctor`：候诊叫号、接诊、AI 辅助诊断、医嘱确认、处方模板、AI 审核、病案归档。
- `/medical-tech`：检查检验任务、AI 初步报告、影像 AI 分析、最终结果回流。
- `/treatment`：处置任务、执行记录、更正、人工复核。
- `/pharmacy`：待发药、自动配药状态、发药、退药入口。
- `/cashier`：收费单、模拟支付、发票、退款、日结。
- `/admin`：基础资料、Prompt 模板、RAG 知识库、AI 排班、Ops。
- `/notifications`：WebSocket 通知、REST 补拉、AI SSE 流式状态。
