# 开发指南与提交规范

开源仓库完整地址：https://github.com/SWT2-2/MedicalHealth

## 1. 开发原则

- 保持目录结构清晰，业务代码、数据库脚本、文档和构建产物分离。
- 新功能应包含必要的接口校验、异常处理、权限控制和回归测试。
- 不提交真实密钥、个人本机配置、依赖缓存和构建输出。
- 提交前运行与改动范围匹配的测试或构建命令。

## 2. 目录职责

| 目录 | 说明 |
| --- | --- |
| `backend-services/` | Spring Boot 3 多模块微服务，包含认证、患者、挂号、门诊、收费、AI 等服务 |
| `frontend/` | Vue 3 + Vite Web 前端 |
| `harmony/` | HarmonyOS ArkTS 患者端演示模块 |
| `database/` | 数据库脚本、人大金仓兼容脚本与示例服务 |
| `docs/` | 项目简介、部署指南、开发指南、交付文档 |
| `scripts/` | 打包、检查等辅助脚本 |

## 3. 分支与提交规范

建议采用小步提交，避免期末集中一次性提交。分支命名建议：

```text
feature/<module>-<short-name>
fix/<module>-<short-name>
docs/<topic>
chore/<topic>
```

Commit message 建议使用如下格式：

```text
type(scope): concise description
```

常用 `type`：

- `feat`：新增功能
- `fix`：缺陷修复
- `docs`：文档修改
- `test`：测试相关
- `refactor`：不改变行为的代码重构
- `chore`：构建、依赖、脚本等维护工作

示例：

```text
feat(outpatient): add AI suggestion draft confirmation
fix(frontend): prevent patient session from leaking across roles
docs(delivery): add deployment and packaging guide
```

## 4. 成员提交记录检查

评审时可通过以下命令查看所有可见作者及提交数量：

```bash
git shortlog -sne --all
```

当前仓库历史中可见的主要提交身份包括：

| Git 作者身份 | 可见提交情况 | 主要参与方向 |
| --- | --- | --- |
| `ChuXun` / `chuyuxun` / `ChuXunYu` | 有连续功能、修复和界面优化提交 | 后端微服务、前端诊疗流程、部署联调 |
| `meilingluo` / `meilingrl` / `江玲于奈` | 有前端修复、工作流验证和文档记录提交 | 前端诊疗操作、登录会话、联调验证 |
| `Codex` | 自动化辅助提交，不计入课程组员身份 | 文档、检查、辅助修复 |

提交前请确认实际组员姓名、GitHub 账号和邮箱已绑定，必要时在 GitHub 个人资料或课程提交说明中解释同一成员的多个 Git 作者别名。

## 5. 成员分工

| 成员/账号 | 分工 |
| --- | --- |
| ChuXun / chuyuxun / ChuXunYu | 后端微服务设计与实现、诊疗闭环流程、Docker Compose 部署、前端页面优化 |
| meilingluo / meilingrl / 江玲于奈 | 前端业务操作修复、医生端处方与医嘱交互、跨角色流程验证、联调记录 |
| 全体成员 | 代码审查、功能自测、文档维护、最终打包验收 |

如课程要求填写真实姓名和学号，请在提交平台的说明表中补充；仓库文档中保留 GitHub 账号用于对应可见 commit 记录。

## 6. 提交前检查清单

后端：

```bash
cd backend-services
./mvnw clean test
```

前端：

```bash
cd frontend
npm install
npm run build
```

仓库状态：

```bash
git status --short
git shortlog -sne --all
```

源码打包：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/package-source.ps1
```

## 7. 代码质量要求

- Controller 层只处理请求响应与权限边界，业务规则放入 application/domain 层。
- DTO 使用明确字段名和校验约束，避免直接暴露实体内部状态。
- 跨服务调用应通过配置化 URL、服务令牌和清晰的错误处理完成。
- 前端组件保持业务状态单向流转，避免在多个页面复制同一份请求逻辑。
- 数据库迁移脚本按版本递增命名，避免修改已发布迁移文件。
