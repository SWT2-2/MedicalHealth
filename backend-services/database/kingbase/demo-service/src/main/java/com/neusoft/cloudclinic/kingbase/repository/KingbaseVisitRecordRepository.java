package com.neusoft.cloudclinic.kingbase.repository;

import com.neusoft.cloudclinic.kingbase.dto.CreateVisitRecordRequest;
import com.neusoft.cloudclinic.kingbase.dto.UpdateRegistrationStatusRequest;
import com.neusoft.cloudclinic.kingbase.dto.VisitRecordResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

@Repository
public class KingbaseVisitRecordRepository {
    private final JdbcTemplate jdbcTemplate;

    public KingbaseVisitRecordRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<VisitRecordResponse> findAll(String keyword, String status) {
        StringBuilder sql = new StringBuilder("""
                SELECT r.registration_id, r.registration_no, r.patient_id,
                       p.patient_no, p.real_name, p.phone,
                       t.chief_complaint, t.recommended_department,
                       r.department_name, r.doctor_name, r.appointment_time,
                       r.queue_no, r.registration_fee, r.status, r.payment_status, r.remark
                  FROM cloudclinic_kingbase.mh_kb_registration r
                  JOIN cloudclinic_kingbase.mh_kb_patient p ON p.patient_id = r.patient_id
                  LEFT JOIN cloudclinic_kingbase.mh_kb_triage_session t ON t.triage_session_id = r.triage_session_id
                 WHERE 1 = 1
                """);
        if (StringUtils.hasText(keyword)) {
            sql.append("""
                 AND (p.real_name LIKE ?
                      OR p.phone LIKE ?
                      OR r.registration_no LIKE ?
                      OR r.department_name LIKE ?
                      OR r.doctor_name LIKE ?)
                """);
        }
        if (StringUtils.hasText(status)) {
            sql.append(" AND r.status = ?");
        }
        sql.append(" ORDER BY r.appointment_time DESC, r.registration_id DESC");

        if (StringUtils.hasText(keyword) && StringUtils.hasText(status)) {
            String pattern = "%" + keyword.trim() + "%";
            return jdbcTemplate.query(sql.toString(), visitMapper(), pattern, pattern, pattern, pattern, pattern, status.trim());
        }
        if (StringUtils.hasText(keyword)) {
            String pattern = "%" + keyword.trim() + "%";
            return jdbcTemplate.query(sql.toString(), visitMapper(), pattern, pattern, pattern, pattern, pattern);
        }
        if (StringUtils.hasText(status)) {
            return jdbcTemplate.query(sql.toString(), visitMapper(), status.trim());
        }
        return jdbcTemplate.query(sql.toString(), visitMapper());
    }

    public Optional<VisitRecordResponse> findByRegistrationId(Long registrationId) {
        return jdbcTemplate.query("""
                SELECT r.registration_id, r.registration_no, r.patient_id,
                       p.patient_no, p.real_name, p.phone,
                       t.chief_complaint, t.recommended_department,
                       r.department_name, r.doctor_name, r.appointment_time,
                       r.queue_no, r.registration_fee, r.status, r.payment_status, r.remark
                  FROM cloudclinic_kingbase.mh_kb_registration r
                  JOIN cloudclinic_kingbase.mh_kb_patient p ON p.patient_id = r.patient_id
                  LEFT JOIN cloudclinic_kingbase.mh_kb_triage_session t ON t.triage_session_id = r.triage_session_id
                 WHERE r.registration_id = ?
                """, visitMapper(), registrationId).stream().findFirst();
    }

    @Transactional
    public VisitRecordResponse create(CreateVisitRecordRequest request) {
        Long patientId = jdbcTemplate.queryForObject("""
                INSERT INTO cloudclinic_kingbase.mh_kb_patient
                    (patient_no, real_name, gender, birth_date, phone, id_document_no, address)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                RETURNING patient_id
                """, Long.class, request.patientNo(), request.realName(), request.gender(),
                request.birthDate(), request.phone(), request.idDocumentNo(), request.address());

        Long triageSessionId = jdbcTemplate.queryForObject("""
                INSERT INTO cloudclinic_kingbase.mh_kb_triage_session
                    (session_no, patient_id, chief_complaint, symptom_description,
                     recommended_department, recommended_doctor, urgency_level, ai_summary)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                RETURNING triage_session_id
                """, Long.class, "T-" + request.registrationNo(), patientId, request.chiefComplaint(),
                request.symptomDescription(), request.recommendedDepartment(), request.recommendedDoctor(),
                defaultText(request.urgencyLevel(), "NORMAL"), request.aiSummary());

        Long registrationId = jdbcTemplate.queryForObject("""
                INSERT INTO cloudclinic_kingbase.mh_kb_registration
                    (registration_no, patient_id, triage_session_id, department_name, doctor_name,
                     appointment_time, queue_no, registration_fee, status, payment_status, remark)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'REGISTERED', 'PAID', ?)
                RETURNING registration_id
                """, Long.class, request.registrationNo(), patientId, triageSessionId,
                request.recommendedDepartment(), request.recommendedDoctor(), request.appointmentTime(),
                request.queueNo(), defaultFee(request.registrationFee()), request.remark());

        writeAudit("REGISTRATION", registrationId, "CREATE", "新增金仓挂号记录 " + request.registrationNo());
        return findByRegistrationId(registrationId).orElseThrow();
    }

    @Transactional
    public VisitRecordResponse updateStatus(Long registrationId, UpdateRegistrationStatusRequest request) {
        jdbcTemplate.update("""
                UPDATE cloudclinic_kingbase.mh_kb_registration
                   SET status = ?,
                       payment_status = ?,
                       remark = ?,
                       updated_at = CURRENT_TIMESTAMP
                 WHERE registration_id = ?
                """, request.status(), request.paymentStatus(), request.remark(), registrationId);
        writeAudit("REGISTRATION", registrationId, "UPDATE", "更新挂号状态为 " + request.status());
        return findByRegistrationId(registrationId).orElseThrow();
    }

    @Transactional
    public void delete(Long registrationId) {
        jdbcTemplate.update("DELETE FROM cloudclinic_kingbase.mh_kb_registration WHERE registration_id = ?", registrationId);
        writeAudit("REGISTRATION", registrationId, "DELETE", "删除金仓挂号记录");
    }

    private void writeAudit(String businessType, Long businessId, String operationType, String detail) {
        jdbcTemplate.update("""
                INSERT INTO cloudclinic_kingbase.mh_kb_operation_audit
                    (business_type, business_id, operation_type, operator_name, detail, trace_id)
                VALUES (?, ?, ?, 'kingbase-demo-service', ?, ?)
                """, businessType, businessId, operationType, detail, "kb-demo-" + System.currentTimeMillis());
    }

    private RowMapper<VisitRecordResponse> visitMapper() {
        return new RowMapper<>() {
            @Override
            public VisitRecordResponse mapRow(ResultSet rs, int rowNum) throws SQLException {
                Timestamp appointmentTime = rs.getTimestamp("appointment_time");
                return new VisitRecordResponse(
                        rs.getLong("registration_id"),
                        rs.getString("registration_no"),
                        rs.getLong("patient_id"),
                        rs.getString("patient_no"),
                        rs.getString("real_name"),
                        rs.getString("phone"),
                        rs.getString("chief_complaint"),
                        rs.getString("recommended_department"),
                        rs.getString("department_name"),
                        rs.getString("doctor_name"),
                        appointmentTime == null ? null : appointmentTime.toLocalDateTime(),
                        rs.getString("queue_no"),
                        rs.getBigDecimal("registration_fee"),
                        rs.getString("status"),
                        rs.getString("payment_status"),
                        rs.getString("remark")
                );
            }
        };
    }

    private String defaultText(String value, String fallback) {
        return StringUtils.hasText(value) ? value.trim() : fallback;
    }

    private BigDecimal defaultFee(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}

