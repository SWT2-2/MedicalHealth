export const adminModule = {
  name: "admin",
  label: "Admin connection audit and information architecture risk scan",
  requirements: "docs/1_requirements.md",
  files: {
    requirements: "docs/1_requirements.md",
    design: "docs/2_design.md",
    technicalDesign: "docs/3_technical_design.md",
    menu: "frontend/src/config/menu.ts",
    api: "frontend/src/api/services.ts",
    store: "frontend/src/stores/workflow.ts",
    page: [
      "frontend/src/components/workspaces/CatalogWorkspace.vue",
      "frontend/src/components/workspaces/AiWorkspace.vue",
      "frontend/src/components/workspaces/OpsWorkspace.vue"
    ],
    backendController: [
      "backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/controller/AuthController.java",
      "backend-services/catalog-service/src/main/java/com/neusoft/cloudclinic/catalog/controller/StaffController.java",
      "backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/controller/KnowledgeController.java",
      "backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/controller/AiController.java",
      "backend-services/ops-service/src/main/java/com/neusoft/cloudclinic/ops/controller/OpsController.java"
    ]
  },
  routeFiles: [
    "backend-services/auth-service/src/main/java/com/neusoft/cloudclinic/auth/controller/AuthController.java",
    "backend-services/catalog-service/src/main/java/com/neusoft/cloudclinic/catalog/controller/StaffController.java",
    "backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/controller/KnowledgeController.java",
    "backend-services/ai-service/src/main/java/com/neusoft/cloudclinic/ai/controller/AiController.java",
    "backend-services/ops-service/src/main/java/com/neusoft/cloudclinic/ops/controller/OpsController.java"
  ],
  pageDirs: ["frontend/src/components/workspaces"],
  capabilities: [
    {
      name: "Role and permission dictionary",
      severity: "P0",
      requirementKeywords: ["权限", "角色"],
      backend: ["admin/roles", "admin/permissions"],
      frontendApi: ["authApi.adminRoles", "authApi.adminPermissions"],
      store: ["adminRoles", "adminPermissions"],
      page: ["adminRoles", "adminPermissions", "权限"]
    },
    {
      name: "Bind account roles",
      severity: "P0",
      requirementKeywords: ["权限", "授权", "角色"],
      backend: ["accounts", "roles"],
      frontendApi: ["authApi.bindAccountRoles"],
      store: ["bindAccountRoles"],
      page: ["bindAccountRoles", "角色", "授权"]
    },
    {
      name: "Replace role permissions",
      severity: "P0",
      requirementKeywords: ["权限", "角色"],
      backend: ["roles", "permissions"],
      frontendApi: ["authApi.replaceRolePermissions"],
      store: ["replaceRolePermissions"],
      page: ["replaceRolePermissions", "权限"]
    },
    {
      name: "Knowledge import and vector indexing",
      severity: "P1",
      requirementKeywords: ["知识库", "RAG", "向量"],
      backend: ["knowledge", "embedding", "vector"],
      frontendApi: ["aiApi.importKnowledgeDocument", "createEmbeddingJob", "executeEmbeddingJob", "activateVectorIndex"],
      store: ["importKnowledgeDocument", "createEmbeddingJob"],
      page: ["知识", "向量", "submitKnowledgeImport", "createAndExecuteJob"],
      needsDecision: true,
      allowPageDirectApi: true
    },
    {
      name: "Ops replay and skip",
      severity: "P1",
      requirementKeywords: ["运维", "重放", "跳过"],
      backend: ["outbox", "inbox", "dead-letters", "replay", "skip"],
      frontendApi: ["opsApi.replay", "opsApi.skip"],
      store: ["opsApi.replay", "opsApi.skip"],
      page: ["command('replay'", "command('skip'", "重放", "跳过"],
      allowPageDirectApi: true
    }
  ],
  checks: [
    {
      area: "needs-decision",
      name: "Admin role model must not be decided by the harness",
      severity: "Info",
      file: "requirements",
      any: ["权限", "角色", "管理员"]
    },
    {
      area: "api",
      name: "Admin-facing API clients include auth permission endpoints",
      severity: "P0",
      file: "api",
      all: ["adminRoles()", "adminPermissions()", "bindAccountRoles", "replaceRolePermissions"]
    },
    {
      area: "information-architecture",
      name: "Admin IA decisions require docs and user confirmation",
      severity: "Info",
      file: "design",
      any: ["管理员", "权限", "知识库", "运维"]
    }
  ]
};
