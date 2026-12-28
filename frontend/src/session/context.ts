import { createContext, useContext } from 'react'
import type { Session } from '../api/types.ts'

export type SessionState =
  | { status: 'checking' }
  | { status: 'signed-in'; session: Session }
  | { status: 'signed-out'; expired: boolean }
  /** Only in `npm run dev`: the backend has no session endpoint yet, so the panel opens without one. */
  | { status: 'preview' }
  | { status: 'unreachable'; error: unknown }

export type SessionActions = {
  signIn: (email: string, password: string) => Promise<void>
  signOut: () => Promise<void>
  checkAgain: () => void
}

export const SessionContext = createContext<(SessionActions & { state: SessionState }) | null>(null)

export function useSession() {
  const value = useContext(SessionContext)
  if (!value) throw new Error('useSession needs a SessionProvider above it')
  return value
}

/** The merchant's time zone, or the browser's while there is no session. */
export function useTimeZone(): string {
  const { state } = useSession()
  const merchantZone = state.status === 'signed-in' ? state.session.merchant.timeZone : null
  return merchantZone ?? Intl.DateTimeFormat().resolvedOptions().timeZone
}
