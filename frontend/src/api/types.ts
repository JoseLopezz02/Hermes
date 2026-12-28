// The contract between the panel and the backend: every shape the screens read or send.
// Fields marked "later" are not saved by the backend yet. They are optional, so a screen shows
// a dash until the backend sends them.

/** The same names as `PaymentOrderStatus` in the backend. */
export type PaymentStatus =
  | 'CREATED'
  | 'AUTHORIZING'
  | 'REQUIRED_ACTION'
  | 'AUTHORIZED'
  | 'CAPTURING'
  | 'CAPTURED'
  | 'VOIDING'
  | 'VOIDED'
  | 'REFUNDING'
  | 'REFUNDED'
  | 'CANCELLED'
  | 'FAILED'

/** The same names as `PaymentCurrency` in the backend. */
export type Currency = 'EUR' | 'USD' | 'GBP' | 'JPY' | 'CHF'

/** An amount in minor units: 1999 EUR is €19.99, and 1999 JPY is ¥1,999. */
export type Money = { amount: number; currency: Currency }

/** An instant in UTC, as Jackson writes `java.time.Instant`: 2026-12-11T14:05:00Z. */
export type Instant = string

/** A calendar day in the merchant's time zone: 2026-12-11. */
export type Day = string

// --- Session -------------------------------------------------------------------------------

export type Session = {
  user: { name: string; email: string; role: string }
  /** `timeZone` is an IANA name such as Europe/Madrid. Every time on the screen uses it. */
  merchant: { id: string; name: string; timeZone?: string | null }
}

export type Invitation = { email: string; merchantName: string }

// --- Home ----------------------------------------------------------------------------------

export type AttentionItem = {
  type: 'CAPTURE_PENDING' | 'RECONCILIATION_MISMATCH' | 'WEBHOOK_FAILED'
  count: number
  /** When the oldest of them started to wait. */
  since: Instant
}

export type TodaySummary = {
  payments: number
  /** How many the bank approved and refused today. The approval rate is calculated from them. */
  approved: number
  refused: number
  /** One entry per currency: amounts in different currencies are never added. */
  captured: Money[]
}

/** One row of `GROUP BY hour, status` over today's payments, in the merchant's time zone. */
export type HourlyCount = { hour: number; status: PaymentStatus; count: number }

/** One row per acquirer and day. A day with no answers can be left out. */
export type ApprovalDay = { acquirer: string; day: Day; approved: number; refused: number }

// --- Payments ------------------------------------------------------------------------------

export type Payment = Money & {
  id: string
  status: PaymentStatus
  createdAt: Instant
  card?: Card | null // later
  customer?: Customer | null // later
}

export type Card = {
  brand: string
  last4: string
  expiryMonth?: number | null
  expiryYear?: number | null
  issuingCountry?: string | null
  funding?: string | null
}

export type Customer = { email: string; country?: string | null }

export type PaymentDetail = Payment & {
  updatedAt?: Instant | null
  merchantReference?: string | null // later
  acquirer?: string | null // later
  authorizationCode?: string | null // later
  /** Oldest first, one for each status the payment reached: the rows of `payment_event`. */
  events?: PaymentEvent[]
  /** What happened inside the gateway, oldest first. */
  technicalSteps?: TechnicalStep[] // later
  refunds?: Refund[]
  webhooks?: WebhookEvent[] // later
}

export type PaymentEvent = {
  id: string
  createdAt: Instant
  status: PaymentStatus
  trigger?: 'API' | 'PANEL' | 'ACQUIRER' | 'SHOPPER' | 'JOB' | null // later
}

export type TechnicalStep = {
  id: string
  createdAt: Instant
  source: 'API_REQUEST' | 'GATEWAY' | 'ACQUIRER'
  message: string
  idempotencyKey?: string | null
  httpStatus?: number | null
  durationMs?: number | null
}

export type Refund = {
  id: string
  amount: number
  status: 'REFUNDING' | 'REFUNDED' | 'FAILED'
  createdAt: Instant
}

export type WebhookEvent = {
  id: string
  type: string
  status: 'PENDING' | 'DELIVERED' | 'FAILED'
  createdAt: Instant
}

export type PaymentFilters = {
  /** Empty means every status. */
  statuses: PaymentStatus[]
  currency?: Currency
  acquirer?: string
  /** Both days are included. */
  from?: Day
  to?: Day
  /** In minor units, and only together with `currency`. */
  minAmount?: number
  maxAmount?: number
  /** A payment id, an Idempotency-Key, the last 4 digits of a card or an email. */
  q?: string
}

/** Newest first. `nextCursor` is null on the last page. */
export type PaymentPage = { items: Payment[]; nextCursor: string | null }

/** How many payments are in each status. A status with none can be left out. */
export type StatusCounts = Partial<Record<PaymentStatus, number>>
