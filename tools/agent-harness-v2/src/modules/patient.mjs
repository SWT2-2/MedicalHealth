export const patientModule = {
  name: "patient",
  label: "Patient portal closed-loop evidence scan",
  requirements: "docs/1_requirements.md",
  files: {
    requirements: "docs/1_requirements.md",
    design: "docs/2_design.md",
    menu: "frontend/src/config/menu.ts",
    api: "frontend/src/api/services.ts",
    store: "frontend/src/stores/workflow.ts",
    page: [
      "frontend/src/views/LoginView.vue",
      "frontend/src/components/workspaces/PatientPortal.vue"
    ],
    backendController: [
      "backend-services/patient-service/src/main/java/com/neusoft/cloudclinic/patient/controller/PatientProfileController.java",
      "backend-services/patient-service/src/main/java/com/neusoft/cloudclinic/patient/controller/PreConsultationController.java",
      "backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/controller/RegistrationController.java",
      "backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/controller/QueueController.java",
      "backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/controller/BillingController.java",
      "backend-services/medical-record-service/src/main/java/com/neusoft/cloudclinic/medicalrecord/controller/MedicalRecordController.java"
    ]
  },
  routeFiles: [
    "backend-services/patient-service/src/main/java/com/neusoft/cloudclinic/patient/controller/PatientProfileController.java",
    "backend-services/patient-service/src/main/java/com/neusoft/cloudclinic/patient/controller/PreConsultationController.java",
    "backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/controller/RegistrationController.java",
    "backend-services/registration-service/src/main/java/com/neusoft/cloudclinic/registration/controller/QueueController.java",
    "backend-services/billing-service/src/main/java/com/neusoft/cloudclinic/billing/controller/BillingController.java",
    "backend-services/medical-record-service/src/main/java/com/neusoft/cloudclinic/medicalrecord/controller/MedicalRecordController.java"
  ],
  pageDirs: ["frontend/src/views", "frontend/src/components/workspaces"],
  capabilities: [
    {
      name: "Patient registration and authenticated login",
      severity: "P1",
      requirementKeywords: ["患者", "登录", "注册"],
      backend: ["patient", "register", "login", "profile"],
      frontendApi: ["patientApi.register", "patientApi.login", "patientApi.profile"],
      store: ["ensurePatient", "loadPatientProfile", "patientApi.register", "patientApi.login"],
      page: ["submitLogin", "patientMode", "registerForm", "进入患者端", "注册并进入患者端"]
    },
    {
      name: "AI pre-consultation and triage recommendation",
      severity: "P1",
      requirementKeywords: ["预问诊", "分诊", "推荐医生"],
      backend: ["triage", "consult", "pre-consultation"],
      frontendApi: ["patientApi.triage"],
      store: ["triageConsult", "patientApi.triage"],
      page: ["triageConsult", "AI 预问诊", "推荐医生"]
    },
    {
      name: "Patient self-registration appointment flow",
      severity: "P1",
      requirementKeywords: ["挂号", "排班", "候诊"],
      backend: ["registrations", "schedules", "queue"],
      frontendApi: ["catalogApi.schedules", "registrationApi.createAsPatient", "registrationApi.list"],
      store: ["loadSchedules", "createRegistration", "refreshPatientRegistrations"],
      page: ["loadSchedules", "createRegistration", "挂号", "排班"]
    },
    {
      name: "Patient payment and artifact dashboard",
      severity: "P1",
      requirementKeywords: ["缴费", "处方", "发药", "病历"],
      backend: ["billing", "charge-bills", "medical-record", "mine"],
      frontendApi: ["billingApi.bills", "billingApi.pay", "medicalRecordApi.list", "outpatientApi.mine"],
      store: ["refreshBills", "payBill", "refreshPatientArtifacts"],
      page: ["payBill", "refreshPatientDashboard", "病历归档", "处方"]
    }
  ],
  checks: [
    {
      area: "module-scope",
      name: "Patient module scans both login and portal surfaces",
      severity: "Info",
      file: "page",
      all: ["patientMode", "refreshPatientDashboard", "triageConsult"]
    },
    {
      area: "quality-gate-boundary",
      name: "Patient read-only dashboard loading must not be treated as mutation success",
      severity: "Info",
      file: "page",
      any: ["refreshPatientDashboard", "refreshPatientArtifacts", "loadSchedules"]
    }
  ]
};
