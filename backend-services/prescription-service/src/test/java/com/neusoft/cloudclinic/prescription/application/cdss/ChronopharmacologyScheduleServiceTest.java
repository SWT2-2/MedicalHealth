package com.neusoft.cloudclinic.prescription.application.cdss;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.neusoft.cloudclinic.prescription.dto.PrescriptionCdssResponse;
import java.util.List;
import org.junit.jupiter.api.Test;

class ChronopharmacologyScheduleServiceTest {

    private final ChronopharmacologyScheduleService service = new ChronopharmacologyScheduleService();

    @Test
    void staggersProbioticAndAntibioticByAtLeast120MinutesWithinDayBounds() {
        var cef = new ChronopharmacologyScheduleService.ScheduledCandidate(
                1, 1013L, "头孢呋辛酯片", "0.25g", "餐后口服", "bid",
                List.of(510, 1110), true, null,
                PrescriptionCdssCatalog.SeparationGroup.NONE, true, "LOW", "");
        var probiotic = new ChronopharmacologyScheduleService.ScheduledCandidate(
                2, 1026L, "双歧杆菌三联活菌胶囊", "2粒", "餐后温水送服", "bid",
                List.of(510, 1110), true, null,
                PrescriptionCdssCatalog.SeparationGroup.PROBIOTIC, false, "LOW", "");

        var constraint = new ChronopharmacologyScheduleService.SeparationConstraint(
                "CAT-DDI-003", 1, 2, "头孢呋辛酯片", "双歧杆菌三联活菌胶囊", 120, 20, "间隔2小时");

        PrescriptionCdssResponse.ChronopharmacologySchedule schedule = service.buildSchedule(
                List.of(cef, probiotic), List.of(constraint));

        assertEquals(ChronopharmacologyScheduleService.STATUS_RESOLVED, schedule.scheduleStatus());
        assertFalse(schedule.staggerAlerts().isEmpty());
        assertTrue(schedule.unresolvedConflicts().isEmpty());

        List<Integer> cefMins = schedule.ganttItems().stream()
                .filter(g -> "头孢呋辛酯片".equals(g.drugName()))
                .map(PrescriptionCdssResponse.GanttItem::startMinute).toList();
        List<Integer> proMins = schedule.ganttItems().stream()
                .filter(g -> "双歧杆菌三联活菌胶囊".equals(g.drugName()))
                .map(PrescriptionCdssResponse.GanttItem::startMinute).toList();
        assertEquals(2, cefMins.size());
        assertEquals(2, proMins.size());

        for (int cm : cefMins) {
            assertTrue(cm >= 0 && cm <= 1439);
            for (int pm : proMins) {
                assertTrue(pm >= 0 && pm <= 1439);
                assertTrue(Math.abs(cm - pm) >= 120, "expected >=120m gap, got " + cm + " vs " + pm);
            }
        }
    }

    @Test
    void returnsUnresolvedInsteadOfWrappingPastMidnightWhenImpossible() {
        var drugA = new ChronopharmacologyScheduleService.ScheduledCandidate(
                1, 1L, "药物A", "1片", "口服", "qid",
                List.of(420, 720, 1020, 1320), true, null,
                PrescriptionCdssCatalog.SeparationGroup.NONE, false, "MEDIUM", "");
        var drugB = new ChronopharmacologyScheduleService.ScheduledCandidate(
                2, 2L, "药物B", "1片", "口服", "qid",
                List.of(420, 720, 1020, 1320), true, null,
                PrescriptionCdssCatalog.SeparationGroup.ADSORBENT, false, "MEDIUM", "");

        // 360-minute separation against 4 doses across 07:00..22:00 is mathematically impossible in one day
        var impossible = new ChronopharmacologyScheduleService.SeparationConstraint(
                "TEST-IMPOSSIBLE", 1, 2, "药物A", "药物B", 360, 10, "极严格6小时间隔");

        PrescriptionCdssResponse.ChronopharmacologySchedule schedule = service.buildSchedule(
                List.of(drugA, drugB), List.of(impossible));

        assertEquals(ChronopharmacologyScheduleService.STATUS_UNRESOLVED, schedule.scheduleStatus());
        assertFalse(schedule.unresolvedConflicts().isEmpty());
        // Even in UNRESOLVED state, no minute may ever wrap below 0 or exceed 1439
        assertTrue(schedule.ganttItems().stream().allMatch(g -> g.startMinute() >= 0 && g.endMinute() <= 1439));
    }

    @Test
    void placesPrnAndTopicalInUnscheduledItems() {
        var topical = new ChronopharmacologyScheduleService.ScheduledCandidate(
                1, 1010L, "炉甘石洗剂", "适量", "外用", "必要时",
                List.of(), false, "外用制剂按患处涂抹，不纳入 24h 口服时间轴",
                PrescriptionCdssCatalog.SeparationGroup.NONE, false, "SAFE", "");

        PrescriptionCdssResponse.ChronopharmacologySchedule schedule = service.buildSchedule(List.of(topical), List.of());
        assertEquals(ChronopharmacologyScheduleService.STATUS_RESOLVED, schedule.scheduleStatus());
        assertTrue(schedule.timelineSlots().isEmpty());
        assertEquals(1, schedule.unscheduledItems().size());
        assertEquals("炉甘石洗剂", schedule.unscheduledItems().get(0).drugName());
    }
}
