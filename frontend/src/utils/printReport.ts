export interface LabPrintRow {
  itemName?: string | null;
  resultContent?: string | null;
  conclusion?: string | null;
  statusText?: string | null;
}

export interface LabPrintReportInput {
  title: string;
  patientName: string;
  visitLabel: string;
  generatedAt: string;
  rows: readonly LabPrintRow[];
}

export function escapePrintHtml(value: unknown): string {
  return String(value ?? "")
    .replace(/&/gu, "&amp;")
    .replace(/</gu, "&lt;")
    .replace(/>/gu, "&gt;")
    .replace(/"/gu, "&quot;")
    .replace(/'/gu, "&#39;");
}

/**
 * Builds a self-contained, print-friendly report page. The new window runs window.print()
 * after loading so browsers open their native print preview / "save as PDF" dialog.
 */
export function buildLabResultsPrintHtml(input: LabPrintReportInput): string {
  const rows = Array.isArray(input.rows) ? input.rows : [];
  const body = rows.length
    ? rows.map((row, index) => `
        <tr>
          <td>${index + 1}</td>
          <td>${escapePrintHtml(row.itemName || "-")}</td>
          <td>${escapePrintHtml(row.resultContent || "-")}</td>
          <td>${escapePrintHtml(row.conclusion || "-")}</td>
          <td>${escapePrintHtml(row.statusText || "-")}</td>
        </tr>`).join("")
    : `<tr><td colspan="5">暂无检验结果</td></tr>`;

  return `<!doctype html>
<html lang="zh-CN">
<head>
  <meta charset="utf-8" />
  <title>${escapePrintHtml(input.title)}</title>
  <style>
    * { box-sizing: border-box; }
    body { margin: 0; padding: 28px; color: #1f2937; font-family: "SimSun", "Songti SC", "Microsoft YaHei", serif; font-size: 13px; }
    h1 { margin: 0 0 14px; font-size: 22px; text-align: center; letter-spacing: 2px; }
    .meta { display: flex; flex-wrap: wrap; gap: 8px 28px; margin-bottom: 16px; padding-bottom: 10px; border-bottom: 2px solid #1f2937; }
    .meta span { white-space: nowrap; }
    table { width: 100%; border-collapse: collapse; }
    th, td { padding: 8px 10px; border: 1px solid #4b5563; text-align: left; vertical-align: top; line-height: 1.6; }
    th { background: #f3f4f6; font-weight: 700; }
    .actions { margin-bottom: 16px; text-align: right; }
    .actions button { padding: 8px 16px; border: 1px solid #2563eb; border-radius: 6px; background: #2563eb; color: #fff; cursor: pointer; }
    .footer { margin-top: 18px; color: #6b7280; font-size: 12px; }
    @media print { .actions { display: none; } body { padding: 0; } }
  </style>
</head>
<body>
  <div class="actions"><button type="button" onclick="window.print()">打印 / 另存为 PDF</button></div>
  <h1>${escapePrintHtml(input.title)}报告</h1>
  <div class="meta">
    <span>患者：${escapePrintHtml(input.patientName || "-")}</span>
    <span>就诊：${escapePrintHtml(input.visitLabel || "-")}</span>
    <span>生成时间：${escapePrintHtml(input.generatedAt || "-")}</span>
  </div>
  <table>
    <thead>
      <tr>
        <th style="width: 48px;">序号</th>
        <th style="width: 180px;">项目</th>
        <th>结果摘要</th>
        <th style="width: 190px;">结论</th>
        <th style="width: 110px;">状态</th>
      </tr>
    </thead>
    <tbody>${body}
    </tbody>
  </table>
  <div class="footer">本报告仅用于临床诊疗参考，请结合患者实际情况综合判断。</div>
  <script>
    window.addEventListener("load", function () {
      window.focus();
      window.print();
    });
  </script>
</body>
</html>`;
}
