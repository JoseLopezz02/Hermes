import { useState, type KeyboardEvent, type PointerEvent, type ReactNode } from 'react'
import { useWidth } from '../lib/useWidth.ts'
import styles from './Chart.module.css'

const HEIGHT = 232
const PLOT = { left: 40, right: 12, top: 10, bottom: 26 }

export type Plot = {
  /** The width of one position of the X axis. */
  band: number
  /** The centre of position `i`. */
  x: (i: number) => number
  y: (value: number) => number
  bottom: number
  active: number | null
}

export type TooltipRow = { color: string; label: string; value: string }

type Props = {
  label: string
  positions: number
  yTicks: { value: number; label: string }[]
  xLabel: (i: number) => string | null
  tooltip: (i: number) => { title: string; rows: TooltipRow[] } | null
  /** Shown over the empty axes when there is nothing to draw. */
  empty?: ReactNode
  children: (plot: Plot) => ReactNode
}

/**
 * The axes, the grid and the tooltip that both charts share. The pointer picks the nearest position of
 * the X axis, and so do the left and right arrow keys.
 */
export function Frame({ label, positions, yTicks, xLabel, tooltip, empty, children }: Props) {
  const [ref, width] = useWidth<HTMLDivElement>()
  const [active, setActive] = useState<number | null>(null)

  const band = Math.max(1, (width - PLOT.left - PLOT.right) / positions)
  const bottom = HEIGHT - PLOT.bottom
  const low = yTicks[0].value
  const high = yTicks[yTicks.length - 1].value
  const x = (i: number) => PLOT.left + band * (i + 0.5)
  const y = (value: number) => bottom - ((value - low) / (high - low)) * (bottom - PLOT.top)

  const point = (event: PointerEvent<SVGSVGElement>) => {
    const offset = event.clientX - event.currentTarget.getBoundingClientRect().left - PLOT.left
    setActive(Math.min(positions - 1, Math.max(0, Math.floor(offset / band))))
  }
  const move = (event: KeyboardEvent) => {
    const step = event.key === 'ArrowRight' ? 1 : event.key === 'ArrowLeft' ? -1 : 0
    if (step === 0) return
    event.preventDefault()
    setActive((i) => Math.min(positions - 1, Math.max(0, i === null ? 0 : i + step)))
  }

  const shown = active !== null && !empty ? tooltip(active) : null

  return (
    <div ref={ref} className={styles.frame}>
      <svg
        width={width}
        height={HEIGHT}
        role="img"
        aria-label={label}
        tabIndex={empty ? undefined : 0}
        onPointerMove={point}
        onPointerLeave={() => setActive(null)}
        onKeyDown={move}
        onBlur={() => setActive(null)}
      >
        {yTicks.map((tick) => (
          <g key={tick.value}>
            <line className={styles.grid} x1={PLOT.left} x2={width - PLOT.right} y1={y(tick.value)} y2={y(tick.value)} />
            <text className={styles.tick} x={PLOT.left - 8} y={y(tick.value)} textAnchor="end" dominantBaseline="central">
              {tick.label}
            </text>
          </g>
        ))}
        {Array.from({ length: positions }, (_, i) => {
          const text = xLabel(i)
          return (
            text && (
              <text key={i} className={styles.tick} x={x(i)} y={HEIGHT - 6} textAnchor="middle">
                {text}
              </text>
            )
          )
        })}
        {children({ band, x, y, bottom, active })}
      </svg>
      {empty && (
        <div className={styles.empty}>
          <div>{empty}</div>
        </div>
      )}
      {shown && active !== null && (
        <div
          className={styles.tooltip}
          role="status"
          data-side={x(active) > width / 2 ? 'left' : 'right'}
          style={{ left: x(active) }}
        >
          <p>{shown.title}</p>
          {shown.rows.map((row) => (
            <p key={row.label} className={styles.row}>
              <i style={{ background: row.color }} />
              <strong className="number">{row.value}</strong>
              {row.label}
            </p>
          ))}
        </div>
      )}
    </div>
  )
}

export function Legend({ items, line }: { items: { label: string; color: string }[]; line?: boolean }) {
  return (
    <ul className={styles.legend}>
      {items.map((item) => (
        <li key={item.label}>
          <i data-line={line || undefined} style={{ background: item.color }} />
          {item.label}
        </li>
      ))}
    </ul>
  )
}
