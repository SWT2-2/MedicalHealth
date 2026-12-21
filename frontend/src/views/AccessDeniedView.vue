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
      <h2>当前页面无访问权限</h2>
      <p class="muted">当前账号角色暂无此功能模块的访问权限，或权限信息尚未同步。</p>
    </div>
    <el-descriptions :column="1" border>
      <el-descriptions-item label="当前角色">{{ auth.roleLabel }}</el-descriptions-item>
      <el-descriptions-item label="处理建议">请返回当前角色首页，或联系系统管理员分配对应岗位权限。</el-descriptions-item>
    </el-descriptions>
    <div class="actions">
      <el-button type="primary" :icon="Refresh" @click="refreshPermissions">返回首页 / 同步权限</el-button>
      <el-button :icon="SwitchButton" @click="logout">切换账号</el-button>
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
