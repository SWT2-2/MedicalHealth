export const pharmacyModule = {
  name: "pharmacy",
  label: "Pharmacy dispensing, return, inventory, and transaction workflow",
  requirements: "docs/1_requirements.md",
  files: {
    requirements: "docs/1_requirements.md",
    menu: "frontend/src/config/menu.ts",
    api: "frontend/src/api/services.ts",
    store: "frontend/src/stores/workflow.ts",
    page: "frontend/src/components/workspaces/PharmacyWorkspace.vue",
    types: "frontend/src/types.ts",
    backendController: "backend-services/pharmacy-service/src/main/java/com/neusoft/cloudclinic/pharmacy/controller/PharmacyController.java"
  },
  routeFiles: [
    "backend-services/pharmacy-service/src/main/java/com/neusoft/cloudclinic/pharmacy/controller/PharmacyController.java"
  ],
  pageDirs: ["frontend/src/components/workspaces"],
  capabilities: [
    {
      name: "Dispense queue",
      severity: "P0",
      keywords: ["dispense-orders", "queue", "发药"],
      requirementKeywords: ["待发药处方", "发药"],
      backend: ["dispense-orders", "queue"],
      frontendApi: ["pharmacyApi.orders", "pharmacyApi.ordersByStatus"],
      store: ["refreshPharmacy", "pharmacyApi.orders"],
      page: ["PharmacyWorkspace", "refresh", "查询", "ordersByStatus"]
    },
    {
      name: "Prepare medicine",
      severity: "P0",
      keywords: ["prepare", "备药"],
      requirementKeywords: ["备药", "发药"],
      backend: ["prepare"],
      frontendApi: ["pharmacyApi.prepare"],
      store: ["dispenseSelected", "pharmacyApi.prepare"],
      page: ["runOrderAction('prepare')", "备药"]
    },
    {
      name: "Dispense medicine",
      severity: "P0",
      keywords: ["dispense", "发药"],
      requirementKeywords: ["确认发药", "发药"],
      backend: ["dispense"],
      frontendApi: ["pharmacyApi.dispense"],
      store: ["dispenseSelected", "pharmacyApi.dispense"],
      page: ["runOrderAction('dispense')", "发药"]
    },
    {
      name: "Return medicine",
      severity: "P0",
      keywords: ["returns", "return", "退药"],
      requirementKeywords: ["退药"],
      backend: ["returns"],
      frontendApi: ["pharmacyApi.returnOrder", "pharmacyApi.listReturns"],
      store: ["returnOrder", "listReturns"],
      page: ["returnFirst", "退药", "loadReturns"],
      allowPageDirectApi: true
    },
    {
      name: "Inventory management",
      severity: "P0",
      keywords: ["inventory", "库存", "药库"],
      requirementKeywords: ["药库", "库存"],
      backend: ["inventory"],
      frontendApi: ["pharmacyApi.inventory", "createInventory", "updateInventory", "disableInventory"],
      store: ["inventory"],
      page: ["saveInventory", "disableInventory", "新增库存"],
      allowPageDirectApi: true
    }
  ],
  checks: [
    {
      area: "menu",
      name: "PHARMACY role exposes pharmacy workflow entries",
      severity: "P0",
      file: "menu",
      all: ["role: \"PHARMACY\"", "pharmacy-dispense", "pharmacy-return", "pharmacy-inventory"]
    },
    {
      area: "api",
      name: "Frontend pharmacy API exposes queue and command methods",
      severity: "P0",
      file: "api",
      all: ["export const pharmacyApi", "orders()", "prepare(id", "dispense(id", "returnOrder(id", "inventory()"]
    },
    {
      area: "page",
      name: "Pharmacy workspace has loading, error, empty, and refresh evidence",
      severity: "P1",
      file: "page",
      all: ["v-loading", "ElMessage.error", "empty-text", "@click=\"refresh\""]
    }
  ]
};
