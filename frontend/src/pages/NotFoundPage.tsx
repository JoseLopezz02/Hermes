import { t } from '@lingui/core/macro'
import { Trans } from '@lingui/react/macro'
import { Link } from 'react-router'
import { PageTitle } from '../components/PageTitle.tsx'

export function NotFoundPage() {
  return (
    <div className="page">
      <PageTitle>{t`Page not found`}</PageTitle>
      <h1>{t`This page doesn’t exist`}</h1>
      <p className="lead">
        <Trans>
          Check the address, or go to your <Link to="/payments">payments</Link>.
        </Trans>
      </p>
    </div>
  )
}
