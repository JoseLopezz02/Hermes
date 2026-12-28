import { i18n, type MessageDescriptor } from '@lingui/core'
import { msg, t } from '@lingui/core/macro'
import { useState } from 'react'
import type { PaymentDetail, PaymentEvent, TechnicalStep } from '../api/types.ts'
import { CopyButton } from '../components/CopyButton.tsx'
import { Icon, type IconName } from '../components/Icon.tsx'
import { formatDateTime, formatTime } from '../lib/dates.ts'
import { formatNumber } from '../lib/numbers.ts'
import { describeEvent, statusInfo } from '../lib/status.ts'
import { useTimeZone } from '../session/context.ts'
import styles from './Timeline.module.css'

const TRIGGERS: Record<NonNullable<PaymentEvent['trigger']>, MessageDescriptor> = {
  API: msg`API`,
  PANEL: msg`This panel`,
  ACQUIRER: msg`Acquirer`,
  SHOPPER: msg`Shopper`,
  JOB: msg`Scheduled job`,
}

const SOURCES: Record<TechnicalStep['source'], MessageDescriptor> = {
  API_REQUEST: msg`API request`,
  GATEWAY: msg`Gateway`,
  ACQUIRER: msg`Acquirer`,
}

type Entry = { at: string; event: PaymentEvent; text: string } | { at: string; step: TechnicalStep }

export function Timeline({ payment }: { payment: PaymentDetail }) {
  const timeZone = useTimeZone()
  const [insides, setInsides] = useState(false)
  const events = payment.events ?? []

  const entries: Entry[] = events.map((event, i) => ({
    at: event.createdAt,
    event,
    text: describeEvent(event.status, events[i - 1]?.status),
  }))
  if (insides) {
    entries.push(...(payment.technicalSteps ?? []).map((step) => ({ at: step.createdAt, step })))
    // The sort is stable: at the same instant, the event stays before its technical steps
    entries.sort((a, b) => Date.parse(a.at) - Date.parse(b.at))
  }

  return (
    <section aria-labelledby="timeline">
      <header className={styles.header}>
        <h2 id="timeline">{t`Timeline`}</h2>
        <label className={styles.switch}>
          {t`Show the gateway’s insides`}
          <input type="checkbox" role="switch" checked={insides} onChange={(e) => setInsides(e.target.checked)} />
        </label>
      </header>
      {insides && !payment.technicalSteps?.length && (
        <p className={styles.nothing}>{t`Hermes saved no technical steps for this payment.`}</p>
      )}
      {entries.length === 0 ? (
        <p className={styles.nothing}>{t`Hermes sent no history for this payment.`}</p>
      ) : (
        <ol className={styles.timeline}>
          {entries.map((entry) => (
            <li key={'event' in entry ? entry.event.id : entry.step.id}>
              <time dateTime={entry.at} title={formatDateTime(entry.at, timeZone)} className="number">
                {formatTime(entry.at, timeZone)}
              </time>
              {'event' in entry ? (
                <>
                  <span className={styles.marker}>
                    <Icon name={eventIcon(entry.event)} size={18} />
                  </span>
                  <div className={styles.event}>
                    <p>{entry.text}</p>
                    {entry.event.trigger && <span className={styles.chip}>{i18n._(TRIGGERS[entry.event.trigger])}</span>}
                  </div>
                </>
              ) : (
                <>
                  <span className={styles.marker} data-small />
                  <Step step={entry.step} />
                </>
              )}
            </li>
          ))}
        </ol>
      )}
    </section>
  )
}

function eventIcon({ status }: PaymentEvent): IconName {
  const { tone, holder } = statusInfo(status)
  if (holder === 'shopper') return 'person'
  if (tone === 'danger') return 'cross'
  if (tone === 'progress') return 'arrow'
  return status === 'CREATED' ? 'circle' : 'check'
}

function Step({ step }: { step: TechnicalStep }) {
  return (
    <div className={styles.step}>
      <p className={styles.source}>{i18n._(SOURCES[step.source])}</p>
      <p>
        {step.message}
        {step.httpStatus != null && <span className="number"> · {step.httpStatus}</span>}
        {step.durationMs != null && <span className="number"> · {formatNumber(step.durationMs)} ms</span>}
      </p>
      {step.idempotencyKey && (
        <p className={`${styles.key} code`}>
          Idempotency-Key {step.idempotencyKey}
          <CopyButton value={step.idempotencyKey} label={t`Copy the Idempotency-Key`} />
        </p>
      )}
    </div>
  )
}
