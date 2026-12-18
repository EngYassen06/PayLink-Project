# Mock Biller Contracts

This document summarizes the implemented mock-biller APIs. The services run on:

| Service | Port | Protocol |
|---|---:|---|
| ElectroCo | 9001 | REST / JSON |
| AquaCo | 9002 | SOAP-style XML over HTTP |
| TopUpNet | 9003 (Docker network only) | REST / JSON with async callback |

## ElectroCo (API v2)

- Bill inquiry: `GET /api/v2/bills/{meter_id}`
- Update meter reading: `PUT /api/v2/bills/{meter_id}/reading`
- Submit payment: `POST /api/v2/payments`
- Payment status: `GET /api/v2/payments/{transaction_ref}`
- **Field names (v2):** `meter_id`, `subscriber_name`, `transaction_ref`, `amount_due_piasters`, `amount_piasters`.
- **Amounts:** Integer piasters (`EGP × 100`, e.g., `352.50 EGP` = `35250`).
- **Authentication:** Every `GET`/`POST` request must include `X-ElectroCo-Signature: <lowercase hex HMAC-SHA256>` signed with `ELECTROCO_API_SECRET`:
  - `POST /api/v2/payments`: HMAC-SHA256 over the exact raw UTF-8 JSON body bytes.
  - `GET /api/v2/bills/{meter_id}` and `GET /api/v2/payments/{transaction_ref}`: HMAC-SHA256 over `"GET:" + requestPath` (UTF-8 bytes).
  - Missing or invalid signatures return `401 Unauthorized`.

## AquaCo

AquaCo accepts SOAP envelopes at `POST /ws/water` with `Content-Type: text/xml` or `application/xml`.

Supported request operations are:

- `GetWaterBillRequest` with `accountNumber`
- `PayWaterBillRequest` with `billId`, `paymentRef`, and `amount`
- `GetPaymentStatusRequest` with `paymentRef`
- `GetSettlementRequest`
- `UpdateAdminConfigRequest`
- `HealthCheckRequest`

`GetPaymentStatusResponse` contains `paymentRef`, `billId`, `status`, `amount`, and `paidAt`. `GetWaterBillResponse` includes `paymentRef` so an inquiry reveals whether the bill has been settled and by which reference.

## TopUpNet

### Initiate a top-up

`POST /api/v1/topups`

Requests must include `X-API-Key`, configured with `TOPUPNET_API_SECRET`.

```json
{
  "paymentRef": "PL-TOP-100",
  "phoneNumber": "01012345678",
  "amount": 50.00
}
```

The initial response is `202 Accepted` with status `PENDING`. A legacy `callbackUrl` property, if supplied, is ignored. The simulator always uses its configured `TOPUPNET_CALLBACK_URL` (default `http://app:8080/api/callbacks/topupnet`).

### Status

`GET /api/v1/topups/{paymentRef}` returns the transaction status (`PENDING`, `SUCCESS`, or `FAILED`) and callback-delivery state.

### Replay callback

`POST /api/v1/topups/{paymentRef}/callback`

This admin/test endpoint re-POSTs the exact stored callback payload. It returns `202 Accepted` and does not change transaction status or timestamps.

### TopUpNet callback contract

- **Method:** `POST`
- **Receiver:** The simulator's configured `TOPUPNET_CALLBACK_URL`; callers cannot select the destination.
- **Headers:** `Content-Type: application/json`, `X-Callback-Signature: <lowercase hex HMAC-SHA256>`
- **Signature:** HMAC-SHA256 over the exact raw JSON request bytes, using the shared `TOPUPNET_CALLBACK_SECRET`. PayLink verifies it before parsing or processing the callback.
- **Status values:** exactly `"success"` or `"failed"` (lowercase)

Callback body:

```json
{
  "paymentRef": "string",
  "phoneNumber": "string",
  "operator": "string",
  "amount": 50.00,
  "currency": "EGP",
  "status": "success",
  "failureReason": "string or null",
  "completedAt": "2026-12-13T18:24:44Z"
}
```

The exact types are: string for `paymentRef`, `phoneNumber`, `operator`, `currency`, `status`, and optional `failureReason`; decimal number for `amount`; ISO-8601 timestamp for `completedAt`. PayLink matches the payment reference, TopUpNet biller, amount, wallet currency, and stored `phone_number`; it rejects completion timestamps before payment creation or more than five minutes in the future.

The PayLink receiver returns `200 OK` after processing. Duplicate callbacks are idempotent: PayLink ignores a repeated success or failure, posts no duplicate ledger/fee/commission entry, and logs the duplicate.
