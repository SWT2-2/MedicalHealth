# MedicalHealth CloudClinic 信息安全治理报告

> 交付物 1/5 · 代码基线：`e65708e` · 范围：门诊全链路 Web 平台、AI 服务与 Python 侧车
>
> 本报告只描述仓库中已经落地的代码、配置、接口与测试，不包含任何真实 API Key、数据库密码或签名密钥。

## 1. 范围与方法

- **代码核对**：逐项核对 `backend-services/`、`frontend/`、`ai-langchain-sidecar/`、`ai-rag-sidecar/`、`docker-compose.yml` 与 `.env.example` 中的真实实现。
- **动态验证**：运行后端安全相关模块单元测试、前端 Vitest 测试，并核对运行中的 `/health`、Prometheus、Grafana 端点。
- **不在本轮范围**：第三方渗透测试、生产 TLS 证书、密钥托管系统（KMS/Vault）、等级保护测评。
- **安全基线**：`AGENTS.local.md` 禁止弱口令/空密钥启动；`SecuritySecretPolicy` 对 `JWT_SIGNING_SECRET` 与 `SERVICE_TOKEN_SECRET` 做启动期强校验（非空、≥32 字节、不得使用文档示例值）。

### 1.1 已落地安全能力总览

| 能力 | 实现位置 | 入口 / 验证点 |
| :--- | :--- | :--- |
| 无状态认证与授权 | `backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/config/AuthSecurityConfig.java`、`backend-services/common-lib-core/src/main/java/com/neusoft/cloudclinic/common/security/JwtTokenProvider.java` | Spring Security `SecurityFilterChain` + JWT 过滤器 + BCrypt 密码哈希 |
| 图形验证码 | `backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/application/CaptchaService.java` | `GET /api/auth/captcha`，4 位字符，TTL 300 秒，Redis `GETDEL` 一次性消费（Redis 不可用时降级数据库） |
| Redis 防爆破锁定 | `backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/application/LoginLockService.java`、`backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/config/LoginLockProperties.java` | 失败计数键 `auth:login:fail:{username}`，默认 10 次 / 5 分钟 |
| 数据库账号失败锁定 | `backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/application/LoginAttemptService.java` | 连续 5 次密码错误将账号置为 `LOCKED` 并递增 `tokenVersion` |
| 细粒度 RBAC | `auth-service`、`api-gateway`、各业务服务所有权校验 | 8 类业务角色、菜单/操作权限、`permissionsVersion`、`tokenVersion` |
| 患者敏感数据脱敏 | `backend-services/common-lib-core/src/main/java/com/neusoft/cloudclinic/common/security/SensitiveDataMasker.java`、`patient-service` | `GET /api/patient/profile/masked`（别名 `GET /api/patients/me/masked`） |
| 病历 MD5 完整性指纹 | `backend-services/common-lib-core/src/main/java/com/neusoft/cloudclinic/common/util/ContentDigestUtil.java`、`medical-record-service` | `GET /api/medical-records/{recordId}/integrity` |
| AES-256-GCM 载荷加解密工具 | `backend-services/common-lib-core/src/main/java/com/neusoft/cloudclinic/common/security/AesGcmPayloadCipher.java` | 工具类 + 单测；当前未对业务字段默认启用 |
| 安全策略清单 | `backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/application/AuthApplicationService.java`、`backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/controller/AuthController.java` | `GET /api/auth/security/policy`（需登录，不泄露密钥） |
| 医疗业务异常检测 | `backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/application/AiOpsDashboardService.java` | `GET /api/ai/ops/anomaly-detection`（ADMIN / ROOT） |
| AI 工具审计脱敏 | `backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/tool/AuditingToolCallback.java` | Tool Calling 入参/出参摘要脱敏后落审计记录 |

## 2. 信息安全风险清单

| 编号 | 风险场景 | 已落地控制 | 残余风险与建议 |
| :--- | :--- | :--- | :--- |
| SEC-R01 | 登录口令爆破、撞库 | 验证码必填；Redis 失败计数 10 次锁定 5 分钟；数据库连续 5 次失败锁定账号；成功登录清零计数 | 按用户名锁定可能被恶意触发造成短期/账号级拒绝服务；建议对来源 IP 加限流并接入告警，提供管理员解锁流程 |
| SEC-R02 | 验证码重放、绕过或暴力识别 | 4 位字符、300 秒 TTL；Redis `GETDEL` 一次性消费；验证码只存哈希；验后即删 | 验证码强度以演示场景为主；生产环境建议替换为行为验证码或短信二次校验 |
| SEC-R03 | JWT 被窃取后重放 | 无状态 JWT + Redis 账号版本快路径；登出/切换角色递增 `tokenVersion`；权限变更递增 `permissionsVersion`；网关每次校验版本 | 令牌存于浏览器前端，需避免 XSS；生产必须启用 HTTPS 与 CSP，建议缩短 Access Token 有效期 |
| SEC-R04 | 水平越权（患者看他人病历/处方） | 各服务以当前用户 `patientId`、`doctorStaffId` 做归属校验，越权返回 `403 FORBIDDEN` | 归属校验分散在各服务，新增接口必须同步实现 `requireOwned*`/`requireRecordAccess` 类校验 |
| SEC-R05 | 内部接口被外部直接调用 | 网关剥离伪造的 `X-Account-Id`/`X-Active-Role`/`X-Tenant` 等请求头；`/api/internal/**` 与 `/api/auth/internal/**` 在网关直接返回 `403`；服务间使用 `ServiceToken` + scope | Docker 网络内仍需信任边界；生产建议增加网络策略与 mTLS |
| SEC-R06 | 患者隐私在响应或界面泄露 | 患者摘要默认脱敏显示，提供“显示明文/脱敏显示”切换；后台提供专用脱敏投影接口；AI 工具审计摘要脱敏 | 医生/收费员在授权业务场景仍可查看完整档案；需按岗位最小权限配置角色并做好操作审计 |
| SEC-R07 | 病历被篡改 | 病历核心字段按固定标签拼接后计算 MD5；提供只读完整性接口；字段变更会使摘要变化（单测覆盖） | 当前接口只返回“当前内容摘要”，不持久化归档时基线；篡改判定需将归档时导出的摘要与后续查询摘要比对，建议在归档流程保存摘要快照 |
| SEC-R08 | 敏感载荷明文存储/传输 | 提供 AES-256-GCM 工具：32 字节密钥、12 字节随机 IV、128 位认证标签，Base64(`IV \|\| ciphertext+tag`) | 当前仅作为工具类交付，未默认加密业务字段；启用前需确定密钥管理、密钥轮换与历史数据迁移方案 |
| SEC-R09 | 大模型提示注入、越权工具调用或医疗建议风险 | 两阶段人工确认（`PendingAction`）；Tool 白名单与只读 MCP 工具；处方高危 fail-closed；AI 结果由医生复核；AI 端点角色白名单 | 模型输出仍需临床人员确认；应持续对 Prompt、知识库与工具调用做审计，避免将患者隐私发送到未授权外部模型 |
| SEC-R10 | 密钥/口令误提交 | `.env` 被忽略；`SecuritySecretPolicy` 拒绝空值、短值和示例值；仓库只保留 `.env.example` | 缺少集中密钥托管；生产建议接入 Vault/KMS 并开启密钥轮换与泄漏扫描 |
| SEC-R11 | 传输层窃听 | 本地演示默认仅绑定 `127.0.0.1`，服务间在私有 Docker 网络通信 | 生产入口需在网关前配置 TLS 反向代理，HSTS，并限制管理端口暴露 |
| SEC-R12 | 多租户数据隔离不足 | `tenant` 字段已随 JWT、账号与内部身份信封传递 | 当前为单租户演示模型，查询层未做强制租户隔离；承接多租户前需在仓储层统一加条件 |

## 3. RBAC 越权防护

### 3.1 角色与权限模型

- 内置 8 类业务角色：`ADMIN`、`CASHIER`、`DOCTOR`、`EXAM_DOCTOR`、`LAB_DOCTOR`、`TREATMENT`、`PHARMACY`、`PATIENT`。
- 权限分为菜单权限（`MENU`）与操作权限（`OPERATION`），种子脚本见 `backend-services/auth-service/src/main/resources/db/migration/V1_8_0__auth_fine_grained_rbac.sql`。
- 前端菜单由 `frontend/src/config/menu.ts` 按角色与权限码渲染；后端接口仍以服务端角色/归属判断为准，前端隐藏菜单不作为安全边界。
- AI 运维驾驶舱与异常检测仅允许 `ADMIN`/`ROOT`；AI Prompt、知识库维护仅允许管理员；药典专论与侧车状态按角色白名单控制。

### 3.2 纵深防御链路

1. **网关层**：`GatewayAuthenticationFilter` 剥离客户端伪造的身份头；校验 JWT 签名与 issuer；通过 Redis 账号快照或 `auth-service` 校验 `tokenVersion`/`permissionsVersion`；拒绝外部访问 `/api/internal/**`。
2. **服务层**：业务服务通过 `CurrentUser` 解析身份；Controller/Application 层执行角色判断（如 `requireAdmin`）与归属判断（患者只能读本人、医生只能操作本人接诊数据）。
3. **数据层**：查询使用当前身份关联的 `patientId`、`doctorStaffId`，不信任请求体中的归属字段。
4. **审计层**：AI 工具调用、权限变更、关键写操作写入审计表；运维事件中心可查看 Outbox/Inbox/Dead-Letter。

代表性越权保护消息（代码实际返回）：

- `403 FORBIDDEN`：`medical record is not accessible for current user`
- `403 FORBIDDEN`：`patient can only query own medical records`
- `403 FORBIDDEN`：`doctor can only confirm own medical records`
- `403 FORBIDDEN`：`医生只能操作本人接诊的处方`
- `403 FORBIDDEN`：`only ADMIN or ROOT roles can read the AI ops dashboard`
- `401 AUTH_REQUIRED`：未携带令牌或令牌已失效

### 3.3 关键越权测试覆盖

- `backend-services/medical-record-service/src/test/java/com/neusoft/cloudclinic/medicalrecord/application/MedicalRecordApplicationServiceIntegrityTest.java`：验证其他医生与匿名访问病历完整性接口被拒绝。
- `backend-services/patient-service/src/test/java/com/neusoft/cloudclinic/patient/application/PatientMaskedProfileTest.java`：验证非患者角色读取脱敏档案返回 `FORBIDDEN`。
- `backend-services/ai-service/src/test/java/com/neusoft/cloudclinic/ai/controller/AiAnomalyDetectionControllerTest.java`：验证患者调用异常检测接口被拒绝。
- `backend-services/auth-service/src/test/java/com/neusoft/cloudclinic/auth/controller/AuthControllerSecurityPolicyTest.java`：安全策略接口契约测试。

## 4. 认证与会话安全

### 4.1 Spring Security + JWT

- `AuthSecurityConfig` 关闭 CSRF 与表单登录，使用 `SessionCreationPolicy.STATELESS`，自定义 `AuthJwtAuthenticationFilter` 与 JSON 鉴权入口。
- 密码使用 `BCryptPasswordEncoder` 存储；登录成功绑定 `activeRole`、角色集合、租户与版本号后签发 JWT。
- Access Token 默认 1800 秒、Refresh Token 默认 604800 秒（`auth-service/src/main/resources/application.yml`）。
- 服务间调用使用 `ServiceTokenProvider` 签发短时服务令牌（默认 TTL 300 秒），内部接口使用 scope 控制（如 `auth.token-version.validate`、`auth.captcha.verify`）。
- 登出会递增 `tokenVersion` 并吊销 refresh token；切换角色同样递增 `tokenVersion`，旧令牌立即失效。

### 4.2 图形验证码

- `CaptchaService` 生成 4 位字符，返回 `captchaId`、`imageDataUri`、`expiresInSeconds=300`。
- 校验时先对 Redis 中的挑战执行 `getAndDelete`，一次消费；Redis 不可用时回退 `LoginChallenge` 数据表并提交删除。
- 失败统一返回 `400 CAPTCHA_INVALID`（“验证码错误或已失效”），不暴露验证码是否存在。
- 登录/注册接口强制先取验证码，压测脚本将其作为安全控制，不硬编码验证码（`scripts/perf/swt3-load-test.js` 只压验证码拒绝路径）。

### 4.3 Redis 防爆破锁定与数据库账号保护

`LoginLockService`（`auth-service`）配置项（`application.yml`，可用环境变量覆盖）：

| 配置 | 默认值 | 环境变量 |
| :--- | ---: | :--- |
| `app.security.login-lock.enabled` | `true` | `LOGIN_LOCK_ENABLED` |
| `app.security.login-lock.max-attempts` | `10` | `LOGIN_LOCK_MAX_ATTEMPTS` |
| `app.security.login-lock.lock-minutes` | `5` | `LOGIN_LOCK_LOCK_MINUTES` |

行为细节：

1. 只有**密码错误**才递增计数；验证码错误不进入计数。
2. 计数值达到 `max-attempts` 后，后续登录在验证密码前返回 `409 STATE_CONFLICT`，消息为“登录失败次数过多，请稍后再试”。
3. 登录成功立即删除计数键。
4. 所有 Redis 交互 best-effort：Redis 禁用、缺失或异常时放行并记录 WARN，由数据库账号锁定兜底（`LoginAttemptService.MAX_FAILED_ATTEMPTS=5`）。
5. 数据库账号连续失败 5 次会置为 `LOCKED`、递增 `tokenVersion` 并清理账号缓存；该锁定需管理员修正账号状态后恢复。

### 4.4 安全策略接口

`GET /api/auth/security/policy` 需通过认证；返回**只含算法与配置清单、不含密钥**的只读信息，结构由 `SecurityPolicyResponse` 定义：

| 字段 | 示例/说明 |
| :--- | :--- |
| `generatedAt` | ISO-8601 时间 |
| `capabilities` | `SENSITIVE_DATA_MASKING`、`LOGIN_BRUTE_FORCE_LOCK`、`CONTENT_MD5_INTEGRITY`、`AES_256_GCM_ENCRYPTION` |
| `loginLock` | `enabled`、`maxAttempts`、`lockMinutes`、`keyPattern=auth:login:fail:{username}` |
| `maskingRules` | `PHONE`、`ID_CARD`、`NAME` |
| `integrityDigestAlgorithm` | `MD5` |
| `payloadCipherAlgorithm` | `AES-256-GCM` |

### 4.5 密钥启动强校验

`SecuritySecretPolicy` 在 `JwtTokenProvider`、`ServiceTokenProvider` 等构造时强制检查：

- 空值/空白：拒绝启动并提示 `not configured`；
- 少于 32 字节：拒绝并提示 `shorter than 32 bytes`；
- 命中文档示例值（如 `change-me-...`、`replace-with-...`）：拒绝并提示 `still uses a documented demo/default value`。

运维侧生成方式：`openssl rand -hex 32`，分别生成 `JWT_SIGNING_SECRET` 与 `SERVICE_TOKEN_SECRET`，仅写入本机 `.env`。

## 5. 敏感数据脱敏

### 5.1 脱敏规则（`SensitiveDataMasker`）

| 字段 | 规则 | 示例 |
| :--- | :--- | :--- |
| 手机号 | 11 位数字保留前 3 后 4，中间替换为 `****` | `13812345678` → `138****5678` |
| 证件号 | 保留前 6 后 4，其余替换为 `*` | `110101199003074567` → `110101********4567` |
| 姓名 | 保留第一个 Unicode 码点，其余每字符一个 `*` | `张三` → `张*`；`欧阳娜娜` → `欧***` |

- 工具类对 `null` 返回空串、空白原样返回，短值按长度安全掩码，测试覆盖边界。

### 5.2 患者脱敏档案接口

- `GET /api/patient/profile/masked`，同时映射别名 `GET /api/patients/me/masked`（`PatientProfileController`）。
- 返回字段：`patientId`、`patientNo`、`maskedName`、`maskedPhone`、`maskedIdDocumentNo`、`idDocumentType`。
- 仅当前患者本人可访问；非患者角色返回 `403`；原始手机号、姓名、证件号不会出现在该响应中。
- 既有 `GET /api/patient/profile` 与患者检索接口的字段含义保持不变，避免影响医生/收费员既有授权流程。

### 5.3 前端脱敏切换

- `frontend/src/components/common/PatientSummary.vue` 默认以脱敏形式展示患者手机号与证件号，右上角“显示明文 / 脱敏显示”按钮可切换；数据为空时禁用切换。
- 脱敏算法在 `frontend/src/utils/privacy.ts` 中实现并有 `privacy.test.ts` 4 个用例（手机号、证件号、短值、空白）。
- `frontend/src/api/services.ts` 已封装 `patientApi.getMaskedProfile()` 调用后端脱敏接口；界面摘要切换使用前端展示层脱敏，不改变后端授权数据。

### 5.4 AI 审计脱敏

`AuditingToolCallback` 对工具入参/结果按 JSON 字段名（姓名、手机号、证件号）与文本正则脱敏后再落审计记录；这与 `SensitiveDataMasker` 的规则保持一致，避免模型调用日志泄露完整 PII。

## 6. 病历 MD5 摘要防篡改校验

- 工具类：`ContentDigestUtil`，仅用于完整性指纹，明确不用于口令哈希。
- 接口：`GET /api/medical-records/{recordId}/integrity`（路径变量等价于 `/api/medical-records/{id}/integrity`），需登录；医生仅可读本人接诊病历，患者仅可读本人病历，管理员可读全部，越权返回 `403`。
- 摘要输入为固定顺序的 8 个临床字段（`chiefComplaint`、`presentIllness`、`pastHistory`、`physicalExam`、`auxiliaryExamSummary`、`treatmentSummary`、`diagnosis`、`treatmentAdvice`），字段前拼接字段名，字段值空值按空串处理。
- 响应：`recordId`、`digestAlgorithm=MD5`、`contentDigest`（32 位小写十六进制）、`verified`、`checkedAt`。
- 语义说明：`verified=true` 表示记录存在、当前用户有权限且摘要计算成功；它**不是**与历史基线比对的结果。篡改检测流程应将归档时导出的摘要与后续查询得到的摘要比对；任一字段变化都会导致摘要不同，应用服务单测已验证“改字段后原摘要失效”。
- 前端：`DoctorRecord.vue` 的“MD5 完整性校验”按钮调用该接口，在病历首页展示“完整未篡改 / 完整性异常”标签、算法、摘要与校验时间。

## 7. AES-256-GCM 载荷加解密工具

`AesGcmPayloadCipher` 提供：

- 32 字节密钥生成（`generateKey()` 返回 Base64）；拒绝非 32 字节密钥；
- 每次加密生成 12 字节随机 IV，128 位 GCM 认证标签；
- 字符串密文格式为 Base64(`IV || ciphertext+tag`)；
- 篡改密文、错误密钥、非法 Base64 会抛出明确异常；
- 单测覆盖同一明文两次加密结果不同、IV 长度与解密还原。

**当前状态**：工具类与安全策略接口已交付，但业务载荷加密尚未默认启用；启用属于显式接入，需配合密钥管理（本机密钥不可提交）与历史数据迁移方案。

## 8. 医疗业务数据异常检测

- 接口：`GET /api/ai/ops/anomaly-detection`，仅 `ADMIN`/`ROOT` 可访问。
- 数据来源：`ai_interaction_record` 真实调用记录（排除 `DIRECT_TOOL` 审计记录）、Resilience4j 熔断器实时状态；不调用 `catalog-service`、不伪造数据。
- 检测项与阈值：
  - AI 调用降级率：≥30% 为 `MEDIUM`，≥50% 为 `HIGH`；
  - AI 调用失败率：≥10% 为 `MEDIUM`，≥30% 为 `HIGH`；
  - 处方场景高危拦截：出现高危/危急拦截记录时 `MEDIUM`，记录数 ≥3 或占比 ≥50% 时 `HIGH`；
  - 熔断器 `OPEN` 直接报 `HIGH`，`HALF_OPEN` 报 `MEDIUM`，失败率 ≥50% 且缓冲调用 ≥3 报 `HIGH`。
- 响应：`generatedAt`、`overallRiskLevel`（LOW/MEDIUM/HIGH）、`anomalyCount`、`anomalies[]`；空数据库为 `LOW` 且 0 条异常，接口不抛异常。
- 前端：`AiOpsDashboard.vue` 新增异常检测卡片，展示总体风险、异常条数、明细（代码、严重度、消息、指标、观测值、阈值）。

## 9. 安全测试用例与验证结论

### 9.1 后端安全相关模块测试

执行命令：

```bash
mvn -B -f backend-services/pom.xml -pl common-lib-core,auth-service,patient-service,medical-record-service,ai-service -am test
```

实际结果（2026-12-20，退出码 `0`）：

```text
common-lib-core        Tests run: 29,  Failures: 0, Errors: 0, Skipped: 0
auth-service           Tests run: 94,  Failures: 0, Errors: 0, Skipped: 0
patient-service        Tests run: 39,  Failures: 0, Errors: 0, Skipped: 0
medical-record-service Tests run: 38,  Failures: 0, Errors: 0, Skipped: 0
ai-service             Tests run: 156, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

以上 5 个安全相关模块合计 356 项测试，全部通过（0 failures / 0 errors / 0 skipped）。

覆盖的安全用例包括：

- 脱敏工具边界：`SensitiveDataMaskerTest`；
- AES-GCM 新鲜 IV、篡改与错误密钥拒绝：`AesGcmPayloadCipherTest`；
- MD5 已知向量、大小写校验、篡改拒绝：`ContentDigestUtilTest`；
- Redis 失败计数、阈值锁定、成功清零、Redis 不可用降级、禁用时零 Redis 访问：`LoginLockServiceTest`；
- 登录被锁前置拒绝、密码错误计数、成功清零、策略清单实时值：`AuthApplicationServiceLoginLockTest`；
- 安全策略接口 HTTP 契约：`AuthControllerSecurityPolicyTest`；
- 患者脱敏投影与越权拒绝：`PatientMaskedProfileTest`、`PatientMaskedProfileControllerTest`；
- 病历摘要稳定性、字段变更检测、跨医生/匿名访问拒绝：`MedicalRecordApplicationServiceIntegrityTest`、`MedicalRecordIntegrityControllerTest`；
- 异常检测空库、降级/失败/高危处方、熔断器打开：`AiOpsAnomalyDetectionServiceTest`、`AiAnomalyDetectionControllerTest`。

### 9.2 前端安全相关测试

```bash
npm --prefix frontend test
```

实际结果：`Test Files 9 passed (9)`，`Tests 71 passed (71)`；其中 `privacy.test.ts` 4 项覆盖手机号/证件号脱敏、空白与边界值。

### 9.3 运行环境安全健康检查（实测）

- `GET http://127.0.0.1:8121/health` 返回 `{"status":"UP","retrievalMode":"BM25_ONLY","herbCount":613,"sectionCount":7408,...}`；
- `GET http://127.0.0.1:8120/health` 返回 `{"status":"UP","engine":"langgraph",...}`；
- Prometheus `up` 查询返回 7 个业务/监控目标（6 个业务服务 + `ai-service`）与 Prometheus 自身均为 `1`；
- Grafana `/api/health` 返回 `database: ok`、版本 `11.3.1`。

结论：安全相关模块测试全绿，核心控制点均有自动化用例支撑；剩余风险集中在生产化配置（TLS、密钥托管、管理员解锁流程）与尚未启用的可选能力（AES-GCM 业务字段加密、归档摘要持久化基线），已在第 2 节逐项登记。

## 10. 复现与验收命令

```bash
# 1. 后端安全相关模块测试
mvn -B -f backend-services/pom.xml -pl common-lib-core,auth-service,patient-service,medical-record-service,ai-service -am test

# 2. 前端全量单测（含脱敏、检验趋势、分诊排序、打印报告）
npm --prefix frontend test

# 3. 运行中侧车与监控健康检查
curl -s http://127.0.0.1:8120/health
curl -s http://127.0.0.1:8121/health
curl -s 'http://127.0.0.1:9090/api/v1/query?query=up'
curl -s -u admin:"${GRAFANA_ADMIN_PASSWORD}" http://127.0.0.1:3000/api/health
```

> 说明：Grafana 管理员密码由 `GRAFANA_ADMIN_PASSWORD` 配置（仓库 `docker-compose.yml` 中仅提供演示默认值，不是生产密钥）；生产环境必须替换。
