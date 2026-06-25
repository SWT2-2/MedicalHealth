const WEIGHTS = [7, 9, 10, 5, 8, 4, 2, 1, 6, 3, 7, 9, 10, 5, 8, 4, 2];
const CHECK_CODES = ["1", "0", "X", "9", "8", "7", "6", "5", "4", "3", "2"];
const ID_CARD_PATTERN = /^[1-9]\d{5}\d{8}[\dXx]$/;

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
