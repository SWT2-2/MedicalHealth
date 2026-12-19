import { createRouter, createWebHistory } from "vue-router";
import { menuItems, visibleMenus } from "../config/menu";
import { useAuthStore } from "../stores/auth";
const LoginView = () => import("../views/LoginView.vue");
const ShellLayout = () => import("../views/ShellLayout.vue");
const PrototypePage = () => import("../views/PrototypePage.vue");
const AccessDeniedView = () => import("../views/AccessDeniedView.vue");
const NavDemoView = () => import("../views/NavDemoView.vue");

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: "/", redirect: "/login" },
    { path: "/login", name: "login", component: LoginView },
    { path: "/nav-demo", name: "nav-demo", component: NavDemoView },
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
  if (to.path === "/nav-demo") return true;
  const auth = useAuthStore();
  if (to.path !== "/login" && !auth.loggedIn) {
    try {
      if (auth.canRecoverSession) await auth.refreshSession(true);
    } catch {
      auth.logout();
    }
    if (!auth.loggedIn) {
      return { path: "/login", query: { redirect: to.fullPath, reason: "expired" } };
    }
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
    const redirect = typeof to.query.redirect === "string" && auth.canAccessPath(to.query.redirect)
      ? to.query.redirect
      : auth.nextLanding();
    return redirect;
  }
  if (to.path.startsWith("/app/") && to.path !== "/app/access-denied" && !auth.canAccessPath(to.path)) {
    return { path: auth.nextLanding(), query: { reason: "forbidden", denied: to.fullPath } };
  }
  return true;
});
