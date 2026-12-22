package com.neusoft.cloudclinic.prescription.application.cdss;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class PrescriptionCdssCatalogTest {

    private final PrescriptionCdssCatalog catalog = new PrescriptionCdssCatalog();

    @Test
    void catalogContainsAll49InStockMedicinesAndCoreDemoDrugs() {
        List<PrescriptionCdssCatalog.CatalogDrug> drugs = catalog.drugs();
        assertEquals(49, drugs.size(), "catalog must match all 49 seeded medicines");
        Set<String> names = drugs.stream().map(PrescriptionCdssCatalog.CatalogDrug::genericName).collect(Collectors.toSet());
        assertTrue(names.contains("左氧氟沙星片"));
        assertTrue(names.contains("铝碳酸镁咀嚼片"));
        assertTrue(names.contains("奥美拉唑肠溶胶囊"));
        assertTrue(names.contains("蒙脱石散"));
        assertTrue(names.contains("头孢呋辛酯片"));
        assertTrue(names.contains("布洛芬片"));
        assertTrue(names.contains("布洛芬缓释胶囊"));
        assertTrue(names.contains("双歧杆菌三联活菌胶囊"));
        assertTrue(names.contains("枯草杆菌二联活菌颗粒"));
        assertTrue(names.contains("川贝母"));
        assertTrue(names.contains("炮附片"));
        assertTrue(names.contains("法半夏"));
        assertTrue(names.contains("甘草"));
    }

    @Test
    void herbCanonicalUsesExplicitProcessingMapWithoutFalsePositives() {
        assertEquals("炮附片", catalog.canonicalHerb("炮附片"));
        assertEquals("炮附片", catalog.canonicalHerb("制附子"));
        assertEquals("炮附片", catalog.canonicalHerb("淡附片"));
        assertEquals("法半夏", catalog.canonicalHerb("姜半夏"));
        assertEquals("川贝母", catalog.canonicalHerb("川贝"));
        assertEquals("甘草", catalog.canonicalHerb("炙甘草"));
        assertEquals("甘草", catalog.canonicalHerb("生甘草"));
        assertEquals("人参片", catalog.canonicalHerb("人参"));
        // Anti-fake-green: compound Western tablet must NEVER match single TCM herb 甘草
        assertNull(catalog.canonicalHerb("复方甘草片"));
        assertNull(catalog.canonicalHerb("复方甘草口服溶液"));
    }

    @Test
    void dsDdi004HasCorrectedCardioselectiveWordingAndTcmRulesAligned() {
        PrescriptionCdssCatalog.DdiRule ddi004 = catalog.ddiRules().stream()
                .filter(r -> "DS-DDI-004".equals(r.ruleCode()))
                .findFirst()
                .orElse(null);
        assertNotNull(ddi004);
        assertTrue(ddi004.warningMessage().contains("选择性 β1"));
        assertFalse(ddi004.warningMessage().contains("非选择性"));

        Set<String> tcmCodes = catalog.tcmRules().stream()
                .map(PrescriptionCdssCatalog.TcmRule::ruleCode)
                .collect(Collectors.toSet());
        assertTrue(tcmCodes.contains("TCM-DDI-001"));
        assertTrue(tcmCodes.contains("TCM-DDI-002"));
    }
}
