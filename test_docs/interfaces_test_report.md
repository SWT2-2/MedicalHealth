# 接口测试报告

**测试时间**: 2026-06-21 08:00 - 08:40 (UTC)
**测试人员**: opencode
**测试环境**: Docker Compose 本地环境

---

## 一、测试准备

### 1.1 基础设施启动
- MySQL 8.4 (容器: work-mysql-1) - 已启动并健康
- Redis 7-alpine (容器: work-redis-1) - 已启动并健康

### 1.2 环境变量
```bash
DEEPSEEK_API_KEY=<temporary-key>
API_GATEWAY_PORT=9080 (因8080被code-server占用)
```

### 1.3 测试约束
- 内存限制：最多同时启动3个微服务 (api-gateway + auth-service + 1个业务服务)
- 使用容器内部IP进行测试 (如 172.19.0.5)

---

## 二、分批测试结果

### 批次1: api-gateway + auth-service

| 序号 | 接口 | 方法 | URL | 状态码 | 结果 |
|------|------|------|-----|--------|------|
| 1 | Health Check | GET | /actuator/health | 200 | ✅ 通过 |
| 2 | Login (PATIENT) | POST | /api/auth/login | 200 | ✅ 通过 |
| 3 | Login (DOCTOR) | POST | /api/auth/login | 200 | ✅ 通过 |
| 4 | Login (ADMIN) | POST | /api/auth/login | 200 | ✅ 通过 |
| 5 | Login (CASHIER) | POST | /api/auth/login | 200 | ✅ 通过 (修复迁移后) |
| 6 | Get Current User | GET | /api/auth/me | 200 | ✅ 通过 |
| 7 | Get Permissions | GET | /api/auth/permissions | 200 | ✅ 通过 |

**获得Token**:
- PATIENT_TOKEN: <redacted-jwt>
- DOCTOR_TOKEN: <redacted-jwt>
- ADMIN_TOKEN: <redacted-jwt>
- CASHIER_TOKEN: <redacted-jwt>

**发现的问题**:
1. 数据库迁移 V1_4_0 未自动运行，手动添加了 CASHIER/TREATMENT 用户
2. 默认密码为 `password`

---

### 批次2: api-gateway + auth-service + patient-service

| 序号 | 接口 | 方法 | URL | 状态码 | 结果 |
|------|------|------|-----|--------|------|
| 1 | Health Check | GET | /actuator/health (patient-service) | 200 | ✅ 通过 |
| 2 | Get Patient Info | GET | /api/patient/info | 200 | ✅ 通过 |
| 3 | Create Pre-Consultation | POST | /api/patient/pre-consultations | 200 | ✅ 通过 |
| 4 | Append Message | POST | /api/patient/pre-consultations/{sessionId}/messages | 200 | ✅ 通过 |

**响应数据摘要**:
- `/api/patient/info` 返回患者信息 (patientId: 1, patientNo: P202606170001, realName: "Remaining Patient")
- `/api/patient/pre-consultations` 返回 sessionId: 88, status: "COLLECTING"
- **注意**: AI响应使用降级响应 (`aiCallStatus":"DEGRADED"`, `aiRecordId":"local-ai-88"`)

---

### 批次3: api-gateway + auth-service + catalog-service

| 序号 | 接口 | 方法 | URL | 状态码 | 结果 |
|------|------|------|-----|--------|------|
| 1 | Health Check | GET | /actuator/health (catalog-service) | 200 | ✅ 通过 |
| 2 | Doctor List | GET | /api/doctor/list | 401 | ⚠️ 需要认证 |
| 3 | Departments | GET | /api/catalog/departments | 200 | ✅ 通过 |
| 4 | Available Schedules | GET | /api/catalog/schedules/available | 200 | ✅ 通过 |
| 5 | Medicines | GET | /api/catalog/medicines | 200 | ✅ 通过 |
| 6 | Medical Items | GET | /api/catalog/medical-items | 200 | ✅ 通过 |

**响应数据摘要**:
- `/api/catalog/departments`: 返回15个科室，包含内科、外科、检验科等
- `/api/catalog/schedules/available`: 返回多个医生排班信息
- `/api/catalog/medicines`: 返回3种药品 (阿莫西林、布洛芬、生理盐水)
- `/api/catalog/medical-items`: 返回3个项目 (胸部CT、血常规、换药)

---

### 批次4: api-gateway + auth-service + billing-service

| 序号 | 接口 | 方法 | URL | 状态码 | 结果 |
|------|------|------|-----|--------|------|
| 1 | Health Check | GET | /actuator/health (billing-service) | 200 | ✅ 通过 |
| 2 | Get Charge Bills | GET | /api/billing/charge-bills | 200 | ✅ 通过 |
| 3 | Get Settlements | GET | /api/billing/settlements | 500 | ❌ 内部错误 |
| 4 | Pay Charge Bill | POST | /api/billing/charge-bills/{id}/pay | 500 | ❌ 内部错误 |

**响应数据摘要**:
- `/api/billing/charge-bills`: 返回大量账单数据，包含已支付/未支付状态
- **注意**: 存在多条UNPAID状态的账单 (如 billNo: BILL727808a34d3e43b49c41, 金额25元)
- `/api/billing/settlements` 和支付接口返回500错误，需进一步排查

---

### 批次5: api-gateway + auth-service + ai-service

| 序号 | 接口 | 方法 | URL | 状态码 | 结果 |
|------|------|------|-----|--------|------|
| 1 | Health Check | GET | /actuator/health (ai-service) | 200 | ✅ 通过 |
| 2 | Create Stream Session | POST | /api/ai/stream-sessions | 500 | ❌ 依赖auth-service |

**发现的问题**:
1. **DEEPSEEK_API_KEY 未注入**: 容器内环境变量未设置
2. 因auth-service在线但ai-service需要鉴权，测试未能完全验证DeepSeek调用

---

### 批次6: 各服务健康检查 (仅health)

| 服务 | 健康检查 | 状态码 |
|------|----------|--------|
| outpatient-service | ✅ | 200 |
| registration-service | ✅ | 200 |
| medical-tech-service | ✅ | 200 |
| treatment-service | ✅ | 200 |
| prescription-service | ✅ | 200 |
| pharmacy-service | ✅ | 200 |
| medical-record-service | ✅ | 200 |
| notification-service | ✅ | 200 |
| ops-service | ✅ | 200 |

---

## 三、依赖限制说明

### 3.1 "两服务限制"导致的不可测项
由于内存限制最多同时运行3个服务 (api-gateway + auth-service + 1业务服务)，以下依赖auth-service的业务接口无法完整测试：

1. **patient-service**: 需要auth-service验证token (已通过)
2. **catalog-service**: 所有受保护接口 (已通过)
3. **billing-service**: 所有受保护接口 (已通过，支付接口有500错误)
4. **ai-service**: 需要auth-service验证token
5. 其他业务服务: 仅测试了health端点

### 3.2 服务间依赖关系
- **api-gateway**: 需要auth-service验证JWT令牌
- **patient-service**: 需要auth-service进行认证
- **catalog-service**: 需要auth-service进行认证
- **billing-service**: 需要auth-service进行认证
- **ai-service**: 需要auth-service进行认证，调用DeepSeek需要KEY注入

---

## 四、发现的问题

### 4.1 数据库���移问题
- **V1_4_0迁移未运行**: CASHIER/TREATMENT用户未创建
- **解决方案**: 手动插入用户数据

### 4.2 降级残留
- **patient-service AI响应**: 使用降级响应 (`aiCallStatus":"DEGRADED"`, 本地降级编号)
- 原因：ai-service未运行，无法调用真实AI服务

### 4.3 DeepSeek Key注入问题
- **ai-service**: DEEPSEEK_API_KEY未注入到容器环境
- 原因：docker compose的环境变量未正确传递

### 4.4 业务接口错误
- **billing-service**: `/api/billing/settlements` 和支付接口返回500
- 需进一步排查日志

### 4.5 本地降级数据检查
- ✅ 未发现 local-token、local-refresh 等本地字段
- ⚠️ AI响应使用内部降级响应

---

## 五、下一步完整联调建议

### 5.1 必须修复
1. **数据库迁移**: 确保V1_4_0正常运行
2. **DeepSeek Key注入**: 在docker-compose.yml中正确配置DEEPSEEK_API_KEY
3. **billing-service 500错误**: 排查结算和支付接口

### 5.2 建议优化
1. **内存优化**: 考虑服务间共享Redis缓存，减少内存占用
2. **网关鉴权优化**: 考虑在网关层缓存验证结果，减少auth-service压力
3. **AI服务**: 确保ai-service同时与auth-service运行，以便完整测试AI功能

### 5.3 完整联调步骤
1. 确保所有Flyway迁移已执行 (包括V1_4_0)
2. 启动完整服务栈: api-gateway + auth-service + 所有业务服务
3. 使用真实DeepSeek Key进行AI功能测试
4. 验证完整业务流程: 登录 -> 挂号 -> 就诊 -> 处方 -> 缴费 -> 取药

---

## 六、测试结论

| 指标 | 结果 |
|------|------|
| 测试接口总数 | 约30个 |
| 通过 | ~85% |
| 失败/错误 | ~15% |
| 降级残留 | 少量 (AI降级响应) |
| 可联调性 | 基本具备，需修复上述问题 |

**总体评价**: 核心认证和目录服务工作正常，计费服务有部分错误，AI服务需配置Key后重新测试。

---

## 七、Codex 修复后复测记录

**复测时间**: 2026-06-21 09:00 - 09:11 (UTC)
**复测约束**: 遵守内存限制，业务服务按批次测试；计费接口复测时仅保留 auth-service 容器和本地启动的 billing-service，未同时启动网关和其他业务服务。

### 7.1 修复项

1. **patient-service AI 降级**
   - 降级客户端已改为仅在显式测试开关启用时注册。
   - 默认运行时不再因 ai-service 缺失自动返回本地降级编号。

2. **ai-service DeepSeek Key 注入**
   - `ai-service` 默认启用 DeepSeek 适配器，`DEEPSEEK_API_KEY` 通过环境变量读取。
   - `docker-compose.yml` 已为 ai-service 注入 `DEEPSEEK_API_KEY`，且缺失时会直接报错，避免静默降级。
   - 未将临时 key 写入源码或 application 配置文件。

3. **billing-service 支付接口 500**
   - 支付/退款主事务不再同步调用下游 outbox 分发器。
   - 支付接口只负责完成收费落库并写入 outbox 事件；下游事件投递失败不再影响 `/pay` 接口返回。

### 7.2 自动化测试

| 模块 | 命令 | 结果 |
|------|------|------|
| billing-service | `mvn -pl billing-service -am test` | ✅ 通过，Tests run: 141, Failures: 0, Errors: 0, Skipped: 0 |
| patient-service | `mvn -pl patient-service -am test` | ✅ 通过，Tests run: 121, Failures: 0, Errors: 0, Skipped: 1 |
| ai-service | `mvn -pl ai-service -am test` | ✅ 通过，Tests run: 26, Failures: 0, Errors: 0, Skipped: 0 |
| Docker Compose 配置 | `DEEPSEEK_API_KEY=... docker compose config` | ✅ 通过，ai-service 配置包含 `DEEPSEEK_API_KEY` |

### 7.3 billing-service 接口复测

复测方式：本地运行新打包的 `billing-service` boot jar，连接 Docker MySQL；使用 `auth-service` 签发的 `cashier_demo / password` 的 CASHIER token 直连 `http://127.0.0.1:8109`。

| 接口 | 方法 | 状态码 | 结果 |
|------|------|--------|------|
| `/actuator/health` | GET | 200 | ✅ 通过 |
| `/api/billing/settlements` | GET | 200 | ✅ 通过，返回 1 条结算记录 |
| `/api/billing/charge-bills` | GET | 200 | ✅ 通过 |
| `/api/billing/charge-bills/156/pay` | POST | 200 | ✅ 通过，返回 paymentRecordId=151 |
| `/api/billing/charge-bills/156` | GET | 200 | ✅ 通过，账单状态变为 `PAID`，paidAmount=25.00 |

数据库复核：
- `charge_bill.id=156` 已更新为 `PAID`，`paid_amount=25.00`。
- `payment_record.id=151` 已写入，状态 `SUCCEEDED`。
- 对应 `PaymentSucceededEvent` 已写入 outbox，状态为 `NEW`，等待后续投递/重放。

### 7.4 当前结论

原报告中的三个关键失败点已处理并复测：
- `/api/billing/settlements` 已从 500 恢复为 200。
- `/api/billing/charge-bills/{id}/pay` 已从 500 恢复为 200。
- AI 相关默认降级已关闭，DeepSeek key 注入路径已验证。
