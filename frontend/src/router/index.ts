import { createRouter, createWebHistory } from "vue-router";
import { menuItems, visibleMenus } from "../config/menu";
import { useAuthStore } from "../stores/auth";
import LoginView from "../views/LoginView.vue";
import ShellLayout from "../views/ShellLayout.vue";
import PrototypePage from "../views/PrototypePage.vue";
import AccessDeniedView from "../views/AccessDeniedView.vue";

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: "/", redirect: "/login" },
    { path: "/login", name: "login", component: LoginView },
    {
      path: "/app",
      component: ShellLayout,
      redirect: () => {
        const auth = useAuthStore();
        return visibleMenus(auth.role, auth.permissions)[0]?.path || menuItems[0].path;
      },
      children: menuItems.map((item) => ({
        path: item.path.replace("/app/", ""),
        name: item.key,
        component: PrototypePage,
        meta: { menuKey: item.key, title: item.title, role: item.role }
      })).concat({
        path: "access-denied",
        name: "access-denied",
        component: AccessDeniedView,
        meta: { menuKey: "access-denied", title: "权限不足", role: "PATIENT" }
      })
    }
  ]
});

router.beforeEach(async (to) => {
  const auth = useAuthStore();
  if (to.path !== "/login" && !auth.loggedIn) {
    return { path: "/login", query: { redirect: to.fullPath, reason: "expired" } };
  }
  if (to.path !== "/login" && auth.loggedIn) {
    try {
      await auth.syncSession(true);
    } catch (error: any) {
      if (error?.response?.status === 401 || !auth.loggedIn) {
        auth.logout();
        return { path: "/login", query: { redirect: to.fullPath, reason: "expired" } };
      }
      return false;
    }
  }
  if (to.path === "/login" && auth.loggedIn) {
    return "/app";
  }
  if (to.path.startsWith("/app/") && to.path !== "/app/access-denied" && !auth.canAccessPath(to.path)) {
    return { path: auth.nextLanding(), query: { reason: "forbidden", denied: to.fullPath } };
  }
  return true;
});
