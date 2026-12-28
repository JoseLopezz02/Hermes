import { t } from '@lingui/core/macro'
import { useId, useState, type ReactNode } from 'react'
import { Loading } from '../components/Loading.tsx'
import { RequestProblem } from '../components/RequestProblem.tsx'
import type { useRequest } from '../lib/useRequest.ts'
import styles from './Chart.module.css'

type Props<T> = {
  title: string
  /** What the card says when its request fails. */
  problem: string
  request: ReturnType<typeof useRequest<T[]>>
  /** `message` replaces the marks when there is nothing to draw. The axes stay. */
  children: (rows: T[], asTable: boolean, message?: ReactNode) => ReactNode
}

export function ChartCard<T>({ title, problem, request, children }: Props<T>) {
  const id = useId()
  const [asTable, setAsTable] = useState(false)
  const { data, error, loading, reload } = request

  return (
    <section className={`card ${styles.card}`} aria-labelledby={id}>
      <header>
        <h2 id={id}>{title}</h2>
        {!error && data && data.length > 0 && (
          <button type="button" className="link-button" onClick={() => setAsTable(!asTable)}>
            {asTable ? t`Show chart` : t`Show table`}
          </button>
        )}
      </header>
      <div className={`${styles.body} ${loading && data ? 'stale' : ''}`}>
        {error
          ? children([], false, <RequestProblem title={problem} error={error} onRetry={reload} />)
          : data === undefined
            ? children([], false, <Loading>{t`Loading the chart…`}</Loading>)
            : children(data, asTable)}
      </div>
    </section>
  )
}
