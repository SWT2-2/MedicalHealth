export interface LabIndicatorReading {
  name: string;
  value: number;
  unit: string;
}

export interface LabResultRowLike {
  id?: number | string;
  itemName?: string | null;
  resultContent?: string | null;
  executionSummary?: string | null;
  confirmedAt?: string | null;
  completedAt?: string | null;
  updatedAt?: string | null;
  createdAt?: string | null;
  finalResult?: {
    resultContent?: string | null;
    conclusion?: string | null;
    confirmedAt?: string | null;
  } | null;
}

export interface LabTrendSeries {
  name: string;
  unit: string;
  values: Array<number | null>;
  pointCount: number;
}

export interface LabTrendData {
  labels: string[];
  series: LabTrendSeries[];
  totalReadings: number;
}

const SEGMENT_PATTERN = /^([A-Za-z\u4e00-\u9fa5\d][A-Za-z0-9\u4e00-\u9fa5%_./+\-\s]*?)\s*(?:[:：]\s*|\s+)(-?\d+(?:\.\d+)?)\s*(.*)$/u;
const IGNORED_NAMES = /^(参考范围|参考值|正常范围|正常值|单位|检验者|审核者|检测时间|报告时间|审核时间|采样时间|接收时间|打印时间)$/u;

function stripPanelPrefix(segment: string) {
  const match = segment.match(/^([^:：]{1,20})[:：]\s*(.+)$/u);
  if (!match) return segment;
  const before = match[1];
  const after = match[2];
  if (/\d/u.test(before)) return segment;
  const firstDigit = after.search(/\d/u);
  const leading = firstDigit === -1 ? after : after.slice(0, firstDigit);
  return /[A-Za-z\u4e00-\u9fa5]/u.test(leading) ? after : segment;
}

/**
 * Extracts numeric indicator readings from free-text lab result content such as
 * "ALT 23U/L，AST 21U/L，肌酐 72umol/L".
 */
export function extractLabIndicators(text: string | null | undefined): LabIndicatorReading[] {
  const source = String(text ?? "").trim();
  if (!source) return [];
  const cleaned = source
    .replace(/[（(][^）)]*[）)]/gu, " ")
    .replace(/[↑↓]/gu, " ");
  const segments = cleaned.split(/[\n\r，,；;。、|]+/u);
  const readings: LabIndicatorReading[] = [];
  for (const rawSegment of segments) {
    const segment = stripPanelPrefix(rawSegment.trim());
    if (!segment) continue;
    const match = segment.match(SEGMENT_PATTERN);
    if (!match) continue;
    const name = match[1].replace(/\s+/gu, " ").trim();
    const value = Number(match[2]);
    const unit = match[3]
      .trim()
      .replace(/[。，,；;]+$/u, "")
      .replace(/\s+[HL]$/u, "");
    if (
      !name
      || name.length > 24
      || !/[A-Za-z\u4e00-\u9fa5]/u.test(name)
      || IGNORED_NAMES.test(name)
      || !Number.isFinite(value)
    ) {
      continue;
    }
    readings.push({ name, value, unit });
  }
  return readings;
}

function resolveLabContent(row: LabResultRowLike | null | undefined) {
  if (!row) return "";
  return row.finalResult?.resultContent || row.resultContent || row.executionSummary || "";
}

function resolveLabTimestamp(row: LabResultRowLike | null | undefined) {
  if (!row) return "";
  return row.finalResult?.confirmedAt || row.confirmedAt || row.completedAt || row.updatedAt || row.createdAt || "";
}

function parseTimestamp(value: string) {
  if (!value) return null;
  const parsed = Date.parse(value);
  return Number.isFinite(parsed) ? parsed : null;
}

export function formatLabTrendLabel(
  timestamp?: string | null,
  fallback?: string | null,
  index = 0
): string {
  const text = String(timestamp ?? "").trim();
  const match = text.match(/^(\d{4})-(\d{1,2})-(\d{1,2})(?:[T\s](\d{1,2}):(\d{2}))?/u);
  if (match) {
    const month = match[2].padStart(2, "0");
    const day = match[3].padStart(2, "0");
    return match[4]
      ? `${month}-${day} ${match[4].padStart(2, "0")}:${match[5]}`
      : `${month}-${day}`;
  }
  const fallbackText = String(fallback ?? "").trim();
  return fallbackText || `第 ${index + 1} 次`;
}

/**
 * Builds a chart-ready trend structure (oldest first). Rows without numeric readings are ignored.
 */
export function buildLabTrend(rows: readonly LabResultRowLike[] | null | undefined): LabTrendData {
  const empty: LabTrendData = { labels: [], series: [], totalReadings: 0 };
  if (!Array.isArray(rows) || !rows.length) return empty;

  const ordered = rows
    .map((row, index) => ({
      row,
      index,
      timestamp: resolveLabTimestamp(row),
      readings: extractLabIndicators(resolveLabContent(row))
    }))
    .filter((entry) => entry.readings.length > 0)
    .sort((left, right) => {
      const leftTime = parseTimestamp(left.timestamp);
      const rightTime = parseTimestamp(right.timestamp);
      if (leftTime !== null && rightTime !== null && leftTime !== rightTime) return leftTime - rightTime;
      if (leftTime !== null && rightTime === null) return -1;
      if (leftTime === null && rightTime !== null) return 1;
      return left.index - right.index;
    });

  if (!ordered.length) return empty;

  const labels = ordered.map((entry, index) => formatLabTrendLabel(entry.timestamp, entry.row.itemName, index));
  const seriesMap = new Map<string, { name: string; unit: string; values: Array<number | null> }>();
  ordered.forEach((entry, columnIndex) => {
    const seen = new Set<string>();
    for (const reading of entry.readings) {
      const key = reading.name.toUpperCase();
      if (seen.has(key)) continue;
      seen.add(key);
      let series = seriesMap.get(key);
      if (!series) {
        series = { name: reading.name, unit: reading.unit, values: labels.map(() => null) };
        seriesMap.set(key, series);
      }
      series.values[columnIndex] = reading.value;
      if (!series.unit && reading.unit) series.unit = reading.unit;
    }
  });

  const series = Array.from(seriesMap.values()).map((item) => ({
    ...item,
    pointCount: item.values.filter((value) => value !== null).length
  }));

  return {
    labels,
    series,
    totalReadings: series.reduce((sum, item) => sum + item.pointCount, 0)
  };
}
