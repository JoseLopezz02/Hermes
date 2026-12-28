import { i18n } from '@lingui/core'
import { msg, plural, t } from '@lingui/core/macro'
import { useState } from 'react'
import { useSearchParams } from 'react-router'
import fieldStyles from '../components/Field.module.css'
import { Icon } from '../components/Icon.tsx'
import { Popover } from '../components/Popover.tsx'
import { addDays, dayOf, formatDay } from '../lib/dates.ts'
import { hasFilters, type UrlFilters } from '../lib/filters.ts'
import { amountExample, CURRENCIES, formatMoney, parseMoney, toTyped } from '../lib/money.ts'
import { ACQUIRERS, acquirerName } from '../lib/names.ts'
import { statusesOf, statusInfo, STATUSES } from '../lib/status.ts'
import { useTimeZone } from '../session/context.ts'
import styles from './FilterBar.module.css'

type Change = Partial<Record<'status' | 'currency' | 'acquirer' | 'from' | 'to' | 'minAmount' | 'maxAmount' | 'q', string | string[]>>
type FilterProps = { filters: UrlFilters; change: (change: Change) => void }

export function FilterBar({ filters }: { filters: UrlFilters }) {
  const [, setParams] = useSearchParams()

  /** An empty value removes the filter. */
  const change = (next: Change) =>
    setParams((params) => {
      for (const [name, value] of Object.entries(next)) {
        params.delete(name)
        for (const one of [value].flat()) if (one) params.append(name, one)
      }
      return params
    })

  const clear = () =>
    change({ status: '', currency: '', acquirer: '', from: '', to: '', minAmount: '', maxAmount: '', q: '' })

  return (
    <div className={styles.bar}>
      <StatusFilter filters={filters} change={change} />
      <DateFilter filters={filters} change={change} />
      <CurrencyFilter filters={filters} change={change} />
      <AcquirerFilter filters={filters} change={change} />
      <AmountFilter filters={filters} change={change} />
      {filters.q && (
        <button type="button" className={styles.search} onClick={() => change({ q: '' })}>
          <span className="sr-only">{t`Remove the search`} </span>“{filters.q}”
          <Icon name="cross" size={14} />
        </button>
      )}
      {hasFilters(filters) && (
        <button type="button" className={`link-button ${styles.clear}`} onClick={clear}>
          {t`Clear filters`}
        </button>
      )}
    </div>
  )
}

function Trigger({ name, value }: { name: string; value?: string }) {
  return (
    <>
      {value ? (
        <span className={styles.value}>
          <span className="sr-only">{name}: </span>
          {value}
        </span>
      ) : (
        name
      )}
      <Icon name="chevron" size={15} />
    </>
  )
}

const triggerClass = (active: boolean) => `button ${styles.trigger} ${active ? styles.active : ''}`

function StatusFilter({ filters, change }: FilterProps) {
  const { group, picked } = filters
  const count = picked.length
  const value = count === 1 ? statusInfo(picked[0]).label : plural(count, { one: '# status', other: '# statuses' })

  return (
    <Popover
      triggerClass={triggerClass(picked.length > 0)}
      trigger={<Trigger name={t`Status`} value={picked.length > 0 ? value : undefined} />}
    >
      {() => (
        <fieldset className={styles.choices}>
          <legend className="sr-only">{t`Status`}</legend>
          {(group ? statusesOf(group) : STATUSES).map((status) => (
            <label key={status}>
              <input
                type="checkbox"
                checked={picked.includes(status)}
                onChange={(event) =>
                  change({ status: event.target.checked ? [...picked, status] : picked.filter((s) => s !== status) })
                }
              />
              {statusInfo(status).label}
            </label>
          ))}
        </fieldset>
      )}
    </Popover>
  )
}

const DATE_PRESETS = [
  { label: msg`Today`, days: 1 },
  { label: msg`Last 7 days`, days: 7 },
  { label: msg`Last 30 days`, days: 30 },
]

function DateFilter({ filters, change }: FilterProps) {
  const timeZone = useTimeZone()
  const [today] = useState(() => dayOf(new Date(), timeZone))
  const { from, to } = filters
  const preset = DATE_PRESETS.find((p) => from === addDays(today, 1 - p.days) && to === today)

  return (
    <Popover
      triggerClass={triggerClass(Boolean(from || to))}
      trigger={<Trigger name={t`Date`} value={preset ? i18n._(preset.label) : dayRange(from, to)} />}
    >
      {(close) => (
        <>
          <div className={styles.choices}>
            {DATE_PRESETS.map((p) => (
              <button
                key={p.days}
                type="button"
                aria-pressed={p === preset}
                onClick={() => {
                  // The page may have been open since yesterday
                  const lastDay = dayOf(new Date(), timeZone)
                  change({ from: addDays(lastDay, 1 - p.days), to: lastDay })
                  close()
                }}
              >
                {i18n._(p.label)}
                {p === preset && <Icon name="check" size={16} />}
              </button>
            ))}
          </div>
          <div className={`${styles.custom} ${styles.pair}`}>
            <label>
              {t`From`}
              <input type="date" value={from ?? ''} max={to ?? today} onChange={(e) => change({ from: e.target.value })} />
            </label>
            <label>
              {t`To`}
              <input type="date" value={to ?? ''} min={from} max={today} onChange={(e) => change({ to: e.target.value })} />
            </label>
          </div>
        </>
      )}
    </Popover>
  )
}

function dayRange(from?: string, to?: string): string | undefined {
  const first = from && formatDay(from)
  const last = to && formatDay(to)
  if (first && last) return `${first} – ${last}`
  if (first) return t`From ${first}`
  return last && t`Until ${last}`
}

function CurrencyFilter({ filters, change }: FilterProps) {
  return (
    <Popover
      triggerClass={triggerClass(filters.currency !== undefined)}
      trigger={<Trigger name={t`Currency`} value={filters.currency} />}
    >
      {(close) => (
        <OneOf
          options={CURRENCIES.map((code) => ({ value: code, label: code }))}
          selected={filters.currency}
          // The limits were in the minor units of the old currency
          onPick={(currency) => {
            change({ currency, minAmount: '', maxAmount: '' })
            close()
          }}
        />
      )}
    </Popover>
  )
}

function AcquirerFilter({ filters, change }: FilterProps) {
  return (
    <Popover
      triggerClass={triggerClass(filters.acquirer !== undefined)}
      trigger={<Trigger name={t`Acquirer`} value={filters.acquirer && acquirerName(filters.acquirer)} />}
    >
      {(close) => (
        <OneOf
          options={Object.entries(ACQUIRERS).map(([value, label]) => ({ value, label }))}
          selected={filters.acquirer}
          onPick={(acquirer) => {
            change({ acquirer })
            close()
          }}
        />
      )}
    </Popover>
  )
}

/** Pressing the selected option again removes the filter. */
function OneOf(props: { options: { value: string; label: string }[]; selected?: string; onPick: (value: string) => void }) {
  const { options, selected, onPick } = props
  return (
    <div className={styles.choices}>
      {options.map(({ value, label }) => (
        <button key={value} type="button" aria-pressed={value === selected} onClick={() => onPick(value === selected ? '' : value)}>
          {label}
          {value === selected && <Icon name="check" size={16} />}
        </button>
      ))}
    </div>
  )
}

function amountRange(lowest?: string, highest?: string): string | undefined {
  if (lowest && highest) return `${lowest} – ${highest}`
  if (lowest) return t`From ${lowest}`
  return highest && t`Up to ${highest}`
}

function AmountFilter({ filters, change }: FilterProps) {
  const { currency, minAmount: min, maxAmount: max } = filters
  const money = (amount?: number) => (currency && amount !== undefined ? formatMoney(amount, currency) : undefined)
  const [lowest, highest] = [money(min), money(max)]
  const active = Boolean(lowest || highest)

  return (
    <Popover triggerClass={triggerClass(active)} trigger={<Trigger name={t`Amount`} value={amountRange(lowest, highest)} />}>
      {(close) =>
        currency ? (
          <AmountForm filters={filters} currency={currency} change={change} close={close} />
        ) : (
          <p className={styles.note}>{t`Choose a currency first, so that an amount means something.`}</p>
        )
      }
    </Popover>
  )
}

function AmountForm({ filters, currency, change, close }: FilterProps & { currency: NonNullable<UrlFilters['currency']>; close: () => void }) {
  const shown = (amount?: number) => (amount === undefined ? '' : toTyped(amount, currency))
  const [min, setMin] = useState(shown(filters.minAmount))
  const [max, setMax] = useState(shown(filters.maxAmount))
  const [problem, setProblem] = useState('')
  const example = amountExample(currency)

  const apply = () => {
    const minAmount = min.trim() ? parseMoney(min, currency) : undefined
    const maxAmount = max.trim() ? parseMoney(max, currency) : undefined
    if (minAmount === null || maxAmount === null) return setProblem(t`Write an amount like ${example}.`)
    if (minAmount !== undefined && maxAmount !== undefined && minAmount > maxAmount) {
      return setProblem(t`The first amount is higher than the second.`)
    }
    change({ minAmount: minAmount?.toString() ?? '', maxAmount: maxAmount?.toString() ?? '' })
    close()
  }

  return (
    <form className={styles.custom} action={apply}>
      <div className={styles.pair}>
        <label>
          {t`From (${currency})`}
          <input inputMode="decimal" value={min} onChange={(e) => setMin(e.target.value)} autoFocus />
        </label>
        <label>
          {t`To (${currency})`}
          <input inputMode="decimal" value={max} onChange={(e) => setMax(e.target.value)} />
        </label>
      </div>
      {problem && (
        <p className={fieldStyles.error} role="alert">
          {problem}
        </p>
      )}
      <button type="submit" className="button primary">
        {t`Apply`}
      </button>
    </form>
  )
}
