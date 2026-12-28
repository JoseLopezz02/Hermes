import { i18n } from '@lingui/core'
import { t } from '@lingui/core/macro'
import { PageTitle } from '../components/PageTitle.tsx'
import type { PlannedItem } from '../layout/navigation.ts'

export function NotImplementedPage({ item }: { item: PlannedItem }) {
  return (
    <div className="page">
      <PageTitle>{i18n._(item.label)}</PageTitle>
      <h1>{i18n._(item.label)}</h1>
      <p className="lead">{i18n._(item.about)}</p>
      <p className="not-implemented">{t`Not implemented yet`}</p>
    </div>
  )
}
