# 管理员模块工程化修复

## 元信息

- 创建时间：2026-06-26 11:45
- 创建者：Codex
- 当前 worktree：/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth-admin-workspace-repair
- 当前分支：meilingluo/admin-workspace-repair
- 目标集成分支：meilingluo-fix
- 禁止触碰分支：main
- 关联任务：修复管理员模块导航、基础资料、处方模板、知识库/RAG、AI 排班、Prompt 模板、权限账号和运维事件，不新增 admin harness。

## 任务目标

- 管理员默认入口调整为基础资料或清晰管理入口，不再默认全流程总览。
- 按管理员职责重组导航，移除无意义空入口。
- 复用已有后端接口接通基础资料、员工账号岗位权限、处方模板、Prompt/RAG、AI 排班和运维事件。
- 禁止假成功；缺失后端能力时显示错误、禁用状态或能力未就绪。
- 补齐必要的前端 API、类型、状态和 Element Plus UI 交互。

## 开发边界

- 允许修改：
  - frontend/src/config/menu.ts
  - frontend/src/views/ShellLayout.vue
  - frontend/src/components/workspaces/CatalogWorkspace.vue
  - frontend/src/components/workspaces/AiWorkspace.vue
  - frontend/src/components/workspaces/OpsWorkspace.vue
  - frontend/src/api/services.ts
  - frontend/src/types.ts
  - 相关 Pinia store
  - 必要的 catalog-service、ai-service、auth-service、ops-service 小型 DTO 或接口补齐
- 禁止修改：
  - main 分支
  - 患者、医生、药房、收费员等无关工作台
  - Docker 数据卷和生产无关配置
- 不确定时先记录，不擅自扩大范围。

## Git 规则

- 当前分支从 `origin/meilingluo-fix` 创建。
- 不 push `main`。
- 不 merge 到 `main`。
- 未经用户确认，不 merge 回 `meilingluo-fix`。
- 禁止 force push。
- 完成后提交并推送 `meilingluo/admin-workspace-repair`。

## Docker / 测试规则

- 只重建受影响服务。
- 不删除数据库卷。
- 不执行 `docker compose down -v`。
- 本次预期验证命令：
  - `node tools/agent-harness/src/cli.mjs guard --task admin-workspace-repair --mode parallel`
  - `node tools/agent-harness/src/cli.mjs verify --module pharmacy --fail-on-warn`
  - `cd frontend && npm run build`
  - 如修改后端，运行受影响服务 targeted test

## Agent 分工提示词

无。

## 执行记录

### 2026-06-26 11:45

- 操作人：Codex
- 当前分支：meilingluo/admin-workspace-repair
- 当前状态：进行中
- 已做事项：
  - 已读取 AGENTS.md 和三份必读项目文档。
  - 已读取 medicalhealth-frontend-reconnector skill 和 role closure checklist。
  - 已从 `origin/meilingluo-fix` 创建独立 worktree。
  - 已运行 workflow guard，结果通过。
- 下一步：
  - 盘点需求/设计文档中的管理员相关内容。
  - 盘点前后端现有接口和页面后进行最小修复。
- 注意事项：
  - 本任务不新增 admin harness。
  - 缺失能力必须显示未就绪，不允许假成功。

### 2026-06-26 12:46

- 操作人：Codex
- 当前分支：meilingluo/admin-workspace-repair
- 当前状态：已完成开发，待提交推送
- 已做事项：
  - 管理员菜单重组为基础资料、医生/排班、权限账号/岗位管理、处方模板、知识库/RAG、Prompt 模板、AI 排班、运维事件。
  - 前端 API 和类型补齐 catalog/auth/ai/ops 管理端真实接口。
  - Catalog、AI、Ops 管理页改为真实接口驱动，危险操作增加确认或原因输入。
  - 处方模板发布语义后端缺失，前端显示发布未就绪，不假成功。
  - 已复跑 workflow guard，结果通过。
  - 已使用 Node 24.16.0 运行前端 build，结果通过。
  - 已运行 pharmacy harness `verify --module pharmacy --fail-on-warn`，结果通过。
- 下一步：
  - 提交并推送 `meilingluo/admin-workspace-repair`。
- 注意事项：
  - 本轮未修改后端代码，targeted 后端测试不适用。
  - 前端 build 需 Node 20.19+；WSL 默认 Node 18.19.1 会触发 Vite 运行时失败。
