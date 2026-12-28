import { t } from '@lingui/core/macro'
import { ApiError } from '../api/client.ts'
import styles from './RequestProblem.module.css'

type Props = {
  /** What happened, as a whole sentence: "The payments couldn’t be loaded." */
  title: string
  error: unknown
  onRetry?: () => void
}

/** In development, these answers mean that nobody has written the endpoint yet. */
const NOT_BUILT = [403, 404, 405, 501]

export function RequestProblem({ title, error, onRetry }: Props) {
  const api = error instanceof ApiError ? error : null
  const notBuilt = import.meta.env.DEV && api?.status != null && NOT_BUILT.includes(api.status)

  return (
    <div className={styles.problem} role="status">
      <p className={styles.title}>{notBuilt ? t`Waiting for the backend` : title}</p>
      {!notBuilt && <p>{reason(api)}</p>}
      {import.meta.env.DEV && api && (
        <p className={styles.endpoint}>
          {api.endpoint}
          {api.status !== null && ` · ${api.status}`}
        </p>
      )}
      {!notBuilt && onRetry && (
        <button type="button" className="button" onClick={onRetry}>
          {t`Try again`}
        </button>
      )}
    </div>
  )
}

function reason(error: ApiError | null): string {
  if (!error) return t`The page has a problem. Reload it.`
  if (!error.fromBackend) return t`Hermes isn’t answering. Check your connection.`
  if (error.status === 429) return t`Too many requests at once. Wait a moment.`
  return error.message || t`Hermes answered with an error.`
}
