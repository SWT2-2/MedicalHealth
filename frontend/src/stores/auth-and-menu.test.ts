import { beforeEach, describe, expect, it, vi } from "vitest";
import { createPinia, setActivePinia } from "pinia";
import { visibleMenus } from "../config/menu";

vi.mock("../api/services", () => ({
  authApi: {
    me: vi.fn(),
    permissions: vi.fn(),
    login: vi.fn(),
    refresh: vi.fn(),
    logout: vi.fn()
  },
  patientApi: {
    info: vi.fn(),
    login: vi.fn()
  }
}));

describe("DEF-001 & DEF-008 auth store & menu visibility regressions", () => {
  beforeEach(() => {
    localStorage.clear();
    setActivePinia(createPinia());
    vi.clearAllMocks();
  });

  it("preserves ROOT role across syncSession(true) when /api/auth/me returns activeRole=ADMIN (DEF-001)", async () => {
    const { authApi } = await import("../api/services");
    vi.mocked(authApi.me).mockResolvedValue({
      username: "admin_demo",
      activeRole: "ADMIN",
      roles: ["ADMIN"],
      staffId: 1
    });
    vi.mocked(authApi.permissions).mockResolvedValue({
      activeRole: "ADMIN",
      permissions: ["menu.admin.catalog", "menu.admin.ops"],
      permissionsVersion: 1
    });

    const { useAuthStore } = await import("./auth");
    const auth = useAuthStore();
    auth.token = "tok";
    auth.role = "ROOT";
    auth.roles = ["ADMIN"];

    await auth.syncSession(true);

    expect(auth.role).toBe("ROOT");
    expect(auth.canAccessPath("/app/doctor-queue")).toBe(true);
    expect(auth.canAccessPath("/app/admin-ops")).toBe(true);
  });

  it("keeps MEDICAL_TECH role in auth store and exposes both EXAM and LAB menus permitted by RBAC (DEF-008)", async () => {
    const { authApi } = await import("../api/services");
    vi.mocked(authApi.me).mockResolvedValue({
      username: "mt_demo",
      activeRole: "MEDICAL_TECH",
      roles: ["MEDICAL_TECH"],
      staffId: 99
    });
    const mtPerms = [
      "menu.medical-tech.exam.queue",
      "menu.medical-tech.exam.entry",
      "menu.medical-tech.exam.result",
      "menu.medical-tech.exam.manage",
      "menu.medical-tech.lab.queue",
      "menu.medical-tech.lab.entry",
      "menu.medical-tech.lab.result",
      "menu.medical-tech.lab.manage"
    ];
    vi.mocked(authApi.permissions).mockResolvedValue({
      activeRole: "MEDICAL_TECH",
      permissions: mtPerms,
      permissionsVersion: 1
    });

    const { useAuthStore } = await import("./auth");
    const auth = useAuthStore();
    auth.token = "tok-mt";
    auth.role = "MEDICAL_TECH";
    auth.roles = ["MEDICAL_TECH"];

    await auth.syncSession(true);

    expect(auth.role).toBe("MEDICAL_TECH");
    const menus = visibleMenus("MEDICAL_TECH", mtPerms);
    expect(menus.some((m) => m.key === "exam-queue")).toBe(true);
    expect(menus.some((m) => m.key === "lab-queue")).toBe(true);
    expect(menus.length).toBe(8);
  });
});
