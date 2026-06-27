# Meilingluo 个人团队开发管理规范

本文档定义 Meilingluo 在 `SWT2-2/MedicalHealth` 项目中的个人开发、测试、分支管理和 Docker 验证规则。目标是在不影响团队 `main` 稳定性的前提下，允许个人多分支、多 worktree 并行开发，并在确认无误后再逐级合并。

## 1. 分支定位

### 团队稳定分支

- `main` 是团队稳定主分支。
- `main` 只接收已经充分测试、确认可交付的改动。
- 除非 Meilingluo 明确要求，不允许直接向 `main` commit、push、merge、rebase 或创建合并请求。

### 个人集成主分支

- `meilingluo-fix` 是 Meilingluo 的个人集成主分支。
- 对 Meilingluo 个人开发而言，`meilingluo-fix` 等价于个人版 `main`。
- 所有确认通过的个人功能分支，先合并到 `meilingluo-fix`。
- 只有当 `meilingluo-fix` 整体验证稳定后，才考虑向团队 `main` 发起 PR 或合并请求。

### 个人功能分支

- 每个独立任务必须从最新的 `origin/meilingluo-fix` 新建功能分支。
- 分支命名格式：

```text
meilingluo/<task-name>
```

示例：

```text
meilingluo/patient-login
meilingluo/docker-rebuild
meilingluo/ui-cleanup
meilingluo/fix-502
```

## 2. Worktree 使用规则

### 基本原则

- worktree 是工作目录，不是分支。
- 每个 worktree 必须绑定到一个明确的 Git 分支。
- 不允许在不清楚当前分支的 worktree 中直接修改、提交或推送。

### 开始工作前必须确认

每次进入 worktree 后，先执行：

```powershell
git status --short --branch
git branch --show-current
git fetch origin
```

需要确认：

- 当前 worktree 绑定的分支是否符合任务要求。
- 工作区是否干净。
- 是否有未提交改动。
- 当前分支是否落后于远端。

在准备“回收功能分支并合并回 `meilingluo-fix`”前，额外必须确认：

- 当前功能分支是否已经 `git fetch origin`。
- `origin/meilingluo-fix` 相对当前功能分支是否有新提交。
- 如果 `origin/meilingluo-fix` 已前进，必须先把这些变化合入当前功能分支并重新验证，再提交、推送和合并。

### 新建任务 worktree 推荐流程

```powershell
cd E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth
git fetch origin
git worktree add ..\SWT2-2-MedicalHealth-<task-name> -b meilingluo/<task-name> origin/meilingluo-fix
```

示例：

```powershell
git worktree add ..\SWT2-2-MedicalHealth-patient-login -b meilingluo/patient-login origin/meilingluo-fix
```

## 3. 日常开发流程

### 1. 从个人主分支创建功能分支

```powershell
git fetch origin
git checkout -b meilingluo/<task-name> origin/meilingluo-fix
```

### 2. 开发与本地验证

开发期间可以多次提交。提交应该小而清晰，避免一次提交混入多个无关主题。

补充原则：

- 按“独立逻辑边界”拆提交，而不是机械地为了多次提交而拆分。
- 如果一组改动只有一个原子目的，例如“修复同一根因并补对应回归测试”，保持为一个清晰提交通常优于硬拆成多个半成品提交。
- 只有当改动之间可以独立评审、独立回滚、独立验证时，才拆成多个提交。
- 非紧急任务开始开发前，必须在任务 instructions 中写出预期提交拆分计划。计划可以随执行调整，但调整原因应追加记录。
- 任务执行过程中形成可独立验证的逻辑边界后，应及时提交，不要把多个已经完成的边界长期堆在工作区等待最后一次性提交。
- 如果一次任务改动跨越文档、前端状态/API、页面接入、后端、测试或 Docker 配置等多个边界，默认应拆成多个提交。
- 单次提交应能用一句话说明目的，并尽量能单独通过相关验证。不能独立编译或会造成明显半成品状态的拆分不应提交。
- 收尾汇报前必须说明当前未提交改动是否为 0；如果仍有未提交改动，必须说明为什么暂不提交以及剩余文件清单。
- 如果用户要求“完成后提交”，Agent 不能只停留在工作区改动状态。除非验证失败或用户明确暂停，必须按提交拆分计划完成本地提交；未经授权仍不得 push。

推荐提交格式：

```text
fix(frontend): repair patient login feedback
feat(patient): add portal billing panel
chore(docker): narrow frontend rebuild scope
docs(workflow): document branch policy
```

### 3. 推送功能分支

```powershell
git push -u origin meilingluo/<task-name>
```

### 4. 测试确认前禁止合并

在 Meilingluo 明确确认测试通过前：

- 不允许合并到 `meilingluo-fix`。
- 不允许合并到 `main`。
- 不允许删除远端分支。
- 不允许 force push。

### 5. 测试确认后合并到个人主分支

```powershell
git checkout meilingluo-fix
git pull origin meilingluo-fix
git merge meilingluo/<task-name>
git push origin meilingluo-fix
```

如果只需要某几个提交，可以使用 cherry-pick：

```powershell
git checkout meilingluo-fix
git pull origin meilingluo-fix
git cherry-pick <commit-id>
git push origin meilingluo-fix
```

如果本地 `meilingluo-fix` worktree 存在无关未提交改动，不要直接在该脏工作区合并。应改用干净的临时集成 worktree：

```powershell
cd E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth
git fetch origin
git worktree add --detach ..\SWT2-2-MedicalHealth-merge-<task-name> origin/meilingluo-fix
git -C ..\SWT2-2-MedicalHealth-merge-<task-name> merge --ff-only meilingluo/<task-name>
git -C ..\SWT2-2-MedicalHealth-merge-<task-name> push origin HEAD:meilingluo-fix
git worktree remove ..\SWT2-2-MedicalHealth-merge-<task-name>
git worktree prune
```

这样做的目的：

- 不把主工作区里的无关改动卷入合并。
- 让“集成合并”与“用户本地未提交工作”隔离。
- 允许本地 `meilingluo-fix` 暂时落后于远端；只要这是为了保护无关改动，这是可接受状态，但必须在汇报里明确说明。

## 4. 合并策略

### 功能分支合入个人主分支

优先使用普通 merge：

```powershell
git merge meilingluo/<task-name>
```

适用场景：

- 一个功能分支整体都要保留。
- 希望保留功能分支开发历史。

如果当前任务只是让 `meilingluo-fix` 指向功能分支的最新提交，且 `origin/meilingluo-fix` 是功能分支的祖先，优先使用 `--ff-only` 快进合并，避免制造无意义的 merge commit。

### 只挑选部分改动

使用 cherry-pick：

```powershell
git cherry-pick <commit-id>
```

适用场景：

- 功能分支里有部分实验性提交不想带入。
- 只想保留某个修复。
- 多个 worktree 并行开发时，需要把稳定提交挑进 `meilingluo-fix`。

### 避免从 main 回合并到 meilingluo-fix

一般情况下，不要把 `main` merge 回 `meilingluo-fix`。

原因：

- 如果 `main` 里包含某次误合并的 revert commit，合并回个人分支可能抵消个人分支上的功能改动。
- 如果确实需要同步 `main` 的新变化，应先分析提交图，再决定 merge、rebase 或 cherry-pick。

## 5. Push 与远端操作规则

### 默认允许

- 推送个人功能分支：

```powershell
git push -u origin meilingluo/<task-name>
```

- 推送个人集成分支：

```powershell
git push origin meilingluo-fix
```

### 默认禁止

除非 Meilingluo 明确授权，禁止执行：

```powershell
git push origin main
git push --force
git push --force-with-lease
git branch -D <branch>
git push origin --delete <branch>
git reset --hard
git rebase origin/main
```

### 删除分支要求

删除本地或远端分支前，必须说明：

- 要删除的分支名。
- 是否已经合并。
- 是否有未推送提交。
- 删除后是否还能恢复。

### 回收 worktree 要求

功能 worktree 回收与分支删除不是一回事。

- 用户只要求“回收工作区”时，只删除 worktree，不删除本地分支或远端分支。
- 删除 worktree 后执行 `git worktree prune`，清理残留元数据。
- 如果 `git worktree remove` 后目录已消失，但 `git worktree list` 仍显示旧项，先执行 `git worktree prune`，不要误判为删除失败。
- 只有在用户明确要求删除分支时，才继续删除本地或远端分支。

## 6. Docker 测试规则

### 最小化重建原则

Docker 测试必须优先做最小化重建：

- 只重建受影响服务。
- 不重建无关服务。
- 不删除数据库卷。
- 不执行 `docker compose down -v`。
- 不清理全局镜像或缓存，除非明确要求。

### 前端变更

只重建前端：

```powershell
docker compose --env-file E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth\.env -p swt2-2-medicalhealth build frontend
docker compose --env-file E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth\.env -p swt2-2-medicalhealth up -d --no-deps frontend
```

### 后端单服务变更

只重建对应服务，例如：

```powershell
docker compose --env-file E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth\.env -p swt2-2-medicalhealth build patient-service
docker compose --env-file E:\Dev\Projects\MedicalHealth\SWT2-2-MedicalHealth\.env -p swt2-2-medicalhealth up -d --no-deps patient-service
```

### 后端公共 Dockerfile 或 compose 变更

如果 `backend-services/Dockerfile` 或后端 compose 公共配置改变，才考虑重建多个后端服务。

即便如此，也不重建 `mysql`，不删除数据卷。

## 7. 测试与验收要求

每次任务完成前至少报告：

- 当前分支。
- 提交列表。
- 是否已推送。
- 是否已合并。
- 构建结果。
- Docker 更新范围。
- 手动或接口验证结果。

前端任务推荐至少执行：

```powershell
npm run build
```

涉及登录、注册、支付、挂号等链路时，必须补充接口级验证或浏览器验证。

## 8. 误操作恢复规则

### 误合并到 main

优先使用 revert，不使用 force push：

```powershell
git revert -m 1 <merge-commit>
git push origin main
```

说明：

- `-m 1` 表示保留 main 作为主线父提交。
- 这种方式不会改写远端历史，团队成员更容易同步。

### 误推个人分支

如果只是推错个人分支，优先新建正确分支并保留旧分支为备份，例如：

```powershell
git branch meilingluo/<old-backup-name> <old-branch>
git push origin meilingluo/<old-backup-name>
git branch -m <old-branch> meilingluo/<new-name>
git push -u origin meilingluo/<new-name>
```

删除旧远端分支前必须确认。

## 9. Agent 协作基准提示词

给任何开发 Agent 的统一提示词：

```text
团队 `main` 不动。我的个人集成分支是 `meilingluo-fix`。所有新任务先从最新 `origin/meilingluo-fix` 创建 `meilingluo/<task>` 功能分支，开发和测试都在功能分支完成。未获我确认前，不合并回 `meilingluo-fix`，不推送或合并到 `main`。确认通过后，只合并/推送到 `meilingluo-fix`。操作前必须检查当前分支、工作区状态和远端状态；禁止擅自 reset、force push、删除分支或覆盖未提交改动。Docker 测试只做最小化重建。
```

## 10. 当前推荐工作模型

推荐长期保持以下结构：

```text
origin/main              团队稳定主分支
origin/meilingluo-fix    Meilingluo 个人集成主分支
origin/meilingluo/*      Meilingluo 个人功能分支
```

开发节奏：

```text
origin/meilingluo-fix
  -> meilingluo/task-a
  -> meilingluo/task-b
  -> meilingluo/task-c

确认通过后：

meilingluo/task-a -> meilingluo-fix
meilingluo/task-b -> meilingluo-fix

最终稳定后：

meilingluo-fix -> main
```

## 11. 最重要的红线

1. 不直接动 `main`。
2. 不 force push。
3. 不覆盖未提交改动。
4. 不删除数据库卷。
5. 不把未测试功能合入 `meilingluo-fix`。
6. 不把未确认的 `meilingluo-fix` 合入 `main`。
