# Database Design

## Schema Layout

Each service owns its schema. Cross-service state is exchanged through HTTP contracts and replayable event records; shared tables are not used for business writes.

| Schema | Owner service | Main tables |
|--------|---------------|-------------|
| `his_auth` | auth-service | `user_account`, `user_account_role`, `role_definition`, `permission_definition`, `role_permission_binding`, `refresh_token` |
| `his_catalog` | catalog-service | `department`, `staff_profile`, `doctor_profile`, `doctor_schedule`, `medicine_catalog`, `medical_item`, `prescription_template`, `prescription_template_item`, `schedule_suggestion_draft`, `schedule_suggestion_item` |
| `his_patient` | patient-service | `patient_profile`, `pre_consultation_session`, `pre_consultation_message`, `triage_result`, `pre_consultation_binding` |
| `his_registration` | registration-service | `registration`, `queue_ticket` |
| `his_outpatient` | outpatient-service | `visit_case`, `initial_consultation_record`, `diagnosis_record`, `ai_suggestion_draft`, `medical_order` |
| `his_medical_tech` | medical-tech-service | `medical_tech_task`, `ai_preliminary_report`, `final_result` |
| `his_treatment` | treatment-service | `treatment_execution_task`, `treatment_execution_record`, `treatment_manual_review_record` |
| `his_prescription` | prescription-service | `prescription`, `prescription_item`, `prescription_ai_review_record`, `prescription_payment_read_model` |
| `his_billing` | billing-service | `charge_bill`, `charge_item`, `payment_record`, `refund_record`, `invoice_record`, `settlement_record` |
| `his_pharmacy` | pharmacy-service | `dispense_order`, `dispense_item`, `pharmacy_return_record` |
| `his_medical_record` | medical-record-service | `medical_record_draft`, `medical_record`, `case_archive`, `case_archive_readiness` |
| `his_ai` | ai-service | `prompt_template_definition`, `ai_interaction_record`, `ai_stream_session`, `ai_stream_fragment`, `knowledge_document`, `knowledge_chunk`, `embedding_job`, `vector_index_metadata` |
| `his_notification` | notification-service | `notification_record`, `notification_delivery`, `notification_cursor` |
| `his_ops` | ops-service | `ops_query_audit`, `ops_target_health_snapshot`, `ops_command_audit` |

Most business services also contain platform tables:

```text
outbox_event
outbox_delivery
inbox_event
idempotency_record
operation_audit
```

`ops-service` has its own audit tables and an `idempotency_record` table for replay/skip commands.

## Consistency Rules

- Billing is the source of truth for charge bills, payments, refunds, invoices, and settlement status.
- Registration keeps registration and queue state, but payment success is applied from billing through the registration payment boundary.
- Outpatient is the source of truth for confirmed medical orders and downstream order facts.
- Medical-tech, treatment, prescription, and pharmacy work is generated from payment or prescription events, then closed by their owning services.
- Prescription confirmation requires a matching latest `READY_FOR_CONFIRM` AI review version, unless the high-risk override path records a manual reason.
- Prescription withdrawal and refund terminal events update the prescription payment read model and downstream work state.
- Pharmacy dispense work is created only from prescription-paid events, and return records model the refund return boundary.
- Medical-record archive checks readiness from billing, medical-tech, treatment, prescription/pharmacy, and formal medical-record state before archiving.
- Ops aggregation reads outbox, inbox, and dead-letter style records through service APIs; it does not own domain facts.

## Important Constraints

| Area | Constraint |
|------|------------|
| Accounts | `user_account.account_id` and `user_account.username` are unique. |
| Catalog | Department, staff, medicine, medical item, prescription template, and schedule business keys are unique. |
| Patient | Patient number, phone, auth username, and ID document tuple are unique. |
| Registration | `registration.registration_no` and one queue ticket per registration are unique. |
| Billing | `charge_bill.bill_no` and `(business_type, business_id)` are unique. |
| Payment | `payment_record.payment_no` is unique. |
| Prescription | `prescription.prescription_no` is unique; payment read-model links prescription, bill, and payment uniquely. |
| Medical record | One formal medical record and one archive are kept per visit case. |
| AI | Prompt scenario/version, stream session number, knowledge document number, chunk number, embedding job number, and vector index version are unique. |
| Eventing | Outbox event IDs are unique; inbox uniqueness is by `(event_id, handler_name)` after the latest ops migrations. |
| Idempotency | `idempotency_key` is unique inside each service boundary. |

## Migration Source

All schema changes are Flyway migrations under:

```text
backend-services/*/src/main/resources/db/migration/
```

Seed migrations provide demo accounts, departments, doctors, schedules, catalog items, prompts, and representative business records for acceptance demos.

## Migration Notes

- `billing-service` migrations include refund, invoice, settlement, settlement audit, and order snapshot extensions.
- `registration-service` migrations include idempotency and compensation support.
- `prescription-service` migrations include high-risk override, refund read model, withdrawal compensation, and inbox handler uniqueness.
- `treatment-service` migrations include correction and manual-review records.
- `medical-record-service` migrations include archive readiness.
- `ai-service` migrations include knowledge/RAG metadata and vector-index metadata.
- `notification-service` contains two files with version `V1_3_0`; strict Flyway validation requires unique version numbers per service.
