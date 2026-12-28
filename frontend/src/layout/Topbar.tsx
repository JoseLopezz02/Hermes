import { t } from '@lingui/core/macro'
import { useEffect, useRef, useState } from 'react'
import { Link, useLocation, useNavigate, useSearchParams } from 'react-router'
import { Icon } from '../components/Icon.tsx'
import { Popover } from '../components/Popover.tsx'
import { useSession } from '../session/context.ts'
import styles from './Topbar.module.css'

type Props = { menuOpen: boolean; onMenu: () => void }

export function Topbar({ menuOpen, onMenu }: Props) {
  return (
    <header className={styles.topbar}>
      <button
        type="button"
        className={styles.menu}
        aria-label={menuOpen ? t`Close the menu` : t`Open the menu`}
        aria-expanded={menuOpen}
        onClick={onMenu}
      >
        <Icon name="menu" size={20} />
      </button>
      <PaymentSearch />
      <Account />
    </header>
  )
}

/** The only search box of the panel. It always looks in every payment, so it drops the other filters. */
function PaymentSearch() {
  const navigate = useNavigate()
  const { pathname } = useLocation()
  const [params] = useSearchParams()
  const input = useRef<HTMLInputElement>(null)
  const current = pathname === '/payments' ? (params.get('q') ?? '') : ''

  useEffect(() => {
    const focusOnSlash = (event: KeyboardEvent) => {
      const typing = event.target instanceof HTMLElement && event.target.closest('input, textarea, dialog')
      if (event.key !== '/' || typing || event.metaKey || event.ctrlKey || event.altKey) return
      event.preventDefault()
      input.current?.focus()
    }
    document.addEventListener('keydown', focusOnSlash)
    return () => document.removeEventListener('keydown', focusOnSlash)
  }, [])

  return (
    <form
      className={styles.search}
      role="search"
      action={(data) => {
        const text = String(data.get('q') ?? '').trim()
        navigate(text ? `/payments?${new URLSearchParams({ q: text })}` : '/payments')
      }}
    >
      <Icon name="search" />
      <input
        // A new key puts the text of the address bar in the box again
        key={current}
        ref={input}
        name="q"
        type="search"
        defaultValue={current}
        aria-label={t`Search payments`}
        placeholder={t`Search by payment ID, Idempotency-Key, last 4 digits or email`}
        autoComplete="off"
        spellCheck={false}
      />
      <kbd aria-hidden="true">/</kbd>
    </form>
  )
}

function Account() {
  const { state, signOut } = useSession()
  const [failed, setFailed] = useState(false)

  if (state.status !== 'signed-in') {
    return (
      <Link className={styles.signIn} to="/login">
        {t`Sign in`}
      </Link>
    )
  }

  const { user, merchant } = state.session
  return (
    <Popover
      align="end"
      label={t`Your account`}
      triggerClass={styles.account}
      trigger={
        <>
          <span className={styles.initials}>{initials(user.name)}</span>
          <Icon name="chevron" size={16} />
        </>
      }
    >
      {(close) => (
        <div className={styles.accountMenu}>
          <p className={styles.userName}>{user.name}</p>
          <p>
            {user.role} · {merchant.name}
          </p>
          <Link to="/team" onClick={close}>
            {t`Team settings`}
          </Link>
          <button type="button" className="link-button" onClick={() => signOut().catch(() => setFailed(true))}>
            {t`Sign out`}
          </button>
          {failed && <p role="alert">{t`Hermes didn’t answer, so you are still signed in. Try again.`}</p>}
        </div>
      )}
    </Popover>
  )
}

function initials(name: string): string {
  const words = name.trim().split(/\s+/)
  const letters = words.length > 1 ? [words[0], words[words.length - 1]] : words
  return letters.map((word) => word.charAt(0).toUpperCase()).join('')
}
