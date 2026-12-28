import { t } from '@lingui/core/macro'
import { Plural, Trans } from '@lingui/react/macro'
import type { ReactNode } from 'react'
import { Link } from 'react-router'
import { getApprovalRate, getAttention, getPaymentsPerHour, getToday } from '../api/dashboard.ts'
import type { AttentionItem } from '../api/types.ts'
import { ApprovalRateChart } from '../charts/ApprovalRateChart.tsx'
import { ChartCard } from '../charts/ChartCard.tsx'
import { PaymentsPerHourChart } from '../charts/PaymentsPerHourChart.tsx'
import { Icon, type IconName } from '../components/Icon.tsx'
import { Loading } from '../components/Loading.tsx'
import { PageTitle } from '../components/PageTitle.tsx'
import { RequestProblem } from '../components/RequestProblem.tsx'
import { formatAge } from '../lib/dates.ts'
import { formatMoney } from '../lib/money.ts'
import { formatList, formatPercent } from '../lib/numbers.ts'
import { useRequest } from '../lib/useRequest.ts'
import styles from './Home.module.css'

const APPROVAL_DAYS = 14

export function HomePage() {
  const perHour = useRequest('per-hour', getPaymentsPerHour)
  const approval = useRequest('approval', (signal) => getApprovalRate(APPROVAL_DAYS, signal))

  return (
    <div className="page">
      <PageTitle>{t`Home`}</PageTitle>
      <h1>{t`Home`}</h1>
      <p className="lead">{t`What needs you right now.`}</p>

      <Attention />
      <Today />

      <div className={styles.charts}>
        <ChartCard
          title={t`Payments per hour, today`}
          problem={t`The payments per hour couldn’t be loaded.`}
          request={perHour}
        >
          {(rows, asTable, message) => <PaymentsPerHourChart rows={rows} asTable={asTable} message={message} />}
        </ChartCard>
        <ChartCard
          title={t`Approval rate by acquirer, last ${APPROVAL_DAYS} days`}
          problem={t`The approval rate couldn’t be loaded.`}
          request={approval}
        >
          {(rows, asTable, message) => <ApprovalRateChart rows={rows} asTable={asTable} message={message} />}
        </ChartCard>
      </div>
    </div>
  )
}

function Attention() {
  const { data, error, loading, reload } = useRequest('attention', getAttention)

  return (
    <section className={`card ${styles.attention}`} aria-labelledby="attention">
      <header>
        <h2 id="attention">{t`Needs attention`}</h2>
        {data && data.length > 0 && <span className={`${styles.count} number`}>{data.length}</span>}
      </header>
      {error ? (
        <RequestProblem title={t`The list couldn’t be loaded.`} error={error} onRetry={reload} />
      ) : !data ? (
        <Loading>{t`Loading the list…`}</Loading>
      ) : data.length === 0 ? (
        <p className={styles.nothing}>
          <Icon name="check" />
          {t`Nothing needs you right now.`}
        </p>
      ) : (
        <ul className={loading ? 'stale' : undefined}>
          {data.map((item) => (
            <AttentionRow key={item.type} item={item} />
          ))}
        </ul>
      )}
    </section>
  )
}

type Waiting = { icon: IconName; failed?: boolean; to: string; text: (count: number) => ReactNode }

const ATTENTION: Record<AttentionItem['type'], Waiting> = {
  CAPTURE_PENDING: {
    icon: 'warning',
    to: '/payments?group=needs-you',
    text: (count) => (
      <Trans>
        <strong className="number">{count}</strong>{' '}
        <Plural
          value={count}
          one="authorized payment is waiting for you to capture it."
          other="authorized payments are waiting for you to capture them."
        />
      </Trans>
    ),
  },
  RECONCILIATION_MISMATCH: {
    icon: 'warning',
    to: '/settlements',
    text: (count) => (
      <Trans>
        <strong className="number">{count}</strong>{' '}
        <Plural
          value={count}
          one="line of the bank’s settlement file doesn’t match your payments."
          other="lines of the bank’s settlement file don’t match your payments."
        />
      </Trans>
    ),
  },
  WEBHOOK_FAILED: {
    icon: 'cross',
    failed: true,
    to: '/webhooks',
    text: (count) => (
      <Trans>
        <strong className="number">{count}</strong>{' '}
        <Plural
          value={count}
          one="webhook didn’t reach your shop after every retry."
          other="webhooks didn’t reach your shop after every retry."
        />
      </Trans>
    ),
  },
}

function AttentionRow({ item }: { item: AttentionItem }) {
  const waiting = ATTENTION[item.type]
  if (!waiting) return null
  return (
    <li>
      <span className={styles.icon} data-failed={waiting.failed}>
        <Icon name={waiting.icon} size={17} />
      </span>
      <p>{waiting.text(item.count)}</p>
      <span className={`${styles.age} number`}>
        <span className="sr-only">{t`Oldest:`} </span>
        {formatAge(item.since)}
      </span>
      <Link to={waiting.to}>
        {t`View`}
        <Icon name="open" size={15} />
      </Link>
    </li>
  )
}

function Today() {
  const { data, error } = useRequest('today', getToday)
  // The cards around it already say when the backend doesn't answer
  if (error || !data) return <p className={styles.today}>{t`Today`} · —</p>

  const { payments, approved, refused } = data
  const captured = formatList(data.captured.map(({ amount, currency }) => formatMoney(amount, currency)))
  const answered = approved + refused
  const rate = formatPercent((approved / answered) * 100)

  return (
    <p className={styles.today}>
      {t`Today`}
      <span>
        <Trans>
          <strong className="number">{payments}</strong> <Plural value={payments} one="payment" other="payments" />
        </Trans>
      </span>
      {captured && (
        <span>
          <Trans>
            <strong className="number">{captured}</strong> captured
          </Trans>
        </span>
      )}
      {answered > 0 && (
        <span>
          <Trans>
            <strong className="number">{rate}</strong> approved
          </Trans>
        </span>
      )}
    </p>
  )
}
