const BASE_URL = process.env.BASE_URL || "http://localhost:8080";
const RUN_ID = new Date().toISOString().replace(/[-:.TZ]/g, "").slice(0, 14);
const password = process.env.TEST_PASSWORD || "password";

const state = {
  tokens: {},
  checks: []
};

function log(step, detail = "") {
  const line = detail ? `${step}: ${detail}` : step;
  console.log(line);
  state.checks.push(line);
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function authHeaders(role) {
  const token = state.tokens[role];
  return token ? { Authorization: `Bearer ${token}` } : {};
}

async function raw(method, path, { role, body, headers = {}, query } = {}) {
  const url = new URL(path, BASE_URL);
  if (query) {
    Object.entries(query).forEach(([key, value]) => {
      if (value !== undefined && value !== null) url.searchParams.set(key, String(value));
    });
  }
  let response;
  let text;
  for (let attempt = 1; attempt <= 8; attempt += 1) {
    response = await fetch(url, {
      method,
      headers: {
        "Content-Type": "application/json",
        ...authHeaders(role),
        ...headers
      },
      body: body === undefined ? undefined : JSON.stringify(body)
    });
    text = await response.text();
    if (![500, 502, 503, 504].includes(response.status) || attempt === 8) break;
    await sleep(1000 * attempt);
  }
  let json;
  try {
    json = text ? JSON.parse(text) : null;
  } catch {
    json = { raw: text };
  }
  return { status: response.status, ok: response.ok, json, text, url: url.toString() };
}

async function expectSuccess(label, method, path, options) {
  const result = await raw(method, path, options);
  if (!result.ok || result.json?.code !== "SUCCESS") {
    throw new Error(`${label} expected SUCCESS, got ${result.status}/${result.json?.code}: ${result.json?.message || result.text}`);
  }
  log("允许通过", label);
  return result.json.data;
}

async function expectFailure(label, method, path, expectedStatus, expectedCode, options) {
  const result = await raw(method, path, options);
  if (result.status !== expectedStatus || result.json?.code !== expectedCode) {
    throw new Error(`${label} expected ${expectedStatus}/${expectedCode}, got ${result.status}/${result.json?.code}: ${result.json?.message || result.text}`);
  }
  log("越权拒绝", `${label} -> ${result.status}/${result.json.code}/${result.json.message}`);
  return result.json;
}

function idCardFor(tag) {
  const seed = Number(`${RUN_ID.slice(-8)}${String(tag).padStart(2, "0").slice(-2)}`) % 100000;
  const day = String((seed % 28) + 1).padStart(2, "0");
  const month = String((Math.floor(seed / 28) % 12) + 1).padStart(2, "0");
  const sequence = String((Math.floor(seed / 336) % 1000) || 1).padStart(3, "0");
  const base = `1101011990${month}${day}${sequence}`;
  const weights = [7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2];
  const checks = ["1", "0", "X", "9", "8", "7", "6", "5", "4", "3", "2"];
  const sum = base.split("").reduce((acc, digit, index) => acc + Number(digit) * weights[index], 0);
  return `${base}${checks[sum % 11]}`;
}

async function captchaChallenge() {
  const data = await expectSuccess("验证码公开接口", "GET", "/api/auth/captcha");
  const encoded = (data.imageDataUri || "").split(",")[1] || "";
  const svg = Buffer.from(encoded, "base64").toString("utf8");
  const code = svg.match(/>([A-Z0-9]{4,6})<\/text>/i)?.[1];
  if (!data.captchaId || !code) {
    throw new Error("验证码解析失败");
  }
  return { captchaId: data.captchaId, code };
}

async function login(role, username, activeRole) {
  const captcha = await captchaChallenge();
  const data = await expectSuccess(`登录 ${activeRole}`, "POST", "/api/auth/login", {
    body: { username, password, activeRole, captchaId: captcha.captchaId, captcha: captcha.code }
  });
  state.tokens[role] = data.accessToken;
  log("登录成功", `${username}/${activeRole}`);
}

async function registerPatientAndLogin() {
  const tag = Number(RUN_ID.slice(-4));
  const phone = `139${Date.now().toString().slice(-6)}88`;
  const realName = `权限患者${RUN_ID}`;
  const registerCaptcha = await captchaChallenge();
  await expectSuccess("患者注册公开接口", "POST", "/api/patient/register", {
    body: {
      realName,
      phone,
      gender: "MALE",
      password,
      birthDate: "1990-01-01",
      idDocumentType: "ID_CARD",
      idDocumentNo: idCardFor(tag),
      address: "角色边界测试地址",
      emergencyContactName: "自动化联系人",
      emergencyContactPhone: "13924000002",
      captchaId: registerCaptcha.captchaId,
      captcha: registerCaptcha.code
    }
  });
  const captcha = await captchaChallenge();
  const data = await expectSuccess("患者登录公开接口", "POST", "/api/patient/login", {
    body: { username: phone, password, captchaId: captcha.captchaId, captcha: captcha.code }
  });
  state.tokens.patient = data.accessToken;
  log("患者登录成功", `${realName}/${phone}`);
}

async function main() {
  await expectFailure("未登录访问药房库存", "GET", "/api/pharmacy/inventory", 401, "AUTH_REQUIRED");

  await registerPatientAndLogin();
  await login("cashier", "cashier_demo", "CASHIER");
  await login("doctor", "doctor_resp_demo", "DOCTOR");
  await login("exam", "exam_doctor_demo", "EXAM_DOCTOR");
  await login("lab", "lab_doctor_demo", "LAB_DOCTOR");
  await login("pharmacy", "pharmacy_demo", "PHARMACY");
  await login("treatment", "treatment_demo", "TREATMENT");
  await login("admin", "admin_demo", "ADMIN");

  await expectSuccess("患者可查看本人档案", "GET", "/api/patient/profile", { role: "patient" });
  await expectSuccess("患者可查看本人费用", "GET", "/api/billing/charge-bills", { role: "patient" });
  await expectSuccess("收费员可查看收费列表", "GET", "/api/billing/charge-bills", { role: "cashier" });
  await expectSuccess("医生可查看自己接诊概览", "GET", "/api/outpatient/doctor/visit-overviews", { role: "doctor" });
  await expectSuccess("检查医生可查看检查任务", "GET", "/api/medical-tech/tasks", {
    role: "exam",
    query: { taskType: "EXAMINATION" }
  });
  await expectSuccess("检验医生可查看检验任务", "GET", "/api/medical-tech/tasks", {
    role: "lab",
    query: { taskType: "LAB_TEST" }
  });
  await expectSuccess("药师可查看药房库存", "GET", "/api/pharmacy/inventory", { role: "pharmacy" });
  await expectSuccess("处置人员可查看处置任务", "GET", "/api/treatment/tasks", {
    role: "treatment",
    query: { taskType: "TREATMENT" }
  });
  await expectSuccess("管理员可查看角色定义", "GET", "/api/auth/admin/roles", { role: "admin" });
  await expectSuccess("管理员可查看运维目标", "GET", "/api/ops/targets", { role: "admin" });

  await expectFailure("收费员不能查看患者个人档案", "GET", "/api/patient/profile", 403, "FORBIDDEN", { role: "cashier" });
  await expectFailure("患者不能查看药房库存", "GET", "/api/pharmacy/inventory", 403, "FORBIDDEN", { role: "patient" });
  await expectFailure("患者不能查看医技检查任务", "GET", "/api/medical-tech/tasks", 403, "FORBIDDEN", {
    role: "patient",
    query: { taskType: "EXAMINATION" }
  });
  await expectFailure("患者不能查看医生接诊概览", "GET", "/api/outpatient/doctor/visit-overviews", 403, "FORBIDDEN", { role: "patient" });
  await expectFailure("医生不能查看药房发药队列", "GET", "/api/pharmacy/dispense-orders", 403, "FORBIDDEN", { role: "doctor" });
  await expectFailure("医生不能查看管理端角色定义", "GET", "/api/auth/admin/roles", 403, "FORBIDDEN", { role: "doctor" });
  await expectFailure("收费员不能查看药房库存", "GET", "/api/pharmacy/inventory", 403, "FORBIDDEN", { role: "cashier" });
  await expectFailure("药师不能查看收费列表", "GET", "/api/billing/charge-bills", 403, "FORBIDDEN", { role: "pharmacy" });
  await expectFailure("药师不能执行处置任务列表", "GET", "/api/treatment/tasks", 403, "FORBIDDEN", {
    role: "pharmacy",
    query: { taskType: "TREATMENT" }
  });
  await expectFailure("检查医生不能查看检验任务", "GET", "/api/medical-tech/tasks", 403, "FORBIDDEN", {
    role: "exam",
    query: { taskType: "LAB_TEST" }
  });
  await expectFailure("检验医生不能查看检查任务", "GET", "/api/medical-tech/tasks", 403, "FORBIDDEN", {
    role: "lab",
    query: { taskType: "EXAMINATION" }
  });
  await expectFailure("处置人员不能查看医技任务", "GET", "/api/medical-tech/tasks", 403, "FORBIDDEN", {
    role: "treatment",
    query: { taskType: "EXAMINATION" }
  });
  await expectFailure("非管理员不能查看运维目标", "GET", "/api/ops/targets", 403, "FORBIDDEN", { role: "doctor" });

  log("角色权限边界回归通过", `${state.checks.length} checks`);
}

main().catch((error) => {
  console.error("角色权限边界回归失败");
  console.error(error);
  process.exit(1);
});
