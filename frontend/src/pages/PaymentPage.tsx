import { i18n, type MessageDescriptor } from '@lingui/core'
import { msg, t } from '@lingui/core/macro'
import { useState, type ReactNode } from 'react'
import { Link, useParams } from 'react-router'
import { ApiError } from '../api/client.ts'
import { getPayment, type PaymentAction } from '../api/dashboard.ts'
import type { Currency, PaymentDetail, PaymentStatus, Refund, WebhookEvent } from '../api/types.ts'
import { CopyButton } from '../components/CopyButton.tsx'
import { Icon } from '../components/Icon.tsx'
import { Loading } from '../components/Loading.tsx'
import { PageTitle } from '../components/PageTitle.tsx'
import { RequestProblem } from '../components/RequestProblem.tsx'
import { Badge, StatusBadge } from '../components/StatusBadge.tsx'
import { formatDateTime } from '../lib/dates.ts'
import { formatMoney } from '../lib/money.ts'
import { acquirerName, brandName } from '../lib/names.ts'
import { actionsFor, statusInfo } from '../lib/status.ts'
import { useRequest } from '../lib/useRequest.ts'
import { useTimeZone } from '../session/context.ts'
import { ActionDialog } from './ActionDialog.tsx'
import { PaymentRoute } from './PaymentRoute.tsx'
import { Timeline } from './Timeline.tsx'
import styles from './Payment.module.css'

export function PaymentPage() {
  const id = useParams().id!
  const { data: payment, error, loading, reload } = useRequest(id, (signal) => getPayment(id, signal))

  return (
    <div className="page">
      <PageTitle>{payment ? formatMoney(payment.amount, payment.currency) : t`Payment`}</PageTitle>
      <nav className={styles.crumbs} aria-label={t`Breadcrumb`}>
        <Link to="/payments">{t`Payments`}</Link>
        <span aria-hidden="true">/</span>
        <span className="code">…{id.slice(-8)}</span>
        <CopyButton value={id} label={t`Copy the payment ID`} />
      </nav>
      {error ? (
        <div className="card">
          {error instanceof ApiError && error.status === 404 && !import.meta.env.DEV ? (
            <p className={styles.missing}>{t`This payment doesn’t exist in your shop.`}</p>
          ) : (
            <RequestProblem title={t`The payment couldn’t be loaded.`} error={error} onRetry={reload} />
          )}
        </div>
      ) : payment ? (
        <Payment payment={payment} loading={loading} onReload={reload} />
      ) : (
        <Loading>{t`Loading the payment…`}</Loading>
      )}
    </div>
  )
}

const ACTION_LABEL: Record<PaymentAction, MessageDescriptor> = {
  capture: msg`Capture`,
  void: msg`Void`,
  refund: msg`Refund`,
}

type Done = { action: PaymentAction; status: PaymentStatus; amount: number }

function Payment({ payment, loading, onReload }: { payment: PaymentDetail; loading: boolean; onReload: () => void }) {
  const timeZone = useTimeZone()
  const [action, setAction] = useState<PaymentAction | null>(null)
  const [done, setDone] = useState<Done | null>(null)
  const { card, customer, events = [] } = payment
  const created = formatDateTime(payment.createdAt, timeZone)

  return (
    <>
      <header className={styles.header}>
        <div>
          <h1 className={styles.amount}>{formatMoney(payment.amount, payment.currency)}</h1>
          <StatusBadge status={payment.status} />
          <p className={styles.meaning}>{statusInfo(payment.status).meaning}</p>
          <ul className={`${styles.facts} number`}>
            {card && <li>{`${brandName(card.brand)} •••• ${card.last4}`}</li>}
            {customer && <li>{customer.email}</li>}
            <li>{t`Created ${created}`}</li>
          </ul>
        </div>
        <div className={styles.actions}>
          <button type="button" className="button" onClick={onReload} disabled={loading}>
            <Icon name="refresh" size={16} />
            {t`Refresh`}
          </button>
          {/* The main action is last, at the edge */}
          {actionsFor(payment.status)
            .toReversed()
            .map((name) => (
              <button
                key={name}
                type="button"
                className={name === 'capture' ? 'button primary' : 'button'}
                onClick={() => setAction(name)}
              >
                {i18n._(ACTION_LABEL[name])}
              </button>
            ))}
        </div>
      </header>

      {done && (
        <p className={styles.notice} role="status">
          {whatHappened(done, payment.currency)}
        </p>
      )}

      {events.length > 0 && (
        <section className={styles.route} aria-labelledby="route">
          <h2 id="route">{t`Payment route`}</h2>
          <PaymentRoute events={events} />
        </section>
      )}

      <div className={styles.columns}>
        <Timeline payment={payment} />
        <Details payment={payment} timeZone={timeZone} />
      </div>

      {action && (
        <ActionDialog
          action={action}
          payment={payment}
          onClose={() => setAction(null)}
          onDone={(after, amount) => {
            setAction(null)
            setDone({ action, status: after.status, amount })
            onReload()
          }}
        />
      )}
    </>
  )
}

/** A refused void leaves the payment AUTHORIZED, and a refused refund leaves it CAPTURED. */
function whatHappened({ action, status, amount }: Done, currency: Currency): string {
  const money = formatMoney(amount, currency)
  if (statusInfo(status).holder === 'bank') return t`The bank hasn’t confirmed it yet. Refresh in a moment.`
  switch (action) {
    case 'capture':
      return status === 'CAPTURED' ? t`${money} captured.` : t`The bank refused the capture.`
    case 'void':
      return status === 'VOIDED'
        ? t`Payment voided.`
        : t`The bank refused to release the money. It is still holding it.`
    case 'refund':
      return status === 'REFUNDED' ? t`${money} refunded.` : t`The bank refused the refund. You can try again.`
  }
}

function Details({ payment, timeZone }: { payment: PaymentDetail; timeZone: string }) {
  const { card, customer, currency, refunds = [], webhooks = [] } = payment
  const expiry =
    card?.expiryMonth && card.expiryYear
      ? `${String(card.expiryMonth).padStart(2, '0')}/${String(card.expiryYear).slice(-2)}`
      : null

  return (
    <aside className={`card ${styles.details}`} aria-label={t`Details of the payment`}>
      <section>
        <h3>{t`Details`}</h3>
        <dl>
          <Fact name={t`Payment ID`}>
            <span className={`${styles.fullId} code`}>
              {payment.id}
              <CopyButton value={payment.id} label={t`Copy the payment ID`} />
            </span>
          </Fact>
          <Fact name={t`Merchant reference`}>{payment.merchantReference}</Fact>
          <Fact name={t`Amount`}>{formatMoney(payment.amount, currency)}</Fact>
          <Fact name={t`Status`}>{statusInfo(payment.status).label}</Fact>
          <Fact name={t`Acquirer`}>{payment.acquirer && acquirerName(payment.acquirer)}</Fact>
          <Fact name={t`Authorization code`}>{payment.authorizationCode}</Fact>
          <Fact name={t`Created`}>{formatDateTime(payment.createdAt, timeZone)}</Fact>
          <Fact name={t`Updated`}>{payment.updatedAt && formatDateTime(payment.updatedAt, timeZone)}</Fact>
        </dl>
      </section>
      <section>
        <h3>{t`Card`}</h3>
        <dl>
          <Fact name={t`Number`}>{card && `${brandName(card.brand)} •••• ${card.last4}`}</Fact>
          <Fact name={t`Expiry`}>{expiry}</Fact>
          <Fact name={t`Issuing country`}>{card?.issuingCountry}</Fact>
          <Fact name={t`Funding`}>{card?.funding && fundingName(card.funding)}</Fact>
        </dl>
      </section>
      <section>
        <h3>{t`Customer`}</h3>
        <dl>
          <Fact name={t`Email`}>{customer?.email}</Fact>
          <Fact name={t`Country`}>{customer?.country}</Fact>
        </dl>
      </section>
      <section>
        <h3>{t`Refunds`}</h3>
        {refunds.length === 0 ? (
          <p>{t`No refunds.`}</p>
        ) : (
          <ul>
            {refunds.map((refund) => (
              <RefundRow key={refund.id} refund={refund} currency={currency} timeZone={timeZone} />
            ))}
          </ul>
        )}
      </section>
      <section>
        <h3>{t`Webhooks`}</h3>
        {webhooks.length === 0 ? (
          <p>{t`No webhook events.`}</p>
        ) : (
          <ul>
            {webhooks.map((webhook) => (
              <WebhookRow key={webhook.id} webhook={webhook} timeZone={timeZone} />
            ))}
          </ul>
        )}
      </section>
    </aside>
  )
}

const FUNDING: Record<string, MessageDescriptor> = {
  CREDIT: msg`Credit`,
  DEBIT: msg`Debit`,
  PREPAID: msg`Prepaid`,
}
const fundingName = (code: string) => (FUNDING[code] ? i18n._(FUNDING[code]) : code)

function Fact({ name, children }: { name: string; children: ReactNode }) {
  return (
    <div>
      <dt>{name}</dt>
      <dd className="number">{children || '—'}</dd>
    </div>
  )
}

const REFUND_BADGE = {
  REFUNDING: { tone: 'progress', label: msg`Refunding` },
  REFUNDED: { tone: 'success', label: msg`Refunded` },
  FAILED: { tone: 'danger', label: msg`Refused` },
} as const

function RefundRow({ refund, currency, timeZone }: { refund: Refund; currency: Currency; timeZone: string }) {
  return (
    <li>
      <span className="number">
        <strong>{formatMoney(refund.amount, currency)}</strong>
        <small>{formatDateTime(refund.createdAt, timeZone)}</small>
      </span>
      <Badge tone={REFUND_BADGE[refund.status].tone} label={i18n._(REFUND_BADGE[refund.status].label)} />
    </li>
  )
}

const WEBHOOK_BADGE = {
  PENDING: { tone: 'progress', label: msg`Pending` },
  DELIVERED: { tone: 'success', label: msg`Delivered` },
  FAILED: { tone: 'danger', label: msg`Failed` },
} as const

function WebhookRow({ webhook, timeZone }: { webhook: WebhookEvent; timeZone: string }) {
  return (
    <li>
      <span className="number">
        <strong>{webhook.type}</strong>
        <small>{formatDateTime(webhook.createdAt, timeZone)}</small>
      </span>
      <Badge tone={WEBHOOK_BADGE[webhook.status].tone} label={i18n._(WEBHOOK_BADGE[webhook.status].label)} />
    </li>
  )
}
