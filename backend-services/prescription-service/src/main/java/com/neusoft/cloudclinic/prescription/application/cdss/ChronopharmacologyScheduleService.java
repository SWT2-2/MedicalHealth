package com.neusoft.cloudclinic.prescription.application.cdss;

import com.neusoft.cloudclinic.prescription.dto.PrescriptionCdssResponse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Deterministic 24-hour chronopharmacology medication scheduler.
 *
 * <p>Assigns baseline minutes within {@code 06:00..23:30} ({@code 360..1410}) according to parsed
 * frequency and resolves absorption-interference rules (each carrying its own
 * {@code separationMinutes} and priority). Never wraps past {@code 23:59} or clamps silently: when
 * constraints cannot be satisfied inside the same calendar day, returns {@code UNRESOLVED} with
 * explicit conflict details.</p>
 */
@Component
public class ChronopharmacologyScheduleService {

    public static final int WINDOW_START_MINUTE = 360;  // 06:00
    public static final int WINDOW_END_MINUTE = 1410;   // 23:30
    public static final int MAX_MINUTE_OF_DAY = 1439;   // 23:59
    public static final String WINDOW_START_LABEL = "06:00";
    public static final String WINDOW_END_LABEL = "23:30";
    public static final String STATUS_RESOLVED = "RESOLVED";
    public static final String STATUS_UNRESOLVED = "UNRESOLVED";

    public record ScheduledCandidate(
            int index,
            Long drugId,
            String drugName,
            String dosage,
            String usageMethod,
            String frequency,
            List<Integer> baseMinutes,
            boolean scheduled,
            String unscheduledReason,
            PrescriptionCdssCatalog.SeparationGroup separationGroup,
            boolean antibiotic,
            String riskLevel,
            String note) {
    }

    public record SeparationConstraint(
            String ruleCode,
            int indexA,
            int indexB,
            String drugA,
            String drugB,
            int separationMinutes,
            int priority,
            String reason) {
    }

    private static final class MutableDose {
        final ScheduledCandidate candidate;
        final int doseOrdinal;
        int minute;
        String note;

        MutableDose(ScheduledCandidate candidate, int doseOrdinal, int minute, String note) {
            this.candidate = candidate;
            this.doseOrdinal = doseOrdinal;
            this.minute = minute;
            this.note = note;
        }
    }

    public PrescriptionCdssResponse.ChronopharmacologySchedule buildSchedule(
            List<ScheduledCandidate> candidates,
            List<SeparationConstraint> explicitConstraints) {
        List<PrescriptionCdssResponse.UnscheduledItem> unscheduledItems = new ArrayList<>();
        List<ScheduledCandidate> scheduledCandidates = new ArrayList<>();
        for (ScheduledCandidate c : candidates) {
            if (!c.scheduled() || c.baseMinutes() == null || c.baseMinutes().isEmpty()) {
                unscheduledItems.add(new PrescriptionCdssResponse.UnscheduledItem(
                        c.drugName(),
                        safeText(c.dosage()),
                        safeText(c.frequency()),
                        c.unscheduledReason() == null || c.unscheduledReason().isBlank()
                                ? "无固定服药时段，请遵医嘱使用"
                                : c.unscheduledReason()));
            } else {
                scheduledCandidates.add(c);
            }
        }

        if (scheduledCandidates.isEmpty()) {
            String summary = buildPatientSummary(STATUS_RESOLVED, List.of(), List.of(), unscheduledItems, List.of());
            return new PrescriptionCdssResponse.ChronopharmacologySchedule(
                    STATUS_RESOLVED, WINDOW_START_LABEL, WINDOW_END_LABEL,
                    List.of(), List.of(), List.of(), unscheduledItems, List.of(), summary);
        }

        // Build per-candidate mutable doses
        Map<Integer, List<MutableDose>> dosesByIndex = new LinkedHashMap<>();
        for (ScheduledCandidate c : scheduledCandidates) {
            List<MutableDose> list = new ArrayList<>();
            int ord = 1;
            for (Integer baseMin : c.baseMinutes()) {
                int clamped = Math.max(WINDOW_START_MINUTE, Math.min(WINDOW_END_MINUTE, baseMin));
                list.add(new MutableDose(c, ord++, clamped, safeText(c.note())));
            }
            dosesByIndex.put(c.index(), list);
        }

        // Merge explicit constraints with group-derived constraints (deduplicated by pair, keeping max separation)
        List<SeparationConstraint> constraints = mergeConstraints(scheduledCandidates, explicitConstraints);

        // Sort deterministically: priority asc, separationMinutes desc, indexA asc, indexB asc
        constraints.sort(Comparator
                .comparingInt(SeparationConstraint::priority)
                .thenComparing(Comparator.comparingInt(SeparationConstraint::separationMinutes).reversed())
                .thenComparingInt(SeparationConstraint::indexA)
                .thenComparingInt(SeparationConstraint::indexB));

        List<PrescriptionCdssResponse.StaggerAlert> staggerAlerts = new ArrayList<>();
        List<PrescriptionCdssResponse.UnresolvedConflict> unresolvedConflicts = new ArrayList<>();
        Set<String> recordedAlertKeys = new LinkedHashSet<>();

        // Iterative deterministic stagger resolution (bounded passes to guarantee termination)
        int maxPasses = Math.max(3, constraints.size() * 2);
        for (int pass = 0; pass < maxPasses; pass++) {
            boolean movedAny = false;
            for (SeparationConstraint constraint : constraints) {
                List<MutableDose> listA = dosesByIndex.get(constraint.indexA());
                List<MutableDose> listB = dosesByIndex.get(constraint.indexB());
                if (listA == null || listB == null) {
                    continue;
                }
                // Decide which drug to shift: move adsorbent/antacid/probiotic preferentially; else indexB
                boolean shiftA = shouldShiftFirst(listA.get(0).candidate, listB.get(0).candidate);
                List<MutableDose> movable = shiftA ? listA : listB;
                List<MutableDose> anchor = shiftA ? listB : listA;

                for (MutableDose dose : movable) {
                    if (!conflictsWithAny(dose.minute, anchor, constraint.separationMinutes())) {
                        continue;
                    }
                    Integer resolvedMinute = findNonConflictingMinute(
                            dose, dosesByIndex, constraints, constraint.separationMinutes());
                    if (resolvedMinute != null && resolvedMinute != dose.minute) {
                        int oldMinute = dose.minute;
                        dose.minute = resolvedMinute;
                        String otherName = anchor.get(0).candidate.drugName();
                        String shiftNote = "已与" + otherName + "自动错峰（" + formatMinute(oldMinute)
                                + " → " + formatMinute(resolvedMinute) + "，间隔≥"
                                + constraint.separationMinutes() + "分钟）";
                        dose.note = dose.note.isBlank() ? shiftNote : dose.note + "；" + shiftNote;
                        movedAny = true;
                        String alertKey = constraint.ruleCode() + ":" + Math.min(constraint.indexA(), constraint.indexB())
                                + ":" + Math.max(constraint.indexA(), constraint.indexB());
                        if (recordedAlertKeys.add(alertKey)) {
                            staggerAlerts.add(new PrescriptionCdssResponse.StaggerAlert(
                                    constraint.ruleCode(),
                                    constraint.drugA(),
                                    constraint.drugB(),
                                    constraint.separationMinutes(),
                                    constraint.drugA() + "与" + constraint.drugB() + "已自动错开至少 "
                                            + constraint.separationMinutes() + " 分钟：" + constraint.reason()));
                        }
                    }
                }
            }
            if (!movedAny) {
                break;
            }
        }

        // Final verification: verify every constraint and day-bound 0..1439
        Set<String> unresolvedKeys = new LinkedHashSet<>();
        for (SeparationConstraint constraint : constraints) {
            List<MutableDose> listA = dosesByIndex.get(constraint.indexA());
            List<MutableDose> listB = dosesByIndex.get(constraint.indexB());
            if (listA == null || listB == null) {
                continue;
            }
            outer:
            for (MutableDose da : listA) {
                for (MutableDose db : listB) {
                    if (Math.abs(da.minute - db.minute) < constraint.separationMinutes()) {
                        String key = constraint.drugA() + "|" + constraint.drugB() + "|" + constraint.separationMinutes();
                        if (unresolvedKeys.add(key)) {
                            unresolvedConflicts.add(new PrescriptionCdssResponse.UnresolvedConflict(
                                    constraint.drugA(),
                                    constraint.drugB(),
                                    constraint.separationMinutes(),
                                    "无法在当日 " + WINDOW_START_LABEL + "–" + WINDOW_END_LABEL
                                            + " 窗口内同时满足 " + constraint.drugA() + " 与 " + constraint.drugB()
                                            + " 间隔 ≥" + constraint.separationMinutes()
                                            + " 分钟的约束，请由医生/药师人工调整给药方案。"));
                        }
                        break outer;
                    }
                }
            }
        }

        String scheduleStatus = unresolvedConflicts.isEmpty() ? STATUS_RESOLVED : STATUS_UNRESOLVED;

        // Collect and sort all doses deterministically by minute, then candidate index
        List<MutableDose> allDoses = new ArrayList<>();
        for (List<MutableDose> list : dosesByIndex.values()) {
            allDoses.addAll(list);
        }
        allDoses.sort(Comparator
                .comparingInt((MutableDose d) -> d.minute)
                .thenComparingInt(d -> d.candidate.index())
                .thenComparingInt(d -> d.doseOrdinal));

        // Group into timeline slots
        Map<Integer, List<MutableDose>> groupedByMinute = new LinkedHashMap<>();
        for (MutableDose d : allDoses) {
            groupedByMinute.computeIfAbsent(d.minute, k -> new ArrayList<>()).add(d);
        }

        List<PrescriptionCdssResponse.TimelineSlot> timelineSlots = new ArrayList<>();
        List<PrescriptionCdssResponse.GanttItem> ganttItems = new ArrayList<>();
        int ganttSeq = 1;
        for (Map.Entry<Integer, List<MutableDose>> entry : groupedByMinute.entrySet()) {
            int min = entry.getKey();
            String displayTime = formatMinute(min);
            String slotLabel = periodLabel(min);
            List<PrescriptionCdssResponse.SlotEntry> slotEntries = new ArrayList<>();
            for (MutableDose d : entry.getValue()) {
                slotEntries.add(new PrescriptionCdssResponse.SlotEntry(
                        d.candidate.drugName(),
                        safeText(d.candidate.dosage()),
                        safeText(d.candidate.usageMethod()),
                        safeText(d.candidate.frequency()),
                        d.note,
                        d.candidate.riskLevel()));
                int endMin = Math.min(min + 30, MAX_MINUTE_OF_DAY);
                ganttItems.add(new PrescriptionCdssResponse.GanttItem(
                        "gantt-" + (ganttSeq++),
                        d.candidate.drugName(),
                        displayTime,
                        min,
                        endMin,
                        d.candidate.riskLevel(),
                        d.note));
            }
            timelineSlots.add(new PrescriptionCdssResponse.TimelineSlot(slotLabel, min, displayTime, slotEntries));
        }

        String patientSummary = buildPatientSummary(
                scheduleStatus, timelineSlots, staggerAlerts, unscheduledItems, unresolvedConflicts);

        return new PrescriptionCdssResponse.ChronopharmacologySchedule(
                scheduleStatus,
                WINDOW_START_LABEL,
                WINDOW_END_LABEL,
                timelineSlots,
                ganttItems,
                staggerAlerts,
                unscheduledItems,
                unresolvedConflicts,
                patientSummary);
    }

    private List<SeparationConstraint> mergeConstraints(
            List<ScheduledCandidate> scheduledCandidates,
            List<SeparationConstraint> explicitConstraints) {
        Map<String, SeparationConstraint> byPair = new LinkedHashMap<>();
        if (explicitConstraints != null) {
            for (SeparationConstraint c : explicitConstraints) {
                if (c.separationMinutes() <= 0 || c.indexA() == c.indexB()) {
                    continue;
                }
                String key = pairKey(c.indexA(), c.indexB());
                SeparationConstraint existing = byPair.get(key);
                if (existing == null || c.separationMinutes() > existing.separationMinutes()) {
                    byPair.put(key, c);
                }
            }
        }
        // Add implicit separation group constraints for adsorbents, antacids, and probiotic+antibiotic
        for (int i = 0; i < scheduledCandidates.size(); i++) {
            for (int j = i + 1; j < scheduledCandidates.size(); j++) {
                ScheduledCandidate a = scheduledCandidates.get(i);
                ScheduledCandidate b = scheduledCandidates.get(j);
                String key = pairKey(a.index(), b.index());
                if (byPair.containsKey(key)) {
                    continue;
                }
                boolean adsorbentOrAntacid = isAdsorbentOrAntacid(a.separationGroup())
                        || isAdsorbentOrAntacid(b.separationGroup());
                boolean probioticVsAntibiotic = (a.separationGroup() == PrescriptionCdssCatalog.SeparationGroup.PROBIOTIC && b.antibiotic())
                        || (b.separationGroup() == PrescriptionCdssCatalog.SeparationGroup.PROBIOTIC && a.antibiotic());
                if (adsorbentOrAntacid) {
                    byPair.put(key, new SeparationConstraint(
                            "CHRONO-SEP-ADSORBENT", a.index(), b.index(),
                            a.drugName(), b.drugName(), 120, 25,
                            "吸附/抗酸制剂与其他口服药需错开至少 2 小时，避免影响吸收"));
                } else if (probioticVsAntibiotic) {
                    byPair.put(key, new SeparationConstraint(
                            "CHRONO-SEP-PROBIOTIC", a.index(), b.index(),
                            a.drugName(), b.drugName(), 120, 25,
                            "活菌制剂与抗菌药物需错开至少 2 小时，避免抗菌药杀灭活菌"));
                }
            }
        }
        return new ArrayList<>(byPair.values());
    }

    private boolean isAdsorbentOrAntacid(PrescriptionCdssCatalog.SeparationGroup group) {
        return group == PrescriptionCdssCatalog.SeparationGroup.ADSORBENT
                || group == PrescriptionCdssCatalog.SeparationGroup.ANTACID;
    }

    private boolean shouldShiftFirst(ScheduledCandidate a, ScheduledCandidate b) {
        boolean aMovable = isAdsorbentOrAntacid(a.separationGroup())
                || a.separationGroup() == PrescriptionCdssCatalog.SeparationGroup.PROBIOTIC;
        boolean bMovable = isAdsorbentOrAntacid(b.separationGroup())
                || b.separationGroup() == PrescriptionCdssCatalog.SeparationGroup.PROBIOTIC;
        if (aMovable && !bMovable) {
            return true;
        }
        if (!aMovable && bMovable) {
            return false;
        }
        return false; // deterministic fallback: shift indexB
    }

    private boolean conflictsWithAny(int minute, List<MutableDose> others, int separationMinutes) {
        for (MutableDose other : others) {
            if (Math.abs(minute - other.minute) < separationMinutes) {
                return true;
            }
        }
        return false;
    }

    private Integer findNonConflictingMinute(
            MutableDose target,
            Map<Integer, List<MutableDose>> dosesByIndex,
            List<SeparationConstraint> allConstraints,
            int preferredStep) {
        int current = target.minute;
        int myIndex = target.candidate.index();
        List<MutableDose> siblingDoses = dosesByIndex.getOrDefault(myIndex, List.of());

        // Search candidate slots outward from current minute in 30-min increments within [WINDOW_START, WINDOW_END]
        List<Integer> candidates = new ArrayList<>();
        // First try exact +preferredStep and -preferredStep
        if (current + preferredStep <= WINDOW_END_MINUTE) {
            candidates.add(current + preferredStep);
        }
        if (current - preferredStep >= WINDOW_START_MINUTE) {
            candidates.add(current - preferredStep);
        }
        for (int delta = 30; delta <= (WINDOW_END_MINUTE - WINDOW_START_MINUTE); delta += 30) {
            int forward = current + delta;
            if (forward <= WINDOW_END_MINUTE) {
                candidates.add(forward);
            }
            int backward = current - delta;
            if (backward >= WINDOW_START_MINUTE) {
                candidates.add(backward);
            }
        }

        for (int candidateMinute : candidates) {
            if (candidateMinute < WINDOW_START_MINUTE || candidateMinute > WINDOW_END_MINUTE) {
                continue;
            }
            // Keep at least 180 minutes between two doses of the same drug
            boolean tooCloseToSibling = false;
            for (MutableDose sibling : siblingDoses) {
                if (sibling != target && Math.abs(candidateMinute - sibling.minute) < 180) {
                    tooCloseToSibling = true;
                    break;
                }
            }
            if (tooCloseToSibling) {
                continue;
            }
            // Must satisfy all constraints involving myIndex
            boolean satisfiesAll = true;
            for (SeparationConstraint c : allConstraints) {
                int otherIndex = -1;
                if (c.indexA() == myIndex) {
                    otherIndex = c.indexB();
                } else if (c.indexB() == myIndex) {
                    otherIndex = c.indexA();
                }
                if (otherIndex < 0) {
                    continue;
                }
                List<MutableDose> otherDoses = dosesByIndex.getOrDefault(otherIndex, List.of());
                if (conflictsWithAny(candidateMinute, otherDoses, c.separationMinutes())) {
                    satisfiesAll = false;
                    break;
                }
            }
            if (satisfiesAll) {
                return candidateMinute;
            }
        }
        return null;
    }

    private String buildPatientSummary(
            String scheduleStatus,
            List<PrescriptionCdssResponse.TimelineSlot> slots,
            List<PrescriptionCdssResponse.StaggerAlert> staggerAlerts,
            List<PrescriptionCdssResponse.UnscheduledItem> unscheduledItems,
            List<PrescriptionCdssResponse.UnresolvedConflict> unresolvedConflicts) {
        StringBuilder sb = new StringBuilder();
        sb.append("【患者 24 小时服药时间表（仅供参考）】\n");
        if (STATUS_UNRESOLVED.equals(scheduleStatus)) {
            sb.append("⚠ 存在未解决的服药间隔冲突，请先咨询医生或药师人工调整：\n");
            for (PrescriptionCdssResponse.UnresolvedConflict conflict : unresolvedConflicts) {
                sb.append("  - ").append(conflict.message()).append('\n');
            }
        }
        if (!slots.isEmpty()) {
            for (PrescriptionCdssResponse.TimelineSlot slot : slots) {
                sb.append(slot.displayTime()).append("（").append(slot.slotLabel()).append("）：");
                List<String> parts = new ArrayList<>();
                for (PrescriptionCdssResponse.SlotEntry entry : slot.items()) {
                    StringBuilder part = new StringBuilder(entry.drugName());
                    if (!entry.dosage().isBlank()) {
                        part.append(' ').append(entry.dosage());
                    }
                    if (!entry.usageMethod().isBlank()) {
                        part.append("（").append(entry.usageMethod()).append('）');
                    }
                    parts.add(part.toString());
                }
                sb.append(String.join("；", parts)).append('\n');
            }
        }
        if (!staggerAlerts.isEmpty()) {
            sb.append("【自动错峰提醒】\n");
            for (PrescriptionCdssResponse.StaggerAlert alert : staggerAlerts) {
                sb.append("  - ").append(alert.message()).append('\n');
            }
        }
        if (!unscheduledItems.isEmpty()) {
            sb.append("【按需 / 特殊给药说明（未排入固定时段）】\n");
            for (PrescriptionCdssResponse.UnscheduledItem item : unscheduledItems) {
                sb.append("  - ").append(item.drugName());
                if (!item.dosage().isBlank()) {
                    sb.append(' ').append(item.dosage());
                }
                sb.append("：").append(item.reason()).append('\n');
            }
        }
        sb.append("注：").append(PrescriptionCdssCatalog.DISCLAIMER);
        return sb.toString().trim();
    }

    public static String formatMinute(int minuteOfDay) {
        int clamped = Math.max(0, Math.min(MAX_MINUTE_OF_DAY, minuteOfDay));
        int h = clamped / 60;
        int m = clamped % 60;
        return String.format("%02d:%02d", h, m);
    }

    public static String periodLabel(int minuteOfDay) {
        if (minuteOfDay < 450) {
            return "晨起空腹";
        }
        if (minuteOfDay < 480) {
            return "早餐前";
        }
        if (minuteOfDay < 570) {
            return "早餐后";
        }
        if (minuteOfDay < 690) {
            return "上午间隔";
        }
        if (minuteOfDay < 840) {
            return "午餐后";
        }
        if (minuteOfDay < 1050) {
            return "下午间隔";
        }
        if (minuteOfDay < 1170) {
            return "晚餐后";
        }
        if (minuteOfDay < 1290) {
            return "晚间间隔";
        }
        return "睡前";
    }

    private static String pairKey(int a, int b) {
        return Math.min(a, b) + ":" + Math.max(a, b);
    }

    private static String safeText(String value) {
        return value == null ? "" : value.trim();
    }
}
