# System Staged Acceptance

- generatedAt: 20260620101207
- dockerConfig: /tmp/cloudclinic-docker-config
- gatewayPublicUrl: http://localhost:18080
- frontendPublicUrl: http://localhost:15173
- javaOpts: `-Xms32m -Xmx144m -XX:MaxMetaspaceSize=112m -XX:ReservedCodeCacheSize=32m -Xss256k -XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError`
- strictLive: 1

| Stage | Services | Script | Result | Report |
|-------|----------|--------|--------|--------|
- service ready: api-gateway returned HTTP_200 on 172.19.0.8:8080 attempt 10
- service ready: auth-service returned HTTP_200 on 172.19.0.4:8101 attempt 6
- service ready: patient-service returned HTTP_200 on 172.19.0.5:8103 attempt 2
- service ready: catalog-service returned HTTP_200 on 172.19.0.9:8102 attempt 1
- service ready: registration-service returned HTTP_200 on 172.19.0.10:8104 attempt 1
- service ready: outpatient-service returned HTTP_200 on 172.19.0.6:8105 attempt 1
- service ready: billing-service returned HTTP_200 on 172.19.0.7:8109 attempt 1
- service ready: ai-service returned HTTP_200 on 172.19.0.11:8112 attempt 1
- gateway ready: http://172.19.0.8:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.8:8080

## Foundation

- services: `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service ai-service`
- command: `STAGE=foundation scripts/remaining_api_acceptance.sh`
| Foundation | `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service ai-service` | `STAGE=foundation scripts/remaining_api_acceptance.sh` | PASS | /root/work/deliverables/acceptance/remaining_foundation_20260620101248.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/remaining_foundation_20260620101248.md
- service ready: api-gateway returned HTTP_200 on 172.19.0.4:8080 attempt 10
- service ready: auth-service returned HTTP_200 on 172.19.0.6:8101 attempt 11
- service ready: patient-service returned HTTP_200 on 172.19.0.9:8103 attempt 1
- service ready: catalog-service returned HTTP_200 on 172.19.0.12:8102 attempt 1
- service ready: registration-service returned HTTP_200 on 172.19.0.10:8104 attempt 1
- service ready: outpatient-service returned HTTP_200 on 172.19.0.8:8105 attempt 1
- service ready: billing-service returned HTTP_200 on 172.19.0.7:8109 attempt 1
- service ready: prescription-service returned HTTP_200 on 172.19.0.11:8108 attempt 1
- service ready: pharmacy-service returned HTTP_200 on 172.19.0.5:8110 attempt 1
- gateway ready: http://172.19.0.4:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.4:8080

## Billing Pharmacy Finance

- services: `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service prescription-service pharmacy-service`
- command: `scripts/billing_pharmacy_finance_acceptance.sh`
| Billing Pharmacy Finance | `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service prescription-service pharmacy-service` | `scripts/billing_pharmacy_finance_acceptance.sh` | PASS | /root/work/deliverables/acceptance/billing_pharmacy_finance_acceptance_20260620101358.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/billing_pharmacy_finance_acceptance_20260620101358.md
- service ready: api-gateway returned HTTP_200 on 172.19.0.10:8080 attempt 13
- service ready: auth-service returned HTTP_200 on 172.19.0.4:8101 attempt 9
- service ready: patient-service returned HTTP_200 on 172.19.0.11:8103 attempt 1
- service ready: catalog-service returned HTTP_200 on 172.19.0.7:8102 attempt 1
- service ready: registration-service returned HTTP_200 on 172.19.0.9:8104 attempt 1
- service ready: outpatient-service returned HTTP_200 on 172.19.0.6:8105 attempt 1
- service ready: billing-service returned HTTP_200 on 172.19.0.8:8109 attempt 1
- service ready: medical-tech-service returned HTTP_200 on 172.19.0.5:8106 attempt 1
- service ready: treatment-service returned HTTP_200 on 172.19.0.12:8107 attempt 1
- gateway ready: http://172.19.0.10:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.10:8080

## Medtech Treatment

- services: `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service medical-tech-service treatment-service`
- command: `STAGE=medtech-treatment scripts/staged_acceptance.sh`
| Medtech Treatment | `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service medical-tech-service treatment-service` | `STAGE=medtech-treatment scripts/staged_acceptance.sh` | PASS | /root/work/deliverables/acceptance/staged_medtech-treatment_20260620101514.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/staged_medtech-treatment_20260620101514.md
- service ready: api-gateway returned HTTP_200 on 172.19.0.12:8080 attempt 12
- service ready: auth-service returned HTTP_200 on 172.19.0.9:8101 attempt 9
- service ready: patient-service returned HTTP_200 on 172.19.0.7:8103 attempt 1
- service ready: catalog-service returned HTTP_200 on 172.19.0.8:8102 attempt 1
- service ready: registration-service returned HTTP_200 on 172.19.0.6:8104 attempt 1
- service ready: outpatient-service returned HTTP_200 on 172.19.0.11:8105 attempt 1
- service ready: billing-service returned HTTP_200 on 172.19.0.10:8109 attempt 1
- service ready: medical-tech-service returned HTTP_200 on 172.19.0.4:8106 attempt 1
- service ready: treatment-service returned HTTP_200 on 172.19.0.5:8107 attempt 1
- gateway ready: http://172.19.0.12:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.12:8080

## Record AI Clinical Prereq

- services: `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service medical-tech-service treatment-service`
- command: `STAGE=record-ai-clinical-prereq scripts/staged_acceptance.sh`
| Record AI Clinical Prereq | `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service medical-tech-service treatment-service` | `STAGE=record-ai-clinical-prereq scripts/staged_acceptance.sh` | PASS | /root/work/deliverables/acceptance/staged_record-ai-clinical-prereq_20260620101626.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/staged_record-ai-clinical-prereq_20260620101626.md
- service ready: api-gateway returned HTTP_200 on 172.19.0.10:8080 attempt 13
- service ready: auth-service returned HTTP_200 on 172.19.0.12:8101 attempt 10
- service ready: patient-service returned HTTP_200 on 172.19.0.5:8103 attempt 1
- service ready: catalog-service returned HTTP_200 on 172.19.0.6:8102 attempt 1
- service ready: registration-service returned HTTP_200 on 172.19.0.11:8104 attempt 1
- service ready: outpatient-service returned HTTP_200 on 172.19.0.9:8105 attempt 1
- service ready: billing-service returned HTTP_200 on 172.19.0.7:8109 attempt 1
- service ready: prescription-service returned HTTP_200 on 172.19.0.4:8108 attempt 1
- service ready: pharmacy-service returned HTTP_200 on 172.19.0.8:8110 attempt 1
- gateway ready: http://172.19.0.10:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.10:8080

## Record AI Prescription Prereq

- services: `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service prescription-service pharmacy-service`
- command: `STAGE=record-ai-rx-prereq scripts/staged_acceptance.sh`
| Record AI Prescription Prereq | `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service prescription-service pharmacy-service` | `STAGE=record-ai-rx-prereq scripts/staged_acceptance.sh` | PASS | /root/work/deliverables/acceptance/staged_record-ai-rx-prereq_20260620101742.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/staged_record-ai-rx-prereq_20260620101742.md
- service ready: api-gateway returned HTTP_200 on 172.19.0.12:8080 attempt 13
- service ready: auth-service returned HTTP_200 on 172.19.0.5:8101 attempt 8
- service ready: patient-service returned HTTP_200 on 172.19.0.4:8103 attempt 1
- service ready: catalog-service returned HTTP_200 on 172.19.0.8:8102 attempt 1
- service ready: registration-service returned HTTP_200 on 172.19.0.9:8104 attempt 1
- service ready: outpatient-service returned HTTP_200 on 172.19.0.6:8105 attempt 1
- service ready: billing-service returned HTTP_200 on 172.19.0.10:8109 attempt 1
- service ready: medical-record-service returned HTTP_200 on 172.19.0.11:8111 attempt 1
- service ready: ai-service returned HTTP_200 on 172.19.0.7:8112 attempt 1
- gateway ready: http://172.19.0.12:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.12:8080

## Record AI Final Archive

- services: `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service medical-record-service ai-service`
- command: `STAGE=record-ai-final scripts/staged_acceptance.sh`
| Record AI Final Archive | `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service medical-record-service ai-service` | `STAGE=record-ai-final scripts/staged_acceptance.sh` | PASS | /root/work/deliverables/acceptance/staged_record-ai-final_20260620101848.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/staged_record-ai-final_20260620101848.md
- service ready: api-gateway returned HTTP_200 on 172.19.0.5:8080 attempt 7
- service ready: auth-service returned HTTP_200 on 172.19.0.4:8101 attempt 4
- service ready: catalog-service returned HTTP_200 on 172.19.0.7:8102 attempt 1
- service ready: ai-service returned HTTP_200 on 172.19.0.6:8112 attempt 1
- gateway ready: http://172.19.0.5:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.5:8080

## Prompt RAG

- services: `api-gateway auth-service catalog-service ai-service`
- command: `scripts/prompt_rag_acceptance.sh`
| Prompt RAG | `api-gateway auth-service catalog-service ai-service` | `scripts/prompt_rag_acceptance.sh` | PASS | /root/work/deliverables/acceptance/prompt_rag_acceptance_20260620101920.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/prompt_rag_acceptance_20260620101920.md
- service ready: api-gateway returned HTTP_200 on 172.19.0.6:8080 attempt 6
- service ready: auth-service returned HTTP_200 on 172.19.0.4:8101 attempt 3
- service ready: catalog-service returned HTTP_200 on 172.19.0.5:8102 attempt 1
- service ready: ai-service returned HTTP_200 on 172.19.0.7:8112 attempt 1
- gateway ready: http://172.19.0.6:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.6:8080

## AI Stream

- services: `api-gateway auth-service catalog-service ai-service`
- command: `scripts/ai_stream_acceptance.sh`
| AI Stream | `api-gateway auth-service catalog-service ai-service` | `scripts/ai_stream_acceptance.sh` | PASS | /root/work/deliverables/acceptance/ai_stream_acceptance_20260620101945.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/ai_stream_acceptance_20260620101945.md
- service ready: api-gateway returned HTTP_200 on 172.19.0.7:8080 attempt 7
- service ready: auth-service returned HTTP_200 on 172.19.0.6:8101 attempt 5
- service ready: patient-service returned HTTP_200 on 172.19.0.5:8103 attempt 1
- service ready: catalog-service returned HTTP_200 on 172.19.0.8:8102 attempt 1
- service ready: ai-service returned HTTP_200 on 172.19.0.4:8112 attempt 1
- gateway ready: http://172.19.0.7:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.7:8080

## Schedule AI

- services: `api-gateway auth-service patient-service catalog-service ai-service`
- command: `scripts/schedule_ai_acceptance.sh`
| Schedule AI | `api-gateway auth-service patient-service catalog-service ai-service` | `scripts/schedule_ai_acceptance.sh` | PASS | /root/work/deliverables/acceptance/schedule_ai_acceptance_20260620102019.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/schedule_ai_acceptance_20260620102019.md
- service ready: api-gateway returned HTTP_200 on 172.19.0.4:8080 attempt 6
- service ready: auth-service returned HTTP_200 on 172.19.0.6:8101 attempt 6
- service ready: patient-service returned HTTP_200 on 172.19.0.5:8103 attempt 1
- service ready: notification-service returned HTTP_200 on 172.19.0.8:8113 attempt 1
- service ready: ops-service returned HTTP_200 on 172.19.0.7:8114 attempt 1
- gateway ready: http://172.19.0.4:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.4:8080

## Notification Ops

- services: `api-gateway auth-service patient-service notification-service ops-service`
- command: `STAGE=notification-ops scripts/staged_acceptance.sh`
| Notification Ops | `api-gateway auth-service patient-service notification-service ops-service` | `STAGE=notification-ops scripts/staged_acceptance.sh` | PASS | /root/work/deliverables/acceptance/staged_notification-ops_20260620102053.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/staged_notification-ops_20260620102053.md
- service ready: api-gateway returned HTTP_200 on 172.19.0.8:8080 attempt 7
- service ready: auth-service returned HTTP_200 on 172.19.0.6:8101 attempt 4
- service ready: patient-service returned HTTP_200 on 172.19.0.5:8103 attempt 1
- service ready: notification-service returned HTTP_200 on 172.19.0.4:8113 attempt 1
- service ready: ops-service returned HTTP_200 on 172.19.0.7:8114 attempt 1
- gateway ready: http://172.19.0.8:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.8:8080

## Notification Ops Extra

- services: `api-gateway auth-service patient-service notification-service ops-service`
- command: `STAGE=notification-ops-extra scripts/remaining_api_acceptance.sh`
| Notification Ops Extra | `api-gateway auth-service patient-service notification-service ops-service` | `STAGE=notification-ops-extra scripts/remaining_api_acceptance.sh` | PASS | /root/work/deliverables/acceptance/remaining_notification-ops-extra_20260620102204.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/remaining_notification-ops-extra_20260620102204.md

## Result

LIVE_SYSTEM_ASSERTION_PASS: all staged API Gateway acceptance scripts passed without starting all application services at once.
