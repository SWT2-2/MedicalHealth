import { describe, expect, it } from "vitest";
import { buildLabResultsPrintHtml, escapePrintHtml } from "./printReport";

describe("检验结果打印报告", () => {
  it("生成带自动打印与转义的规范报告页面", () => {
    const html = buildLabResultsPrintHtml({
      title: "检验结果",
      patientName: "张<三>",
      visitLabel: "当前就诊",
      generatedAt: "2026-06-23 10:00:00",
      rows: [
        {
          itemName: "血常规",
          resultContent: "WBC < 6.5 & 正常",
          conclusion: "未见异常",
          statusText: "结果已回流"
        }
      ]
    });
    expect(html).toContain("张&lt;三&gt;");
    expect(html).toContain("WBC &lt; 6.5 &amp; 正常");
    expect(html).toContain("血常规");
    expect(html).toContain("window.print()");
    expect(html).toContain("检验结果报告");
  });

  it("空结果生成温和空态并安全转义", () => {
    const html = buildLabResultsPrintHtml({
      title: "检验结果",
      patientName: "",
      visitLabel: "",
      generatedAt: "",
      rows: []
    });
    expect(html).toContain("暂无检验结果");
    expect(escapePrintHtml(null)).toBe("");
    expect(escapePrintHtml('<script>alert("x")</script>'))
      .toBe("&lt;script&gt;alert(&quot;x&quot;)&lt;/script&gt;");
  });
});
