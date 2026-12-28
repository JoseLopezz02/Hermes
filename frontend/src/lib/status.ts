import { i18n, type MessageDescriptor } from '@lingui/core'
import { msg, t } from '@lingui/core/macro'
import type { PaymentAction } from '../api/dashboard.ts'
import type { PaymentStatus, StatusCounts } from '../api/types.ts'

export type Tone = 'neutral' | 'progress' | 'attention' | 'success' | 'danger'

/** The tabs of the payments list and the colours of the hourly chart. */
export type Group = 'succeeded' | 'in-progress' | 'needs-you' | 'failed' | 'ended'

/** Who has the payment now. The route draws one lane for each. */
export type Holder = 'shopper' | 'hermes' | 'bank'

type Situation = { tone: Tone; group: Group; holder: Holder }
type StatusInfo = Situation & { label: string; meaning: string }

const STATUS: Record<PaymentStatus, Situation & { label: MessageDescriptor; meaning: MessageDescriptor }> = {
  CREATED: {
    label: msg`Created`,
    tone: 'neutral',
    group: 'in-progress',
    holder: 'hermes',
    meaning: msg`The shop created the payment. No card has been used yet.`,
  },
  AUTHORIZING: {
    label: msg`Authorizing`,
    tone: 'progress',
    group: 'in-progress',
    holder: 'bank',
    meaning: msg`Asking the shopper’s bank to approve the payment.`,
  },
  REQUIRED_ACTION: {
    label: msg`Waiting for shopper`,
    tone: 'progress',
    group: 'in-progress',
    holder: 'shopper',
    meaning: msg`The shopper has to confirm the payment with their bank (3D Secure).`,
  },
  AUTHORIZED: {
    label: msg`Authorized`,
    tone: 'attention',
    group: 'needs-you',
    holder: 'hermes',
    meaning: msg`The bank is holding the money. Capture it to get paid, or void it to release it.`,
  },
  CAPTURING: {
    label: msg`Capturing`,
    tone: 'progress',
    group: 'in-progress',
    holder: 'bank',
    meaning: msg`Asking the bank to take the money.`,
  },
  CAPTURED: {
    label: msg`Captured`,
    tone: 'success',
    group: 'succeeded',
    holder: 'hermes',
    meaning: msg`The bank took the money from the shopper’s card.`,
  },
  VOIDING: {
    label: msg`Voiding`,
    tone: 'progress',
    group: 'in-progress',
    holder: 'bank',
    meaning: msg`Asking the bank to release the money.`,
  },
  VOIDED: {
    label: msg`Voided`,
    tone: 'neutral',
    group: 'ended',
    holder: 'hermes',
    meaning: msg`The bank released the money. The shopper wasn’t charged.`,
  },
  REFUNDING: {
    label: msg`Refunding`,
    tone: 'progress',
    group: 'in-progress',
    holder: 'bank',
    meaning: msg`Asking the bank to give the money back.`,
  },
  REFUNDED: {
    label: msg`Refunded`,
    tone: 'neutral',
    group: 'ended',
    holder: 'hermes',
    meaning: msg`The bank gave the money back to the shopper.`,
  },
  CANCELLED: {
    label: msg`Cancelled`,
    tone: 'neutral',
    group: 'ended',
    holder: 'hermes',
    meaning: msg`The payment was cancelled before the shopper was charged.`,
  },
  FAILED: {
    label: msg`Failed`,
    tone: 'danger',
    group: 'failed',
    holder: 'hermes',
    meaning: msg`The payment didn’t go through.`,
  },
}

export const STATUSES = Object.keys(STATUS) as PaymentStatus[]

/** A status that the backend adds later must not break the screen before the panel knows it. */
export function statusInfo(status: PaymentStatus): StatusInfo {
  const known = STATUS[status]
  if (!known) return { label: status, tone: 'neutral', group: 'in-progress', holder: 'hermes', meaning: '' }
  return { ...known, label: i18n._(known.label), meaning: i18n._(known.meaning) }
}

const GROUP_LABEL: Record<Group, MessageDescriptor> = {
  'needs-you': msg`Needs you`,
  'in-progress': msg`In progress`,
  succeeded: msg`Succeeded`,
  failed: msg`Didn’t go through`,
  ended: msg`Ended`,
}

export const GROUPS = Object.keys(GROUP_LABEL) as Group[]
export const groupLabel = (group: Group) => i18n._(GROUP_LABEL[group])

export const statusesOf = (group: Group) => STATUSES.filter((status) => STATUS[status].group === group)

export function countOf(counts: StatusCounts, statuses: PaymentStatus[]): number {
  return statuses.reduce((total, status) => total + (counts[status] ?? 0), 0)
}

/** The moves the backend accepts from each status. The backend decides; this only hides the useless buttons. */
export function actionsFor(status: PaymentStatus): PaymentAction[] {
  if (status === 'AUTHORIZED') return ['capture', 'void']
  if (status === 'CAPTURED') return ['refund']
  return []
}

/**
 * What happened when a payment reached `status`. The status before it matters: AUTHORIZED after VOIDING
 * means that the bank refused to void it.
 */
export function describeEvent(status: PaymentStatus, previous?: PaymentStatus): string {
  switch (status) {
    case 'CREATED':
      return t`The shop created the payment`
    case 'AUTHORIZING':
      return previous === 'REQUIRED_ACTION'
        ? t`The shopper came back, and the bank was asked again`
        : t`Asked the shopper’s bank to approve the payment`
    case 'REQUIRED_ACTION':
      return t`The bank wants the shopper to confirm (3D Secure)`
    case 'AUTHORIZED':
      return previous === 'VOIDING' ? t`The bank refused to release the money` : t`The bank approved and holds the money`
    case 'CAPTURING':
      return t`Asked the bank to take the money`
    case 'CAPTURED':
      return previous === 'REFUNDING' ? t`The bank refused the refund` : t`The bank took the money`
    case 'VOIDING':
      return t`Asked the bank to release the money`
    case 'VOIDED':
      return t`The bank released the money`
    case 'REFUNDING':
      return t`Asked the bank to give the money back`
    case 'REFUNDED':
      return t`The bank gave the money back`
    case 'CANCELLED':
      return t`The payment was cancelled`
    case 'FAILED':
      if (previous === 'REQUIRED_ACTION') return t`The shopper didn’t confirm in time`
      if (previous === 'CAPTURING') return t`The bank refused the capture`
      return t`The bank refused the payment`
    default:
      return status
  }
}
