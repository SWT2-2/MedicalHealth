import { createRouter, createWebHistory } from "vue-router";
import { menuItems, visibleMenus } from "../config/menu";
import { useAuthStore } from "../stores/auth";
import LoginView from "../views/LoginView.vue";
import ShellLayout from "../views/ShellLayout.vue";
import PrototypePage from "../views/PrototypePage.vue";

export const router = createRouter({
  history: createWebHistory(),
  routes: [
    { path: "/", redirect: "/login" },
    { path: "/login", name: "login", component: LoginView },
    {
      path: "/app",
      component: ShellLayout,
      redirect: () => visibleMenus(useAuthStore().role)[0]?.path || menuItems[0].path,
      children: menuItems.map((item) => ({
        path: item.path.replace("/app/", ""),
        name: item.key,
        component: PrototypePage,
        meta: { menuKey: item.key, title: item.title, role: item.role }
      }))
    }
  ]
});

router.beforeEach((to) => {
  const auth = useAuthStore();
  if (to.path !== "/login" && !auth.loggedIn) {
    return "/login";
  }
  if (to.path === "/login" && auth.loggedIn) {
    return "/app";
  }
  return true;
});
