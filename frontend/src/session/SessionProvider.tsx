import { useEffect, useState, type ReactNode } from 'react'
import { ApiError, setSessionEndedHandler } from '../api/client.ts'
import { getSession, login, logout } from '../api/dashboard.ts'
import { SessionContext, type SessionState } from './context.ts'

export function SessionProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<SessionState>({ status: 'checking' })
  const [round, setRound] = useState(0)

  useEffect(() => {
    // The first check of a visitor who never signed in also answers 401: that session didn't expire.
    // Several requests can get a 401 at once, and only the first one finds the session still open.
    setSessionEndedHandler(() =>
      setState((current) =>
        current.status === 'signed-out' ? current : { status: 'signed-out', expired: current.status === 'signed-in' },
      ),
    )

    const controller = new AbortController()
    getSession(controller.signal).then(
      (session) => {
        if (!controller.signal.aborted) setState({ status: 'signed-in', session })
      },
      (error: unknown) => {
        if (controller.signal.aborted) return
        if (error instanceof ApiError && error.status === 401) return
        setState(import.meta.env.DEV ? { status: 'preview' } : { status: 'unreachable', error })
      },
    )
    return () => controller.abort()
  }, [round])

  const signIn = async (email: string, password: string) => {
    const session = await login(email, password)
    setState({ status: 'signed-in', session })
  }

  const signOut = async () => {
    await logout()
    setState({ status: 'signed-out', expired: false })
  }

  const checkAgain = () => {
    setState({ status: 'checking' })
    setRound((current) => current + 1)
  }

  return <SessionContext value={{ state, signIn, signOut, checkAgain }}>{children}</SessionContext>
}
