import { describe, expect, it } from "vitest";
import { buildLabTrend, extractLabIndicators } from "./labTrend";

describe("检验指标趋势数据抽取", () => {
  it("解析常见检验结果文本中的指标、数值与单位", () => {
    expect(extractLabIndicators("ALT 23U/L，AST 21U/L，肌酐 72umol/L，尿素 5.2mmol/L。")).toEqual([
      { name: "ALT", value: 23, unit: "U/L" },
      { name: "AST", value: 21, unit: "U/L" },
      { name: "肌酐", value: 72, unit: "umol/L" },
      { name: "尿素", value: 5.2, unit: "mmol/L" }
    ]);
  });

  it("忽略参考区间、箭头、面板前缀与时间字段", () => {
    expect(extractLabIndicators("白细胞计数 6.5×10^9/L（参考范围 3.5-9.5），血红蛋白：145 g/L ↑")).toEqual([
      { name: "白细胞计数", value: 6.5, unit: "×10^9/L" },
      { name: "血红蛋白", value: 145, unit: "g/L" }
    ]);
    expect(extractLabIndicators("血常规：WBC 6.5×10^9/L；尿常规：尿蛋白 0.2g/L")).toEqual([
      { name: "WBC", value: 6.5, unit: "×10^9/L" },
      { name: "尿蛋白", value: 0.2, unit: "g/L" }
    ]);
    expect(extractLabIndicators("报告时间：2026-06-22，检测时间：2026-06-22，参考范围：3.5-9.5")).toEqual([]);
    expect(extractLabIndicators("K+ 4.1mmol/L，HbA1c 5.6%，25-OH-VD 30ng/mL")).toEqual([
      { name: "K+", value: 4.1, unit: "mmol/L" },
      { name: "HbA1c", value: 5.6, unit: "%" },
      { name: "25-OH-VD", value: 30, unit: "ng/mL" }
    ]);
  });

  it("空值与无数值文本安全返回空结果", () => {
    expect(extractLabIndicators("")).toEqual([]);
    expect(extractLabIndicators(null)).toEqual([]);
    expect(extractLabIndicators(undefined)).toEqual([]);
    expect(extractLabIndicators("检验结果：未见明显异常")).toEqual([]);
    expect(extractLabIndicators("参考值：3.5-9.5")).toEqual([]);
  });

  it("按时间升序构建多指标折线序列并保留空档", () => {
    const rows = [
      {
        id: 3,
        itemName: "血常规",
        finalResult: { resultContent: "白细胞 6.5×10^9/L", confirmedAt: "2026-06-24T08:00:00" }
      },
      {
        id: 2,
        itemName: "肝肾功能",
        finalResult: { resultContent: "ALT 35U/L，肌酐 80umol/L", confirmedAt: "2026-06-23T09:42:00" }
      },
      {
        id: 4,
        itemName: "未见异常",
        finalResult: { resultContent: "未见明显异常", confirmedAt: "2026-06-25T08:00:00" }
      },
      {
        id: 1,
        itemName: "肝肾功能",
        finalResult: { resultContent: "ALT 23U/L，肌酐 72umol/L", confirmedAt: "2026-06-22T09:42:00" }
      }
    ];
    const trend = buildLabTrend(rows);

    expect(trend.labels).toEqual(["06-22 09:42", "06-23 09:42", "06-24 08:00"]);
    expect(trend.series.map((series) => series.name)).toEqual(["ALT", "肌酐", "白细胞"]);
    expect(trend.series.find((series) => series.name === "ALT")).toMatchObject({
      unit: "U/L",
      values: [23, 35, null],
      pointCount: 2
    });
    expect(trend.series.find((series) => series.name === "肌酐")).toMatchObject({
      unit: "umol/L",
      values: [72, 80, null],
      pointCount: 2
    });
    expect(trend.series.find((series) => series.name === "白细胞")).toMatchObject({
      unit: "×10^9/L",
      values: [null, null, 6.5],
      pointCount: 1
    });
    expect(trend.totalReadings).toBe(5);
  });

  it("指标名大小写合并同一条序列，缺失时间使用项目名兜底", () => {
    const trend = buildLabTrend([
      { itemName: "肝功能", resultContent: "alt 10U/L" },
      { itemName: "肝功能", resultContent: "ALT 20 U/L" }
    ]);
    expect(trend.labels).toEqual(["肝功能", "肝功能"]);
    expect(trend.series).toHaveLength(1);
    expect(trend.series[0].values).toEqual([10, 20]);
    expect(trend.series[0].pointCount).toBe(2);
  });

  it("空列表或无非数值内容返回空态结构", () => {
    const empty = { labels: [], series: [], totalReadings: 0 };
    expect(buildLabTrend([])).toEqual(empty);
    expect(buildLabTrend(null)).toEqual(empty);
    expect(buildLabTrend([
      { itemName: "检查", finalResult: { resultContent: "未见明显异常" } }
    ])).toEqual(empty);
  });
});
