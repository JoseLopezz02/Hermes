import { t } from '@lingui/core/macro'
import type { ReactNode } from 'react'
import type { HourlyCount } from '../api/types.ts'
import { formatNumber } from '../lib/numbers.ts'
import { groupLabel, statusInfo, type Group } from '../lib/status.ts'
import { Frame, Legend, type Plot } from './Frame.tsx'
import styles from './Chart.module.css'

// From the bottom of a bar to its top. The four colours were checked for colour blindness as a set, and
// grey is for the payments that are over.
const SERIES: { id: Group; color: string }[] = [
  { id: 'succeeded', color: 'var(--green)' },
  { id: 'in-progress', color: 'var(--blue)' },
  { id: 'needs-you', color: 'var(--amber)' },
  { id: 'failed', color: 'var(--red)' },
  { id: 'ended', color: 'var(--neutral)' },
]

type Hour = { total: number; parts: Record<Group, number> }

type Props = { rows: HourlyCount[]; asTable: boolean; message?: ReactNode }

export function PaymentsPerHourChart({ rows, asTable, message }: Props) {
  const hours = byHour(rows)
  const highest = Math.max(...hours.map((hour) => hour.total))

  if (asTable) return <HoursTable hours={hours} />

  return (
    <>
      <Frame
        label={t`Payments created in each hour of today, by how they are now. Use the arrow keys to read each hour.`}
        positions={24}
        yTicks={countTicks(highest)}
        xLabel={(i) => (i % 3 === 0 ? clock(i) : null)}
        empty={message ?? (highest === 0 ? t`No payments today yet.` : undefined)}
        tooltip={(i) => ({
          title: hourRange(clock(i), clock(i + 1)),
          rows:
            hours[i].total === 0
              ? [{ color: 'transparent', label: t`payments`, value: '0' }]
              : SERIES.filter(({ id }) => hours[i].parts[id] > 0)
                  .map(({ id, color }) => ({ color, label: groupLabel(id), value: String(hours[i].parts[id]) }))
                  .reverse(),
        })}
      >
        {(plot) => hours.map((hour, i) => <Bar key={i} hour={hour} i={i} plot={plot} />)}
      </Frame>
      <Legend items={SERIES.map(({ id, color }) => ({ label: groupLabel(id), color }))} />
    </>
  )
}

function Bar({ hour, i, plot }: { hour: Hour; i: number; plot: Plot }) {
  const width = Math.min(24, plot.band * 0.66)
  const left = plot.x(i) - width / 2
  const parts = SERIES.filter(({ id }) => hour.parts[id] > 0)
  const starts = parts.map((_, n) => parts.slice(0, n).reduce((sum, { id }) => sum + hour.parts[id], 0))

  return (
    <g opacity={plot.active === null || plot.active === i ? 1 : 0.45}>
      {parts.map(({ id, color }, n) => {
        const isTop = n === parts.length - 1
        const top = plot.y(starts[n] + hour.parts[id])
        // 2 px of the card show between two parts
        const height = Math.max(1, plot.y(starts[n]) - top - (n === 0 ? 0 : 2))
        return <path key={id} style={{ fill: color }} d={column(left, top, width, height, isTop ? 4 : 0)} />
      })}
    </g>
  )
}

/** A rectangle with only its two top corners rounded. */
function column(x: number, y: number, width: number, height: number, radius: number): string {
  const r = Math.min(radius, height, width / 2)
  return `M${x} ${y + height}V${y + r}q0 ${-r} ${r} ${-r}h${width - 2 * r}q${r} 0 ${r} ${r}V${y + height}Z`
}

function HoursTable({ hours }: { hours: Hour[] }) {
  return (
    <div className={styles.table}>
      <table>
        <thead>
          <tr>
            <th scope="col">{t`Hour`}</th>
            {SERIES.map(({ id }) => (
              <th key={id} scope="col">
                {groupLabel(id)}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {hours.map((hour, i) => (
            <tr key={i}>
              <th scope="row">{clock(i)}</th>
              {SERIES.map(({ id }) => (
                <td key={id}>{hour.parts[id]}</td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

const clock = (hour: number) => `${String(hour).padStart(2, '0')}:00`
const hourRange = (start: string, end: string) => t`${start} to ${end}`

function byHour(rows: HourlyCount[]): Hour[] {
  const hours = Array.from({ length: 24 }, (): Hour => ({
    total: 0,
    parts: { 'needs-you': 0, 'in-progress': 0, succeeded: 0, failed: 0, ended: 0 },
  }))
  for (const { hour, status, count } of rows) {
    hours[hour].parts[statusInfo(status).group] += count
    hours[hour].total += count
  }
  return hours
}

/** Whole numbers only, with 1, 2 or 5 as the first digit of the step, and at most five lines above zero. */
function countTicks(highest: number) {
  let step = 1
  for (let power = 1; step * 5 < highest; power *= 10) {
    step = [power, 2 * power, 5 * power].find((candidate) => candidate * 5 >= highest) ?? 10 * power
  }
  const lines = Math.max(4, Math.ceil(highest / step))
  return Array.from({ length: lines + 1 }, (_, i) => ({
    value: i * step,
    label: formatNumber(i * step),
  }))
}
