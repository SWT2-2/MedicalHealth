import { computed } from "vue";
import { defineStore } from "pinia";
import { menuItems, visibleMenus } from "../config/menu";
import { useAuthStore } from "./auth";

export const useRoleStore = defineStore("role", () => {
  const auth = useAuthStore();

  const roles = computed(() => auth.roles);
  const activeRole = computed(() => auth.role);
  const permissions = computed(() => auth.permissions);
  const permissionsVersion = computed(() => auth.permissionsVersion);
  const menus = computed(() => visibleMenus(auth.role, auth.permissions));

  function can(permission: string) {
    return auth.role === "ROOT" || auth.permissions.includes(permission);
  }

  function canOpenPath(path: string) {
    return auth.canAccessPath(path);
  }

  function menuByPermission(permission: string) {
    return menuItems.filter((item) => item.permission === permission);
  }

  async function refreshPermissions() {
    await auth.syncPermissions();
    auth.persist();
  }

  return {
    roles,
    activeRole,
    permissions,
    permissionsVersion,
    menus,
    can,
    canOpenPath,
    menuByPermission,
    refreshPermissions
  };
});
