import { plural, t } from '@lingui/core/macro'
import { useActionState } from 'react'
import { Navigate, useLocation } from 'react-router'
import { ApiError } from '../api/client.ts'
import fieldStyles from '../components/Field.module.css'
import { PageTitle } from '../components/PageTitle.tsx'
import { PasswordField } from '../components/PasswordField.tsx'
import { useSession } from '../session/context.ts'
import { WelcomeLayout } from './WelcomeLayout.tsx'
import styles from './Welcome.module.css'

type FromAnotherPage = { from?: string; email?: string; passwordChosen?: boolean } | null

export function LoginPage() {
  const { state, signIn } = useSession()
  const arrival = useLocation().state as FromAnotherPage

  const [attempt, submit, signingIn] = useActionState(
    async (_: unknown, data: FormData) => {
      const email = String(data.get('email')).trim()
      try {
        await signIn(email, String(data.get('password')))
        return null
      } catch (error) {
        // React empties the form after an action, so the email goes back in
        return { email, error }
      }
    },
    null,
  )

  if (state.status === 'signed-in') return <Navigate to={arrival?.from ?? '/'} replace />

  const expired = state.status === 'signed-out' && state.expired
  const email = attempt?.email ?? arrival?.email ?? ''

  return (
    <WelcomeLayout>
      <PageTitle>{t`Sign in`}</PageTitle>
      <form className={styles.form} action={submit}>
        <h1>{t`Sign in`}</h1>
        {arrival?.passwordChosen && !attempt && (
          <p className={styles.notice} role="status">
            {t`Password saved. Sign in with it.`}
          </p>
        )}
        {expired && !attempt && (
          <p className={styles.notice} role="status">
            {t`Your session ended. Sign in again.`}
          </p>
        )}
        {attempt && (
          <p className={styles.failure} role="alert">
            {whyNot(attempt.error)}
          </p>
        )}
        <div className={fieldStyles.field}>
          <label htmlFor="email">{t`Email`}</label>
          <input
            key={email}
            id="email"
            name="email"
            type="email"
            autoComplete="username"
            defaultValue={email}
            autoFocus={email === ''}
            required
          />
        </div>
        <PasswordField label={t`Password`} autoComplete="current-password" autoFocus={email !== ''} />
        <button type="submit" className={`button primary ${styles.submit}`} disabled={signingIn}>
          {signingIn ? t`Signing in…` : t`Sign in`}
        </button>
        <p className={styles.help}>
          {t`Hermes creates your account and emails you a link to choose your password. If you lost the link or forgot the password, ask your Hermes contact for a new link.`}
        </p>
      </form>
    </WelcomeLayout>
  )
}

function whyNot(error: unknown): string {
  if (error instanceof ApiError && error.fromBackend) {
    if (error.status === 401) return t`The email or the password is wrong.`
    if (error.status === 429) {
      const minutes = Math.ceil((error.retryAfterSeconds ?? 60) / 60)
      return plural(minutes, {
        one: 'Too many attempts. Try again in a minute.',
        other: 'Too many attempts. Try again in # minutes.',
      })
    }
    if (import.meta.env.DEV) return `${t`Waiting for the backend`}: ${error.endpoint} · ${error.status}`
  }
  return t`Hermes isn’t answering, so you can’t sign in right now. Try again in a moment.`
}
