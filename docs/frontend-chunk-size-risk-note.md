# 前端 Chunk Size 构建警告说明

## 背景

在执行 `frontend` 的生产构建时，Vite/Rolldown 输出了 chunk size 警告：

```text
Some chunks are larger than 500 kB after minification.
```

当前主入口 JavaScript chunk 约 1.25 MB，gzip 后约 391 KB。

## 这代表什么

该警告表示生产包中存在较大的同步加载 chunk。用户首次进入应用时，浏览器需要下载、解析并执行较大的 JavaScript 文件，低网速或低性能设备上可能表现为首屏变慢。

这不是编译失败，也不代表本次功能逻辑错误。它是前端打包体积和加载性能风险提示。

## 可能原因

- 当前应用把多个角色工作台打进同一个入口包。
- Element Plus、图标、工作台组件、业务页面和工具库集中进入首屏依赖图。
- 路由级或模块级动态加载还不充分。

## 影响范围

- 短期：不阻塞当前功能发布，只要构建成功且运行验证通过即可。
- 中期：随着更多工作台和组件接入，首屏加载时间可能继续增长。
- 长期：如果移动端、弱网或演示环境机器性能较低，用户会更容易感知首屏卡顿。

## 建议后续处理

1. 对登录后各角色工作台做路由级 `dynamic import()`，让 PATIENT、DOCTOR、ADMIN 等模块按需加载。
2. 检查 Element Plus 与图标引入方式，避免把无关组件提前打入主包。
3. 将原型页、运维页、AI 知识库等低频模块拆成异步 chunk。
4. 在构建产物分析工具中确认最大 chunk 的组成，再决定拆分优先级。
5. 为性能优化建立单独任务，不把该调整混入业务修复提交。

## 当前结论

该警告需要记录和规划，但不是当前通知中心任务的阻塞项。

## 暂缓事项：通知 WebSocket 接入

本次全局通知中心已经接入 REST 列表、补拉和标记已读能力，但没有启用 `/ws/notifications` WebSocket 实时推送。

### 暂缓原因

- 当前 REST 能满足第一阶段的可用通知中心：Shell 初始化加载未读数，打开通知中心刷新，必要时按 cursor 补拉。
- WebSocket 会引入连接生命周期、鉴权 token 携带、断线重连、角色切换清理、重复消息去重和补漏逻辑。
- 该改动会扩大本次任务风险，不适合和“删除总览按钮 + REST 通知中心”混在同一轮闭环里。

### 后续建议方案

1. 在 `notificationStore` 中补全 `connectWebSocket`：
   - 登录后建立 `/ws/notifications` 连接。
   - 根据当前页面协议选择 `ws://` 或 `wss://`。
   - 携带当前登录 token，具体方式需与后端 `NotificationHandshakeInterceptor` 的支持方式对齐。
2. 收到 `NOTIFICATION` 消息后：
   - 将 payload merge 到 `items`。
   - 按 `notificationId/cursor` 去重。
   - 更新 `unreadCount`。
3. 断线或 token 失效时：
   - 设置 `connected=false`。
   - 做有限次数重连，避免无限重连刷日志。
   - 重连成功后调用 `pullAfterCursor(cursor)`，补齐断线期间遗漏的通知。
4. 登出或切换角色时：
   - 调用 `disconnect()`。
   - 清空旧账号通知状态，避免跨账号残留。
5. 增加运行验证：
   - 构造真实 notification-service 内部发布事件。
   - 验证在线页面实时出现通知。
   - 验证断线重连后 REST 补拉不丢消息。

### 对软件的影响

- 正面影响：通知从“刷新或打开时可见”升级为“实时到达”，医生、药房、收费、检验等岗位能更快看到待处理任务或异常事件。
- 风险影响：如果重连、去重和账号清理处理不好，可能出现重复通知、旧账号通知残留、断线后漏通知或浏览器持续重连造成噪声。
- 当前结论：WebSocket 值得做，但应作为单独任务处理，先保留 REST 稳定闭环。
