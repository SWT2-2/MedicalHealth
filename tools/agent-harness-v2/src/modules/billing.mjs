export const billingModule = {
  name: "billing",
  label: "Billing cashier workflow placeholder module",
  requirements: "docs/1_requirements.md",
  files: {
    api: "frontend/src/api/services.ts",
    store: "frontend/src/stores/workflow.ts",
    page: "frontend/src/components/workspaces/BillingWorkspace.vue",
    backendController: "backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/controller/BillingController.java"
  },
  routeFiles: ["backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/controller/BillingController.java"],
  capabilities: [
    {
      name: "Charge, refund, invoice, settlement",
      severity: "P0",
      requirementKeywords: ["收费", "退费", "发票"],
      backend: ["charge-bills", "refund", "invoice", "settlement"],
      frontendApi: ["billingApi.pay", "billingApi.refund", "billingApi.invoice", "billingApi.createSettlement"],
      store: ["refreshBills", "payBill", "billingApi"],
      page: ["BillingWorkspace", "refund", "invoice", "settlement"]
    }
  ],
  checks: []
};
