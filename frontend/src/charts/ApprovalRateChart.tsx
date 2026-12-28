import { t } from '@lingui/core/macro'
import type { ReactNode } from 'react'
import type { ApprovalDay, Day } from '../api/types.ts'
import { formatDay } from '../lib/dates.ts'
import { ACQUIRERS, acquirerName } from '../lib/names.ts'
import { formatPercent } from '../lib/numbers.ts'
import { Frame, Legend, type Plot } from './Frame.tsx'
import styles from './Chart.module.css'

// They say which acquirer it is, not how well it does. Each one keeps its colour when another is added:
// a new acquirer goes last in ACQUIRERS.
const COLORS = ['#2563eb', '#0d9488']

type Series = { acquirer: string; color: string; rates: (number | null)[] }

type Props = { rows: ApprovalDay[]; asTable: boolean; message?: ReactNode }

export function ApprovalRateChart({ rows, asTable, message }: Props) {
  const days = [...new Set(rows.map((row) => row.day))].sort()
  const series = byAcquirer(rows, days)

  if (asTable) return <RatesTable days={days} series={series} />

  const rates = series.flatMap((s) => s.rates).filter((rate) => rate !== null)
  const lowest = Math.min(80, ...rates.map((rate) => Math.floor(rate / 10) * 10))
  const step = (100 - lowest) / 4
  const every = Math.ceil(days.length / 7)

  return (
    <>
      <Frame
        label={t`The share of payments each acquirer approved, day by day. Use the arrow keys to read each day.`}
        positions={Math.max(1, days.length)}
        yTicks={[0, 1, 2, 3, 4].map((i) => ({ value: lowest + i * step, label: formatPercent(lowest + i * step, 0) }))}
        // Counted from the last day, so the newest one always has its label
        xLabel={(i) => (days[i] && (days.length - 1 - i) % every === 0 ? formatDay(days[i]) : null)}
        empty={message ?? (rates.length === 0 ? t`No answers from the bank in these days.` : undefined)}
        tooltip={(i) => ({
          title: formatDay(days[i]),
          rows: series.map((s) => ({ color: s.color, label: acquirerName(s.acquirer), value: percent(s.rates[i]) })),
        })}
      >
        {(plot) => (
          <>
            {plot.active !== null && (
              <line className={styles.crosshair} x1={plot.x(plot.active)} x2={plot.x(plot.active)} y1={10} y2={plot.bottom} />
            )}
            {series.map((s) => (
              <Line key={s.acquirer} series={s} plot={plot} />
            ))}
          </>
        )}
      </Frame>
      <Legend line items={series.map((s) => ({ label: acquirerName(s.acquirer), color: s.color }))} />
    </>
  )
}

function Line({ series, plot }: { series: Series; plot: Plot }) {
  const { rates, color } = series
  // A day without answers breaks the line: joining its neighbours would invent a rate
  const path = rates
    .map((rate, i) => rate !== null && `${i === 0 || rates[i - 1] === null ? 'M' : 'L'}${plot.x(i)} ${plot.y(rate)}`)
    .filter(Boolean)
    .join('')
  const last = rates.findLastIndex((rate) => rate !== null)
  const marked = plot.active ?? last

  return (
    <g>
      <path d={path} fill="none" stroke={color} strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" />
      {rates.map((rate, i) => {
        const alone = (rates[i - 1] ?? null) === null && (rates[i + 1] ?? null) === null
        if (rate === null || (i !== marked && !alone)) return null
        return <circle key={i} className={styles.dot} cx={plot.x(i)} cy={plot.y(rate)} r="4.5" fill={color} />
      })}
    </g>
  )
}

function RatesTable({ days, series }: { days: Day[]; series: Series[] }) {
  return (
    <div className={styles.table}>
      <table>
        <thead>
          <tr>
            <th scope="col">{t`Day`}</th>
            {series.map((s) => (
              <th key={s.acquirer} scope="col">
                {acquirerName(s.acquirer)}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {days.map((day, i) => (
            <tr key={day}>
              <th scope="row">{formatDay(day)}</th>
              {series.map((s) => (
                <td key={s.acquirer}>{percent(s.rates[i])}</td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

const percent = (rate: number | null) => (rate === null ? '—' : formatPercent(rate))

function byAcquirer(rows: ApprovalDay[], days: Day[]): Series[] {
  const known = Object.keys(ACQUIRERS)
  const unknown = rows.map((row) => row.acquirer).filter((acquirer) => !known.includes(acquirer))
  const acquirers = [...known, ...new Set(unknown)].filter((acquirer) => rows.some((row) => row.acquirer === acquirer))
  return acquirers.map((acquirer, i) => ({
    acquirer,
    color: COLORS[i % COLORS.length],
    rates: days.map((day) => {
      const row = rows.find((r) => r.acquirer === acquirer && r.day === day)
      const answered = row ? row.approved + row.refused : 0
      return row && answered > 0 ? (row.approved / answered) * 100 : null
    }),
  }))
}
