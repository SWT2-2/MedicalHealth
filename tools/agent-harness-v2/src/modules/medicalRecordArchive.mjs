export const medicalRecordArchiveModule = {
  name: "medicalRecordArchive",
  label: "Medical record generation and archive evidence scan",
  requirements: "docs/1_requirements.md",
  files: {
    requirements: "docs/1_requirements.md",
    design: "docs/2_design.md",
    menu: "frontend/src/config/menu.ts",
    api: "frontend/src/api/services.ts",
    store: "frontend/src/stores/workflow.ts",
    page: [
      "frontend/src/components/workspaces/DoctorRecord.vue",
      "frontend/src/components/workspaces/DoctorQueue.vue",
      "frontend/src/components/workspaces/PatientPortal.vue"
    ],
    backendController: [
      "backend-services/medical-record-service/src/main/java/com/neusoft/cloudclinic/medicalrecord/controller/MedicalRecordController.java",
      "backend-services/medical-record-service/src/main/java/com/neusoft/cloudclinic/medicalrecord/controller/InternalMedicalRecordOpsController.java",
      "backend-services/outpatient-service/src/main/java/com/neusoft/cloudclinic/outpatient/controller/OutpatientController.java"
    ]
  },
  antiFakeFiles: [
    "frontend/src/components/workspaces/DoctorRecord.vue",
    "frontend/src/stores/workflow.ts",
    "frontend/src/api/services.ts"
  ],
  routeFiles: [
    "backend-services/medical-record-service/src/main/java/com/neusoft/cloudclinic/medicalrecord/controller/MedicalRecordController.java",
    "backend-services/medical-record-service/src/main/java/com/neusoft/cloudclinic/medicalrecord/controller/InternalMedicalRecordOpsController.java",
    "backend-services/outpatient-service/src/main/java/com/neusoft/cloudclinic/outpatient/controller/OutpatientController.java"
  ],
  pageDirs: ["frontend/src/components/workspaces"],
  capabilities: [
    {
      name: "AI medical record draft generation",
      severity: "P1",
      requirementKeywords: ["病历", "AI", "生成"],
      backend: ["medical-record", "generate"],
      frontendApi: ["medicalRecordApi.generate"],
      store: ["generateRecordAndArchive", "medicalRecordApi.generate"],
      page: ["AI 生成病历", "generateRecordAndArchive", "archive"]
    },
    {
      name: "Medical record save uses persisted backend record",
      severity: "P1",
      requirementKeywords: ["病历", "保存"],
      backend: ["medical-record", "save"],
      frontendApi: ["medicalRecordApi.save"],
      store: ["medicalRecordApi.save", "this.record"],
      page: ["病历首页", "归档结果"]
    },
    {
      name: "Archive checklist is checked before archive mutation",
      severity: "P1",
      requirementKeywords: ["归档", "完整性", "费用", "发药"],
      backend: ["case-archives", "check"],
      frontendApi: ["medicalRecordApi.check"],
      store: ["medicalRecordApi.check", "paymentCompleted", "dispenseCompleted"],
      page: ["archive", "未归档", "已归档", "归档"]
    },
    {
      name: "Archive command has idempotency and visible result state",
      severity: "P1",
      requirementKeywords: ["归档", "病案"],
      backend: ["case-archives", "archive"],
      frontendApi: ["medicalRecordApi.archive"],
      store: ["medicalRecordApi.archive", "this.archive"],
      page: ["archive", "归档结果", "归档ID", "状态"]
    },
    {
      name: "Patient and doctor can view archived record evidence",
      severity: "P1",
      requirementKeywords: ["病案", "看诊记录", "病历归档"],
      backend: ["medical-record", "list", "detail", "visit-overviews"],
      frontendApi: ["medicalRecordApi.list", "medicalRecordApi.detail", "outpatientApi.visitOverviews"],
      store: ["refreshPatientArtifacts", "selectDoctorVisit"],
      page: ["record-list", "查看病案", "病历归档"]
    }
  ],
  checks: [
    {
      area: "archive-idempotency",
      name: "Archive API uses idempotency key",
      severity: "P1",
      file: "api",
      all: ["Idempotency-Key", "idempotency(\"archive\")"]
    },
    {
      area: "archive-checklist",
      name: "Archive checklist includes downstream completion gates",
      severity: "P1",
      file: "store",
      all: ["paymentCompleted", "medicalTechResultCompleted", "treatmentCompleted", "dispenseCompleted"]
    },
    {
      area: "quality-gate-boundary",
      name: "Archive status tags are read-only evidence unless paired with archive command",
      severity: "Info",
      file: "page",
      any: ["已归档", "未归档", "归档结果"]
    }
  ]
};
