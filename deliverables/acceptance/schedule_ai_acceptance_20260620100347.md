# Schedule AI Acceptance Transcript

- generatedAt: 20260620100347
- gateway: http://172.19.0.8:8080
- curlTimeoutSeconds: 20

| Step | Endpoint | Result |
|------|----------|--------|
| health | `/actuator/health` | LIVE_PROBE HTTP_200 |
| admin login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- admin login: captured adminToken=<redacted>
| formal schedule seed | `/api/catalog/schedules` | LIVE_ASSERT_FAIL HTTP_409 code=STATE_CONFLICT message=排班已存在 body={"code":"STATE_CONFLICT","message":"排班已存在","traceId":"66e5165e-3472-4959-9622-c29301b566a2","timestamp":"2026-06-20T10:03:49.245650634Z"} |
- formal schedule seed: continuing; an existing schedule may already provide the conflict
- formal schedule seed: captured scheduleDate=2026-08-01
| schedule suggestion create | `/api/catalog/schedule-suggestions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule suggestion create: captured draftId=10
- schedule suggestion create: captured aiRecordId=29
- schedule suggestion create: status matched READY_FOR_REVIEW
| ai schedule record detail | `/api/ai/records/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- ai schedule record detail: scenario matched SCHEDULE_SUGGESTION
| schedule conflict check | `/api/catalog/schedule-suggestions/{id}/conflicts/check` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule conflict check: conflictCount positive 1
- schedule conflict check: applicableItemCount positive 1
| schedule suggestion get after conflict | `/api/catalog/schedule-suggestions/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule suggestion get after conflict: captured conflictItemId=19
- schedule suggestion get after conflict: captured pendingItemId=20
| schedule item exclude conflict | `/api/catalog/schedule-suggestions/{id}/items/{itemId}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule suggestion partial apply | `/api/catalog/schedule-suggestions/{id}/apply` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule suggestion partial apply: status matched APPLIED
| available schedules verify | `/api/catalog/schedules/available` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |

LIVE_STAGE_ASSERTION_FAIL: 1 failure(s).
