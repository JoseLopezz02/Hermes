---
paths:
  - "frontend/**"
---

# Frontend rules

- React 19, TypeScript, Vite. Lint with `npm run lint` (oxlint). `npm run build` also runs the type check.
- The frontend stays small. Its parts: a hosted checkout page with a fake shop that uses it, a transaction viewer (a payment list and a timeline per payment), and switches that make the simulated acquirers fail, for demos (nothing is behind these since the simulated bank was removed on 2026-12-16; decide them again before building the frontend).
- No charts (statistics live in Grafana) and no operations console.
- It uses the backend's public API, plus the simulator's control endpoints for the failure switches. Never add an endpoint that skips the API's checks just for the UI.
- Only the checkout page handles card fields, and it sends them straight to the vault endpoint. Never log them or keep them in state longer than needed.
- You may write most of the frontend code. The "José writes the core" rule in `collaboration.md` is about the backend.

## Versions and setup

Checked 2026-12-11 in `frontend/node_modules`. Refresh with `node -p "require('./node_modules/<package>/package.json').version"`.

- React 19.3.1 and react-dom 19.3.1; Vite 8.4.2 with `@vitejs/plugin-react` 6.3.1; TypeScript 7.0.2 (`~7.0.2`); oxlint 1.97.0. Local Node 24.3.0, npm 11.4.2; the compose image is `node:24-alpine`.
- No router, state, data-fetching, UI or test library yet: only React and React DOM. Ask before adding one (`collaboration.md`).
- `src/` still holds the Vite starter page (`App.tsx` with a counter).
- TypeScript 7 is strict by default (tested: an implicit `any` fails without `"strict"` in the config). Project references: `tsconfig.app.json` (`src/`, bundler resolution, `verbatimModuleSyntax`, `erasableSyntaxOnly`, no unused locals or parameters, `noEmit`) and `tsconfig.node.json` (`vite.config.ts`). `erasableSyntaxOnly` forbids `enum` and constructor parameter properties (tested): use union types and plain fields.
- `verbatimModuleSyntax`: import types with `import type`.
- oxlint (`.oxlintrc.json`): plugins `react`, `typescript`, `oxc`; `react/rules-of-hooks` is an error, `react/only-export-components` a warning.
- `vite.config.ts` forwards `/api` to `BACKEND_URL` (set by compose) or `http://localhost:8080`, so the app calls relative `/api/...` URLs and needs no CORS in development.
