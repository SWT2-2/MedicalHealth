# System Staged Acceptance

- generatedAt: 20260620094054
- dockerConfig: /tmp/cloudclinic-docker-config
- gatewayPublicUrl: http://localhost:18080
- frontendPublicUrl: http://localhost:15173
- javaOpts: `-Xms32m -Xmx144m -XX:MaxMetaspaceSize=112m -XX:ReservedCodeCacheSize=32m -Xss256k -XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError`
- strictLive: 1

| Stage | Services | Script | Result | Report |
|-------|----------|--------|--------|--------|
- service ready: api-gateway returned HTTP_200 on 172.19.0.8:8080 attempt 10
- service ready: auth-service returned HTTP_200 on 172.19.0.4:8101 attempt 7
- service ready: patient-service returned HTTP_200 on 172.19.0.10:8103 attempt 1
- service ready: catalog-service returned HTTP_200 on 172.19.0.11:8102 attempt 1
- service ready: registration-service returned HTTP_200 on 172.19.0.7:8104 attempt 1
- service ready: outpatient-service returned HTTP_200 on 172.19.0.9:8105 attempt 1
- service ready: billing-service returned HTTP_200 on 172.19.0.6:8109 attempt 1
- service ready: ai-service returned HTTP_200 on 172.19.0.5:8112 attempt 1
- gateway ready: http://172.19.0.8:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.8:8080

## Foundation

- services: `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service ai-service`
- command: `STAGE=foundation scripts/remaining_api_acceptance.sh`
| Foundation | `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service ai-service` | `STAGE=foundation scripts/remaining_api_acceptance.sh` | PASS | /root/work/deliverables/acceptance/remaining_foundation_20260620094135.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/remaining_foundation_20260620094135.md
- service ready: api-gateway returned HTTP_200 on 172.19.0.11:8080 attempt 14
- service ready: auth-service returned HTTP_200 on 172.19.0.5:8101 attempt 10
- service ready: patient-service returned HTTP_200 on 172.19.0.9:8103 attempt 1
- service ready: catalog-service returned HTTP_200 on 172.19.0.10:8102 attempt 1
- service ready: registration-service returned HTTP_200 on 172.19.0.12:8104 attempt 1
- service ready: outpatient-service returned HTTP_200 on 172.19.0.8:8105 attempt 1
- service ready: billing-service returned HTTP_200 on 172.19.0.4:8109 attempt 1
- service ready: prescription-service returned HTTP_200 on 172.19.0.6:8108 attempt 1
- service ready: pharmacy-service returned HTTP_200 on 172.19.0.7:8110 attempt 1
- gateway ready: http://172.19.0.11:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.11:8080

## Billing Pharmacy Finance

- services: `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service prescription-service pharmacy-service`
- command: `scripts/billing_pharmacy_finance_acceptance.sh`
| Billing Pharmacy Finance | `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service prescription-service pharmacy-service` | `scripts/billing_pharmacy_finance_acceptance.sh` | PASS | /root/work/deliverables/acceptance/billing_pharmacy_finance_acceptance_20260620094254.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/billing_pharmacy_finance_acceptance_20260620094254.md
- service ready: api-gateway returned HTTP_200 on 172.19.0.4:8080 attempt 12
- service ready: auth-service returned HTTP_200 on 172.19.0.5:8101 attempt 11
- service ready: patient-service returned HTTP_200 on 172.19.0.12:8103 attempt 1
- service ready: catalog-service returned HTTP_200 on 172.19.0.10:8102 attempt 1
- service ready: registration-service returned HTTP_200 on 172.19.0.7:8104 attempt 1
- service ready: outpatient-service returned HTTP_200 on 172.19.0.8:8105 attempt 1
- service ready: billing-service returned HTTP_200 on 172.19.0.9:8109 attempt 1
- service ready: medical-tech-service returned HTTP_200 on 172.19.0.11:8106 attempt 1
- service ready: treatment-service returned HTTP_200 on 172.19.0.6:8107 attempt 1
- gateway ready: http://172.19.0.4:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.4:8080

## Medtech Treatment

- services: `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service medical-tech-service treatment-service`
- command: `STAGE=medtech-treatment scripts/staged_acceptance.sh`
| Medtech Treatment | `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service medical-tech-service treatment-service` | `STAGE=medtech-treatment scripts/staged_acceptance.sh` | PASS | /root/work/deliverables/acceptance/staged_medtech-treatment_20260620094411.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/staged_medtech-treatment_20260620094411.md
- service ready: api-gateway returned HTTP_200 on 172.19.0.8:8080 attempt 14
- service ready: auth-service returned HTTP_200 on 172.19.0.9:8101 attempt 9
- service ready: patient-service returned HTTP_200 on 172.19.0.11:8103 attempt 1
- service ready: catalog-service returned HTTP_200 on 172.19.0.4:8102 attempt 1
- service ready: registration-service returned HTTP_200 on 172.19.0.12:8104 attempt 1
- service ready: outpatient-service returned HTTP_200 on 172.19.0.6:8105 attempt 1
- service ready: billing-service returned HTTP_200 on 172.19.0.5:8109 attempt 1
- service ready: medical-tech-service returned HTTP_200 on 172.19.0.10:8106 attempt 1
- service ready: treatment-service returned HTTP_200 on 172.19.0.7:8107 attempt 1
- gateway ready: http://172.19.0.8:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.8:8080

## Record AI Clinical Prereq

- services: `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service medical-tech-service treatment-service`
- command: `STAGE=record-ai-clinical-prereq scripts/staged_acceptance.sh`
| Record AI Clinical Prereq | `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service medical-tech-service treatment-service` | `STAGE=record-ai-clinical-prereq scripts/staged_acceptance.sh` | PASS | /root/work/deliverables/acceptance/staged_record-ai-clinical-prereq_20260620094528.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/staged_record-ai-clinical-prereq_20260620094528.md
- service ready: api-gateway returned HTTP_200 on 172.19.0.8:8080 attempt 13
- service ready: auth-service returned HTTP_200 on 172.19.0.5:8101 attempt 9
- service ready: patient-service returned HTTP_200 on 172.19.0.11:8103 attempt 1
- service ready: catalog-service returned HTTP_200 on 172.19.0.4:8102 attempt 1
- service ready: registration-service returned HTTP_200 on 172.19.0.7:8104 attempt 1
- service ready: outpatient-service returned HTTP_200 on 172.19.0.12:8105 attempt 1
- service ready: billing-service returned HTTP_200 on 172.19.0.6:8109 attempt 1
- service ready: prescription-service returned HTTP_200 on 172.19.0.9:8108 attempt 1
- service ready: pharmacy-service returned HTTP_200 on 172.19.0.10:8110 attempt 1
- gateway ready: http://172.19.0.8:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.8:8080

## Record AI Prescription Prereq

- services: `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service prescription-service pharmacy-service`
- command: `STAGE=record-ai-rx-prereq scripts/staged_acceptance.sh`
| Record AI Prescription Prereq | `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service prescription-service pharmacy-service` | `STAGE=record-ai-rx-prereq scripts/staged_acceptance.sh` | PASS | /root/work/deliverables/acceptance/staged_record-ai-rx-prereq_20260620094644.md |
- result: PASS
- childReport: /root/work/deliverables/acceptance/staged_record-ai-rx-prereq_20260620094644.md
- service ready: api-gateway returned HTTP_200 on 172.19.0.4:8080 attempt 11
- service ready: auth-service returned HTTP_200 on 172.19.0.8:8101 attempt 12
- service ready: patient-service returned HTTP_200 on 172.19.0.10:8103 attempt 1
- service ready: catalog-service returned HTTP_200 on 172.19.0.7:8102 attempt 1
- service ready: registration-service returned HTTP_200 on 172.19.0.11:8104 attempt 1
- service ready: outpatient-service returned HTTP_200 on 172.19.0.12:8105 attempt 1
- service ready: billing-service returned HTTP_200 on 172.19.0.6:8109 attempt 1
- service ready: medical-record-service returned HTTP_200 on 172.19.0.5:8111 attempt 1
- service ready: ai-service returned HTTP_200 on 172.19.0.9:8112 attempt 1
- gateway ready: http://172.19.0.4:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.4:8080

## Record AI Final Archive

- services: `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service medical-record-service ai-service`
- command: `STAGE=record-ai-final scripts/staged_acceptance.sh`
| Record AI Final Archive | `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service medical-record-service ai-service` | `STAGE=record-ai-final scripts/staged_acceptance.sh` | FAIL | /root/work/deliverables/acceptance/staged_record-ai-final_20260620094753.md |
- result: FAIL
- childReport: /root/work/deliverables/acceptance/staged_record-ai-final_20260620094753.md
- output:
  STAGED_ACCEPTANCE_LOG=/root/work/deliverables/acceptance/staged_record-ai-final_20260620094753.md
