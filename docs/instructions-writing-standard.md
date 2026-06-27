# Instructions 编写与维护规范

本文档定义 `E:\Dev\Projects\MedicalHealth\docs\instructions` 的使用方式。该目录用于保存 Meilingluo 给不同 Agent、不同任务、不同 worktree 分发的提示词与执行约束。

目标是让多 Agent、多分支开发时有清晰上下文，但不把流程做重。每个任务只需要补充一份简短、可追踪的 instructions 文档即可。

## 1. 目录定位

目录：

```text
E:\Dev\Projects\MedicalHealth\docs\instructions
```

用途：

- 保存每次任务的 Agent 提示词。
- 保存任务分发时的约束、分支、worktree、测试要求。
- 保存子 Agent 或并行 Agent 的职责划分。
- 作为后续复盘、追踪和继续开发的上下文来源。

该目录不是正式需求文档目录，不替代 `docs` 下的需求、设计或团队开发规范。

## 2. 基本原则

1. 先写 instructions，再开发。
2. instructions 要轻量，不写长篇设计。
3. 每份 instructions 必须标明时间、分支、worktree、任务目标。
4. 每份 instructions 必须明确禁止事项，尤其是不要动 `main`。
5. 如果 Agent 要把任务分发给其他 Agent，必须把分发提示词写入对应 instructions 文件。
6. 开发过程中如果任务目标、分支、测试方式发生变化，应追加记录，不要覆盖历史。
7. instructions 可以不完美，但必须能让下一位 Agent 明白“现在要做什么、在哪个分支做、不能做什么”。

## 3. 每次任务的强制动作

每个 Agent 在开始开发前，必须先执行：

```powershell
git status --short --branch
git branch --show-current
git fetch origin
```

然后在 `docs/instructions` 下新增或更新本次任务文件。

文件写好后，再开始读取代码、修改文件、构建或重建 Docker。

## 4. 文件命名规范

推荐命名：

```text
YYYYMMDD-HHMM-<short-task-name>.md
```

示例：

```text
20260625-1120-patient-login.md
20260625-1305-docker-frontend-rebuild.md
20260626-0915-billing-flow-fix.md
```

要求：

- 时间使用本地时间，精确到分钟。
- `<short-task-name>` 使用英文短横线。
- 一个任务一个文件。
- 如果同一任务多轮继续，在原文件末尾追加“执行记录”，不要新建多个近似文件。

## 5. 标准模板

每份 instructions 建议使用以下模板：

```markdown
# <任务标题>

## 元信息

- 创建时间：YYYY-MM-DD HH:mm
- 创建者：<Agent 或用户>
- 当前 worktree：<绝对路径>
- 当前分支：<branch>
- 目标集成分支：meilingluo-fix
- 禁止触碰分支：main
- 关联任务：<用户原始请求摘要>

## 任务目标

用 3-6 条说明本次要完成什么。

## 开发边界

- 允许修改：
  - <路径或模块>
- 禁止修改：
  - <路径或模块>
- 不确定时先记录，不擅自扩大范围。

## Git 规则

- 从 `origin/meilingluo-fix` 创建或确认当前功能分支。
- 不 push `main`。
- 不 merge 到 `main`。
- 未经用户确认，不 merge 回 `meilingluo-fix`。
- 禁止 force push。

## 预期提交拆分

- `<commit message>`：<包含的逻辑边界和预期验证>
- 如果任务过程中拆分计划变化，在执行记录中追加原因。

## Docker / 测试规则

- 只重建受影响服务。
- 不删除数据库卷。
- 不执行 `docker compose down -v`。
- 本次预期验证命令：
  - `<command>`

## Agent 分工提示词

如果没有分发给子 Agent，写“无”。

如果分发，请粘贴给子 Agent 的完整提示词。

## 执行记录

### YYYY-MM-DD HH:mm

- 已确认当前分支：
- 已完成：
- 待确认：
- 风险：
```

## 6. Agent 分发提示词规范

如果主 Agent 要创建多个子 Agent 或让不同 Agent 分头处理，必须在 instructions 文件中写清楚每个 Agent 的提示词。

提示词应该包含：

- 角色：这个 Agent 负责什么。
- 输入：要读取哪些文档、代码、日志。
- 输出：只输出结论、补丁、测试结果，还是写文件。
- 禁止：不能修改哪些文件，不能执行哪些 Git 操作。
- 验收：如何判断任务完成。

示例：

```text
你是患者端登录链路检查 Agent。
请只读取 docs/1_requirements.md、frontend/src/views/LoginView.vue、frontend/src/stores/auth.ts、frontend/src/api/services.ts 和 patient-service/auth-service 登录相关代码。
你的任务是判断患者端登录失败是前端协议问题、后端逻辑问题，还是默认账号数据问题。
不要修改文件，不要执行 git commit，不要 push。
输出：问题结论、证据路径、建议修改点。
```

## 7. 执行记录要求

每次 Agent 开始、暂停、完成或改变方向时，应在同一 instructions 文件末尾追加一段执行记录。

格式：

```markdown
### YYYY-MM-DD HH:mm

- 操作人：<Agent>
- 当前分支：<branch>
- 当前状态：进行中 / 已完成 / 阻塞 / 等待用户测试
- 已做事项：
  - ...
- 下一步：
  - ...
- 注意事项：
  - ...
```

不要删除旧记录。旧记录如果错误，可以追加更正说明。

## 8. 与分支规范的关系

instructions 文件必须遵守：

```text
docs/meilingluo-development-management.md
```

核心规则：

- 团队 `main` 不动。
- Meilingluo 的个人集成分支是 `meilingluo-fix`。
- 新任务从 `origin/meilingluo-fix` 创建 `meilingluo/<task>` 功能分支。
- 未经用户确认，不合并回 `meilingluo-fix`。
- 未经用户明确要求，不推送或合并到 `main`。

## 9. 轻量维护方式

为了避免流程过重，只要求做到以下最低标准：

1. 每个任务一个 instructions 文件。
2. 文件开头写清楚时间、分支、worktree、任务目标。
3. 文件中写清楚不能动 `main`。
4. 如果分发给子 Agent，把提示词写进去。
5. 每次关键状态变化追加一条执行记录。

不要求：

- 不要求多轮审查。
- 不要求复杂表格。
- 不要求每个小命令都记录。
- 不要求把完整代码分析写进 instructions。
- 不要求替代 commit message 或 PR 描述。

## 10. 推荐给 Agent 的固定开场提示

后续给 Agent 分发任务时，可以直接附上：

```text
开始前请先读取并遵守：
1. docs/meilingluo-development-management.md
2. docs/instructions-writing-standard.md

本任务必须先在仓库的 `docs/instructions` 下新增或更新一份 instructions 文件，记录创建时间、当前 worktree、当前分支、任务目标、禁止事项和测试要求，然后再开始开发。

团队 main 分支禁止直接修改、push 或 merge。我的个人集成分支是 meilingluo-fix。新任务应从 origin/meilingluo-fix 创建 meilingluo/<task> 功能分支。未经我确认，不要合并回 meilingluo-fix。
```
