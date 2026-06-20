# Schedule AI Acceptance Transcript

- generatedAt: 20260620112221
- gateway: http://172.19.0.5:8080
- curlTimeoutSeconds: 20

| Step | Endpoint | Result |
|------|----------|--------|
| health | `/actuator/health` | LIVE_PROBE HTTP_200 |
| admin login | `/api/auth/login` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- admin login: captured adminToken=<redacted>
| formal schedule seed | `/api/catalog/schedules` | LIVE_ASSERT_PASS expected_state_conflict HTTP_409 code=STATE_CONFLICT message=排班已存在 |
- formal schedule seed: continuing; an existing schedule may already provide the conflict
- formal schedule seed: captured scheduleDate=2026-07-26
| schedule suggestion create | `/api/catalog/schedule-suggestions` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule suggestion create: captured draftId=19
- schedule suggestion create: captured aiRecordId=50
- schedule suggestion create: status matched READY_FOR_REVIEW
| ai schedule record detail | `/api/ai/records/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- ai schedule record detail: scenario matched SCHEDULE_SUGGESTION
| schedule conflict check | `/api/catalog/schedule-suggestions/{id}/conflicts/check` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule conflict check: conflictCount positive 2
- schedule conflict check: applicableItemCount expected positive integer but got 0
| schedule suggestion get after conflict | `/api/catalog/schedule-suggestions/{id}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
- schedule suggestion get after conflict: captured conflictItemId=38
- schedule suggestion get after conflict: missing required pendingItemId
| schedule item exclude conflict | `/api/catalog/schedule-suggestions/{id}/items/{itemId}` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |
| schedule suggestion partial apply | `/api/catalog/schedule-suggestions/{id}/apply` | LIVE_ASSERT_FAIL HTTP_409 code=STATE_CONFLICT message=正式排班唯一约束冲突 body={"code":"STATE_CONFLICT","message":"正式排班唯一约束冲突","traceId":"3b3918c4-7a68-4c77-9fc2-fe5262cd5375","timestamp":"2026-06-20T11:22:25.076942046Z"} |
- schedule suggestion partial apply: status expected APPLIED but got <empty>
| available schedules verify | `/api/catalog/schedules/available` | LIVE_ASSERT_PASS HTTP_200 code=SUCCESS |

LIVE_STAGE_ASSERTION_FAIL: 4 failure(s).
