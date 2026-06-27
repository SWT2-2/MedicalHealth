export const executionModule = {
  name: "execution",
  label: "Medical tech and treatment execution evidence scan",
  requirements: "docs/1_requirements.md",
  files: {
    requirements: "docs/1_requirements.md",
    design: "docs/2_design.md",
    menu: "frontend/src/config/menu.ts",
    api: "frontend/src/api/services.ts",
    store: "frontend/src/stores/workflow.ts",
    page: [
      "frontend/src/components/workspaces/TechWorkspace.vue",
      "frontend/src/components/workspaces/TreatmentWorkspace.vue"
    ],
    backendController: [
      "backend-services/medical-tech-service/src/main/java/com/neusoft/cloudclinic/medicaltech/controller/MedicalTechController.java",
      "backend-services/treatment-service/src/main/java/com/neusoft/cloudclinic/treatment/controller/TreatmentController.java"
    ]
  },
  routeFiles: [
    "backend-services/medical-tech-service/src/main/java/com/neusoft/cloudclinic/medicaltech/controller/MedicalTechController.java",
    "backend-services/treatment-service/src/main/java/com/neusoft/cloudclinic/treatment/controller/TreatmentController.java"
  ],
  pageDirs: ["frontend/src/components/workspaces"],
  capabilities: [
    {
      name: "Medical tech task lifecycle and final result",
      severity: "P1",
      requirementKeywords: ["检查", "检验", "执行", "结果"],
      backend: ["medical-tech", "tasks", "accept", "start", "complete", "final-result"],
      frontendApi: ["medicalTechApi.tasks", "medicalTechApi.accept", "medicalTechApi.start", "medicalTechApi.complete", "medicalTechApi.finalResult"],
      store: ["refreshMedicalTechTasks", "completeMedicalTask"],
      page: ["complete", "执行检查", "执行检验", "TechWorkspace"]
    },
    {
      name: "Lab sample collection is explicit before completion",
      severity: "P1",
      requirementKeywords: ["检验", "采样", "标本"],
      backend: ["sample-collect"],
      frontendApi: ["medicalTechApi.sampleCollect"],
      store: ["sampleCollect", "completeMedicalTask"],
      page: ["complete", "LAB_TEST", "执行检验"]
    },
    {
      name: "AI preliminary report/image review before final result",
      severity: "P1",
      requirementKeywords: ["AI", "报告", "影像"],
      backend: ["ai-preliminary-reports", "image-analysis", "review"],
      frontendApi: ["medicalTechApi.generateAiReport", "medicalTechApi.imageAnalysis", "medicalTechApi.reviewReport", "medicalTechApi.reviewImage"],
      store: ["generateAiReport", "imageAnalysis", "reviewReport", "reviewImage"],
      page: ["complete", "检查结果", "检验结果"],
      needsDecision: true
    },
    {
      name: "Treatment task accept, record, and complete",
      severity: "P1",
      requirementKeywords: ["处置", "治疗", "执行"],
      backend: ["treatment", "tasks", "accept", "start", "record", "complete"],
      frontendApi: ["treatmentApi.tasks", "treatmentApi.accept", "treatmentApi.start", "treatmentApi.record", "treatmentApi.complete"],
      store: ["refreshTreatmentTasks", "completeTreatmentTask"],
      page: ["completeTreatmentTask", "执行处置", "TreatmentWorkspace"]
    }
  ],
  checks: [
    {
      area: "confirmation-boundary",
      name: "Execution completion requires backend task commands, not only read-only task loading",
      severity: "P1",
      file: "store",
      all: ["medicalTechApi.accept", "medicalTechApi.start", "medicalTechApi.complete", "medicalTechApi.finalResult", "treatmentApi.record", "treatmentApi.complete"]
    },
    {
      area: "quality-gate-boundary",
      name: "Execution pages expose loading/empty evidence for no-task states",
      severity: "Info",
      file: "page",
      any: ["empty-text", "暂无", "v-loading", ":loading"]
    }
  ]
};
