# MedicalHealth CloudClinic 可选 Nacos 2.3.2 部署与接入说明

> 交付物 5/5 · 代码基线：`e65708e` · 编排位置：`docker-compose.yml` 的 `nacos` 服务（`profiles: ["nacos"]`）
>
> **当前真实状态**：仓库已经提供 `nacos/nacos-server:v2.3.2` standalone 容器与 `nacos` Profile，可通过 `docker compose --profile nacos up -d` 启动；**但当前 15 个 Java 服务尚未引入 Spring Cloud Alibaba Nacos 客户端依赖，服务注册与服务发现仍使用静态环境变量地址**。本说明同时给出“现状启动方式”和“后续接入示例”，并把尚未落地的部分明确标注为可选项，避免把容器运行等同于已完成注册中心接入。

## 1. 现有 Compose 定义（代码事实）

`docker-compose.yml` 中的 `nacos` 服务定义：

```yaml
nacos:
  image: nacos/nacos-server:v2.3.2
  restart: unless-stopped
  profiles: ["nacos"]
  environment:
    MODE: standalone
    TZ: Asia/Shanghai
  ports:
    - "127.0.0.1:8848:8848"
  networks:
    - cloudclinic
```

现状要点：

- 使用 `nacos/nacos-server:v2.3.2`，单机模式（`MODE=standalone`）；
- 仅在显式指定 `--profile nacos` 时启动，默认 `docker compose up` 不受影响；
- HTTP 端口只绑定宿主机回环地址 `127.0.0.1:8848`；
- 当前未挂载持久化卷、未配置 Nacos 鉴权环境变量、未暴露 Nacos 2.x 客户端所需的 gRPC 端口 `9848/9849`；
- 业务服务仍通过 `*_SERVICE_URL` 环境变量直连（如 `AUTH_SERVICE_URL=http://auth-service:8101`）。

## 2. 启动与验证

```bash
# 1. 先按根目录 .env.example 准备好 .env（JWT_SIGNING_SECRET / SERVICE_TOKEN_SECRET 必填）
cp .env.example .env
openssl rand -hex 32   # 生成两个不同的 32 字节密钥并填入 .env

# 2. 启动默认业务栈 + 可选 Nacos
docker compose --profile nacos up -d --build

# 仅启动 Nacos 容器（不改动/不重建业务容器）
docker compose --profile nacos up -d nacos

# 3. 查看状态与日志
docker compose --profile nacos ps
docker compose --profile nacos logs -f nacos
```

- 控制台入口：<http://localhost:8848/nacos/>。
- 本仓库 Compose 未写入任何 Nacos 账号密码、token 或鉴权开关；如果镜像启用了控制台登录，请使用镜像默认凭据并**首次登录后立即修改**。不要把真实密码提交到仓库。
- 若宿主机 `8848` 被占用，可在本地 compose override 中调整端口映射；不要修改仓库内的 `docker-compose.yml`（默认演示栈约定见根目录）。

停止 Nacos：

```bash
docker compose --profile nacos stop nacos
docker compose --profile nacos rm -f nacos   # 仅在确认不需要容器时执行
```

## 3. 接入前必须知道的边界

### 3.1 当前为什么需要额外改造

要让 Java 服务真正作为 Nacos 客户端注册或读取配置，还需要：

1. 在 `backend-services/pom.xml` 的依赖管理中引入与 Spring Boot `3.5.15`、Spring Cloud `2025.0.3` 兼容的 Spring Cloud Alibaba Nacos Discovery / Nacos Config 依赖；
2. 在目标服务的 `application.yml` 中增加 `spring.cloud.nacos.discovery` / `spring.cloud.nacos.config` 配置（或使用 `spring.config.import`）；
3. 若网关要按服务名动态路由，需要把静态路由 URI（如 `http://auth-service:8101`）切换为 `lb://auth-service`，并引入 Spring Cloud LoadBalancer；
4. Docker 内客户端访问 `nacos:8848` 即可自动协商 gRPC 9848/9849；**宿主机上的 Java/Python 客户端**需要额外映射 `127.0.0.1:9848:9848`、`127.0.0.1:9849:9849`；
5. 生产环境需开启鉴权、持久化、资源限制与 TLS/内网访问控制。

由于上述改动会涉及服务启动方式与公共依赖，**本任务（文档交付）不修改 `backend-services/` 或 `docker-compose.yml`**；以下示例用于后续独立任务落地。

### 3.2 两种可选接入模式

| 模式 | 作用 | 是否改动网关路由 |
| :--- | :--- | :--- |
| 仅配置中心 | 服务从 Nacos 读取公共配置（如日志级别、非敏感开关） | 否 |
| 注册中心 + 配置中心 | 服务注册实例，网关/服务间按服务名发现 | 是（静态 URI 改为 `lb://`） |

## 4. 配置示例

### 4.1 服务端配置（以 auth-service 为例）

在引入对应依赖后，可在 `backend-services/auth-service/src/main/resources/application.yml` 增加（版本兼容的配置写法二选一）：

```yaml
spring:
  application:
    name: auth-service
  cloud:
    nacos:
      discovery:
        server-addr: ${NACOS_SERVER_ADDR:127.0.0.1:8848}
        namespace: ${NACOS_NAMESPACE:}
        group: ${NACOS_GROUP:CLOUDCLINIC}
      config:
        server-addr: ${NACOS_SERVER_ADDR:127.0.0.1:8848}
        namespace: ${NACOS_NAMESPACE:}
        group: ${NACOS_GROUP:CLOUDCLINIC}
        file-extension: yaml
```

较新的 Spring Cloud Alibaba 版本也可使用配置导入方式：

```yaml
spring:
  config:
    import: optional:nacos:${spring.application.name}.yaml?group=CLOUDCLINIC
```

> 具体写法取决于所选 Spring Cloud Alibaba 版本；引入前需在本地 Maven 仓库验证与 Spring Boot 3.5.15 / Spring Cloud 2025.0.3 / Maven Enforcer 的版本收敛，禁止直接把不兼容版本写入 `pom.xml`。

### 4.2 容器环境变量示例

在本地 override 文件中为需要接入的服务传入地址（示例不修改仓库根 `docker-compose.yml`）：

```yaml
# docker-compose.nacos-integration.yml（本地可选文件，不提交仓库）
services:
  auth-service:
    environment:
      NACOS_SERVER_ADDR: nacos:8848
      NACOS_GROUP: CLOUDCLINIC
      NACOS_NAMESPACE: cloudclinic-dev
  catalog-service:
    environment:
      NACOS_SERVER_ADDR: nacos:8848
      NACOS_GROUP: CLOUDCLINIC
      NACOS_NAMESPACE: cloudclinic-dev
```

启动时叠加：

```bash
docker compose -f docker-compose.yml -f docker-compose.nacos-integration.yml \
  --profile nacos up -d --build
```

### 4.3 配置中心数据示例

在 Nacos 控制台创建（或通过 Open API 导入）：

| Data ID | Group | 格式 | 示例内容 |
| :--- | :--- | :--- | :--- |
| `auth-service.yaml` | `CLOUDCLINIC` | YAML | 见下方 |
| `cloudclinic-common.yaml` | `CLOUDCLINIC` | YAML | 见下方 |

`auth-service.yaml`：

```yaml
logging:
  level:
    com.neusoft.cloudclinic: INFO
```

`cloudclinic-common.yaml`：

```yaml
cloudclinic:
  cache:
    redis:
      enabled: true
```

> 不要把 `JWT_SIGNING_SECRET`、`SERVICE_TOKEN_SECRET`、`DEEPSEEK_API_KEY`、MySQL/Redis 密码写入 Nacos 配置；继续通过 `.env` / 容器环境变量或密钥托管系统下发。Nacos 当前未开启鉴权，更不应承载生产密钥。

### 4.4 网关按服务名路由的后续改造示例

当前 `api-gateway/src/main/resources/application.yml` 使用静态 URI：

```yaml
- id: auth-service
  uri: ${AUTH_SERVICE_URL:http://127.0.0.1:8101}
  predicates:
    - Path=/api/auth/**
```

启用 Nacos 服务发现和 LoadBalancer 后，可改为：

```yaml
- id: auth-service
  uri: lb://auth-service
  predicates:
    - Path=/api/auth/**
```

改造后仍需保留网关的 JWT 校验、身份头剥离与 `/api/internal/**` 阻断逻辑。

## 5. 持久化与鉴权加固示例（可选）

当前根 Compose 未给 Nacos 挂载数据卷。若需要重启后保留配置与注册信息，可在本地 override 中增加：

```yaml
services:
  nacos:
    volumes:
      - nacos-data:/home/nacos/data
      - nacos-logs:/home/nacos/logs
volumes:
  nacos-data:
  nacos-logs:
```

如需启用 Nacos 2.x 鉴权（生产必须），可参考镜像环境变量在本地 override 中配置：

```yaml
services:
  nacos:
    environment:
      NACOS_AUTH_ENABLE: "true"
      NACOS_AUTH_SYSTEM_TYPE: nacos
      NACOS_AUTH_IDENTITY_KEY: ${NACOS_AUTH_IDENTITY_KEY:?set in local env}
      NACOS_AUTH_IDENTITY_VALUE: ${NACOS_AUTH_IDENTITY_VALUE:?set in local env}
      NACOS_AUTH_TOKEN: ${NACOS_AUTH_TOKEN:?set in local env}   # Base64 编码的 32 字节以上随机密钥
```

本地生成示例（不要写入仓库或文档）：

```bash
openssl rand -base64 32   # 例如用于 NACOS_AUTH_TOKEN 的随机值
```

同时应为 Nacos 控制台修改默认管理员口令，并限制 `8848/9848/9849` 仅内网可达。不同发行版本的环境变量细节请以所用 Nacos 2.3.2 官方部署文档为准。

## 6. 验证清单

```bash
# 1. 容器与 Profile 未默认启动
docker compose --profile nacos ps

# 2. 控制台可达（返回 200/302 均说明 HTTP 服务已启动）
curl -s -o /dev/null -w '%{http_code}\n' http://127.0.0.1:8848/nacos/

# 3. 仅运行 Nacos 时确认默认业务栈/其他 profile 未被误启动
docker compose ps
```

若后续完成客户端接入，再补充验证：

- 服务启动日志出现 Nacos 注册成功信息；
- Nacos 控制台“服务管理 → 服务列表”出现 `auth-service`、`catalog-service` 等实例；
- 修改 Nacos 配置后，目标服务按配置刷新策略生效；
- 网关 `lb://` 路由在停止某一实例后能正确剔除/恢复；
- Nacos 不可用时，已注册服务仍能正常处理业务请求（或按既定降级策略处理）。

## 7. 与默认部署的关系

- `docker compose up -d --build`：不启动 Nacos，业务完全依赖 Compose 内部服务名与环境变量（当前默认路径）。
- `docker compose --profile monitoring --profile sidecar up -d --build`：启动 22 个容器，仍不启动 Nacos。
- `docker compose --profile nacos up -d --build`：在默认栈基础上增加 Nacos，为后续注册/配置中心接入预留，不改变现有服务的直连地址。
- 详细一页部署步骤与演示账号见 [ONE_PAGE_DEPLOYMENT_GUIDE.md](ONE_PAGE_DEPLOYMENT_GUIDE.md)。
