# Wave 1 Parallel Prompts

## 元信息

- 创建时间：2026-06-27 10:58
- 创建者：Codex
- 当前 worktree：/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth
- 当前分支：meilingluo/cleanup-harness-skills
- 目标集成分支：meilingluo-fix
- 禁止触碰分支：main
- 关联任务：为整个项目第一批大范围并行开发生成子 Agent prompts 和主 Agent 调度 prompt。

## 任务目标

- 在统一文件夹下生成第一批并行任务文档。
- 每个子任务文档只约束目标、边界、验证和交付，不写死实现方案。
- 生成主 Agent prompt，用于分发任务、管理并行分支、集成验证和收尾。
- 保持所有后续开发以最新 `origin/meilingluo-fix` 为基线。

## 开发边界

- 允许修改：
  - `docs/instructions/20260627-1058-wave1-parallel-prompts.md`
  - `docs/instructions/20260627-wave1-parallel-prompts/`
- 禁止修改：
  - 业务代码、测试代码、Docker 配置、数据库脚本。
- 不确定时先记录，不擅自扩大范围。

## Git 规则

- 本次仅编写任务提示文档，不提交、不推送。
- 不 push `main`。
- 不 merge 到 `main`。
- 未经用户确认，不 merge 回 `meilingluo-fix`。
- 禁止 force push。

## Docker / 测试规则

- 本次不重建 Docker 服务。
- 不删除数据库卷。
- 不执行 `docker compose down -v`。
- 本次预期验证命令：
  - `git status --short --branch`
  - `git branch --show-current`
  - `git fetch origin`
  - 只读检查生成文档。

## Agent 分工提示词

见 `docs/instructions/20260627-wave1-parallel-prompts/`。

## 执行记录

### 2026-06-27 10:58

- 操作人：Codex
- 当前分支：meilingluo/cleanup-harness-skills
- 当前状态：进行中
- 已做事项：
  - 已读取 `AGENTS.md` 入口要求和三份项目必读文档。
  - 已执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
- 下一步：
  - 生成第一批并行任务 prompt 文档和主 Agent prompt。
- 注意事项：
  - 当前工作区已有未跟踪文件 `docs/instructions/20260627-1014-module-triage-priority.md`。

### 2026-06-27 11:03

- 操作人：Codex
- 当前分支：meilingluo/cleanup-harness-skills
- 当前状态：已完成
- 已做事项：
  - 已创建 `docs/instructions/20260627-wave1-parallel-prompts/README.md`。
  - 已创建主 Agent 调度 prompt。
  - 已创建患者挂号、收费、医生、执行端、病案归档、harness 覆盖扩展六个子任务 prompt。
  - 已确认生成文件均位于统一文件夹下。
- 下一步：
  - 等待用户将 prompt 分发给对应 Agent。
- 注意事项：
  - 本次未修改业务代码、测试代码、Docker 配置或数据库脚本。

### 2026-06-27 11:05

- 操作人：主 Agent / Codex
- 当前分支：meilingluo-fix
- 当前状态：第一批并行开发调度启动
- 已做事项：
  - 已重新执行 `git status --short --branch`、`git branch --show-current`、`git fetch origin`。
  - 已确认当前主调度 worktree 切换到 `meilingluo-fix`，并以 `origin/meilingluo-fix` 作为所有子任务基线。
  - 已读取 `00-main-agent-dispatch.md` 与 `01` 至 `06` 六个子任务 prompt。
- 下一步：
  - 为六个子任务分别创建独立 worktree 和 `meilingluo/<task>` 分支。
  - 每个子 Agent 先在自己的 worktree 内新增或更新 `docs/instructions` 执行记录，再开展代码读取、修复和验证。
- 注意事项：
  - 未经用户确认，不合并回 `meilingluo-fix`，不触碰 `main`，不 force push，不删除数据库卷。
  - 涉及共享 DTO、共享 store、路由、认证、网关、数据库 migration、事件契约和 Compose 的改动必须先汇报主 Agent。

### 2026-06-27 11:12

- 操作人：主 Agent / Codex
- 当前分支：meilingluo-fix
- 当前状态：六个子任务已分发
- 已做事项：
  - 已从 `origin/meilingluo-fix` 创建六个独立 worktree 和 `meilingluo/<task>` 分支。
  - 已把本轮 wave1 prompt 文档复制到每个子 worktree，供子 Agent 在本地读取并追加执行记录。
  - 已启动六个 worker Agent：
    - Russell：`meilingluo/wave1-patient-registration`
    - Carson：`meilingluo/wave1-billing-cashier`
    - Averroes：`meilingluo/wave1-doctor-outpatient-prescription`
    - Hooke：`meilingluo/wave1-execution-medical-tech-treatment`
    - Dalton：`meilingluo/wave1-medical-record-archive-notification`
    - Heisenberg：`meilingluo/wave1-harness-coverage-extension`
- 下一步：
  - 等待各子 Agent 回报连接盘点、anti-fake、最小修复、验证命令和需主 Agent 协调项。
  - 对共享契约或跨模块冲突做串行协调，不让多个子任务同时抢改同一共享文件。
- 注意事项：
  - 本阶段未 push、未 merge、未触碰 `main`、未执行 Docker 操作、未删除数据库卷。

### 2026-06-27 11:29

- 操作人：主 Agent / Codex
- 当前分支：meilingluo-fix
- 当前状态：第一轮并行结果已收集，等待用户确认后再进入集成/复验
- 已做事项：
  - 已收集六个子 Agent 的第一轮结果，六个功能分支均本地提交、未 push、未 merge：
    - `meilingluo/wave1-patient-registration`：`32dd352 fix(frontend): close patient queue entry`
    - `meilingluo/wave1-billing-cashier`：`cb9c1be fix(frontend): harden billing cashier flow`
    - `meilingluo/wave1-doctor-outpatient-prescription`：`6801cc7 fix(frontend): tighten doctor prescription closure`
    - `meilingluo/wave1-execution-medical-tech-treatment`：`0b737b4 fix(frontend): close execution workspace workflow`
    - `meilingluo/wave1-medical-record-archive-notification`：`21d356e fix(medical-record): close archive notification loop`
    - `meilingluo/wave1-harness-coverage-extension`：`0873512 feat(harness): add wave1 coverage gates`
  - 已用只读 `git merge-tree` 做共享分支预检，确认 billing / doctor / execution / medical-record 在 `frontend/src/api/services.ts`、`frontend/src/stores/workflow.ts`、`frontend/src/types.ts`、`DoctorRecord.vue` 等共享前端文件上需要串行集成；doctor 与 medical-record 组合存在明确文本冲突标记。
- 待确认：
  - 是否进入串行集成分支或临时集成 worktree。
  - 是否先集成 harness 分支，让业务分支使用新增 patient/doctor/execution/medicalRecordArchive 模块复验。
  - 是否补 registration 退款终态事件闭环、患者只读队列查询、notification-service 通用 `CaseArchivedEvent` 消费。
- 风险：
  - 本机 Maven 正常测试受 JDK 21 限制，项目 enforcer 要求 JDK 17；部分子任务仅用 `-Denforcer.skip=true` 或未进入编译。
  - Docker/runtime smoke 尚未执行，当前结果主要来自代码路径、harness、前端 build 和局部测试。
  - 未经用户确认前仍不 push、不 merge 回 `meilingluo-fix`、不触碰 `main`、不删除数据库卷。
