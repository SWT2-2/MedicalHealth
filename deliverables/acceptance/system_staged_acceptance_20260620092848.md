# System Staged Acceptance

- generatedAt: 20260620092848
- dockerConfig: /tmp/cloudclinic-docker-config
- gatewayPublicUrl: http://localhost:18080
- frontendPublicUrl: http://localhost:15173
- javaOpts: `-Xms32m -Xmx144m -XX:MaxMetaspaceSize=112m -XX:ReservedCodeCacheSize=32m -Xss256k -XX:ActiveProcessorCount=1 -XX:+ExitOnOutOfMemoryError`
- strictLive: 1

| Stage | Services | Script | Result | Report |
|-------|----------|--------|--------|--------|
- gateway ready: http://172.19.0.9:8080 returned HTTP_200 on attempt 10
- active gateway: http://172.19.0.9:8080

## Foundation

- services: `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service`
- command: `STAGE=foundation scripts/remaining_api_acceptance.sh`
| Foundation | `api-gateway auth-service patient-service catalog-service registration-service outpatient-service billing-service` | `STAGE=foundation scripts/remaining_api_acceptance.sh` | FAIL | /root/work/deliverables/acceptance/remaining_foundation_20260620092913.md |
- result: FAIL
- childReport: /root/work/deliverables/acceptance/remaining_foundation_20260620092913.md
- output:
  REMAINING_ACCEPTANCE_LOG=/root/work/deliverables/acceptance/remaining_foundation_20260620092913.md
