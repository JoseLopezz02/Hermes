# Hermes: the merchant panel

What a shop sees of its payments: Home, the payments list, each payment with its route and history, and the
buttons to capture, void and refund. In English and Spanish. React 19, TypeScript and Vite, with plain CSS modules.

| Command | What it does |
|---|---|
| `npm run dev` | Starts it on http://localhost:5173. `/api` goes to the backend on port 8080 |
| `npm run build` | Checks the types and the translations, and builds for production |
| `npm test` | The tests of the money, date and translation rules (Node's own test runner) |
| `npm run lint` | oxlint |
| `make extract`, `make compile` | The translations, from the root of the project |

## Translations

The texts are in the code, in English. [Lingui](https://lingui.dev) copies them to one catalog per language, in
`src/locales`. After changing a text:

1. `make extract` copies the new texts to the catalogs. `make extract CLEAN=true` also removes the unused ones.
2. Fill in the empty `msgstr` lines in `src/locales/es/messages.po`.
3. `make compile` writes the files that the panel loads. It fails if a translation is missing, and so does
   `npm run build`.

`make translations` runs 1 and 3 together. The panel starts in the language of the browser, and the switch is at
the bottom of the menu and on the login page. Every request sends the language in `Accept-Language`. What the
backend sends, such as names and technical steps, is shown as it arrives.

## The backend doesn't serve it yet

None of the endpoints below exist. Each screen asks for its data, and in development it shows which endpoint
it is waiting for. Nothing on the screen is invented.

In `npm run dev` the panel opens without signing in while `GET /api/dashboard/session` doesn't exist. As soon
as that endpoint answers 401, the login is required. The production build always requires it.

## The endpoints

The panel can't use `/api/v1`: that API needs the shop's secret key, which must never reach a browser. These
endpoints are for a session cookie, and they need their own filter chain. The exact shapes are in
[`src/api/types.ts`](src/api/types.ts), and the calls in [`src/api/dashboard.ts`](src/api/dashboard.ts). To
change a path or a field, change it there.

All the paths start with `/api/dashboard`.

| Request | Answer |
|---|---|
| `GET /session` | `Session`, or 401 when nobody is signed in |
| `POST /login` `{email, password}` | `Session`. 401 when either is wrong, 429 with `Retry-After` after too many attempts |
| `POST /logout` | 204 |
| `POST /invitation` `{token}` | `Invitation`: who the link is for. 404 or 410 when it doesn't work any more |
| `POST /password` `{token, password}` | 204. 404 or 410 as above |
| `GET /attention` | `AttentionItem[]`, only the types that have something waiting |
| `GET /today` | `TodaySummary` |
| `GET /charts/payments-per-hour` | `HourlyCount[]`, for today |
| `GET /charts/approval-rate?days=14` | `ApprovalDay[]` |
| `GET /payments` | `PaymentPage`, newest first |
| `GET /payments/status-counts` | `StatusCounts`, for the numbers on the tabs |
| `GET /payments/{id}` | `PaymentDetail`, or 404, also for another shop's payment |
| `POST /payments/{id}/capture`, `/void` | `PaymentDetail` after the bank's answer |
| `POST /payments/{id}/refund` `{amount}` | The same |

- **The list** takes `status` (repeated), `currency`, `acquirer`, `from`, `to`, `minAmount`, `maxAmount`, `q` and
  `cursor`, all optional. `from` and `to` are days in the merchant's time zone, both included. The amounts are in
  minor units.
- **Capture, void and refund** send an `Idempotency-Key`. When no answer arrives, pressing the button again sends
  the same key.
- **CSRF:** every `POST` sends the `XSRF-TOKEN` cookie back in the `X-XSRF-TOKEN` header, the names that Spring
  Security uses with `csrf(csrf -> csrf.spa())`. `GET /session` has to set the cookie, also when it answers 401.
- **The link of the email** is `/choose-password#<token>`. A browser never sends what follows the `#`, so the token
  stays out of the server's logs.
- **A password** has at least 15 characters (NIST SP 800-63B-4, when it is the only factor) and at most 72 bytes
  (Spring Security's BCrypt refuses more). The backend has to check both too.

## Where things are

| Folder | Content |
|---|---|
| `src/api` | The contract, and the only code that calls the backend |
| `src/i18n`, `src/locales` | The languages, and their texts |
| `src/lib` | Money, dates, numbers, the 12 statuses and the filters |
| `src/session` | Who is signed in |
| `src/layout` | The menu and the top bar. `navigation.ts` lists the pages that aren't built |
| `src/pages`, `src/charts`, `src/components` | The screens and their parts |
| `src/styles/tokens.css` | Colours and text sizes |
