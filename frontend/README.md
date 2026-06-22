# 智慧云脑诊疗平台前端

Vue 3 + TypeScript + Vite + Element Plus 单页应用，覆盖统一登录、患者门户、门诊医生、检查检验、处置、药房、收费员、管理端、通知与 AI 流式工作台。

## 启动

前端依赖后端网关提供真实 RESTful API 和 WebSocket 通道。请先启动 `backend-services` 中的 `api-gateway`，默认地址为 `http://localhost:8080`。

```bash
npm install
npm run dev
```

`vite.config.ts` 已配置 `/api -> http://localhost:8080` 和 `/ws -> ws://localhost:8080` 代理。生产环境可通过 `VITE_API_BASE_URL` 指定网关地址。

## 认证会话

- 员工登录调用 `POST /api/auth/login`，患者登录调用 `POST /api/patient/login`。
- 登录成功后保存后端返回的 `accessToken`、`refreshToken`、`user`、`roles`、`permissions`、`department`、`tenant`。
- 应用启动时通过 `GET /api/auth/me` 恢复会话。
- 访问令牌过期后调用 `POST /api/auth/refresh` 续期，续期失败会清理本地会话并返回统一登录页。

## 验证

```bash
npm run build
npm run screenshots
```

截图输出到 `../deliverables/frontend/screenshots/frontend_*.png`，Playwright 报告输出到 `../deliverables/frontend/playwright-report`。

## 页面范围

- `/login`：统一身份登录。
- `/identity`：多角色账号的工作身份选择。
- `/patient`：患者预问诊、分诊、费用、处方、取药、电子病历。
- `/doctor`：候诊叫号、接诊、AI 辅助诊断、医嘱确认、处方审核、病案归档。
- `/medical-tech`：检查检验任务、影像分析、初步报告、最终结果回流。
- `/treatment`：处置任务、执行记录、完成确认。
- `/pharmacy`：待发药队列、处方明细、发药确认。
- `/cashier`：收费单、支付确认、发票、退款、日结状态。
- `/admin`：Prompt 模板、AI 记录、Outbox / Inbox 聚合状态。
- `/notifications`：WebSocket 通知、REST 补拉、AI 流式片段状态。
