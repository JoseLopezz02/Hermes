import { t } from '@lingui/core/macro'
import { useState } from 'react'
import { Link, useSearchParams } from 'react-router'
import { getStatusCounts, listPayments, paymentQuery } from '../api/dashboard.ts'
import type { PaymentPage as Page } from '../api/types.ts'
import { Icon } from '../components/Icon.tsx'
import { Loading } from '../components/Loading.tsx'
import { PageTitle } from '../components/PageTitle.tsx'
import { RequestProblem } from '../components/RequestProblem.tsx'
import { hasFilters, readFilters, toApi } from '../lib/filters.ts'
import { formatNumber } from '../lib/numbers.ts'
import { countOf, groupLabel, GROUPS, STATUSES, statusesOf } from '../lib/status.ts'
import { useRequest } from '../lib/useRequest.ts'
import { useTimeZone } from '../session/context.ts'
import { FilterBar } from './FilterBar.tsx'
import { PaymentsTable } from './PaymentsTable.tsx'
import styles from './Payments.module.css'

export function PaymentsPage() {
  const [params] = useSearchParams()
  const zone = useTimeZone().replaceAll('_', ' ')
  const filters = readFilters(params)
  const query = paymentQuery(toApi(filters))

  const counts = useRequest('counts', getStatusCounts)
  const firstPage = useRequest(query, (signal) => listPayments(query, null, signal))
  const refresh = () => {
    counts.reload()
    firstPage.reload()
  }

  return (
    <div className="page">
      <PageTitle>{t`Payments`}</PageTitle>
      <header className={styles.header}>
        <h1>{t`Payments`}</h1>
        <button type="button" className="button" onClick={refresh} disabled={firstPage.loading}>
          <Icon name="refresh" size={16} />
          {t`Refresh`}
        </button>
      </header>

      <nav className={styles.tabs} aria-label={t`Payments by situation`}>
        {[null, ...GROUPS].map((group) => (
          <Link
            key={group}
            to={group ? `/payments?group=${group}` : '/payments'}
            aria-current={filters.group === group ? 'page' : undefined}
          >
            {group ? groupLabel(group) : t`All`}
            {counts.data && !counts.error && (
              <span className="number">{formatNumber(countOf(counts.data, group ? statusesOf(group) : STATUSES))}</span>
            )}
          </Link>
        ))}
      </nav>

      <FilterBar filters={filters} />

      <div className={`card ${styles.list}`}>
        {firstPage.error || !firstPage.data?.items.length ? (
          <>
            <PaymentsTable payments={[]} />
            <div className={styles.none}>
              {firstPage.error ? (
                <RequestProblem title={t`The payments couldn’t be loaded.`} error={firstPage.error} onRetry={refresh} />
              ) : firstPage.data ? (
                <NoPayments filtered={hasFilters(filters) || filters.group !== null} />
              ) : (
                <Loading>{t`Loading payments…`}</Loading>
              )}
            </div>
          </>
        ) : (
          <div className={firstPage.loading ? 'stale' : undefined}>
            {/* Another first page starts the list again, without the pages that were added to the old one */}
            <Pages key={firstPage.data.items[0].id + query} first={firstPage.data} query={query} />
          </div>
        )}
      </div>
      <p className={styles.footnote}>{t`Newest first. Times are in ${zone} time.`}</p>
    </div>
  )
}

function Pages({ first, query }: { first: Page; query: string }) {
  const [more, setMore] = useState<Page[]>([])
  const [loading, setLoading] = useState(false)
  const [error, setError] = useState<unknown>(null)
  const pages = [first, ...more]
  const cursor = pages[pages.length - 1].nextCursor

  const loadMore = async () => {
    setLoading(true)
    setError(null)
    try {
      const page = await listPayments(query, cursor)
      setMore((current) => [...current, page])
    } catch (problem) {
      setError(problem)
    } finally {
      setLoading(false)
    }
  }

  return (
    <>
      <PaymentsTable payments={pages.flatMap((page) => page.items)} />
      {error ? (
        <RequestProblem title={t`More payments couldn’t be loaded.`} error={error} onRetry={loadMore} />
      ) : (
        cursor && (
          <div className={styles.more}>
            <button type="button" className="button" onClick={loadMore} disabled={loading}>
              {loading ? t`Loading…` : t`Show more payments`}
            </button>
          </div>
        )
      )}
    </>
  )
}

function NoPayments({ filtered }: { filtered: boolean }) {
  return (
    <>
      <p className={styles.noneTitle}>{filtered ? t`No payments match these filters.` : t`No payments yet.`}</p>
      {filtered ? (
        <Link to="/payments">{t`Show all payments`}</Link>
      ) : (
        <p>{t`They appear here as soon as your shop creates one through the API.`}</p>
      )}
    </>
  )
}
