import { i18n, type MessageDescriptor } from '@lingui/core'
import { msg, t } from '@lingui/core/macro'
import { useEffect } from 'react'
import type { PaymentEvent } from '../api/types.ts'
import { formatTime } from '../lib/dates.ts'
import { formatList } from '../lib/numbers.ts'
import { statusInfo, type Holder, type Tone } from '../lib/status.ts'
import { useWidth } from '../lib/useWidth.ts'
import { useTimeZone } from '../session/context.ts'
import styles from './PaymentRoute.module.css'

const LANES: { id: Holder; label: MessageDescriptor }[] = [
  { id: 'shopper', label: msg`Shopper` },
  { id: 'hermes', label: msg`Hermes` },
  { id: 'bank', label: msg`Bank` },
]
const LANE_GAP = 78
const LEFT = 60
const RIGHT = 64
/** The H of the logo leans about 17 degrees, and so does the line when it changes lane. */
const LEAN = Math.tan((17 * Math.PI) / 180)

const TONE_COLOR: Record<Tone, string> = {
  neutral: 'var(--ink-2)',
  progress: 'var(--blue)',
  attention: 'var(--amber)',
  success: 'var(--green)',
  danger: 'var(--red)',
}

/**
 * The life of a payment as one line. Its height says who has the payment: the bank while a status ends in
 * ING, the shopper during 3D Secure, and Hermes the rest of the time.
 */
export function PaymentRoute({ events }: { events: PaymentEvent[] }) {
  const timeZone = useTimeZone()
  const [ref, width] = useWidth<HTMLDivElement>(900)

  const stops = events.map((event) => ({ event, info: statusInfo(event.status) }))
  const lanes = LANES.filter(({ id }) => id !== 'shopper' || stops.some(({ info }) => info.holder === 'shopper'))
  const step = Math.min(200, Math.max(116, (width - LEFT - RIGHT) / Math.max(1, stops.length - 1)))
  const x = (i: number) => LEFT + i * step
  const y = (holder: Holder) => 44 + lanes.findIndex(({ id }) => id === holder) * LANE_GAP
  const right = Math.max(width, x(stops.length - 1) + RIGHT)

  // On a narrow screen the route is longer than the page, and its last stop is the one that matters
  useEffect(() => {
    if (ref.current) ref.current.scrollLeft = right
  }, [ref, right])

  const route = formatList(stops.map(({ info }) => info.label))
  const height = 44 + (lanes.length - 1) * LANE_GAP + 48

  return (
    <div className={styles.route}>
      <ul className={styles.lanes} aria-hidden="true">
        {lanes.map(({ id, label }) => (
          <li key={id} style={{ top: y(id) }}>
            {i18n._(label)}
          </li>
        ))}
      </ul>
      <div ref={ref} className={styles.scroll}>
        <svg
          width={right}
          height={height}
          role="img"
          aria-label={t`The route of the payment: ${route}.`}
        >
          {lanes.map(({ id }) => (
            <line key={id} className={styles.track} x1={0} x2={right} y1={y(id)} y2={y(id)} />
          ))}
          <path className={styles.line} d={routePath(stops.map(({ info }, i) => [x(i), y(info.holder)]))} />
          {stops.map(({ event, info }, i) => {
            const last = i === stops.length - 1
            // Under the line in the bank's lane and over it in the others, where the route never passes
            const under = info.holder === 'bank'
            const top = y(info.holder)
            return (
              <g key={event.id} transform={`translate(${x(i)} ${top})`}>
                {last && info.tone === 'progress' && <circle className={styles.pulse} r={7} />}
                <circle className={styles.stop} r={last ? 7 : 5} style={last ? { fill: TONE_COLOR[info.tone], stroke: 'var(--ground)' } : undefined} />
                <text className={last ? styles.current : styles.status} y={under ? 24 : -30} textAnchor="middle">
                  {info.label}
                </text>
                <text className={styles.time} y={under ? 40 : -15} textAnchor="middle">
                  {formatTime(event.createdAt, timeZone)}
                </text>
              </g>
            )
          })}
        </svg>
      </div>
    </div>
  )
}

/** Straight along each lane, and a lean halfway between two stops. */
function routePath(points: number[][]): string {
  return points
    .map(([x, y], i) => {
      if (i === 0) return `M${x} ${y}`
      const [px, py] = points[i - 1]
      const middle = (px + x) / 2
      const half = (Math.abs(y - py) * LEAN) / 2
      return `L${middle - half} ${py}L${middle + half} ${y}L${x} ${y}`
    })
    .join('')
}
