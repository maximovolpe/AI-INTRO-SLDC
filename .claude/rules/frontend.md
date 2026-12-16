---
paths:
  - "frontend/**"
---

# Frontend (React + TypeScript + Vite)

The frontend lives only in `frontend/` and is verified separately from Maven with `npm run verify` (lint, typecheck, test, build). Every frontend increment must leave it green.

## Structure

- `src/api` (fetch client, `ApiError`, typed endpoint functions), `src/auth` (context, guards, login), `src/layout`, one folder per feature (`customers`, `vehicles`, `orders`, `admin`, `search`), `src/test` (setup and MSW handlers).
- Components render and call hooks; they never call `fetch` directly. All HTTP goes through `src/api/client.ts`.

## Rules

- TypeScript `strict` on. No `any`; use `unknown` and narrow. API types are hand-written to match the backend DTOs and live next to the API functions.
- The client sends `Authorization: Bearer`, parses `application/problem+json` into a typed `ApiError` (including per-field `errors[]`), and logs the user out on 401. The token is kept in `sessionStorage` only.
- The UI adapts to the role (ADMIN, MECHANIC, CUSTOMER) by hiding navigation and actions, but the backend remains the authority: never rely on a hidden button for security, and always handle a 403 response.
- The order total shown in the form is a live preview; the server-computed total is the value of record and replaces the preview after every save.
- Display money exactly as the server returns it (2 decimals). Floating-point arithmetic is allowed only for the live-total preview.
- Lists use the paginated API (`page`, `size`) and show loading, empty and error states.
- Forms validate on the client for convenience and still display server validation errors from `ApiError`.

## Tests

- Vitest + React Testing Library + MSW. Test behaviour through the rendered UI (roles, labels, text), not implementation details. Each screen has tests for the success path, a server error, and its role variants.
- Do not commit `node_modules` or `dist`.
