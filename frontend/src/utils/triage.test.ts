import { describe, expect, it } from "vitest";
import {
  detectTriagePriority,
  getTriageWaitingMinutes,
  sortTasksByTriage
} from "./triage";

const NOW = Date.parse("2026-06-23T10:00:00Z");

describe("AI 智能分诊排序", () => {
  it("按急症、高优、空腹与等待时长稳定排序", () => {
    const tasks = [
      { id: 1, itemName: "血常规", createdAt: "2026-06-23T09:50:00Z" },
      { id: 2, itemName: "急诊心肌酶", createdAt: "2026-06-23T09:55:00Z" },
      { id: 3, itemName: "空腹血糖", createdAt: "2026-06-23T09:30:00Z" },
      { id: 4, itemName: "肝肾功能", createdAt: "2026-06-23T09:00:00Z" },
      { id: 5, itemName: "高优会诊项目", createdAt: "2026-06-23T09:40:00Z" }
    ];
    const snapshot = tasks.map((task) => task.id);
    const sorted = sortTasksByTriage(tasks, NOW);

    expect(sorted.map((row) => row.task.id)).toEqual([2, 5, 3, 4, 1]);
    expect(sorted.map((row) => row.priorityLabel)).toEqual([
      "急症优先", "高优优先", "空腹优先", "常规", "常规"
    ]);
    expect(sorted.find((row) => row.task.id === 4)?.waitingMinutes).toBe(60);
    expect(sorted.find((row) => row.task.id === 1)?.waitingMinutes).toBe(10);
    expect(tasks.map((task) => task.id)).toEqual(snapshot);
  });

  it("识别关键词标签并支持英文大小写", () => {
    expect(detectTriagePriority({ itemName: "急症优先检查" })).toMatchObject({
      level: "EMERGENCY",
      label: "急症优先"
    });
    expect(detectTriagePriority({ itemName: "STAT Troponin" })).toMatchObject({ level: "EMERGENCY" });
    expect(detectTriagePriority({ itemName: "高优复查", executionSummary: "建议优先安排" })).toMatchObject({
      level: "HIGH",
      label: "高优优先"
    });
    expect(detectTriagePriority({ itemName: "Fasting glucose" })).toMatchObject({
      level: "FASTING",
      label: "空腹优先"
    });
    expect(detectTriagePriority({ itemName: "糖耐量试验" })).toMatchObject({ level: "FASTING" });
    expect(detectTriagePriority({ itemName: "尿常规" })).toMatchObject({
      level: "NORMAL",
      label: "常规"
    });
  });

  it("等待时长取可用最早时间，缺失或异常时间安全归零", () => {
    expect(getTriageWaitingMinutes({
      createdAt: "2026-06-23T09:30:00Z",
      sampleCollectedAt: "2026-06-23T09:00:00Z"
    }, NOW)).toBe(60);
    expect(getTriageWaitingMinutes({ updatedAt: "2026-06-23T09:30:00Z" }, NOW)).toBe(30);
    expect(getTriageWaitingMinutes({ createdAt: "invalid-date" }, NOW)).toBe(0);
    expect(getTriageWaitingMinutes({ createdAt: "2026-06-23T10:30:00Z" }, NOW)).toBe(0);
    expect(getTriageWaitingMinutes(null, NOW)).toBe(0);
  });

  it("空列表、缺失时间与同优先级保持原始顺序", () => {
    expect(sortTasksByTriage([], NOW)).toEqual([]);
    expect(sortTasksByTriage(null, NOW)).toEqual([]);
    expect(sortTasksByTriage(undefined, NOW)).toEqual([]);
    const tasks = [
      { id: 11, itemName: "常规甲" },
      { id: 12, itemName: "常规乙" },
      { id: 13, itemName: "常规丙" }
    ];
    expect(sortTasksByTriage(tasks, NOW).map((row) => row.task.id)).toEqual([11, 12, 13]);
    expect(detectTriagePriority(null).label).toBe("常规");
    expect(detectTriagePriority({}).label).toBe("常规");
  });
});
