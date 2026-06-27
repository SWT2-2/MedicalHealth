# Wave2 Full-Flow Smoke 运行态证据报告格式

## 目标

本文定义 full-flow smoke 每次运行后的证据报告格式，供人工复核、后续 Agent 续跑和失败归因使用。

报告同时包含：

- Markdown 模板：便于人工阅读、粘贴到交付说明或复盘记录。
- JSON Schema 草案：便于 smoke 脚本稳定写入、CI 或后续 Agent 校验。
- 示例报告：展示成功、失败、跳过和待决策场景的写法。

## 字段约定

### 全局字段

- `schemaVersion`：报告结构版本，当前建议为 `wave2.evidence.v1`。
- `runId`：一次 smoke 运行的唯一 ID，建议格式为 `wave2-full-flow-YYYYMMDD-HHMMSS-<short-hash>`。
- `startedAt` / `endedAt`：ISO 8601 时间，包含时区。
- `durationMs`：运行耗时，单位毫秒。
- `operator`：执行者，例如 `agent:<name>` 或 `human:<name>`。
- `git`：运行时源码信息，至少包含 `branch`、`commit`、`worktree`、`dirty`。
- `runtime`：运行态入口，至少包含 gateway/frontend 真实端口和 URL。
- `summary`：总览统计和最终结论。
- `steps`：按业务顺序排列的步骤证据。
- `cleanup`：测试数据清理结果。
- `decisionsRequired`：需要人工或后续 Agent 决策的事项。

### 步骤状态

每个步骤 `status` 只能取以下值：

- `pending`：计划中但尚未执行。
- `passed`：已执行且符合预期。
- `failed`：已执行但不符合预期，必须填写 `failure`。
- `skipped`：本次明确跳过，必须填写 `skipReason`。
- `needs-decision`：无法由 smoke 自动决定是否继续，必须填写 `decisionRequest`。

### 失败归因

`failure.attribution` 只能取以下值：

- `patient`
- `registration`
- `billing`
- `outpatient`
- `medical-tech`
- `treatment`
- `prescription`
- `pharmacy`
- `medical-record`
- `notification`
- `gateway/auth`
- `fixture/data`

如果失败跨多个模块，`failure.secondaryAttributions` 可补充其它枚举值，但 `failure.attribution` 必须选择首要责任域。

### 步骤证据

每个步骤都应尽量覆盖以下证据项：

- `requestSummary`：请求方法、路径、关键 body/query、认证身份，不记录真实密钥。
- `responseKeyFields`：响应状态码、业务码、关键 ID、关键状态字段。
- `businessIds`：DB 或业务 ID，例如 `patientId`、`registrationId`、`billId`。
- `downstreamObservableState`：下游可观察状态，例如药房待发药列表出现处方、账单状态变为 `SUCCEEDED`。
- `logsHint`：排查日志提示，例如服务名、traceId、关键日志片段位置。

## Markdown 报告模板

```markdown
# Full-Flow Smoke Evidence Report

## Run

- Schema version: wave2.evidence.v1
- Run ID: <runId>
- Started at: <ISO-8601>
- Ended at: <ISO-8601>
- Duration: <durationMs> ms
- Operator: <agent:name | human:name>

## Source

- Branch: <branch>
- Commit: <commit>
- Worktree: <absolute path>
- Dirty: <true | false>

## Runtime

- Gateway URL: <http://localhost:port>
- Gateway port: <port>
- Frontend URL: <http://localhost:port>
- Frontend port: <port>
- Compose project: <project name or unknown>
- Auth principal: <role/account summary>

## Summary

- Overall status: <passed | failed | needs-decision>
- Passed steps: <number>
- Failed steps: <number>
- Skipped steps: <number>
- Needs-decision steps: <number>
- Primary failure attribution: <enum or none>

## Steps

### 1. <stepId> - <stepName>

- Domain: <patient | registration | billing | outpatient | medical-tech | treatment | prescription | pharmacy | medical-record | notification | gateway/auth | fixture/data>
- Status: <pending | passed | failed | skipped | needs-decision>
- Started at: <ISO-8601>
- Ended at: <ISO-8601>
- Request summary:
  - Method/path: `<METHOD> <path>`
  - Principal: `<role/account>`
  - Key input: `<redacted summary>`
- Response key fields:
  - HTTP status: `<number>`
  - Business code: `<code>`
  - Key fields: `<field=value, ...>`
- DB/business IDs:
  - `<name>`: `<value>`
- Downstream observable state:
  - `<state evidence>`
- Logs hint:
  - Service: `<service>`
  - Trace/request ID: `<id or none>`
  - Hint: `<where to inspect>`
- Failure:
  - Attribution: `<enum>`
  - Secondary attributions: `<enum list or none>`
  - Symptom: `<what failed>`
  - Expected: `<expected state>`
  - Actual: `<actual state>`
  - Retryable: `<true | false>`
  - Suggested next action: `<action>`
- Skip reason: `<only for skipped>`
- Decision request: `<only for needs-decision>`

## Cleanup

- Overall cleanup status: <passed | failed | skipped | needs-decision>
- Strategy: <transaction rollback | cleanup SQL | fixture API cleanup | manual>
- Records created:
  - `<table/resource>`: `<ids>`
- Cleanup actions:
  - `<action>`: `<passed | failed | skipped>`
- Residual data risk: <none | low | medium | high>
- Notes: <notes>

## Decisions Required

- `<decision item or none>`
```

## JSON Schema 草案

```json
{
  "$schema": "https://json-schema.org/draft/2020-12/schema",
  "$id": "https://medicalhealth.local/schemas/wave2-full-flow-evidence.schema.json",
  "title": "Wave2 Full-Flow Smoke Evidence Report",
  "type": "object",
  "additionalProperties": false,
  "required": [
    "schemaVersion",
    "runId",
    "startedAt",
    "endedAt",
    "durationMs",
    "operator",
    "git",
    "runtime",
    "summary",
    "steps",
    "cleanup"
  ],
  "properties": {
    "schemaVersion": {
      "const": "wave2.evidence.v1"
    },
    "runId": {
      "type": "string",
      "minLength": 8
    },
    "startedAt": {
      "type": "string",
      "format": "date-time"
    },
    "endedAt": {
      "type": "string",
      "format": "date-time"
    },
    "durationMs": {
      "type": "integer",
      "minimum": 0
    },
    "operator": {
      "type": "string",
      "minLength": 1
    },
    "git": {
      "type": "object",
      "additionalProperties": false,
      "required": ["branch", "commit", "worktree", "dirty"],
      "properties": {
        "branch": {
          "type": "string"
        },
        "commit": {
          "type": "string",
          "minLength": 7
        },
        "worktree": {
          "type": "string"
        },
        "dirty": {
          "type": "boolean"
        }
      }
    },
    "runtime": {
      "type": "object",
      "additionalProperties": false,
      "required": ["gateway", "frontend"],
      "properties": {
        "gateway": {
          "$ref": "#/$defs/runtimeEndpoint"
        },
        "frontend": {
          "$ref": "#/$defs/runtimeEndpoint"
        },
        "composeProject": {
          "type": "string"
        },
        "authPrincipal": {
          "type": "string"
        }
      }
    },
    "summary": {
      "type": "object",
      "additionalProperties": false,
      "required": [
        "overallStatus",
        "passedSteps",
        "failedSteps",
        "skippedSteps",
        "needsDecisionSteps"
      ],
      "properties": {
        "overallStatus": {
          "enum": ["passed", "failed", "needs-decision"]
        },
        "passedSteps": {
          "type": "integer",
          "minimum": 0
        },
        "failedSteps": {
          "type": "integer",
          "minimum": 0
        },
        "skippedSteps": {
          "type": "integer",
          "minimum": 0
        },
        "needsDecisionSteps": {
          "type": "integer",
          "minimum": 0
        },
        "primaryFailureAttribution": {
          "anyOf": [
            { "$ref": "#/$defs/failureAttribution" },
            { "type": "null" }
          ]
        }
      }
    },
    "steps": {
      "type": "array",
      "minItems": 1,
      "items": {
        "$ref": "#/$defs/step"
      }
    },
    "cleanup": {
      "type": "object",
      "additionalProperties": false,
      "required": ["status", "strategy", "recordsCreated", "actions", "residualDataRisk"],
      "properties": {
        "status": {
          "$ref": "#/$defs/stepStatus"
        },
        "strategy": {
          "type": "string"
        },
        "recordsCreated": {
          "type": "array",
          "items": {
            "$ref": "#/$defs/businessId"
          }
        },
        "actions": {
          "type": "array",
          "items": {
            "type": "object",
            "additionalProperties": false,
            "required": ["name", "status"],
            "properties": {
              "name": {
                "type": "string"
              },
              "status": {
                "$ref": "#/$defs/stepStatus"
              },
              "detail": {
                "type": "string"
              }
            }
          }
        },
        "residualDataRisk": {
          "enum": ["none", "low", "medium", "high"]
        },
        "notes": {
          "type": "string"
        }
      }
    },
    "decisionsRequired": {
      "type": "array",
      "items": {
        "type": "string"
      }
    }
  },
  "$defs": {
    "runtimeEndpoint": {
      "type": "object",
      "additionalProperties": false,
      "required": ["url", "port"],
      "properties": {
        "url": {
          "type": "string",
          "format": "uri"
        },
        "port": {
          "type": "integer",
          "minimum": 1,
          "maximum": 65535
        }
      }
    },
    "stepStatus": {
      "enum": ["pending", "passed", "failed", "skipped", "needs-decision"]
    },
    "failureAttribution": {
      "enum": [
        "patient",
        "registration",
        "billing",
        "outpatient",
        "medical-tech",
        "treatment",
        "prescription",
        "pharmacy",
        "medical-record",
        "notification",
        "gateway/auth",
        "fixture/data"
      ]
    },
    "businessId": {
      "type": "object",
      "additionalProperties": false,
      "required": ["name", "value"],
      "properties": {
        "name": {
          "type": "string"
        },
        "value": {
          "type": "string"
        },
        "source": {
          "type": "string",
          "description": "DB table, API response field, or business context"
        }
      }
    },
    "step": {
      "type": "object",
      "additionalProperties": false,
      "required": [
        "order",
        "stepId",
        "name",
        "domain",
        "status",
        "evidence"
      ],
      "properties": {
        "order": {
          "type": "integer",
          "minimum": 1
        },
        "stepId": {
          "type": "string"
        },
        "name": {
          "type": "string"
        },
        "domain": {
          "$ref": "#/$defs/failureAttribution"
        },
        "status": {
          "$ref": "#/$defs/stepStatus"
        },
        "startedAt": {
          "type": "string",
          "format": "date-time"
        },
        "endedAt": {
          "type": "string",
          "format": "date-time"
        },
        "evidence": {
          "type": "object",
          "additionalProperties": false,
          "required": [
            "requestSummary",
            "responseKeyFields",
            "businessIds",
            "downstreamObservableState",
            "logsHint"
          ],
          "properties": {
            "requestSummary": {
              "type": "object",
              "additionalProperties": true,
              "required": ["method", "path", "principal"],
              "properties": {
                "method": {
                  "type": "string"
                },
                "path": {
                  "type": "string"
                },
                "principal": {
                  "type": "string"
                },
                "keyInput": {
                  "type": "string"
                }
              }
            },
            "responseKeyFields": {
              "type": "object",
              "additionalProperties": true,
              "required": ["httpStatus"],
              "properties": {
                "httpStatus": {
                  "type": "integer"
                },
                "businessCode": {
                  "type": ["string", "integer", "null"]
                },
                "fields": {
                  "type": "object",
                  "additionalProperties": {
                    "type": ["string", "number", "integer", "boolean", "null"]
                  }
                }
              }
            },
            "businessIds": {
              "type": "array",
              "items": {
                "$ref": "#/$defs/businessId"
              }
            },
            "downstreamObservableState": {
              "type": "array",
              "items": {
                "type": "string"
              }
            },
            "logsHint": {
              "type": "object",
              "additionalProperties": false,
              "required": ["service", "hint"],
              "properties": {
                "service": {
                  "type": "string"
                },
                "traceId": {
                  "type": ["string", "null"]
                },
                "hint": {
                  "type": "string"
                }
              }
            }
          }
        },
        "failure": {
          "type": "object",
          "additionalProperties": false,
          "required": ["attribution", "symptom", "expected", "actual", "retryable"],
          "properties": {
            "attribution": {
              "$ref": "#/$defs/failureAttribution"
            },
            "secondaryAttributions": {
              "type": "array",
              "items": {
                "$ref": "#/$defs/failureAttribution"
              }
            },
            "symptom": {
              "type": "string"
            },
            "expected": {
              "type": "string"
            },
            "actual": {
              "type": "string"
            },
            "retryable": {
              "type": "boolean"
            },
            "suggestedNextAction": {
              "type": "string"
            }
          }
        },
        "skipReason": {
          "type": "string"
        },
        "decisionRequest": {
          "type": "string"
        }
      },
      "allOf": [
        {
          "if": {
            "properties": {
              "status": {
                "const": "failed"
              }
            }
          },
          "then": {
            "required": ["failure"]
          }
        },
        {
          "if": {
            "properties": {
              "status": {
                "const": "skipped"
              }
            }
          },
          "then": {
            "required": ["skipReason"]
          }
        },
        {
          "if": {
            "properties": {
              "status": {
                "const": "needs-decision"
              }
            }
          },
          "then": {
            "required": ["decisionRequest"]
          }
        }
      ]
    }
  }
}
```

## 示例报告

```json
{
  "schemaVersion": "wave2.evidence.v1",
  "runId": "wave2-full-flow-20260627-141500-c2ba3c3",
  "startedAt": "2026-06-27T14:15:00+08:00",
  "endedAt": "2026-06-27T14:18:32+08:00",
  "durationMs": 212000,
  "operator": "agent:full-flow-smoke",
  "git": {
    "branch": "meilingluo/wave2-full-flow-smoke-design",
    "commit": "c2ba3c3",
    "worktree": "/mnt/e/Dev/Projects/MedicalHealth/SWT2-2-MedicalHealth-wave2-full-flow-smoke-design",
    "dirty": false
  },
  "runtime": {
    "gateway": {
      "url": "http://localhost:18080",
      "port": 18080
    },
    "frontend": {
      "url": "http://localhost:15173",
      "port": 15173
    },
    "composeProject": "swt2-2-medicalhealth",
    "authPrincipal": "doctor:wave2-smoke-doctor"
  },
  "summary": {
    "overallStatus": "failed",
    "passedSteps": 3,
    "failedSteps": 1,
    "skippedSteps": 1,
    "needsDecisionSteps": 1,
    "primaryFailureAttribution": "pharmacy"
  },
  "steps": [
    {
      "order": 1,
      "stepId": "patient-create",
      "name": "创建或确认测试患者",
      "domain": "patient",
      "status": "passed",
      "startedAt": "2026-06-27T14:15:04+08:00",
      "endedAt": "2026-06-27T14:15:13+08:00",
      "evidence": {
        "requestSummary": {
          "method": "POST",
          "path": "/api/patient/internal/test-fixtures/patients",
          "principal": "service-token",
          "keyInput": "fixture patient idCard ending 0627"
        },
        "responseKeyFields": {
          "httpStatus": 200,
          "businessCode": 0,
          "fields": {
            "patientId": "P-W2-20260627-001",
            "status": "ACTIVE"
          }
        },
        "businessIds": [
          {
            "name": "patientId",
            "value": "P-W2-20260627-001",
            "source": "patient response"
          }
        ],
        "downstreamObservableState": [
          "patient-service query by idCard returns the same patientId"
        ],
        "logsHint": {
          "service": "patient-service",
          "traceId": "trace-patient-001",
          "hint": "Search patientId P-W2-20260627-001 in patient-service logs"
        }
      }
    },
    {
      "order": 2,
      "stepId": "registration-create",
      "name": "创建挂号记录",
      "domain": "registration",
      "status": "passed",
      "startedAt": "2026-06-27T14:15:14+08:00",
      "endedAt": "2026-06-27T14:15:29+08:00",
      "evidence": {
        "requestSummary": {
          "method": "POST",
          "path": "/api/registration/registrations",
          "principal": "cashier:wave2-smoke-cashier",
          "keyInput": "patientId P-W2-20260627-001, department outpatient"
        },
        "responseKeyFields": {
          "httpStatus": 200,
          "businessCode": 0,
          "fields": {
            "registrationId": "R-W2-20260627-001",
            "status": "REGISTERED"
          }
        },
        "businessIds": [
          {
            "name": "registrationId",
            "value": "R-W2-20260627-001",
            "source": "registration response"
          }
        ],
        "downstreamObservableState": [
          "outpatient queue contains registrationId R-W2-20260627-001"
        ],
        "logsHint": {
          "service": "registration-service",
          "traceId": "trace-registration-001",
          "hint": "Search registrationId R-W2-20260627-001"
        }
      }
    },
    {
      "order": 3,
      "stepId": "billing-pay",
      "name": "完成挂号缴费",
      "domain": "billing",
      "status": "passed",
      "startedAt": "2026-06-27T14:15:30+08:00",
      "endedAt": "2026-06-27T14:15:49+08:00",
      "evidence": {
        "requestSummary": {
          "method": "POST",
          "path": "/api/billing/payments",
          "principal": "cashier:wave2-smoke-cashier",
          "keyInput": "registrationId R-W2-20260627-001, payMethod CASH"
        },
        "responseKeyFields": {
          "httpStatus": 200,
          "businessCode": 0,
          "fields": {
            "billId": "B-W2-20260627-001",
            "paymentStatus": "SUCCEEDED"
          }
        },
        "businessIds": [
          {
            "name": "billId",
            "value": "B-W2-20260627-001",
            "source": "billing response"
          }
        ],
        "downstreamObservableState": [
          "registration payment status is PAID",
          "outpatient queue allows doctor reception"
        ],
        "logsHint": {
          "service": "billing-service",
          "traceId": "trace-billing-001",
          "hint": "Search billId B-W2-20260627-001"
        }
      }
    },
    {
      "order": 4,
      "stepId": "pharmacy-dispense",
      "name": "药房发药",
      "domain": "pharmacy",
      "status": "failed",
      "startedAt": "2026-06-27T14:17:10+08:00",
      "endedAt": "2026-06-27T14:17:42+08:00",
      "evidence": {
        "requestSummary": {
          "method": "POST",
          "path": "/api/pharmacy/dispense",
          "principal": "pharmacist:wave2-smoke-pharmacist",
          "keyInput": "prescriptionId RX-W2-20260627-001"
        },
        "responseKeyFields": {
          "httpStatus": 409,
          "businessCode": "PHARMACY_STOCK_NOT_RESERVED",
          "fields": {
            "prescriptionId": "RX-W2-20260627-001",
            "dispenseStatus": "REJECTED"
          }
        },
        "businessIds": [
          {
            "name": "prescriptionId",
            "value": "RX-W2-20260627-001",
            "source": "prescription response"
          }
        ],
        "downstreamObservableState": [
          "pharmacy pending list still contains RX-W2-20260627-001",
          "medical-record has no dispense completion event"
        ],
        "logsHint": {
          "service": "pharmacy-service",
          "traceId": "trace-pharmacy-001",
          "hint": "Search PHARMACY_STOCK_NOT_RESERVED around dispense request time"
        }
      },
      "failure": {
        "attribution": "pharmacy",
        "secondaryAttributions": ["fixture/data"],
        "symptom": "Dispense endpoint rejected an otherwise paid prescription because stock reservation was absent.",
        "expected": "Prescription can be dispensed after paid prescription flow creates a reservation or fixture seeds stock.",
        "actual": "HTTP 409 PHARMACY_STOCK_NOT_RESERVED.",
        "retryable": false,
        "suggestedNextAction": "Verify whether full-flow fixture setup must create stock reservation before dispensing."
      }
    },
    {
      "order": 5,
      "stepId": "notification-verify",
      "name": "验证通知发送",
      "domain": "notification",
      "status": "skipped",
      "evidence": {
        "requestSummary": {
          "method": "GET",
          "path": "/api/notification/messages?businessId=RX-W2-20260627-001",
          "principal": "service-token",
          "keyInput": "Skipped after pharmacy failure"
        },
        "responseKeyFields": {
          "httpStatus": 0,
          "businessCode": null,
          "fields": {}
        },
        "businessIds": [
          {
            "name": "prescriptionId",
            "value": "RX-W2-20260627-001",
            "source": "upstream failed step"
          }
        ],
        "downstreamObservableState": [
          "Not checked because dispense completion event was not produced"
        ],
        "logsHint": {
          "service": "notification-service",
          "traceId": null,
          "hint": "No request was sent in this run"
        }
      },
      "skipReason": "Dependent pharmacy dispense step failed."
    },
    {
      "order": 6,
      "stepId": "medical-record-finalize",
      "name": "确认病历最终归档策略",
      "domain": "medical-record",
      "status": "needs-decision",
      "evidence": {
        "requestSummary": {
          "method": "GET",
          "path": "/api/medical-record/records/by-registration/R-W2-20260627-001",
          "principal": "doctor:wave2-smoke-doctor",
          "keyInput": "registrationId R-W2-20260627-001"
        },
        "responseKeyFields": {
          "httpStatus": 200,
          "businessCode": 0,
          "fields": {
            "recordStatus": "DRAFT",
            "archiveStatus": "NOT_ARCHIVED"
          }
        },
        "businessIds": [
          {
            "name": "medicalRecordId",
            "value": "MR-W2-20260627-001",
            "source": "medical-record response"
          }
        ],
        "downstreamObservableState": [
          "Medical record remains DRAFT after treatment and prescription steps"
        ],
        "logsHint": {
          "service": "medical-record-service",
          "traceId": "trace-medical-record-001",
          "hint": "Search medicalRecordId MR-W2-20260627-001"
        }
      },
      "decisionRequest": "Decide whether full-flow smoke should auto-archive medical records or only assert DRAFT creation."
    }
  ],
  "cleanup": {
    "status": "passed",
    "strategy": "cleanup SQL generated by fixture harness",
    "recordsCreated": [
      {
        "name": "patientId",
        "value": "P-W2-20260627-001",
        "source": "patient"
      },
      {
        "name": "registrationId",
        "value": "R-W2-20260627-001",
        "source": "registration"
      },
      {
        "name": "billId",
        "value": "B-W2-20260627-001",
        "source": "billing"
      }
    ],
    "actions": [
      {
        "name": "delete wave2 fixture rows by runId",
        "status": "passed",
        "detail": "All rows tagged runId wave2-full-flow-20260627-141500-c2ba3c3 were removed or reverted."
      }
    ],
    "residualDataRisk": "low",
    "notes": "Pharmacy failed before dispense completion; no notification side effects were produced."
  },
  "decisionsRequired": [
    "Confirm medical-record archive assertion for full-flow smoke.",
    "Confirm pharmacy stock reservation fixture responsibility."
  ]
}
```

## Full-Flow Smoke 写入方式

full-flow smoke 脚本建议把一次运行写成同一 `runId` 的两份产物：

- 机器可读 JSON：`reports/full-flow-smoke/<runId>.evidence.json`
- 人工可读 Markdown：`reports/full-flow-smoke/<runId>.evidence.md`

写入流程建议：

1. 启动时生成 `runId`，记录 `startedAt`、Git 分支、commit、worktree dirty 状态。
2. 通过实际运行态查询或 `docker compose ps` 解析 gateway/frontend 真实端口，写入 `runtime.gateway` 与 `runtime.frontend`；不要使用文档默认端口替代真实端口。
3. 每执行一个业务步骤，先写入 `pending` 内存状态；请求结束后写入 `passed`、`failed`、`skipped` 或 `needs-decision`。
4. 每个步骤立即记录请求摘要、响应关键字段、业务 ID、下游可观察状态和日志提示。
5. 出现失败时，填入首要 `failure.attribution`，必要时补 `secondaryAttributions`；后续依赖步骤应写成 `skipped`，而不是伪造成功。
6. 清理阶段无论成功失败都写入 `cleanup`；如果清理失败，`summary.overallStatus` 应为 `failed` 或 `needs-decision`，并明确 `residualDataRisk`。
7. 运行结束后先原子写 JSON 临时文件，再 rename 为正式文件；Markdown 可由同一份 JSON 渲染生成，避免两份报告字段漂移。

脚本内的最小数据结构建议以 JSON 为准，Markdown 只做展示层。后续 Agent 续跑时应优先读取 `<runId>.evidence.json`，再参考 Markdown。

## 字段覆盖检查

- `runId`：由全局字段覆盖。
- 开始/结束时间：由 `startedAt`、`endedAt` 覆盖。
- gateway/frontend 真实端口：由 `runtime.gateway.port`、`runtime.frontend.port` 覆盖。
- 每一步状态：由 `steps[].status` 覆盖，枚举包含 `pending`、`passed`、`failed`、`skipped`、`needs-decision`。
- 请求摘要：由 `steps[].evidence.requestSummary` 覆盖。
- 响应关键字段：由 `steps[].evidence.responseKeyFields` 覆盖。
- DB/business id：由 `steps[].evidence.businessIds` 和 `cleanup.recordsCreated` 覆盖。
- 下游可观察状态：由 `steps[].evidence.downstreamObservableState` 覆盖。
- 日志提示：由 `steps[].evidence.logsHint` 覆盖。
- 失败归因：由 `steps[].failure.attribution` 与 `secondaryAttributions` 覆盖，枚举覆盖 Wave2 全流程模块。
- 清理结果：由 `cleanup` 覆盖。
