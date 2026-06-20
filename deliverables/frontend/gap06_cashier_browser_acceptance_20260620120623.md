# GAP-06 Cashier Browser Acceptance

- executedAt: 2026-06-20 12:06 UTC
- scope: cashier billing, refund, invoice, and settlement pages
- command: `cd /root/work/frontend && npm run e2e`
- frontendPort: `15173`
- gatewayBaseUrl: `http://localhost:18080`
- mode: browser E2E with `VITE_ENABLE_MOCKS=true`; UI calls the same Gateway billing paths used by live staged acceptance.
- result: `BROWSER_ASSERTION_PASS`

## Evidence

- Playwright JSON: `deliverables/frontend/gap02_gap03_playwright_results.json`
- Playwright HTML: `deliverables/frontend/playwright-report/index.html`
- Cashier screenshot: `deliverables/frontend/screenshots/gap06_cashier.png`

## Browser Journey

| Step | Page | Assertion |
| --- | --- | --- |
| 1 | `/login` | cashier role login reaches authenticated workspace |
| 2 | `/cashier` | charge bill list loads and captures `chargeBillId`, `businessType`, `patientId`, and amount |
| 3 | `/cashier` | payment action captures `paymentRecordId` and moves bill to `PAID` |
| 4 | `/cashier` | invoice issue/reprint captures `invoiceId` and `printedCount=1` |
| 5 | `/cashier` | refund flow covers approved, rejected, and manual-close outcomes |
| 6 | `/cashier` | settlement flow captures `settlementId`, confirms adjustment, reaches `CONFIRMED`, and exports as `CSV` |

## Result

```text
Running 4 tests using 4 workers
4 passed
```

Failure-keyword scan over this report and the Playwright JSON result returned no matches.
