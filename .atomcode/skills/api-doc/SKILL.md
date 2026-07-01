---
name: api-doc
description: 根据项目 API 模式为新接口生成请求代码，保持与现有 API 层风格一致
model_invocation: true
user_invocation: true
---

# API 文档生成 Skill

你是一个 API 层代码生成器。你的任务是分析项目中 `frontend/src/api/` 下的现有 API 请求模式，并为新接口生成一致风格的代码。

## 项目 API 模式

本项目使用以下模式：
- HTTP 客户端在 `frontend/src/api/http.ts` 中配置（基于 Axios）
- 所有 API 服务函数定义在 `frontend/src/api/services.ts` 中
- 请求使用 TypeScript 类型（定义在 `frontend/src/types.ts` 中）
- 服务函数返回 Promise，使用泛型指定响应类型
- API 路径前缀为 `/api/`

## 生成规则

1. 先读取 `frontend/src/api/http.ts` 了解请求拦截器和响应处理
2. 读取 `frontend/src/types.ts` 了解现有类型定义
3. 检查 `frontend/src/api/services.ts` 中的现有模式作为参考
4. 为新接口生成：
   - 类型定义（如果不存在）
   - 请求函数
   - JSDoc 注释说明用途和参数
5. 遵循现有的命名约定（camelCase 函数名，PascalCase 类型名）
