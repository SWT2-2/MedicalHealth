export interface EvidenceDetailItem {
  label: string;
  value?: unknown;
  span?: number;
  tagType?: "success" | "warning" | "info" | "primary" | "danger";
}

export interface EvidenceTimelineItem {
  title: string;
  status?: string;
  time?: string;
  description?: string;
  type?: "success" | "warning" | "info" | "primary" | "danger";
}

export interface EvidenceTableColumn {
  prop: string;
  label: string;
  width?: number;
}

export interface EvidenceTable {
  title: string;
  rows: Record<string, unknown>[];
  columns: EvidenceTableColumn[];
  emptyText?: string;
}

export interface EvidenceSection {
  title: string;
  items?: EvidenceDetailItem[];
  text?: unknown;
  records?: string[];
  table?: EvidenceTable;
}
