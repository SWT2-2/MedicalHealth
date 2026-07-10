# 最终提交与验收说明

开源仓库完整地址：https://github.com/SWT2-2/MedicalHealth

## 1. 最终提交内容

课程最终提交应包含：

- 源代码打包文件：`deliverables/MedicalHealth-source-YYYYMMDD.zip`
- 完整项目文档：根目录 `README.md` 与 `docs/` 目录
- 开源仓库地址：https://github.com/SWT2-2/MedicalHealth
- 可见的团队 commit 记录：通过 GitHub commits 页面或 `git shortlog -sne --all` 验证

## 2. 项目简介

MedicalHealth CloudClinic 是智慧门诊诊疗平台，提供患者登录、挂号候诊、医生接诊、AI 辅助、处方医嘱、医技治疗、收费结算、药房发药、病历归档、运营管理等完整流程。系统由 Spring Boot 微服务、Vue 前端、HarmonyOS 演示模块、数据库脚本和 Docker Compose 部署配置组成。

## 3. 功能说明

| 模块 | 功能 |
| --- | --- |
| 认证与权限 | 统一登录、JWT、角色权限、服务间令牌 |
| 患者与挂号 | 患者档案、挂号、候诊队列、支付状态联动 |
| 门诊接诊 | 初诊记录、诊断、医嘱、AI 建议草稿确认 |
| AI 服务 | 预问诊、病历生成、处方审核、知识库与流式输出 |
| 收费结算 | 收费单、支付、退费、发票、结算记录 |
| 药房与治疗 | 处方流转、发药、治疗执行与退款闭环 |
| 病历归档 | 病历草稿、归档检查、病例归档状态同步 |
| 运营与通知 | 管理端配置、系统通知、API 网关聚合 |
| Web 前端 | 医生端、患者端、运营端交互页面 |
| HarmonyOS | 患者端移动演示、卡片与访问时间线 |

## 4. 安装部署指南

详见 [quick-start-new-device.md](quick-start-new-device.md)。核心命令如下：

```bash
cp .env.example .env
docker compose up -d --build
```

访问入口：

- 前端：http://localhost:5173
- API 网关：http://localhost:8080
- API 文档：http://localhost:8080/doc.html

## 5. 使用说明

1. 通过前端入口登录对应角色账号。
2. 患者端完成建档、挂号、候诊和缴费等操作。
3. 医生端进入候诊患者，填写初诊、诊断、医嘱或调用 AI 辅助建议。
4. 收费、医技、治疗、药房等岗位按业务状态处理后续环节。
5. 病历模块完成病历生成、人工确认和归档。
6. 运营端用于查看或维护平台管理数据。

具体测试账号、接口参数和联调数据以 `.env.example`、数据库 seed 脚本和各服务 API 文档为准。

## 6. 开发成员及分工

| 成员/账号 | 分工 |
| --- | --- |
| ChuXun / chuyuxun / ChuXunYu | 后端微服务、诊疗业务闭环、Docker 部署、前端体验优化 |
| meilingluo / meilingrl / 江玲于奈 | 前端业务操作、医生端处方医嘱交互、登录会话修复、联调验证 |
| 全体成员 | 代码审查、测试验证、文档维护、最终验收 |

说明：`Codex` 相关提交为自动化辅助，不作为课程组员身份统计。若同一成员存在多个 Git 作者别名，请在课程平台提交说明中补充真实姓名、学号与 GitHub 账号映射。

## 7. 开源仓库建设说明

- 代码按 `backend-services/`、`frontend/`、`harmony/`、`database/`、`docs/`、`scripts/` 分区组织。
- `.gitignore` 已排除依赖目录、构建输出、本地密钥、IDE 配置和交付压缩包。
- README 与 `docs/` 提供项目说明、部署指南、开发规范和交付清单。
- 团队提交记录可通过以下命令核查：

```bash
git shortlog -sne --all
git log --all --pretty=format:'%h %an %ad %s' --date=short
```

## 8. 打包说明

在 Windows PowerShell 中运行：

```powershell
powershell -ExecutionPolicy Bypass -File scripts/package-source.ps1
```

脚本会生成 `deliverables/MedicalHealth-source-YYYYMMDD.zip`，并排除：

- `.git/`
- `node_modules/`
- `dist/`
- `build/`
- `target/`
- `.env` 与本机配置
- `deliverables/` 中已有压缩包

最终提交前请确保压缩包内容与仓库当前提交一致，避免本地未提交代码只存在于压缩包中。

## 9. 最终验收清单

- [ ] GitHub 仓库可公开访问或评审账号可访问。
- [ ] README 中包含完整仓库地址。
- [ ] `docs/` 中包含项目简介、功能说明、安装部署指南、使用说明、开发成员及分工。
- [ ] 每位组员都有可见 commit 记录，commit message 能说明修改内容。
- [ ] 本地构建或关键测试命令已运行并记录结果。
- [ ] 源码压缩包已重新生成，且不包含依赖缓存、构建产物和真实密钥。

## 10. 最近一次本地验证

验证日期：2026-07-10

| 命令 | 结果 |
| --- | --- |
| `cd frontend && npm run build` | 通过；存在第三方依赖 pure annotation 与 chunk size 警告，不影响构建完成 |
| `cd backend-services && mvn -q -DskipTests package` | 通过 |
| `powershell -ExecutionPolicy Bypass -File scripts/package-source.ps1` | 通过，生成 `deliverables/MedicalHealth-source-20260710.zip` |
| 压缩包排除项抽查 | 通过，未发现 `.git`、`node_modules`、`dist`、`build`、`target`、`.env`、`local.properties` |
