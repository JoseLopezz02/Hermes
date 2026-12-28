import { t } from '@lingui/core/macro'
import { Navigate, Outlet, useLocation } from 'react-router'
import { RequestProblem } from '../components/RequestProblem.tsx'
import { useSession } from './context.ts'

/** This only chooses the screen. What protects the data is the backend, which checks every request. */
export function RequireSession() {
  const { state, checkAgain } = useSession()
  const location = useLocation()

  switch (state.status) {
    case 'checking':
      return null
    case 'signed-out':
      return <Navigate to="/login" replace state={{ from: location.pathname + location.search }} />
    case 'unreachable':
      return (
        <main style={{ display: 'grid', placeItems: 'center', minHeight: '100dvh' }}>
          <RequestProblem title={t`Hermes couldn’t be loaded.`} error={state.error} onRetry={checkAgain} />
        </main>
      )
    default:
      return <Outlet />
  }
}
