import { t } from '@lingui/core/macro'
import { Link } from 'react-router'
import type { Payment } from '../api/types.ts'
import { CopyButton } from '../components/CopyButton.tsx'
import { StatusBadge } from '../components/StatusBadge.tsx'
import { formatDateTime, formatShortDateTime } from '../lib/dates.ts'
import { formatMoney } from '../lib/money.ts'
import { brandName } from '../lib/names.ts'
import { useTimeZone } from '../session/context.ts'
import styles from './Payments.module.css'

export function PaymentsTable({ payments }: { payments: Payment[] }) {
  const timeZone = useTimeZone()

  return (
    <table className={styles.table}>
      <caption className="sr-only">{t`Payments, newest first`}</caption>
      <thead>
        <tr>
          <th scope="col" className={styles.amount}>
            {t`Amount`}
          </th>
          <th scope="col" className={styles.status}>
            {t`Status`}
          </th>
          <th scope="col" className={styles.created}>
            {t`Created`}
          </th>
          <th scope="col" className={`${styles.card} ${styles.wide}`}>
            {t`Card`}
          </th>
          <th scope="col" className={styles.wide}>
            {t`Customer`}
          </th>
          <th scope="col" className={styles.id}>
            {t`Payment ID`}
          </th>
        </tr>
      </thead>
      <tbody>
        {payments.map((payment) => (
          <tr key={payment.id}>
            <td className={`${styles.amount} number`}>
              {/* This link covers the whole row */}
              <Link to={`/payments/${payment.id}`}>{formatMoney(payment.amount, payment.currency)}</Link>
            </td>
            <td>
              <StatusBadge status={payment.status} />
            </td>
            <td className="number" title={formatDateTime(payment.createdAt, timeZone)}>
              {formatShortDateTime(payment.createdAt, timeZone)}
            </td>
            <td className={`${styles.wide} number`}>
              {payment.card ? `${brandName(payment.card.brand)} •••• ${payment.card.last4}` : '—'}
            </td>
            <td className={`${styles.wide} ${styles.customer}`} title={payment.customer?.email}>
              {payment.customer?.email ?? '—'}
            </td>
            <td className={`${styles.id} code`}>
              <span>
                {/* The start of the id is a timestamp, almost the same in payments made close together */}
                …{payment.id.slice(-8)}
                <CopyButton value={payment.id} label={t`Copy the payment ID`} />
              </span>
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}
