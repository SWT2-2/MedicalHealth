const WEIGHTS = [7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2];
const CHECK_CODES = ["1", "0", "X", "9", "8", "7", "6", "5", "4", "3", "2"];
const ID_CARD_PATTERN = /^[1-9]\d{16}[\dXx]$/;

export function normalizeResidentIdCard(idCardNo: string) {
  return idCardNo.trim().toUpperCase();
}

export function isValidResidentIdCard(idCardNo: string) {
  const normalized = normalizeResidentIdCard(idCardNo);
  if (!ID_CARD_PATTERN.test(normalized)) {
    return false;
  }
  const birthDate = normalized.slice(6, 14);
  const year = Number(birthDate.slice(0, 4));
  const month = Number(birthDate.slice(4, 6));
  const day = Number(birthDate.slice(6, 8));
  const date = new Date(year, month - 1, day);
  if (
    Number.isNaN(date.getTime()) ||
    date.getFullYear() !== year ||
    date.getMonth() !== month - 1 ||
    date.getDate() !== day
  ) {
    return false;
  }
  const sum = normalized
    .slice(0, 17)
    .split("")
    .reduce((acc, digit, index) => acc + Number(digit) * WEIGHTS[index], 0);
  return CHECK_CODES[sum % 11] === normalized.slice(17);
}

export function buildResidentIdCard(prefix17: string) {
  const body = prefix17.trim().slice(0, 17);
  if (!/^[1-9]\d{16}$/.test(body)) {
    throw new Error("身份证前17位格式不正确");
  }
  const sum = body
    .split("")
    .reduce((acc, digit, index) => acc + Number(digit) * WEIGHTS[index], 0);
  return `${body}${CHECK_CODES[sum % 11]}`;
}

function seedToHash(seed: number | string) {
  const text = String(seed || Date.now());
  let hash = 2166136261;
  for (let index = 0; index < text.length; index += 1) {
    hash ^= text.charCodeAt(index);
    hash = Math.imul(hash, 16777619);
  }
  return hash >>> 0;
}

export function demoResidentIdCard(seed: number | string = Date.now()) {
  const hash = seedToHash(seed);
  const areaSuffix = String(100 + (hash % 900)).padStart(3, "0");
  const sequence = String(Math.floor(hash / 900) % 1000).padStart(3, "0");
  return buildResidentIdCard(`110${areaSuffix}19900101${sequence}`);
}
