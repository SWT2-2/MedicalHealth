# MedicalHealth KingbaseES Adaptation

本目录用于展示智慧云脑诊疗平台在金仓 KingbaseES 上的国产数据库适配方案。适配内容聚焦“患者预问诊与挂号记录维护”业务，保持与主项目 `patient-service`、`registration-service` 的业务语义一致，同时不修改现有 MySQL Docker 部署。

## 目录结构

```text
database/kingbase/
  sql/
    V1__cloudclinic_kingbase_schema.sql
    V2__cloudclinic_kingbase_seed.sql
    V3__cloudclinic_kingbase_crud_examples.sql
  demo-service/
    pom.xml
    src/main/java/com/neusoft/cloudclinic/kingbase/...
    src/main/resources/application-kingbase.yml
    src/main/resources/static/kingbase-visit-records.html
```

## 表设计

本适配方案在 KingbaseES 中建立 4 张表：

| 表名 | 说明 |
| --- | --- |
| `mh_kb_patient` | 患者档案表，保存姓名、手机号、证件号、出生日期等基础资料 |
| `mh_kb_triage_session` | AI 预问诊与分诊会话表，保存主诉、建议科室、紧急程度和摘要 |
| `mh_kb_registration` | 挂号记录表，保存就诊科室、医生、预约时间、队列号和状态 |
| `mh_kb_operation_audit` | 操作审计表，记录新增、修改、删除等操作痕迹 |

业务主线为：患者档案创建后产生预问诊会话，预问诊结果可以绑定挂号记录，Web 端围绕挂号记录完成查询、新增、状态修改和删除。

## KingbaseES 连接配置

示例服务使用 KingbaseES JDBC 驱动：

```yaml
spring:
  datasource:
    driver-class-name: com.kingbase8.Driver
    url: jdbc:kingbase8://127.0.0.1:54321/cloudclinic
    username: system
    password: manager
```

如果本地 Maven 仓库无法直接解析 `cn.com.kingbase:kingbase8`，可从金仓官方安装目录或课程实验环境取得 JDBC 驱动，再安装到本地仓库：

```powershell
mvn install:install-file `
  -Dfile="D:\Kingbase\ES\V8\jdbc\kingbase8.jar" `
  -DgroupId=cn.com.kingbase `
  -DartifactId=kingbase8 `
  -Dversion=8.6.0 `
  -Dpackaging=jar
```

## 运行顺序

1. 创建数据库 `cloudclinic`。
2. 依次执行 `sql/V1__cloudclinic_kingbase_schema.sql`、`sql/V2__cloudclinic_kingbase_seed.sql`。
3. 启动示例服务：

```powershell
cd E:\50425\Documents\Github\MedicalHealth\database\kingbase\demo-service
mvn spring-boot:run -Dspring-boot.run.profiles=kingbase
```

4. 访问 Web 页面：

```text
http://localhost:8188/kingbase-visit-records.html
```

页面可完成挂号记录查询、新增、修改和删除。页面优先调用 `/api/kingbase/visit-records` 接口；未连接数据库时会显示内置演示数据，便于课程截图和讲解。

5. 也可以直接访问 `http://localhost:8188/api/kingbase/visit-records` 查看接口列表，或使用 POST、PATCH、DELETE 请求完成维护。
