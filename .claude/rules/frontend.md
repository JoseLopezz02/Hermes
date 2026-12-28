---
paths:
  - "frontend/**"
---

# Frontend rules

- React 19, TypeScript, Vite. Lint with `npm run lint` (oxlint). `npm run build` also checks the types and the translations.
- What it is (José, 2026-12-27): the merchant panel. Login, Home, Payments and the payment detail are built. The other pages of the menu say "Not implemented yet" until they are (`src/layout/navigation.ts`). A hosted checkout page may come later. There is no simulator and no demo shop.
- Charts are allowed (José, 2026-12-27; before, they were not). They are SVG written by hand in `src/charts`, with no chart library. No operations console: how the gateway itself performs stays in Grafana.
- No sample data in the app (José, 2026-12-27). A screen without its endpoint says that it is waiting for it.
- The panel never uses `/api/v1`, because that API needs the shop's secret key and a browser can't keep a secret. It has its own endpoints under `/api/dashboard`, with a session cookie. They must go through the same services and checks as the merchant API: never add one that skips them.
- The contract is `src/api/types.ts` and `src/api/dashboard.ts`, and `frontend/README.md` lists every endpoint. Change the three together.
- Don't show "outcome unknown" (José, 2026-12-27): a payment that waits for the bank shows its status, such as Authorizing.
- Amber means only "this needs the merchant". Gold appears only in the logo.
- The visual base: navy menu, `#2563eb` for what can be pressed, Inter (served by us, never by Google) and José's sizes: 34, 24, 20, 16, 14, 12 and 10 px. All of it is in `src/styles/tokens.css`.
- The panel is in English and Spanish (José, 2026-12-27). Every text a person sees or a screen reader reads goes through a Lingui macro: see "Translations" below.
- Only the checkout page handles card fields, and it sends them straight to the vault endpoint. Never log them or keep them in state longer than needed.
- You may write most of the frontend code. The "José writes the core" rule in `collaboration.md` is about the backend.

## Translations

Lingui 6.13.0 (added 2026-12-28), the same tool as LiftSync. The profiles of the languages are in `LOCALES`, in `src/i18n/i18n.ts`: the name, the region for `Intl` (`en-GB`, `es-ES`) and the decimal separator.

- **When a text changes:** `make extract`, fill in the empty `msgstr` in `src/locales/es/messages.po`, `make compile`. `make extract CLEAN=true` also removes the texts that no code uses. The compiled `messages.ts` files are generated, and they are committed.
- **A missing translation fails** `make compile` and `npm run build`. `npm run build` extracts first, so it also finds a text that nobody extracted. The dev server doesn't check: it shows the English text.
- **Which macro:** `` t`…` `` inside a component or a function; `` msg`…` `` for a constant of a module, read later with `i18n._(…)`; `<Trans>` when the sentence has tags inside; `plural()` in a string, and `<Plural>` inside `<Trans>` (`plural()` there cuts the sentence in two).
- **Whole sentences only.** Never build one from pieces: the verb and the order change with the language. Give each value a name first (`` t`Created ${created}` ``), because an expression reaches the translator as `{0}`.
- **State keeps data, not text.** A text saved in state stays in the old language after a change. Keep the error or the values, and write the sentence at render.
- **Amounts, dates, numbers and percentages** go through `src/lib` (`money.ts`, `dates.ts`, `numbers.ts`), which read the language. Those files and `i18n.ts` have no macros, because Node's test runner loads them.
- **The Spanish is formal (usted)** and uses the words of the backend's `messages_es.properties`: petición, importe, comercio, capturar, anular, reembolsar.
- **The language:** the one chosen before (`hermes.locale` in `localStorage`), or else the browser's, or else English. Each request sends it in `Accept-Language`.
- **Another language:** add it to `locales` in `lingui.config.ts`, run `make extract`, translate its `.po`, run `make compile`, then add its catalog and profile in `src/i18n/i18n.ts`.

## Versions and setup

Checked 2026-12-11 in `frontend/node_modules`. Refresh with `node -p "require('./node_modules/<package>/package.json').version"`.

- React 19.3.1 and react-dom 19.3.1; Vite 8.4.2 with `@vitejs/plugin-react` 6.3.1; TypeScript 7.0.2 (`~7.0.2`); oxlint 1.97.0. Local Node 24.3.0, npm 11.4.2; the compose image is `node:24-alpine`.
- Added 2026-12-27 with José's OK: react-router 8.5.5 (declarative mode) and @fontsource-variable/inter 6.0.1. No state, data-fetching, UI or test library: ask before adding one (`collaboration.md`).
- Added 2026-12-28 for the translations: `@lingui/core`, `@lingui/react`, `@lingui/cli` and `@lingui/vite-plugin` 6.13.0. The plugin runs with `macroTransform: true`, so there is no Babel.
- `npm test` runs `src/**/*.test.ts` with Node's own test runner, so those files import with the `.ts` extension and belong to `tsconfig.node.json`.
- `BrowserRouter` has `useTransitions={false}`: with transitions, a filter's checkbox goes back for a moment after a click (seen 2026-12-27).
- Vite 8 allows one dev server per project: a second `npm run dev` fails with `vite:command-lock`.
- TypeScript 7 is strict by default (tested: an implicit `any` fails without `"strict"` in the config). Project references: `tsconfig.app.json` (`src/`, bundler resolution, `verbatimModuleSyntax`, `erasableSyntaxOnly`, no unused locals or parameters, `noEmit`) and `tsconfig.node.json` (`vite.config.ts`). `erasableSyntaxOnly` forbids `enum` and constructor parameter properties (tested): use union types and plain fields.
- `verbatimModuleSyntax`: import types with `import type`.
- oxlint (`.oxlintrc.json`): plugins `react`, `typescript`, `oxc`; `react/rules-of-hooks` is an error, `react/only-export-components` a warning.
- `vite.config.ts` forwards `/api/` (with the last slash: `/api-keys` is a page) to `BACKEND_URL` (set by compose) or `http://localhost:8080`, so the app calls relative `/api/...` URLs and needs no CORS in development.
