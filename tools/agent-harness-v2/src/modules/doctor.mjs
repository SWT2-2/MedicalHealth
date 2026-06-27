export const doctorModule = {
  name: "doctor",
  label: "Doctor diagnosis and order closed-loop evidence scan",
  requirements: "docs/1_requirements.md",
  files: {
    requirements: "docs/1_requirements.md",
    design: "docs/2_design.md",
    menu: "frontend/src/config/menu.ts",
    api: "frontend/src/api/services.ts",
    store: "frontend/src/stores/workflow.ts",
    page: [
      "frontend/src/components/workspaces/DoctorQueue.vue",
      "frontend/src/components/workspaces/DoctorRecord.vue",
      "frontend/src/components/workspaces/DoctorOrder.vue",
      "frontend/src/components/workspaces/DoctorResults.vue",
      "frontend/src/components/workspaces/DoctorPrescription.vue"
    ],
    backendController: [
      "backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/controller/QueueController.java",
      "backend-services/outpatient-service/src/main/java/com/neusoft/cloudclinic/outpatient/controller/OutpatientController.java",
      "backend-services/prescription-service/src/main/java/com/neusoft/cloudclinic/prescription/controller/PrescriptionController.java",
      "backend-services/medical-tech-service/src/main/java/com/neusoft/cloudclinic/medicaltech/controller/MedicalTechController.java"
    ]
  },
  routeFiles: [
    "backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/controller/QueueController.java",
    "backend-services/outpatient-service/src/main/java/com/neusoft/cloudclinic/outpatient/controller/OutpatientController.java",
    "backend-services/prescription-service/src/main/java/com/neusoft/cloudclinic/prescription/controller/PrescriptionController.java",
    "backend-services/medical-tech-service/src/main/java/com/neusoft/cloudclinic/medicaltech/controller/MedicalTechController.java"
  ],
  pageDirs: ["frontend/src/components/workspaces"],
  capabilities: [
    {
      name: "Doctor queue call, accept, and visit selection",
      severity: "P1",
      requirementKeywords: ["叫号", "接诊", "患者队列"],
      backend: ["queue", "call", "accept", "visit-overviews"],
      frontendApi: ["registrationApi.callNext", "registrationApi.accept", "outpatientApi.visitOverviews", "outpatientApi.visitCase"],
      store: ["callAndAccept", "loadDoctorVisitOverviews", "selectDoctorVisit"],
      page: ["callAndAccept", "openVisit", "查看病案", "患者队列"]
    },
    {
      name: "Initial consultation and diagnosis persistence",
      severity: "P1",
      requirementKeywords: ["病历首页", "诊断", "确诊"],
      backend: ["medical-record-home", "initial-consultation", "diagnoses"],
      frontendApi: ["outpatientApi.medicalRecordHome", "outpatientApi.initial", "outpatientApi.diagnosis"],
      store: ["loadMedicalRecordHome", "saveInitialRecord", "saveDiagnosisRecord"],
      page: ["saveInitial", "saveDiagnosis", "病历首页", "门诊确诊"]
    },
    {
      name: "Doctor medical orders create payable downstream tasks",
      severity: "P1",
      requirementKeywords: ["检查", "检验", "处置", "医嘱"],
      backend: ["medical-orders", "confirm"],
      frontendApi: ["outpatientApi.order"],
      store: ["createOrder", "outpatientApi.order"],
      page: ["createOrder", "检查申请", "检验申请", "处置申请"]
    },
    {
      name: "Prescription draft review and confirmation",
      severity: "P1",
      requirementKeywords: ["处方", "审核", "开立"],
      backend: ["prescriptions", "review", "confirm"],
      frontendApi: ["prescriptionApi.create", "prescriptionApi.aiReview", "prescriptionApi.confirm"],
      store: ["createPrescription", "generatePrescriptionAiReview", "confirmReviewedPrescription", "prescriptionApi.confirm"],
      page: ["createPrescription", "generatePrescriptionAiReview", "confirmReviewedPrescription", "开立处方"]
    }
  ],
  checks: [
    {
      area: "quality-gate-boundary",
      name: "Doctor visit drawer/view-only controls are evidence, not mutations",
      severity: "Info",
      file: "page",
      any: ["openVisit", "查看病案", "detailVisible"]
    },
    {
      area: "workflow-refresh",
      name: "Doctor mutations should reload visit home or downstream billing state",
      severity: "P1",
      file: "store",
      all: ["await this.loadMedicalRecordHome", "await this.refreshBills"]
    }
  ]
};
