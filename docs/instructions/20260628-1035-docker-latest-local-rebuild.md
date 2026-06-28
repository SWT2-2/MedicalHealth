# Docker Latest Local Rebuild

## 元信息

- 创建时间：2026-06-28 10:35
- 创建者：Codex
- 当前 worktree：/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth
- 当前分支：meilingluo-fix
- 目标集成分支：meilingluo-fix
- 禁止触碰分支：main
- 关联任务：按当前最新 `meilingluo-fix` 代码启动 Docker，并局部重建更新服务供用户测试。

## 任务目标

- 确认当前 `meilingluo-fix` 与 `origin/meilingluo-fix` 同步。
- 使用 Windows Docker CLI 检查 Docker Desktop 和 Compose 配置。
- 按近期变更影响范围局部重建服务，不使用 `--no-cache`。
- 启动 Compose 项目并确认真实发布端口。
- 做基础健康检查后交给用户测试。

## 开发边界

- 允许修改：
  - `docs/instructions/20260628-1035-docker-latest-local-rebuild.md`
- 禁止修改：
  - `main` 分支
  - 业务代码
  - Docker 数据库卷
  - 真实 secrets 和 `.env`
- 不确定时先记录，不擅自扩大范围。

## Git 规则

- 当前任务在现有 `meilingluo-fix` 上执行 Docker 运行态操作。
- 不 push `main`。
- 不 merge 到 `main`。
- 不 force push。
- 本次不提交，除非用户另行要求记录提交。

## 预期提交拆分

- 无。本次仅新增/更新执行记录，不提交业务改动。

## Docker / 测试规则

- 使用 Windows Docker CLI：`E:\Scoop\shims\docker.cmd`。
- 优先 targeted rebuild，不使用 `--no-cache`。
- 不删除数据库卷。
- 不执行 `docker compose down -v`。
- 本次预期验证命令：
  - `docker compose config --quiet`
  - `docker compose build <affected services>`
  - `docker compose up -d <affected services>`
  - `docker compose ps`
  - `GET /actuator/health`
  - `GET frontend /`

## Agent 分工提示词

无。

## 执行记录

### 2026-06-28 10:35

- 操作人：Codex
- 当前分支：meilingluo-fix
- 当前状态：进行中
- 已做事项：
  - 已读取 Docker runbook、instructions 编写规范、Meilingluo 开发管理规范。
  - 已执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 当前分支为 `meilingluo-fix`，与 `origin/meilingluo-fix` 同步。
- 下一步：
  - 检查 Docker Desktop 和 Compose 配置。
  - 按近期代码影响范围定向重建并启动服务。
- 注意事项：
  - 不删除卷，不执行 `docker compose down -v`。

### 2026-06-28 10:41

- 操作人：Codex
- 当前分支：meilingluo-fix
- 当前状态：已完成，等待用户测试
- 已做事项：
  - 用户手动启动 Docker Desktop 后，`docker info` 已可连接 daemon。
  - `docker compose config --quiet` 通过。
  - 已执行 targeted build：`auth-service catalog-service patient-service registration-service billing-service outpatient-service medical-tech-service prescription-service pharmacy-service treatment-service medical-record-service api-gateway frontend`。
  - 构建退出码为 0，未使用 `--no-cache`。
  - 已执行 `docker compose up -d` 启动整套 Compose 服务。
  - 已确认所有服务处于 `Up` 状态，MySQL 为 `healthy`。
- 验证结果：
  - Frontend：`http://localhost:15173/` 返回 HTTP 200。
  - Gateway：`http://localhost:18080/actuator/health` 返回 HTTP 200，响应为 `{"status":"UP","groups":["liveness","readiness"]}`。
  - 实际端口：frontend `15173->80`，api-gateway `18080->8080`，MySQL `13306->3306`。
- 注意事项：
  - 默认端口 `5173` 和 `8080` 当前未发布；测试请使用本记录中的实际端口。
  - 未删除数据库卷，未执行 `docker compose down -v`。
  - 本任务仅新增执行记录文件，未修改业务代码。
