---
paths:
  - "frontend/**"
---

# Frontend rules

- React 19, TypeScript, Vite. Lint with `npm run lint` (oxlint). `npm run build` also runs the type check.
- The frontend stays small. Its parts: a hosted checkout page with a fake shop that uses it, a transaction viewer (a payment list and a timeline per payment), and switches that make the simulated acquirers fail, for demos.
- No charts (statistics live in Grafana) and no operations console.
- It uses the backend's public API, plus the simulator's control endpoints for the failure switches. Never add an endpoint that skips the API's checks just for the UI.
- Only the checkout page handles card fields, and it sends them straight to the vault endpoint. Never log them or keep them in state longer than needed.
- You may write most of the frontend code. The "José writes the core" rule in `collaboration.md` is about the backend.
