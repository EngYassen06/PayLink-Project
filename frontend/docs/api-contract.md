# PayLink Backend API Contract Reference

Verified directly against `frontend/docs/openapi.json`, all `@RestController` classes, DTOs, entities/enums, `SecurityConfig`, and `GlobalExceptionHandler` in `src/main/java`.

- **Base URL (Docker Compose):** `http://localhost:8085`
- **Authentication:** Stateless JWT Bearer token (`Authorization: Bearer <token>`)
- **Public (`permitAll`) endpoints:**
  - `GET /health`
  - `GET /actuator/health`
  - `GET /v3/api-docs/**`, `/swagger-ui/**`, `/swagger-ui.html`
  - `POST /api/auth/**`
  - `POST /api/callbacks/**`
- **All other endpoints** require a valid JWT (`authenticated()`), plus `@PreAuthorize` role checks where specified.

---

## Standard Error Response Shape

Returned by `GlobalExceptionHandler` (`com.paylink.paylink_backend.common.exception.ErrorResponse`):

```json
{
  "timestamp": "2026-12-20T14:00:00Z",
  "status": 400,
  "error": "Validation Failed",
  "message": "Invalid request parameters",
  "path": "/api/payments",
  "validationErrors": {
    "billAmount": "Bill amount is required"
  }
}
```

| HTTP Status | Trigger | `error` value |
|---|---|---|
| `400 Bad Request` | `IllegalArgumentException` / `MethodArgumentNotValidException` | `"Bad Request"` / `"Validation Failed"` (populates `validationErrors`) |
| `401 Unauthorized` | `InvalidCredentialsException` / unauthenticated `AccessDeniedException` | `"Unauthorized"` |
| `403 Forbidden` | Authenticated `AccessDeniedException` (wrong role or SUPPORT blocking ADMIN) | `"Forbidden"` |
| `404 Not Found` | `ResourceNotFoundException` | `"Not Found"` |
| `409 Conflict` | `DuplicateResourceException`, `IllegalStateException`, `NoActiveHoldException` | `"Conflict"` |
| `422 Unprocessable Entity` | `InsufficientFundsException`, `FraudCheckException` | `"Insufficient Funds"` or fraud `reasonCode` (e.g. `DAILY_LIMIT_EXCEEDED`, `VELOCITY_LIMIT_EXCEEDED`, `SINGLE_PAYMENT_LIMIT_EXCEEDED`, `ACCOUNT_BLOCKED`) |
| `500 Internal Server Error` | Unhandled `Exception` | `"Internal Server Error"` |

---

## Shared Enums & Status Values

- **User Roles (`Role`):** `"CUSTOMER" | "AGENT" | "SUPPORT" | "ADMIN"`
- **Payment Statuses:** `"Initiated" | "FundsHeld" | "SentToBiller" | "Unknown" | "Completed" | "Failed" | "Refunded" | "Rejected"`
- **Ledger Entry Types (`LedgerEntryType`):** `"TOPUP" | "HOLD" | "HOLD_RELEASE" | "CHARGE" | "FEE_INCOME" | "COMMISSION"`
- **Top-Up Methods (`TopUpMethod`):** `"SIMULATED_CARD" | "AGENT_CASH"`
- **Biller Integration Types:** `"REST_JSON" | "SOAP_XML" | "ASYNC_REST" | "BATCH_CSV"`
- **Fee Rule Types:** `"FIXED" | "PERCENTAGE" | "TIERED"`
- **Reconciliation File Statuses:** `"PROCESSING" | "MATCHED" | "DISCREPANCIES_FOUND"`
- **Reconciliation Difference Types:** `"AMOUNT_MISMATCH" | "STATUS_MISMATCH" | "MISSING_IN_PAYLINK" | "MISSING_IN_SETTLEMENT" | "DUPLICATE_ENTRY"`

---

## 1. Auth (`AuthController`)

### `POST /api/auth/register`
- **Auth / Roles:** Public (`permitAll`)
- **Request (`RegisterRequest`):**
  ```json
  {
    "fullName": "string (required, non-blank)",
    "email": "string (required, valid email)",
    "phone": "string (required, non-blank)",
    "password": "string (required, minLength=6)"
  }
  ```
- **Response (`201 Created`, `AuthResponse`):**
  ```json
  {
    "token": "string (JWT)",
    "email": "string",
    "fullName": "string",
    "role": "CUSTOMER"
  }
  ```
- **Errors:** `400`, `409` (duplicate email/phone)

### `POST /api/auth/login`
- **Auth / Roles:** Public (`permitAll`)
- **Request (`LoginRequest`):**
  ```json
  {
    "email": "string (required, valid email)",
    "password": "string (required, non-blank)"
  }
  ```
- **Response (`200 OK`, `AuthResponse`):** Same as `/api/auth/register`.
- **Errors:** `400`, `401` (invalid credentials)

---

## 2. Wallet & Ledger (`WalletController`)

### `GET /api/wallets/me`
- **Auth / Roles:** Bearer JWT — `CUSTOMER`, `AGENT`
- **Response (`200 OK`, `WalletSummaryResponse`):**
  ```json
  {
    "walletId": 1,
    "userId": 10,
    "currency": "EGP",
    "availableBalance": 1500.00,
    "heldBalance": 0.00
  }
  ```

### `POST /api/wallets/me/top-up`
- **Auth / Roles:** Bearer JWT — `CUSTOMER`, `AGENT`
- **Request (`TopUpRequest`):**
  ```json
  {
    "amount": 500.00,
    "method": "SIMULATED_CARD",
    "agentId": null
  }
  ```
  - Constraints: `amount` required (`>= 1.00`), `method` required (`"SIMULATED_CARD"` for self top-up), `agentId` must be `null`.
- **Response (`200 OK`, `WalletSummaryResponse`)**

### `POST /api/agent/customers/{customerId}/top-up`
- **Auth / Roles:** Bearer JWT — `AGENT`
- **Path Params:** `customerId` (`integer`)
- **Request (`AgentCashTopUpRequest`):**
  ```json
  {
    "amount": 250.00
  }
  ```
  - Constraints: `amount` required (`>= 1.00`).
- **Response (`200 OK`, `WalletSummaryResponse`)**

### `GET /api/wallets/me/ledger`
- **Auth / Roles:** Bearer JWT — `CUSTOMER`, `AGENT`
- **Response (`200 OK`, `LedgerEntryResponse[]`):**
  ```json
  [
    {
      "entryId": 101,
      "entryType": "TOPUP",
      "availableDelta": 500.00,
      "heldDelta": 0.00,
      "paymentId": null,
      "topUpId": 12,
      "createdAt": "2026-12-20T14:00:00Z"
    }
  ]
  ```

---

## 3. Biller Catalog & Bill Inquiry (`BillerController`, `BillInquiryController`)

### `GET /api/billers`
- **Auth / Roles:** Bearer JWT — any authenticated role
- **Response (`200 OK`, `BillerDto[]`):**
  ```json
  [
    {
      "id": 1,
      "code": "ELECTROCO",
      "name": "ElectroCo",
      "integrationType": "REST_JSON",
      "isActive": true,
      "timeoutSeconds": null,
      "callbackWaitSeconds": null,
      "createdAt": "2026-11-30T18:20:03.467Z"
    }
  ]
  ```

### `GET /api/billers/{id}/services`
- **Auth / Roles:** Bearer JWT — any authenticated role
- **Path Params:** `id` (`integer` — biller ID)
- **Response (`200 OK`, `BillerServiceDto`):**
  ```json
  {
    "billerId": 1,
    "billerCode": "ELECTROCO",
    "billerName": "ElectroCo",
    "services": [
      {
        "id": 1,
        "name": "Electricity bill",
        "category": "ELECTRICITY",
        "minAmount": 5.00,
        "maxAmount": 10000.00,
        "isActive": true,
        "inputFields": [
          {
            "id": 1,
            "fieldKey": "meter_number",
            "label": "Meter number",
            "dataType": "TEXT",
            "required": true,
            "validationPattern": null,
            "displayOrder": 1
          }
        ]
      }
    ]
  }
  ```

### `POST /api/bills/inquiry`
- **Auth / Roles:** Bearer JWT — any authenticated role
- **Request (`BillInquiryRequest`):**
  ```json
  {
    "billerId": 1,
    "serviceId": 1,
    "inputValues": { "1": "12345" },
    "amount": 50.00
  }
  ```
  - Constraints: `billerId` required, `serviceId` required, `amount` optional (`>= 0.01`, required for variable-amount services like TopUpNet).
- **Response (`200 OK`, `BillInquiryResponse`):**
  ```json
  {
    "billerCode": "ELECTROCO",
    "serviceId": 1,
    "customerName": "Ahmed Mohamed",
    "billerReference": "12345",
    "billAmount": 232.50,
    "feeAmount": 2.50,
    "totalAmount": 235.00,
    "currency": "EGP",
    "promotionApplied": false
  }
  ```

---

## 4. Payments (`PaymentController`, `TopUpNetCallbackController`)

### `POST /api/payments`
- **Auth / Roles:** Bearer JWT — `CUSTOMER`, `AGENT`
- **Required Custom Header:** `Idempotency-Key: <unique-string>`
- **Request (`PaymentRequest`):**
  ```json
  {
    "serviceId": 1,
    "billAmount": 232.50,
    "promotionId": null,
    "inputValues": { "1": "12345" },
    "agentId": null,
    "customerId": null
  }
  ```
  - Constraints: `serviceId` required; `billAmount` required (`>= 0.01`, max 16 integer + 2 fractional digits); `CUSTOMER` cannot set `agentId`; `AGENT` may set `customerId` to pay on behalf of a customer (FR-17).
- **Response (`201 Created` for new payment, `200 OK` for idempotent duplicate, `PaymentResponse`):**
  ```json
  {
    "paymentReference": "PAY-37a2453b-b8a8-4af3-98ef-c34fc7884c03",
    "status": "Completed",
    "amount": 232.50,
    "fee": 2.50,
    "totalAmount": 235.00,
    "message": null,
    "createdAt": "2026-12-20T14:00:00Z"
  }
  ```
- **Errors:** `400`, `403`, `404`, `422` (insufficient funds or fraud rejection)

### `GET /api/payments`
- **Auth / Roles:** Bearer JWT — `CUSTOMER`, `AGENT`
- **Response (`200 OK`, `PaymentResponse[]`)**

### `GET /api/payments/{paymentReference}`
- **Auth / Roles:** Bearer JWT — `CUSTOMER`, `AGENT`
- **Response (`200 OK`, `PaymentResponse`)**
- **Errors:** `404`

### `POST /api/callbacks/topupnet` (Biller Webhook)
- **Auth / Roles:** Public (`permitAll`), authenticated via `X-Callback-Signature` (HMAC-SHA256 hex of raw body)
- **Response (`200 OK`, `TopUpNetCallbackResponse`):**
  ```json
  {
    "paymentReference": "PAY-...",
    "status": "Completed",
    "duplicate": false,
    "message": "Callback processed"
  }
  ```

---

## 5. Support & KYC (`SupportPaymentController`, `AccountBlockController`, `KycController`)

### `GET /api/support/payments/{paymentReference}`
- **Auth / Roles:** Bearer JWT — `SUPPORT`, `ADMIN`
- **Response (`200 OK`, `PaymentLookupResponse`):**
  ```json
  {
    "payment": { "...PaymentResponse..." },
    "statusHistory": [
      {
        "fromStatus": "SentToBiller",
        "toStatus": "Completed",
        "trigger": "BILLER_CONFIRMED",
        "changedBy": null,
        "changedAt": "2026-12-20T14:00:01Z"
      }
    ]
  }
  ```

### `PATCH /api/support/users/{id}/block`
- **Auth / Roles:** Bearer JWT — `SUPPORT`, `ADMIN` (Note: `SUPPORT` cannot block `ADMIN`; self-block is rejected)
- **Request (`BlockUserRequest`):**
  ```json
  {
    "reason": "Suspicious activity (required, max 500 chars)",
    "blockedUntil": "2026-12-21T00:00:00Z (optional ISO-8601 instant, must be in future)"
  }
  ```
- **Response (`200 OK`):** `{ "message": "User blocked successfully" }`

### `PATCH /api/support/users/{id}/unblock`
- **Auth / Roles:** Bearer JWT — `SUPPORT`, `ADMIN`
- **Response (`200 OK`):** `{ "message": "User unblocked successfully" }`

### `PATCH /api/admin/users/{id}/kyc`
- **Auth / Roles:** Bearer JWT — `ADMIN`, `SUPPORT`
- **Response (`200 OK`):** `{ "message": "Customer verified successfully" }`

---

## 6. Admin Config, Fees, Promotions, Billers & Reconciliation

### `GET /api/admin/config`
- **Auth / Roles:** Bearer JWT — `ADMIN`
- **Response (`200 OK`, `SystemConfigResponse[]`):**
  ```json
  [
    {
      "configKey": "limit.daily.basic",
      "configValue": "5000",
      "valueType": "DECIMAL",
      "description": "Daily payment limit for BASIC users",
      "updatedBy": 1,
      "updatedAt": "2026-12-20T14:00:00Z"
    }
  ]
  ```

### `PUT /api/admin/config/{configKey}`
- **Auth / Roles:** Bearer JWT — `ADMIN`
- **Request (`UpdateSystemConfigRequest`):** `{ "configValue": "string (required, max 500 chars)" }`
- **Response (`200 OK`, `SystemConfigResponse`)**

### `GET /api/admin/fees`
- **Auth / Roles:** Bearer JWT — `ADMIN`
- **Response (`200 OK`, `FeeRule[]`)**

### `PUT /api/admin/fees`
- **Auth / Roles:** Bearer JWT — `ADMIN`
- **Request (`FeeUpdateRequest`):**
  ```json
  {
    "id": 1,
    "fixedAmount": 2.50,
    "percentageRate": null,
    "minFee": null,
    "tiers": [{ "upperBound": 200.00, "feeAmount": 2.00 }, { "upperBound": null, "feeAmount": 4.00 }],
    "reason": "Optional audit reason (max 500 chars)"
  }
  ```
- **Response (`200 OK`, `FeeRule`)**

### `POST /api/admin/promotions`
- **Auth / Roles:** Bearer JWT — `ADMIN`
- **Request (`PromotionCreateRequest`):**
  ```json
  {
    "billerId": 1,
    "name": "Zero Fee Week",
    "startsAt": "2026-12-20T00:00:00Z",
    "endsAt": "2026-12-27T00:00:00Z",
    "isEnabled": true,
    "reason": "Optional audit reason (max 500 chars)"
  }
  ```
- **Response (`200 OK`, `Promotion`)**

### Admin Biller & Service Management (`BillerController`)
All require Bearer JWT — `ADMIN`:
- `GET /api/admin/billers` → `200 OK`, `BillerDto[]`
- `GET /api/admin/billers/{id}` → `200 OK`, `BillerDto`
- `POST /api/admin/billers` (`CreateBillerRequest`) → `201 Created`, `BillerDto`
- `PUT /api/admin/billers/{id}` (`CreateBillerRequest`) → `200 OK`, `BillerDto`
- `PATCH /api/admin/billers/{id}/status` (`UpdateBillerStatusRequest`: `{ "isActive": boolean }`) → `200 OK`, `BillerDto`
- `POST /api/admin/billers/{billerId}/services` (`CreateBillerServiceRequest`) → `201 Created`, `BillerServiceResponse`
- `PATCH /api/admin/billers/{billerId}/services/{serviceId}/status` (`UpdateServiceStatusRequest`: `{ "isActive": boolean }`) → `200 OK`, `BillerServiceResponse`

### Reconciliation (`ReconciliationController`)
- `POST /api/reconciliation/run`
  - **Auth / Roles:** Bearer JWT — `ADMIN`, `SUPPORT`
  - **Request (`RunReconciliationRequest`):**
    ```json
    {
      "billerId": 1,
      "settlementDate": "2026-12-20",
      "fileName": "elec_2026_12_20.csv",
      "records": [
        {
          "paymentReference": "PAY-100",
          "reportedAmount": 200.00,
          "reportedStatus": "COMPLETED"
        }
      ]
    }
    ```
  - **Response (`201 Created`, `ReconciliationReportResponse`)**
  - **Errors:** `400`, `404`, `409` (duplicate file name for biller)
- `GET /api/reconciliation/reports?billerId={id}&settlementDate={YYYY-MM-DD}`
  - **Auth / Roles:** Bearer JWT — `ADMIN`, `SUPPORT`
  - **Query Params:** `billerId` (optional `integer`), `settlementDate` (optional `YYYY-MM-DD`)
  - **Response (`200 OK`, `ReconciliationReportResponse[]`)**

### Health (`HealthController` & Actuator)
- `GET /health` (public) → `200 OK`, `"PayLink is UP!"`
- `GET /actuator/health` (public; includes `db` & `rabbit` details when authenticated) → `200 OK`
