# PayLink Frontend

Web client for **PayLink** (Digital Wallet, Bill Payments, Support Diagnostics, Platform Administration & Settlement Reconciliation), built with **Vite 6, React 19, TypeScript 5.7, Tailwind CSS v4, React Router v7, and TanStack Query v5**.

## Prerequisites

Make sure the PayLink backend stack is running on port `8085` (for example via Docker Compose from the repository root). The Vite dev server automatically proxies `/api`, `/health`, and `/actuator` to the backend so zero CORS changes are needed.

---

## Option A — Run via Docker (Zero Local Node.js Required)

From the **repository root** (`PayLink-Project/`), run:

### Windows PowerShell
```powershell
docker run --rm -it -p 5173:5173 -e VITE_API_TARGET=http://host.docker.internal:8085 -v "${PWD}\frontend:/app" -w /app node:22-alpine sh -c "npm install && npm run dev"
```

### macOS / Linux (Bash)
```bash
docker run --rm -it -p 5173:5173 -e VITE_API_TARGET=http://host.docker.internal:8085 -v "$(pwd)/frontend:/app" -w /app node:22-alpine sh -c "npm install && npm run dev"
```

Then open **http://localhost:5173** in your browser.

---

## Option B — Run Natively with Node.js (20+ / 22 LTS)

```bash
cd frontend
npm install
npm run dev
```

By default, Vite listens on **http://localhost:5173** and proxies API requests to `http://localhost:8085` (override via `VITE_API_TARGET` if your backend runs elsewhere).

---

## Production Build Check

```bash
cd frontend
npm run build
```

Runs `tsc -b && vite build` and outputs static assets into `frontend/dist/`.

---

## Role-Scoped Workspaces

| Role | Default Landing | Authorized Views |
| --- | --- | --- |
| `CUSTOMER` | `/dashboard` | Wallet & Ledger (`/dashboard`), Pay Bills (`/pay`), Payments (`/payments`) |
| `AGENT` | `/dashboard` | Wallet & Ledger (`/dashboard`), Pay Bills (`/pay`), Payments (`/payments`), Agent Cash Top-Up (`/agent/top-up`) |
| `SUPPORT` | `/support/payments` | Payment Lookup (`/support/payments`), User Controls (`/support/users`), Reconciliation (`/reconciliation`) |
| `ADMIN` | `/admin/billers` | Billers & Services (`/admin/billers`), Fees & Promotions (`/admin/fees`), System Config (`/admin/config`), Reconciliation (`/reconciliation`), Payment Lookup (`/support/payments`), User Controls (`/support/users`) |
