import { describe, expect, it } from "vitest";
import { maskSensitiveValue } from "./privacy";

describe("maskSensitiveValue", () => {
  it("按类型脱敏手机号与证件号", () => {
    expect(maskSensitiveValue("13800000001")).toBe("138****0001");
    expect(maskSensitiveValue("13800000001", "phone")).toBe("138****0001");
    expect(maskSensitiveValue("110101199001014567", "idDocument")).toBe("110101********4567");
    expect(maskSensitiveValue("11010119900101456X", "idDocument")).toBe("110101********456X");
  });

  it("空值与空白保持为空串", () => {
    expect(maskSensitiveValue("")).toBe("");
    expect(maskSensitiveValue("   ")).toBe("");
    expect(maskSensitiveValue(null)).toBe("");
    expect(maskSensitiveValue(undefined, "idDocument")).toBe("");
  });

  it("短值与中间长度边界不会泄露完整内容", () => {
    expect(maskSensitiveValue("1234", "phone")).toBe("****");
    expect(maskSensitiveValue("12345", "phone")).toBe("12*45");
    expect(maskSensitiveValue("1234567", "phone")).toBe("12***67");
    expect(maskSensitiveValue("12345678", "phone")).toBe("123*5678");
    expect(maskSensitiveValue("ABCDEF", "idDocument")).toBe("******");
    expect(maskSensitiveValue("11010119900101", "idDocument")).toBe("11**********01");
    expect(maskSensitiveValue("110101199001014", "idDocument")).toBe("110101*****1014");
  });

  it("去除首尾空白后仍按原长度脱敏", () => {
    expect(maskSensitiveValue(" 13800000001 ", "phone")).toBe("138****0001");
  });
});
