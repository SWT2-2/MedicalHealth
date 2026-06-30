<script setup lang="ts">
import { Refresh, SwitchButton } from "@element-plus/icons-vue";
import { useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import { useAuthStore } from "../stores/auth";

const auth = useAuthStore();
const router = useRouter();

async function refreshPermissions() {
  await auth.syncPermissions();
  auth.persist();
  const next = auth.nextLanding();
  if (next !== "/app/access-denied") {
    router.replace(next);
  } else {
    ElMessage.warning("仍未获得可访问菜单权限，请联系管理员检查角色权限。");
  }
}

function logout() {
  auth.logout();
  router.replace("/login");
}
</script>

<template>
  <section class="surface access-denied">
    <div>
      <h1>权限不足</h1>
      <p class="muted">当前账号没有可访问的功能菜单，或权限信息暂时无法同步。</p>
    </div>
    <el-descriptions :column="1" border>
      <el-descriptions-item label="当前角色">{{ auth.roleLabel }}</el-descriptions-item>
      <el-descriptions-item label="权限版本">{{ auth.permissionsVersion || "-" }}</el-descriptions-item>
      <el-descriptions-item label="权限数量">{{ auth.permissions.length }}</el-descriptions-item>
    </el-descriptions>
    <div class="actions">
      <el-button type="primary" :icon="Refresh" @click="refreshPermissions">重新同步权限</el-button>
      <el-button :icon="SwitchButton" @click="logout">退出登录</el-button>
    </div>
  </section>
</template>

<style scoped>
.access-denied {
  max-width: 680px;
  padding: 18px;
}

.access-denied h1 {
  margin: 0 0 6px;
  font-size: 22px;
  letter-spacing: 0;
}

.access-denied p {
  margin: 0 0 16px;
}

.actions {
  display: flex;
  gap: 10px;
  margin-top: 16px;
  flex-wrap: wrap;
}
</style>
