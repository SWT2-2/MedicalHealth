package com.neusoft.cloudclinic.ai.controller;

import com.neusoft.cloudclinic.ai.client.RagSidecarClient;
import com.neusoft.cloudclinic.ai.config.TcmCatalogMappingRegistry;
import com.neusoft.cloudclinic.ai.dto.RagMonographResponse;
import com.neusoft.cloudclinic.ai.dto.RagSidecarStatusResponse;
import com.neusoft.cloudclinic.common.api.ErrorCode;
import com.neusoft.cloudclinic.common.api.Result;
import com.neusoft.cloudclinic.common.exception.BusinessException;
import com.neusoft.cloudclinic.common.security.CurrentUser;
import com.neusoft.cloudclinic.common.security.CurrentUserInfo;
import com.neusoft.cloudclinic.common.security.SecurityConstants;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only TCM Pharmacopoeia endpoints ({@code /api/ai/rag/**}).
 *
 * <p>The routes reuse the existing {@code /api/ai/**} gateway mapping; role checks happen here in
 * the controller. Doctors default to the clinical sections 「注意」「用法与用量」 while pharmacists
 * default to 「贮藏」「性状」「鉴别」; the caller may override the section list explicitly. A
 * medicine that is not one of the 16 mapped herbal pieces answers 404 with an explicit hint rather
 * than 500, and a disabled or unreachable sidecar answers 200 with {@code available=false}.</p>
 */
@RestController
@RequestMapping("/api/ai/rag")
public class TcmRagController {

    static final String MONOGRAPH_FORBIDDEN_MESSAGE =
            "only DOCTOR/PHARMACIST/ADMIN/ROOT roles can read TCM pharmacopoeia monographs";
    static final String STATUS_FORBIDDEN_MESSAGE =
            "only ADMIN or ROOT roles can read the TCM RAG sidecar status";
    static final String NOT_HERB_MESSAGE_PREFIX = "非中药饮片，未收录《中国药典》药典正文：";
    static final String SIDECAR_UNAVAILABLE_MESSAGE = "中医药 RAG 侧车暂不可用，药典原文暂无法查询";

    static final List<String> DOCTOR_DEFAULT_SECTIONS = List.of("注意", "用法与用量");
    static final List<String> PHARMACIST_DEFAULT_SECTIONS = List.of("贮藏", "性状", "鉴别");

    private static final Set<String> MONOGRAPH_ROLES = Set.of("DOCTOR", "PHARMACY", "PHARMACIST", "ADMIN", "ROOT");
    private static final Set<String> STATUS_ROLES = Set.of("ADMIN", "ROOT");
    private static final Set<String> VIEW_ROLES = Set.of("DOCTOR", "PHARMACIST");

    private final TcmCatalogMappingRegistry mappingRegistry;
    private final RagSidecarClient ragSidecarClient;

    public TcmRagController(TcmCatalogMappingRegistry mappingRegistry, RagSidecarClient ragSidecarClient) {
        this.mappingRegistry = mappingRegistry;
        this.ragSidecarClient = ragSidecarClient;
    }

    @GetMapping("/medicines/{medicineId}/monograph")
    public Result<RagMonographResponse> monograph(@CurrentUser CurrentUserInfo currentUser,
            @PathVariable Long medicineId,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) List<String> sections,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId) {
        requireRole(currentUser, MONOGRAPH_ROLES, MONOGRAPH_FORBIDDEN_MESSAGE);
        String viewRole = resolveViewRole(role, currentUser);
        List<String> requestedSections = requestedSections(sections, viewRole);
        TcmCatalogMappingRegistry.Entry entry = mappingRegistry.findByMedicineId(medicineId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND,
                        NOT_HERB_MESSAGE_PREFIX + medicineId));
        String herbName = firstNonBlank(entry.herbName(), entry.genericName(), entry.tradeName());
        Optional<RagSidecarClient.HerbSectionsResponse> sidecarResponse = ragSidecarClient.herbSections(
                herbName, entry.variant(), requestedSections, traceId);
        if (sidecarResponse.isEmpty()) {
            return Result.success(new RagMonographResponse(entry.drugId(), entry.medicineCode(),
                    entry.genericName(), entry.tradeName(), herbName, entry.variant(),
                    entry.specification(), entry.dosageForm(), entry.unit(), viewRole, requestedSections,
                    false, SIDECAR_UNAVAILABLE_MESSAGE, null, null, List.of()));
        }
        RagSidecarClient.HerbSectionsResponse response = sidecarResponse.get();
        List<RagMonographResponse.Section> items = new ArrayList<>();
        for (RagSidecarClient.SectionItem item : response.items()) {
            if (item == null) {
                continue;
            }
            items.add(new RagMonographResponse.Section(item.citationId(), item.source(), item.herbName(),
                    item.variant(), item.part(), item.section(), item.page(), item.snippet()));
        }
        return Result.success(new RagMonographResponse(entry.drugId(), entry.medicineCode(),
                entry.genericName(), entry.tradeName(), response.herbName() == null ? herbName : response.herbName(),
                response.variant() == null ? entry.variant() : response.variant(), entry.specification(),
                entry.dosageForm(), entry.unit(), viewRole, requestedSections, true, null,
                response.retrievalMode(), response.elapsedMs(), List.copyOf(items)));
    }

    @GetMapping("/status")
    public Result<RagSidecarStatusResponse> status(@CurrentUser CurrentUserInfo currentUser,
            @RequestHeader(value = SecurityConstants.X_TRACE_ID, required = false) String traceId) {
        requireRole(currentUser, STATUS_ROLES, STATUS_FORBIDDEN_MESSAGE);
        if (!ragSidecarClient.isEnabled()) {
            return Result.success(new RagSidecarStatusResponse(false, "DISABLED", ragSidecarClient.baseUrl(),
                    null, null, null, null, null, "中医药 RAG 侧车未启用"));
        }
        Optional<RagSidecarClient.HealthResponse> health = ragSidecarClient.health(traceId);
        if (health.isEmpty()) {
            return Result.success(new RagSidecarStatusResponse(true, "DOWN", ragSidecarClient.baseUrl(),
                    null, null, null, null, null, SIDECAR_UNAVAILABLE_MESSAGE));
        }
        RagSidecarClient.HealthResponse payload = health.get();
        return Result.success(new RagSidecarStatusResponse(true,
                payload.status() == null ? "UP" : payload.status(), ragSidecarClient.baseUrl(),
                payload.retrievalMode(), payload.corpusVersion(), payload.herbCount(), payload.sectionCount(),
                payload.bgeLoaded(), null));
    }

    private String resolveViewRole(String requestedRole, CurrentUserInfo currentUser) {
        if (requestedRole != null && !requestedRole.isBlank()) {
            String normalized = requestedRole.trim().toUpperCase(Locale.ROOT);
            if (!VIEW_ROLES.contains(normalized)) {
                throw new BusinessException(ErrorCode.VALIDATION_FAILED,
                        "role must be DOCTOR or PHARMACIST");
            }
            return normalized;
        }
        String activeRole = currentUser == null ? null : currentUser.getActiveRole();
        return ("PHARMACIST".equals(activeRole) || "PHARMACY".equals(activeRole)) ? "PHARMACIST" : "DOCTOR";
    }

    private List<String> requestedSections(List<String> sections, String viewRole) {
        List<String> requested = new ArrayList<>();
        if (sections != null) {
            for (String section : sections) {
                if (section != null && !section.isBlank()) {
                    requested.add(section.trim());
                }
            }
        }
        if (requested.isEmpty()) {
            return "PHARMACIST".equals(viewRole) ? PHARMACIST_DEFAULT_SECTIONS : DOCTOR_DEFAULT_SECTIONS;
        }
        return List.copyOf(requested);
    }

    private void requireRole(CurrentUserInfo currentUser, Set<String> allowedRoles, String message) {
        String role = currentUser == null ? null : currentUser.getActiveRole();
        if (role == null || !allowedRoles.contains(role)) {
            throw new BusinessException(ErrorCode.FORBIDDEN, message);
        }
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }
}
