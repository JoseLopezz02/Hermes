import { t } from '@lingui/core/macro'
import { Trans } from '@lingui/react/macro'
import { useActionState } from 'react'
import { useLocation, useNavigate } from 'react-router'
import { ApiError } from '../api/client.ts'
import { checkInvitation, choosePassword } from '../api/dashboard.ts'
import { PageTitle } from '../components/PageTitle.tsx'
import { PasswordField } from '../components/PasswordField.tsx'
import { passwordProblem } from '../lib/password.ts'
import { useRequest } from '../lib/useRequest.ts'
import { WelcomeLayout } from './WelcomeLayout.tsx'
import styles from './Welcome.module.css'

/** The link of the email: /choose-password#<token>. A browser never sends what follows the # to a server. */
export function ChoosePasswordPage() {
  const token = useLocation().hash.slice(1)
  return (
    <WelcomeLayout>
      <PageTitle>{t`Choose your password`}</PageTitle>
      {token === '' ? <DeadLink /> : <PasswordForm key={token} token={token} />}
    </WelcomeLayout>
  )
}

function PasswordForm({ token }: { token: string }) {
  const navigate = useNavigate()
  const invitation = useRequest(token, (signal) => checkInvitation(token, signal))

  const [result, submit, saving] = useActionState(async (_: unknown, data: FormData) => {
    const password = String(data.get('password'))
    if (passwordProblem(password)) return { problem: () => passwordProblem(password) }
    try {
      await choosePassword(token, password)
    } catch (error) {
      if (isDead(error)) return { dead: true }
      return { problem: () => whyNot(error) }
    }
    navigate('/login', { replace: true, state: { passwordChosen: true, email: invitation.data?.email } })
    return null
  }, null)

  if (invitation.loading) return null
  if (isDead(invitation.error) || result?.dead) return <DeadLink />

  // Any other failure of the check doesn't stop the form: saving the password checks the link again
  const { email = '', merchantName = '' } = invitation.data ?? {}
  return (
    <form className={styles.form} action={submit}>
      <div>
        <h1>{t`Choose your password`}</h1>
        {invitation.data && <p className="lead">{t`For ${email}, at ${merchantName}.`}</p>}
      </div>
      {result?.problem && (
        <p className={styles.failure} role="alert">
          {result.problem()}
        </p>
      )}
      {/* A password manager reads the account name from here */}
      <input type="email" name="username" autoComplete="username" value={email} readOnly hidden />
      <PasswordField
        label={t`New password`}
        autoComplete="new-password"
        hint={t`At least 15 characters. A few words that have nothing to do with each other work well.`}
        autoFocus
      />
      <button type="submit" className={`button primary ${styles.submit}`} disabled={saving}>
        {saving ? t`Saving…` : t`Save password`}
      </button>
    </form>
  )
}

function DeadLink() {
  return (
    <div className={styles.form}>
      <h1>{t`This link doesn’t work any more`}</h1>
      <p className="lead">
        <Trans>
          A link works once and for a limited time. Ask your Hermes contact for a new one. If you already chose
          your password, <a href="/login">sign in</a>.
        </Trans>
      </p>
    </div>
  )
}

/** The backend answers 404 to an unknown link, and 410 to one that expired or was used. */
function isDead(error: unknown): boolean {
  if (!(error instanceof ApiError)) return false
  return error.status === 410 || (error.status === 404 && !import.meta.env.DEV)
}

function whyNot(error: unknown): string {
  if (error instanceof ApiError && error.status === 400 && error.message) return error.message
  return t`The password wasn’t saved, because Hermes isn’t answering. Try again in a moment.`
}
