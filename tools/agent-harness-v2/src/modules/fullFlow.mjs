export const fullFlowModule = {
  name: "fullFlow",
  label: "Wave2 full-flow static quality gate",
  requirements: "docs/1_requirements.md",
  files: {
    requirements: "docs/1_requirements.md",
    design: "docs/2_design.md",
    menu: "frontend/src/config/menu.ts",
    api: "frontend/src/api/services.ts",
    store: "frontend/src/stores/workflow.ts",
    page: [
      "frontend/src/views/LoginView.vue",
      "frontend/src/components/workspaces/PatientPortal.vue",
      "frontend/src/components/workspaces/CashierRegistration.vue",
      "frontend/src/components/workspaces/BillingWorkspace.vue",
      "frontend/src/components/workspaces/DoctorQueue.vue",
      "frontend/src/components/workspaces/DoctorRecord.vue",
      "frontend/src/components/workspaces/DoctorOrder.vue",
      "frontend/src/components/workspaces/DoctorResults.vue",
      "frontend/src/components/workspaces/DoctorPrescription.vue",
      "frontend/src/components/workspaces/TechWorkspace.vue",
      "frontend/src/components/workspaces/TreatmentWorkspace.vue",
      "frontend/src/components/workspaces/PharmacyWorkspace.vue"
    ],
    backendController: [
      "backend-services/patient-service/src/main/java/com/neusoft/cloudclinic/patient/controller/PatientProfileController.java",
      "backend-services/patient-service/src/main/java/com/neusoft/cloudclinic/patient/controller/PreConsultationController.java",
      "backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/controller/RegistrationController.java",
      "backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/controller/QueueController.java",
      "backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/controller/BillingController.java",
      "backend-services/outpatient-service/src/main/java/com/neusoft/cloudclinic/outpatient/controller/OutpatientController.java",
      "backend-services/medical-tech-service/src/main/java/com/neusoft/cloudclinic/medicaltech/controller/MedicalTechController.java",
      "backend-services/treatment-service/src/main/java/com/neusoft/cloudclinic/treatment/controller/TreatmentController.java",
      "backend-services/prescription-service/src/main/java/com/neusoft/cloudclinic/prescription/controller/PrescriptionController.java",
      "backend-services/pharmacy-service/src/main/java/com/neusoft/cloudclinic/pharmacy/controller/PharmacyController.java",
      "backend-services/medical-record-service/src/main/java/com/neusoft/cloudclinic/medicalrecord/controller/MedicalRecordController.java",
      "backend-services/notification-service/src/main/java/com/neusoft/cloudclinic/notification/controller/NotificationController.java"
    ]
  },
  routeFiles: [
    "backend-services/patient-service/src/main/java/com/neusoft/cloudclinic/patient/controller/PatientProfileController.java",
    "backend-services/patient-service/src/main/java/com/neusoft/cloudclinic/patient/controller/PreConsultationController.java",
    "backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/controller/RegistrationController.java",
    "backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/controller/QueueController.java",
    "backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/controller/BillingController.java",
    "backend-services/outpatient-service/src/main/java/com/neusoft/cloudclinic/outpatient/controller/OutpatientController.java",
    "backend-services/medical-tech-service/src/main/java/com/neusoft/cloudclinic/medicaltech/controller/MedicalTechController.java",
    "backend-services/treatment-service/src/main/java/com/neusoft/cloudclinic/treatment/controller/TreatmentController.java",
    "backend-services/prescription-service/src/main/java/com/neusoft/cloudclinic/prescription/controller/PrescriptionController.java",
    "backend-services/pharmacy-service/src/main/java/com/neusoft/cloudclinic/pharmacy/controller/PharmacyController.java",
    "backend-services/medical-record-service/src/main/java/com/neusoft/cloudclinic/medicalrecord/controller/MedicalRecordController.java",
    "backend-services/notification-service/src/main/java/com/neusoft/cloudclinic/notification/controller/NotificationController.java"
  ],
  pageDirs: ["frontend/src/views", "frontend/src/components/workspaces"],
  capabilities: [
    {
      name: "Patient registration to paid queue readiness",
      severity: "P1",
      requirementKeywords: ["患者", "挂号", "缴费", "候诊"],
      backend: ["registrations", "charge-bills", "pay", "queue"],
      frontendApi: ["registrationApi.createAsPatient", "billingApi.pay", "registrationApi.list", "registrationApi.queue"],
      store: ["createRegistration", "payBill", "refreshPatientDashboard", "refreshQueue"],
      page: ["createRegistration", "payBill", "确认支付", "挂号", "候诊"]
    },
    {
      name: "Doctor visit, record, diagnosis, and order handoff",
      severity: "P1",
      requirementKeywords: ["接诊", "病历首页", "诊断", "医嘱"],
      backend: ["queue", "accept", "medical-record-home", "diagnoses", "medical-orders"],
      frontendApi: ["registrationApi.accept", "outpatientApi.medicalRecordHome", "outpatientApi.diagnosis", "outpatientApi.order"],
      store: ["callAndAccept", "saveInitialRecord", "saveDiagnosisRecord", "createOrder"],
      page: ["callAndAccept", "saveInitial", "saveDiagnosis", "createOrder", "接诊", "医嘱"]
    },
    {
      name: "Paid medical orders become execution tasks",
      severity: "P1",
      requirementKeywords: ["检查", "检验", "处置", "执行"],
      backend: ["charge-bills", "pay", "medical-tech", "treatment", "tasks"],
      frontendApi: ["billingApi.pay", "medicalTechApi.tasks", "treatmentApi.tasks"],
      store: ["payBill", "refreshMedicalTechTasks", "refreshTreatmentTasks"],
      page: ["BillingWorkspace", "TechWorkspace", "TreatmentWorkspace", "确认支付", "刷新"]
    },
    {
      name: "Execution result returns to doctor result view",
      severity: "P1",
      requirementKeywords: ["执行", "结果", "报告"],
      backend: ["final-result", "execution-records", "visit-cases"],
      frontendApi: ["medicalTechApi.finalResult", "treatmentApi.record", "outpatientApi.visitCase"],
      store: ["refreshMedicalTechTasks", "refreshTreatmentTasks", "selectDoctorVisit"],
      page: ["DoctorResults", "finalResult", "execution-records", "检查检验结果", "处置记录"]
    },
    {
      name: "Confirmed prescription to paid dispensing",
      severity: "P1",
      requirementKeywords: ["处方", "缴费", "发药"],
      backend: ["prescriptions", "confirm", "charge-bills", "pay", "dispense-orders", "dispense"],
      frontendApi: ["prescriptionApi.create", "prescriptionApi.confirm", "billingApi.pay", "pharmacyApi.orders", "pharmacyApi.dispense"],
      store: ["createPrescription", "confirmReviewedPrescription", "payBill", "refreshPharmacy", "dispenseSelected"],
      page: ["createPrescription", "confirmReviewedPrescription", "BillingWorkspace", "PharmacyWorkspace", "发药"]
    },
    {
      name: "Archive readiness reaches patient-visible record and notification",
      severity: "P1",
      requirementKeywords: ["归档", "病历", "通知", "患者"],
      backend: ["case-archives", "archive", "medical-record", "notifications"],
      frontendApi: ["medicalRecordApi.check", "medicalRecordApi.archive", "medicalRecordApi.list", "notificationApi.list"],
      store: ["generateRecordAndArchive", "refreshPatientArtifacts", "refreshNotifications"],
      page: ["generateRecordAndArchive", "病历归档", "通知", "record-list"]
    }
  ],
  checks: [
    {
      area: "runtime-boundary",
      name: "Full-flow harness stays static and delegates runtime smoke",
      severity: "Info",
      file: "api",
      any: ["export const registrationApi", "export const billingApi", "export const medicalRecordApi"],
      suggestion: "Use this module output as a preflight manifest; runtime smoke remains responsible for Docker, data setup, and HTTP calls."
    },
    {
      area: "wave2-smoke-contract",
      name: "Workflow store exposes the full-flow mutation chain for smoke scripts",
      severity: "P1",
      file: "store",
      all: [
        "createRegistration",
        "payBill",
        "callAndAccept",
        "saveInitialRecord",
        "saveDiagnosisRecord",
        "createOrder",
        "confirmReviewedPrescription",
        "dispenseSelected",
        "generateRecordAndArchive"
      ],
      suggestion: "Keep smoke scripts aligned to these real UI/store commands instead of static fixtures or success text."
    },
    {
      area: "artifact-refresh",
      name: "Patient-visible artifacts refresh after billing and archive mutations",
      severity: "P1",
      file: "store",
      all: ["await this.refreshBills", "this.refreshPatientArtifacts()", "this.loadNotifications()"],
      suggestion: "Full-flow smoke should assert post-mutation patient artifacts and notifications from runtime responses."
    },
    {
      area: "execution-boundary",
      name: "Execution checks require both medical-tech and treatment task surfaces",
      severity: "P1",
      file: "page",
      all: ["medicalTechApi.finalResult", "treatmentApi.record", "treatmentApi.complete"],
      suggestion: "Do not mark the execution segment complete from doctor-order evidence alone."
    }
  ]
};
