# 登录态过期与权限误判排查修复

## 元信息

- 创建时间：2026-06-28 10:54
- 创建者：Codex
- 当前 worktree：/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth-auth-session-permission-fix
- 当前分支：meilingluo/auth-session-permission-fix
- 目标集成分支：meilingluo-fix
- 禁止触碰分支：main
- 关联任务：排查刚登录后门诊医生端及其他角色页面弹出“无权访问”“未登录或已过期”的问题。

## 任务目标

- 定位刚登录后访问多角色页面触发“无权访问”“未登录或已过期”的根因。
- 优先检查前端登录态持久化、路由守卫、角色权限映射、菜单权限、API 401/403 响应处理。
- 必要时核对后端登录响应、JWT/角色字段、网关认证转发行为。
- 修复共享链路问题，避免只针对门诊医生端做点状绕过。
- 增加或运行合适的验证，证明至少门诊医生端链路恢复，并评估其他角色影响。

## 开发边界

- 允许修改：
  - `frontend/src` 中认证、路由、权限、请求拦截、角色工作台相关代码。
  - 必要的前端测试或类型定义。
  - 必要时修改后端认证/网关相关代码，但必须先给出证据。
- 禁止修改：
  - `main` 分支。
  - Docker 数据卷或真实 secrets。
  - 与登录态、权限、角色访问无关的业务功能。
- 不确定时先记录，不擅自扩大范围。

## Git 规则

- 当前任务分支从 `origin/meilingluo-fix` 创建：`meilingluo/auth-session-permission-fix`。
- 不 push `main`。
- 不 merge 到 `main`。
- 未经用户确认，不 merge 回 `meilingluo-fix`。
- 禁止 force push。

## 预期提交拆分

- `fix(frontend): stabilize auth session permission checks`：修复登录态/权限误判并补充验证。
- 如发现后端认证契约缺陷，追加独立提交并在执行记录说明原因。

## Docker / 测试规则

- 优先使用前端静态检查、单元测试或 targeted build。
- 如需 Docker 验证，按 `docs/docker-build-runbook-for-agents.md` 使用 Windows Docker CLI，并只重建受影响服务。
- 不删除数据库卷。
- 不执行 `docker compose down -v`。
- 本次预期验证命令：
  - `npm --prefix frontend run type-check`
  - `npm --prefix frontend run build`
  - 如需运行时验证，再用实际 Compose 端口核验登录与页面访问。

## Agent 分工提示词

无。

## 执行记录

### 2026-06-28 10:54

- 操作人：Codex
- 当前分支：meilingluo/auth-session-permission-fix
- 当前状态：进行中
- 已做事项：
  - 已读取项目要求的三个前置文档。
  - 已在原 worktree 发现 `meilingluo-fix` 存在无关未提交变更，因此创建独立功能 worktree。
  - 已确认新 worktree 当前分支和远端基线。
- 下一步：
  - 排查前端认证状态、路由守卫、权限映射、请求拦截器和门诊医生端路由。
- 注意事项：
  - 不触碰原 `meilingluo-fix` worktree 中已有未提交变更。

### 2026-06-28 11:02

- 操作人：Codex
- 当前分支：meilingluo/auth-session-permission-fix
- 当前状态：已完成本地修复，等待用户测试或后续提交/推送指令
- 已做事项：
  - 修复前端登录态保存逻辑，改为以服务端返回的 `activeRole`、`roles`、`expiresIn` 为准。
  - 修复过期本地 token 仍被 axios 自动带出的情况。
  - 增加 401 会话失效事件，清理 Pinia 会话并跳回登录页。
  - 增加短时间重复错误消息去重，降低多接口并发失败时的弹窗风暴。
  - 增加登录 redirect 和路由角色访问校验，避免刚登录某角色后被旧 redirect 带到其他角色页面触发 403。
  - 已合入最新 `origin/meilingluo-fix`，无冲突。
- 验证结果：
  - `npm exec -- vue-tsc -b`：通过。
  - `npm --prefix frontend run build`：未完成，Vite 阶段被当前 Node.js 18.19.1 阻断；Vite 8 要求 Node.js 20.19+ 或 22.12+。
- 下一步：
  - 在 Node 20.19+ 或 22.12+ 环境下重新执行 `npm --prefix frontend run build`。
  - 用户确认后可提交并推送功能分支。
- 注意事项：
  - 本次未执行 Docker 运行时验证。

### 2026-06-28 11:09

- 操作人：Codex
- 当前分支：meilingluo/auth-session-permission-fix
- 当前状态：验证完成，准备提交并按用户要求回收分支工作区
- 已做事项：
  - 将 `AuthState` 默认值改为工厂函数，避免 Pinia 复用同一个默认状态对象引用。
  - 验证过程补装的本地 `node_modules` 可选原生包未进入 Git；`frontend/package-lock.json` 副作用已恢复。
- 验证结果：
  - `npm exec -- vue-tsc -b`：通过。
  - `npm exec --package=node@22 -- node node_modules/vite/bin/vite.js build`：通过；仅有第三方 `@vueuse/core` pure annotation 和 chunk size 警告。
  - `git diff --check`：通过。
- 下一步：
  - 提交本功能分支。
  - 合并回 `meilingluo-fix`、推送并回收本 worktree。
