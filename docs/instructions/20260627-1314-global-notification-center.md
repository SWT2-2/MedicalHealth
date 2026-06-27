# 删除总览按钮并补全全局通知中心

## 元信息

- 创建时间：2026-06-27 13:14
- 创建者：Codex
- 当前 worktree：/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth-global-notification-center
- 当前分支：meilingluo/global-notification-center
- 目标集成分支：meilingluo-fix
- 禁止触碰分支：main
- 关联任务：删除登录后页面右上角“总览”按钮，并将“通知”改为全局统一通知中心。

## 任务目标

- 删除 ShellLayout 右上角“总览”按钮，不新增假 dashboard。
- 保留并强化右上角“通知”入口，支持未读角标和全局通知中心弹层。
- 新建独立 notificationStore，避免继续把全局通知塞进 workflowStore。
- 扩展通知 REST API 封装，接入列表、补拉和标记已读能力，并给 WebSocket 留入口。
- 统一患者门户局部通知展示的数据来源，避免维护两套不一致通知列表。
- 审查后端 notification-service 是否已支撑前端需求，非必要不新增重复接口。

## 开发边界

- 允许修改：
  - frontend/src/views/ShellLayout.vue
  - frontend/src/stores/notification.ts
  - frontend/src/api/services.ts
  - frontend/src/components/common/ 或 frontend/src/components/notifications/
  - 与患者门户通知展示统一数据源直接相关的前端文件
  - 必要的 notification-service DTO、鉴权或测试文件
- 禁止修改：
  - main 分支
  - 与患者登录验证码修复无关的患者登录代码
  - 数据库卷、真实密钥、无关业务模块
- 不确定时先记录，不擅自扩大范围。

## Git 规则

- 从 `origin/meilingluo-fix` 创建或确认当前功能分支。
- 不 push `main`。
- 不 merge 到 `main`。
- 未经用户确认，不 merge 回 `meilingluo-fix`。
- 禁止 force push。

## 预期提交拆分

- `docs(workflow): tighten commit hygiene for agent tasks`：提交文档规范、任务 instructions 和 chunk size 风险说明。
- `feat(frontend): add global notification store and center`：提交通知类型、API、notificationStore 和全局通知中心组件。
- `feat(frontend): wire global notifications into shell and patient portal`：提交 Shell 删除“总览”、通知角标、患者门户统一数据源和 workflowStore 通知清理。

## Docker / 测试规则

- 只重建受影响服务，预计优先只重建 frontend。
- 如后端有改动，再定向测试并重建 notification-service。
- 不删除数据库卷。
- 不执行 `docker compose down -v`。
- 运行级验证必须确认实际发布端口，不假设默认端口。
- 本次预期验证命令：
  - `cd frontend && npm run build`
  - 如有后端改动，运行 notification-service 相关 Maven 定向测试
  - Windows Docker CLI 定向 `docker compose build frontend`
  - Windows Docker CLI 定向 `docker compose up -d --no-deps frontend`
  - `docker compose ps` 确认真实端口

## Agent 分工提示词

无。

## 执行记录

### 2026-06-27 13:14

- 操作人：Codex
- 当前分支：meilingluo/global-notification-center
- 当前状态：进行中
- 已做事项：
  - 已读取项目三份必读文档。
  - 已执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 已发现原主 worktree `meilingluo-fix` 有患者登录相关未提交改动，未在该 worktree 开发。
  - 已从最新 `origin/meilingluo-fix` 创建独立 worktree 和功能分支。
- 下一步：
  - 审查通知前后端现有实现。
  - 实现全局通知中心并运行代码级、Docker、运行级验证。
- 注意事项：
  - 未经用户确认，不合并回 `meilingluo-fix`。
  - 不 force push，不删除数据库卷。

### 2026-06-27 13:39

- 操作人：Codex
- 当前分支：meilingluo/global-notification-center
- 当前状态：已完成实现与验证，等待用户确认是否提交/推送/合并
- 已做事项：
  - 删除 ShellLayout 右上角“总览”按钮。
  - 新增独立 `notificationStore`、全局 `NotificationCenter` 抽屉、未读角标、列表/补拉/标记已读动作。
  - 扩展前端通知 API：`GET /api/notifications`、`GET /api/notifications/pull`、`PATCH /api/notifications/read`。
  - 患者门户“实时通知”改为读取全局 notificationStore，workflowStore 不再维护通知列表。
  - 审查 notification-service：现有 DTO 与账号隔离满足本阶段需求，后端未改动。
  - `origin/meilingluo-fix` 任务中途前进后，已快进合入最新基线 `c2ba3c3` 并重新验证。
- 验证结果：
  - `source ~/.nvm/nvm.sh && nvm use 24.16.0 && npm run build` 通过。
  - Windows Docker CLI 定向 `docker compose build frontend` 通过。
  - Windows Docker CLI 定向 `docker compose up -d --no-deps frontend` 通过。
  - 实际端口：frontend `15173`，api-gateway `18080`，mysql `13306`。
  - `GET http://localhost:18080/actuator/health` 返回 `UP`。
  - DOCTOR 与 ADMIN 真实登录 API 验证通过。
  - 通过 notification-service 内部发布接口构造 DOCTOR 测试通知，列表可见，标记已读成功，随后已清理测试通知和 cursor。
  - served 前端 JS 验证：“总览”不存在，“通知中心/全部已读/标记已读”存在。
- 注意事项：
  - 未安装浏览器自动化库，未做真实浏览器点击录屏；运行验证覆盖了真实 Docker 前端产物、真实登录 API、真实通知读写接口。
  - 构建存在既有 Rolldown `@vueuse/core` pure annotation 警告和 chunk size 警告，不阻塞构建。

### 2026-06-27 14:04

- 操作人：Codex
- 当前分支：meilingluo/global-notification-center
- 当前状态：按用户反馈补充提交规范并准备本地提交
- 已做事项：
  - 已强化 `docs/meilingluo-development-management.md` 中的提交拆分要求。
  - 已更新 `docs/instructions-writing-standard.md` 模板，要求记录预期提交拆分。
  - 已新增 `docs/frontend-chunk-size-risk-note.md` 记录 chunk size 警告风险。
  - 已在本任务 instructions 中补充实际提交拆分计划。
- 下一步：
  - 按文档/通知基础设施/页面接入三个逻辑边界进行本地提交。
  - 不 push，不 merge 回 `meilingluo-fix`。
