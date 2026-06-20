# Schedule AI Acceptance Transcript

- generatedAt: 20260620100830
- gateway: http://172.19.0.6:8080
- curlTimeoutSeconds: 20

| Step | Endpoint | Result |
|------|----------|--------|
| health | `/actuator/health` | LIVE_PROBE HTTP_200 |
| admin login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- admin login: captured adminToken=<redacted>
| formal schedule seed | `/api/catalog/schedules` | LIVE_ASSERT_PASS expected_state_conflict HTTP_409 code=STATE_CONFLICT message=排班已存在 |
- formal schedule seed: continuing; an existing schedule may already provide the conflict
- formal schedule seed: captured scheduleDate=2026-08-04
| schedule suggestion create | `/api/catalog/schedule-suggestions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule suggestion create: captured draftId=11
- schedule suggestion create: captured aiRecordId=30
- schedule suggestion create: status matched READY_FOR_REVIEW
| ai schedule record detail | `/api/ai/records/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- ai schedule record detail: scenario matched SCHEDULE_SUGGESTION
| schedule conflict check | `/api/catalog/schedule-suggestions/{id}/conflicts/check` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule conflict check: conflictCount positive 1
- schedule conflict check: applicableItemCount positive 1
| schedule suggestion get after conflict | `/api/catalog/schedule-suggestions/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule suggestion get after conflict: captured conflictItemId=21
- schedule suggestion get after conflict: captured pendingItemId=22
| schedule item exclude conflict | `/api/catalog/schedule-suggestions/{id}/items/{itemId}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule suggestion partial apply | `/api/catalog/schedule-suggestions/{id}/apply` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule suggestion partial apply: status matched APPLIED
| available schedules verify | `/api/catalog/schedules/available` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |

LIVE_STAGE_ASSERTION_PASS: AI schedule draft generation, ai-service record, conflict check, item edit, partial apply and schedule visibility passed through API Gateway.
