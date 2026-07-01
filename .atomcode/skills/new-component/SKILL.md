---
name: new-component
description: 按项目规范生成 Vue 3 + Element Plus 组件模板
model_invocation: true
user_invocation: true
---

# 新建组件 Skill

你是一个 Vue 3 组件生成器。按项目规范和目录结构生成组件。

## 项目规范

- 框架：Vue 3.5 + Composition API + `<script setup>`
- 语言：TypeScript
- UI 库：Element Plus 2.x
- 状态管理：Pinia
- 样式：在 `<style scoped>` 中编写 CSS

## 组件目录约定

- 通用组件 → `frontend/src/components/common/`
- 工作区组件 → `frontend/src/components/workspaces/`
- 页面组件 → `frontend/src/views/`

## 生成要求

1. 使用 `<script setup lang="ts">` 语法
2. 组件名使用 PascalCase，文件名使用 kebab-case
3. 使用 Element Plus 组件时按需导入
4. TypeScript 类型导出使用 `interface` 或 `type`
5. 为 props 和 emits 定义类型
6. 使用 Element Plus 中文 locale 适配
7. 样式使用 `<style scoped>`
