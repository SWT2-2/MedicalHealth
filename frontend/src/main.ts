import { createApp } from "vue";
import { createPinia } from "pinia";
import ElementPlus from "element-plus";
import zhCn from "element-plus/es/locale/lang/zh-cn";
import "element-plus/dist/index.css";
import "./style.css";
import App from "./App.vue";
import { setAuthRefreshHandler } from "./api/http";
import { router } from "./router";
import { useAuthStore } from "./stores/auth";
import { useWorkflowStore } from "./stores/workflow";

const pinia = createPinia();
const app = createApp(App);

setAuthRefreshHandler(async () => {
  const auth = useAuthStore(pinia);
  const token = await auth.refreshSession(true);
  if (auth.role === "PATIENT" && token) {
    useWorkflowStore(pinia).syncPatientSession(token);
  }
  return token;
});

app
  .use(pinia)
  .use(router)
  .use(ElementPlus, { locale: zhCn })
  .mount("#app");

if (typeof window !== "undefined") {
  window.addEventListener("cloudclinic:auth-expired", () => {
    const auth = useAuthStore(pinia);
    auth.logout();
    if (router.currentRoute.value.path !== "/login") {
      router.replace({ path: "/login", query: { reason: "expired" } });
    }
  });
}
