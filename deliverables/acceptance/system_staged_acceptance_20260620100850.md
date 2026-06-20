# System Staged Acceptance

- generatedAt: 20260620100850
- dockerConfig: /tmp/cloudclinic-docker-config
- gatewayPublicUrl: http://localhost:18080
- frontendPublicUrl: http://localhost:15173
- javaOpts: `-Xms32m -Xmx144m -XX:MaxMetaspaceSize=112m -XX:ReservedCodeCacheSize=32m -Xss256k -XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError`
- strictLive: 1

| Stage | Services | Script | Result | Report |
|-------|----------|--------|--------|--------|
- service ready: api-gateway returned HTTP_200 on 172.19.0.9:8080 attempt 9
- service ready: auth-service returned HTTP_200 on 172.19.0.8:8101 attempt 8
- service ready: patient-service returned HTTP_200 on 172.19.0.4:8103 attempt 1
- service ready: catalog-service returned HTTP_200 on 172.19.0.11:8102 attempt 1
- service ready: registration-service returned HTTP_200 on 172.19.0.7:8104 attempt 1
- service ready: outpatient-service returned HTTP_200 on 172.19.0.5:8105 attempt 1
- service ready: billing-service returned HTTP_200 on 172.19.0.6:8109 attempt 1
- service ready: ai-service returned HTTP_200 on 172.19.0.10:8112 attempt 1
- gateway ready: http://172.19.0.9:8080 returned HTTP_200 on attempt 1
- active gateway: http://172.19.0.9:8080

## Foundation

- services: `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service ai-service`
- command: `STAGE=foundation scripts/remaining_api_acceptance.sh`
| Foundation | `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service ai-service` | `STAGE=foundation scripts/remaining_api_acceptance.sh` | FAIL | /root/work/deliverables/acceptance/remaining_foundation_20260620100932.md |
- result: FAIL
- childReport: /root/work/deliverables/acceptance/remaining_foundation_20260620100932.md
- output:
  REMAINING_ACCEPTANCE_LOG=/root/work/deliverables/acceptance/remaining_foundation_20260620100932.md
