import { reactive } from "vue";

export type CompanionScope = "live" | "demo";

export interface CompanionSnapshot {
  code: string;
  stageBadge: string;
  currentFloor: number;
  nextStopLabel: string;
  etaMinutes: number;
  modeLabel: string;
  updatedAt: string;
  scope?: CompanionScope;
}

export interface NavLiveSnapshot {
  stageBadge: string;
  currentFloor: number;
  nextStopLabel: string;
  etaMinutes: number;
  modeLabel: string;
  updatedAt: string;
  journeySignature: string;
}

const SNAPSHOT_KEY_PREFIX = "medicalhealth.companion.v1.";
const SYNC_CODE_KEY_PREFIX = "medicalhealth.companion.syncCode.v1.";

const memorySyncCodes = new Map<CompanionScope, string>();
const broadcastChannels = new Map<string, { ctor: typeof BroadcastChannel; channel: BroadcastChannel }>();
let lastGeneratedCode = "";
let lastLiveSnapshotCode = "";

function nowTime(): string {
  return new Date().toLocaleTimeString("zh-CN", { hour12: false });
}

function snapshotKey(code: string): string {
  return `${SNAPSHOT_KEY_PREFIX}${code}`;
}

function syncCodeKey(scope: CompanionScope): string {
  return `${SYNC_CODE_KEY_PREFIX}${scope}`;
}

function emptyLiveSnapshot(): NavLiveSnapshot {
  return {
    stageBadge: "",
    currentFloor: 1,
    nextStopLabel: "",
    etaMinutes: 0,
    modeLabel: "",
    updatedAt: "",
    journeySignature: ""
  };
}

export const navLiveSnapshot = reactive<NavLiveSnapshot>(emptyLiveSnapshot());

function readStoredSyncCode(scope: CompanionScope): string | null {
  try {
    if (typeof localStorage === "undefined") return null;
    const value = localStorage.getItem(syncCodeKey(scope));
    return typeof value === "string" && value.trim() ? value.trim() : null;
  } catch {
    return null;
  }
}

function writeStoredSyncCode(scope: CompanionScope, code: string): void {
  try {
    if (typeof localStorage === "undefined") return;
    localStorage.setItem(syncCodeKey(scope), code);
  } catch {
    // Ignore storage quota / privacy mode failures.
  }
}

function generateSyncCode(scope: CompanionScope): string {
  const otherScope: CompanionScope = scope === "demo" ? "live" : "demo";
  const otherCode = readStoredSyncCode(otherScope) || memorySyncCodes.get(otherScope) || "";
  for (let attempt = 0; attempt < 24; attempt++) {
    const candidate = `PUMCH-${Math.floor(1000 + Math.random() * 9000)}`;
    if (candidate !== otherCode && candidate !== lastGeneratedCode) {
      lastGeneratedCode = candidate;
      return candidate;
    }
  }
  const fallback = `PUMCH-${Date.now().toString().slice(-4)}`;
  lastGeneratedCode = fallback;
  return fallback;
}

/**
 * Returns (and lazily persists) a family-companion sync code isolated by scope.
 * All storage access happens inside guarded functions so importing this module
 * has no storage or BroadcastChannel side effects.
 */
export function getOrCreateSyncCode(scope: CompanionScope = "live"): string {
  const normalized: CompanionScope = scope === "demo" ? "demo" : "live";
  try {
    if (typeof localStorage !== "undefined") {
      const existing = localStorage.getItem(syncCodeKey(normalized));
      if (typeof existing === "string" && existing.trim()) {
        memorySyncCodes.set(normalized, existing.trim());
        return existing.trim();
      }
      const remembered = memorySyncCodes.get(normalized);
      if (remembered) {
        try {
          localStorage.setItem(syncCodeKey(normalized), remembered);
        } catch {
          // Keep using the in-memory code when persistence is unavailable.
        }
        return remembered;
      }
      const created = generateSyncCode(normalized);
      memorySyncCodes.set(normalized, created);
      try {
        localStorage.setItem(syncCodeKey(normalized), created);
      } catch {
        // Keep using the in-memory code when persistence is unavailable.
      }
      return created;
    }
  } catch {
    // Fall through to the in-memory fallback.
  }
  const saved = memorySyncCodes.get(normalized);
  if (saved) return saved;
  const created = generateSyncCode(normalized);
  memorySyncCodes.set(normalized, created);
  return created;
}

function normalizeSnapshot(raw: unknown, fallbackCode: string): CompanionSnapshot | null {
  if (!raw || typeof raw !== "object") return null;
  const value = raw as Record<string, unknown>;
  if (typeof value.stageBadge !== "string") return null;
  if (typeof value.currentFloor !== "number" || !Number.isFinite(value.currentFloor)) return null;
  if (typeof value.nextStopLabel !== "string") return null;
  if (typeof value.etaMinutes !== "number" || !Number.isFinite(value.etaMinutes)) return null;
  if (typeof value.modeLabel !== "string") return null;
  if (typeof value.updatedAt !== "string") return null;

  const code = typeof value.code === "string" && value.code.trim() ? value.code.trim() : fallbackCode;
  if (!code) return null;

  const snapshot: CompanionSnapshot = {
    code,
    stageBadge: value.stageBadge,
    currentFloor: value.currentFloor,
    nextStopLabel: value.nextStopLabel,
    etaMinutes: value.etaMinutes,
    modeLabel: value.modeLabel,
    updatedAt: value.updatedAt
  };
  if (value.scope === "live" || value.scope === "demo") {
    snapshot.scope = value.scope;
  }
  return snapshot;
}

/**
 * Reads the companion snapshot for an explicit sync code, or the current live
 * patient's code when omitted. Inbound fields are validated before returning.
 */
export function readCompanionSnapshot(code?: string): CompanionSnapshot | null {
  const targetCode = (typeof code === "string" && code.trim() ? code.trim() : "") || readStoredSyncCode("live") || "";
  if (!targetCode) return null;
  try {
    if (typeof localStorage === "undefined") return null;
    const raw = localStorage.getItem(snapshotKey(targetCode));
    if (!raw) return null;
    return normalizeSnapshot(JSON.parse(raw), targetCode);
  } catch {
    return null;
  }
}

function getBroadcastChannel(name: string): BroadcastChannel | null {
  if (typeof BroadcastChannel === "undefined") return null;
  const cached = broadcastChannels.get(name);
  if (cached && cached.ctor === BroadcastChannel) return cached.channel;
  try {
    const channel = new BroadcastChannel(name);
    broadcastChannels.set(name, { ctor: BroadcastChannel, channel });
    return channel;
  } catch {
    return null;
  }
}

/**
 * Persists a snapshot under its sync code and optionally broadcasts it on a
 * named BroadcastChannel. Storage and channel failures never throw.
 */
export function writeCompanionSnapshot(
  snapshot: CompanionSnapshot,
  broadcastChannelName?: string
): CompanionSnapshot {
  const payload = normalizeSnapshot(snapshot, "") || {
    code: getOrCreateSyncCode(snapshot?.scope === "demo" ? "demo" : "live"),
    stageBadge: typeof snapshot?.stageBadge === "string" ? snapshot.stageBadge : "",
    currentFloor:
      typeof snapshot?.currentFloor === "number" && Number.isFinite(snapshot.currentFloor)
        ? snapshot.currentFloor
        : 1,
    nextStopLabel: typeof snapshot?.nextStopLabel === "string" ? snapshot.nextStopLabel : "",
    etaMinutes:
      typeof snapshot?.etaMinutes === "number" && Number.isFinite(snapshot.etaMinutes)
        ? snapshot.etaMinutes
        : 0,
    modeLabel: typeof snapshot?.modeLabel === "string" ? snapshot.modeLabel : "",
    updatedAt: typeof snapshot?.updatedAt === "string" && snapshot.updatedAt ? snapshot.updatedAt : nowTime()
  };
  if (!payload.scope && snapshot?.scope === "live") payload.scope = "live";
  if (!payload.scope && snapshot?.scope === "demo") payload.scope = "demo";
  if (payload.scope === "live") lastLiveSnapshotCode = payload.code;

  try {
    if (typeof localStorage !== "undefined") {
      localStorage.setItem(snapshotKey(payload.code), JSON.stringify(payload));
    }
  } catch {
    // Ignore storage quota / privacy mode failures.
  }

  if (broadcastChannelName) {
    try {
      const channel = getBroadcastChannel(broadcastChannelName);
      channel?.postMessage({
        type: "COMPANION_SYNC",
        snapshot: { ...payload }
      });
    } catch {
      // Ignore cross-tab serialization errors.
    }
  }

  return payload;
}

export function updateNavLiveSnapshot(patch: Partial<NavLiveSnapshot>): void;
export function updateNavLiveSnapshot(
  stageBadge: string,
  currentFloor: number,
  nextStopLabel: string,
  etaMinutes: number,
  modeLabel: string,
  journeySignature?: string
): void;
export function updateNavLiveSnapshot(
  input: Partial<NavLiveSnapshot> | string,
  currentFloor?: number,
  nextStopLabel?: string,
  etaMinutes?: number,
  modeLabel?: string,
  journeySignature?: string
): void {
  const patch: Partial<NavLiveSnapshot> =
    typeof input === "string"
      ? { stageBadge: input, currentFloor, nextStopLabel, etaMinutes, modeLabel, journeySignature }
      : input || {};

  if (typeof patch.stageBadge === "string") navLiveSnapshot.stageBadge = patch.stageBadge;
  if (typeof patch.currentFloor === "number" && Number.isFinite(patch.currentFloor)) {
    navLiveSnapshot.currentFloor = patch.currentFloor;
  }
  if (typeof patch.nextStopLabel === "string") navLiveSnapshot.nextStopLabel = patch.nextStopLabel;
  if (typeof patch.etaMinutes === "number" && Number.isFinite(patch.etaMinutes)) {
    navLiveSnapshot.etaMinutes = patch.etaMinutes;
  }
  if (typeof patch.modeLabel === "string") navLiveSnapshot.modeLabel = patch.modeLabel;
  if (typeof patch.journeySignature === "string") {
    navLiveSnapshot.journeySignature = patch.journeySignature;
  }
  navLiveSnapshot.updatedAt =
    typeof patch.updatedAt === "string" && patch.updatedAt ? patch.updatedAt : nowTime();
}

export function clearNavLiveSnapshot(): void {
  Object.assign(navLiveSnapshot, emptyLiveSnapshot());
}

/**
 * Clears the current live patient's persisted companion snapshot, leaves demo
 * snapshots untouched, and resets the in-memory live AI plan.
 */
export function clearLiveCompanionSnapshot(): void {
  const clearedCodes = new Set<string>();
  const memLiveCode = memorySyncCodes.get("live");
  if (memLiveCode) clearedCodes.add(memLiveCode);
  if (lastLiveSnapshotCode) clearedCodes.add(lastLiveSnapshotCode);

  try {
    if (typeof localStorage !== "undefined") {
      const liveCode = readStoredSyncCode("live");
      if (liveCode) {
        clearedCodes.add(liveCode);
        localStorage.removeItem(snapshotKey(liveCode));
      }
      for (let index = 0; index < localStorage.length; index++) {
        const key = localStorage.key(index);
        if (!key || !key.startsWith(SNAPSHOT_KEY_PREFIX)) continue;
        try {
          const raw = localStorage.getItem(key);
          const parsed = raw ? (JSON.parse(raw) as Record<string, unknown>) : null;
          if (parsed && parsed.scope === "live") {
            clearedCodes.add(
              typeof parsed.code === "string" && parsed.code.trim()
                ? parsed.code.trim()
                : key.slice(SNAPSHOT_KEY_PREFIX.length)
            );
          }
        } catch {
          // Ignore malformed entries while clearing live snapshots.
        }
      }
      for (const code of clearedCodes) {
        localStorage.removeItem(snapshotKey(code));
      }
      // Rotate live sync code on logout and purge legacy un-scoped key.
      localStorage.removeItem(syncCodeKey("live"));
      localStorage.removeItem("medicalhealth-companion-snapshot");
    }
  } catch {
    // Ignore storage failures while clearing.
  }

  memorySyncCodes.delete("live");
  lastLiveSnapshotCode = "";

  if (clearedCodes.size > 0) {
    try {
      const channel = getBroadcastChannel("medicalhealth-twin-sync");
      channel?.postMessage({
        type: "COMPANION_CLEAR",
        codes: Array.from(clearedCodes)
      });
    } catch {
      // Ignore cross-tab serialization errors.
    }
  }

  clearNavLiveSnapshot();
}
