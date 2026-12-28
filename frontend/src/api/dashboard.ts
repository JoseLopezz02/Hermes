import { get, post } from './client.ts'
import type {
  ApprovalDay,
  AttentionItem,
  HourlyCount,
  Invitation,
  PaymentDetail,
  PaymentFilters,
  PaymentPage,
  Session,
  StatusCounts,
  TodaySummary,
} from './types.ts'

// One function for each endpoint the panel needs. The list is also in frontend/README.md.

// --- Session -------------------------------------------------------------------------------

export const getSession = (signal?: AbortSignal) => get<Session>('/session', signal)

export const login = (email: string, password: string) =>
  post<Session>('/login', { body: { email, password }, signingIn: true })

export const logout = () => post('/logout')

/** Who the link is for. The token goes in the body, because URLs end up in server logs. */
export const checkInvitation = (token: string, signal?: AbortSignal) =>
  post<Invitation>('/invitation', { body: { token }, signal, signingIn: true })

export const choosePassword = (token: string, password: string) =>
  post('/password', { body: { token, password }, signingIn: true })

// --- Home ----------------------------------------------------------------------------------

export const getAttention = (signal?: AbortSignal) => get<AttentionItem[]>('/attention', signal)

export const getToday = (signal?: AbortSignal) => get<TodaySummary>('/today', signal)

export const getPaymentsPerHour = (signal?: AbortSignal) =>
  get<HourlyCount[]>('/charts/payments-per-hour', signal)

export const getApprovalRate = (days: number, signal?: AbortSignal) =>
  get<ApprovalDay[]>(`/charts/approval-rate?days=${days}`, signal)

// --- Payments ------------------------------------------------------------------------------

export function paymentQuery(filters: PaymentFilters): string {
  const query = new URLSearchParams()
  for (const status of filters.statuses) query.append('status', status)
  for (const name of ['currency', 'acquirer', 'from', 'to', 'minAmount', 'maxAmount', 'q'] as const) {
    const value = filters[name]
    if (value !== undefined) query.set(name, String(value))
  }
  return query.toString()
}

export function listPayments(query: string, cursor: string | null, signal?: AbortSignal) {
  const params = new URLSearchParams(query)
  if (cursor) params.set('cursor', cursor)
  const search = params.toString()
  return get<PaymentPage>(search ? `/payments?${search}` : '/payments', signal)
}

export const getStatusCounts = (signal?: AbortSignal) => get<StatusCounts>('/payments/status-counts', signal)

export const getPayment = (id: string, signal?: AbortSignal) =>
  get<PaymentDetail>(`/payments/${encodeURIComponent(id)}`, signal)

export type PaymentAction = 'capture' | 'void' | 'refund'

/** Each one answers with the payment as it is afterwards. Only a refund has a body. */
export const runAction = (action: PaymentAction, id: string, idempotencyKey: string, amount?: number) =>
  post<PaymentDetail>(`/payments/${encodeURIComponent(id)}/${action}`, {
    idempotencyKey,
    asksTheBank: true,
    body: action === 'refund' ? { amount } : undefined,
  })
