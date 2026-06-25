# 登录修复技术方案

## 设计依据

用户指定的需求文件 `designs-tech/202606242018_login-technical-design/requirement.md` 在项目中不存在。本方案以同批次诊断报告 `diags/202606242018_login-diagnosis/diag_v1.md`、前端登录链路和后端认证链路代码为依据。

已核验的关键事实：

- 前端登录成功后会立即访问 `/api/auth/me` 和 `/api/auth/permissions`，权限补水失败会被呈现为登录失败。
- 网关公开路径已包含 `/api/auth/login`、`/api/auth/refresh`、`/api/patient/login`、`/api/patient/register`，登录接口本身不会被网关 JWT 校验拦截。
- `auth-service` 负责签发 JWT，`api-gateway` 负责对受保护 `/api/**` 请求验签并透传用户上下文头。
- `JwtTokenProvider` 使用 `cloudclinic.jwt.signing-secret` 构造 HMAC 签名密钥，签发和解析必须使用同一密钥。
- 当前各服务 `application.yml` 的本地默认 JWT 密钥存在三类取值：`auth-service` 和 `catalog-service` 使用 `${JWT_SIGNING_SECRET:change-me-change-me-change-me-change-me}`，`api-gateway` 使用 `default-dev-secret-key-at-least-256-bits-long-for-hmac-sha256`，多数业务服务使用 `cloudclinic-jwt-signing-secret-must-be-at-least-32-bytes`。
- `docker-compose.yml` 与 `docker-stack.yml` 已通过统一环境变量提供容器部署密钥，问题主要暴露在本地直接启动服务且未显式设置环境变量的场景。

## 目标

修复本地直接运行后端服务时，登录接口签发的 JWT 无法被网关验签，导致登录后 `/api/auth/me` 或 `/api/auth/permissions` 返回未认证并被前端显示为登录失败的问题。

修复后需满足：

- 员工登录和患者登录签发的 access token 能被网关成功验签。
- 登录后的用户信息和权限补水请求能通过网关到达认证服务。
- 容器化部署继续使用外部注入的 `JWT_SIGNING_SECRET`，不降低生产配置安全性。
- 后续服务默认配置不再出现多套 JWT 开发密钥，避免相同问题在其他受保护链路复现。

## 总体技术路线

采用“统一开发默认密钥 + 保留环境变量覆盖”的配置修复方案。

JWT 签发、网关验签、业务服务解析令牌都继续使用现有 `common-lib-core` 中的 `JwtProperties` 和 `JwtTokenProvider`，不替换 JWT 库，不改变令牌结构，不改变前端登录补水流程，也不新增独立认证协议。

统一的本地默认密钥选型为项目中多数业务服务已使用的 `cloudclinic-jwt-signing-secret-must-be-at-least-32-bytes`。该值长度满足 JJWT HMAC-SHA key 初始化要求，且已在多个服务测试中作为有效开发密钥使用。

## 配置决策

### JWT 密钥配置

所有需要读取 `cloudclinic.jwt.signing-secret` 的服务，统一采用同一配置形态：

- 配置项：`cloudclinic.jwt.signing-secret`
- 环境变量入口：`JWT_SIGNING_SECRET`
- 本地开发默认值：`cloudclinic-jwt-signing-secret-must-be-at-least-32-bytes`

需要纳入本次修复的文件范围：

- `backend-services/auth-service/src/main/resources/application.yml`
- `backend-services/api-gateway/src/main/resources/application.yml`
- `backend-services/catalog-service/src/main/resources/application.yml`

其中 `auth-service` 和 `catalog-service` 将默认值从 `change-me-change-me-change-me-change-me` 切换为统一开发默认值；`api-gateway` 将硬编码默认值切换为同样支持 `${JWT_SIGNING_SECRET:...}` 的形式。已经使用统一默认值的业务服务可保持现状；如需要增强一致性，也可把硬编码值改成同样的环境变量占位形式，但默认值必须一致。

### 生产与容器配置

容器部署继续以 `JWT_SIGNING_SECRET` 注入为准，不把开发默认值作为生产推荐密钥。

技术方案要求：

- 不修改 `JwtTokenProvider` 的签名算法和 claims 结构。
- 不修改 Docker Compose / Stack 中已有统一环境变量机制，除非发现缺失服务未注入 `JWT_SIGNING_SECRET`。
- 文档或部署说明中应明确：生产环境必须设置强随机 `JWT_SIGNING_SECRET`，不能依赖 `application.yml` 默认值。

### 前端处理策略

不调整 `frontend/src/stores/auth.ts` 的登录后补水顺序和错误传播策略。

原因是本次登录失败的直接根因在后端 JWT 密钥不一致；前端在登录后拉取当前用户和权限属于合理业务流程。若将权限补水失败降级为登录成功，会掩盖网关认证配置错误，并导致进入工作台后更多接口继续失败。

## 登录数据流

修复后的员工登录数据流：

1. 前端调用 `POST /api/auth/login`，请求经网关公开路径放行到 `auth-service`。
2. `auth-service` 使用统一 `cloudclinic.jwt.signing-secret` 签发 access token 和 refresh token。
3. 前端保存 access token 后调用 `GET /api/auth/me`。
4. `api-gateway` 使用同一 `cloudclinic.jwt.signing-secret` 验签，解析 account、activeRole、tenant、权限版本等 claims。
5. 网关通过 `X-Account-Id`、`X-Active-Role`、`X-Tenant`、`X-Permissions-Version` 等头把认证上下文转发给认证服务。
6. 前端继续调用 `GET /api/auth/permissions`，同样经过网关验签后返回权限集合。
7. 前端完成 `hydrateCurrentUser()` 和 `hydratePermissions()` 后跳转到角色对应工作台。

患者登录数据流保持相同模式，只是登录入口为 `POST /api/patient/login`，后续受保护接口仍由网关统一验签。

## 错误处理决策

密钥不一致时，网关当前会把 JJWT 解析异常映射为 `AUTH_REQUIRED`。本次不改变该错误码映射，以保持现有网关错误契约稳定。

修复应保证：

- 无 token 或签名非法时仍返回未认证错误。
- 过期 token 仍返回 token 过期错误。
- 登录接口公开路径继续绕过 JWT 校验。
- refresh 接口继续使用公开路径放行，由认证服务按现有 refresh token 逻辑处理。

## 测试方案

### 配置一致性测试

新增或调整后端测试，覆盖本地默认配置下的跨组件 JWT 兼容性。

推荐测试层级：

- 在 `common-lib-core` 或 `api-gateway` 测试中构造两个 `JwtTokenProvider`，分别模拟认证服务签发与网关验签，使用统一默认配置验证签发 token 可被解析。
- 在配置测试中加载 `auth-service` 与 `api-gateway` 的 `application.yml`，断言未设置 `JWT_SIGNING_SECRET` 时解析出的默认 `cloudclinic.jwt.signing-secret` 一致。

若跨模块加载完整 Spring 上下文成本过高，可采用轻量 YAML 配置绑定测试，但必须覆盖真实配置文件中的默认值，而不是只测试手写字符串。

### 网关认证测试

在 `api-gateway` 现有测试体系中补充：

- 使用统一开发默认密钥生成合法 token，请求受保护 `/api/**` 路径时应通过验签并继续过滤链。
- 使用不同密钥生成 token，请求受保护路径时应返回未认证，确保安全边界仍有效。
- 公开路径 `/api/auth/login` 和 `/api/patient/login` 不要求 Authorization。

### 登录回归验证

本地直接启动后端服务时，验证以下链路：

- 员工账号登录：`POST /api/auth/login` 成功后，`GET /api/auth/me` 和 `GET /api/auth/permissions` 均通过网关成功返回。
- 患者账号登录：`POST /api/patient/login` 成功后，后续受保护接口不再因网关签名校验失败返回未认证。
- 前端登录页不再在 token 已签发后因权限补水失败显示登录失败。

### 构建验证

后端至少执行与认证链路相关模块测试：

- `common-lib-core`
- `auth-service`
- `api-gateway`
- 如修改了所有服务配置默认形态，应执行父工程相关测试或至少执行配置涉及服务的模块测试。

前端不需要为本次后端配置修复新增 UI 测试；若具备依赖环境，可执行现有前端构建或登录相关 E2E 作为回归补充。

## 实施边界

本次不做以下事项：

- 不重构 JWT claims。
- 不引入集中配置中心。
- 不修改用户、角色、权限表结构。
- 不改变登录接口 URL、请求参数或前端 token 存储策略。
- 不把 `/api/auth/me` 或 `/api/auth/permissions` 加入公开路径。
- 不通过前端吞掉权限补水错误来规避后端认证失败。

## 风险与约束

- 统一开发默认密钥只能用于本地开发和测试，生产必须通过环境变量覆盖。
- 如果运行环境中某些服务仍使用旧环境变量或旧配置文件，问题可能继续复现；排查时应优先检查各进程实际生效的 `cloudclinic.jwt.signing-secret`。
- 若后续引入配置中心，应把 `cloudclinic.jwt.signing-secret` 作为跨认证服务、网关和业务服务的共享安全配置管理，而不是分散在各服务默认配置中。

## 验收标准

- `auth-service`、`api-gateway`、`catalog-service` 的本地默认 JWT 密钥一致，并支持 `JWT_SIGNING_SECRET` 覆盖。
- 所有服务中 `cloudclinic.jwt.signing-secret` 的默认值不存在互相冲突的取值。
- 使用默认本地配置启动时，登录后 `/api/auth/me` 和 `/api/auth/permissions` 不再因 JWT 签名不匹配被网关拒绝。
- 使用错误密钥签发的 token 仍无法通过网关验签。
- 相关后端测试通过，且测试覆盖默认配置一致性和网关验签行为。
