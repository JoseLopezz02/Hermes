import { t } from '@lingui/core/macro'
import { useEffect, useState } from 'react'
import { Outlet, useLocation } from 'react-router'
import { ErrorBoundary } from '../components/ErrorBoundary.tsx'
import { Sidebar } from './Sidebar.tsx'
import { Topbar } from './Topbar.tsx'
import styles from './Shell.module.css'

export function Shell() {
  const { pathname } = useLocation()
  // The page where the menu was opened: going to another one closes it. Only small screens use this.
  const [menuOpenOn, setMenuOpenOn] = useState<string | null>(null)
  const menuOpen = menuOpenOn === pathname

  useEffect(() => window.scrollTo(0, 0), [pathname])

  return (
    <div
      className={styles.shell}
      onKeyDown={(event) => {
        if (event.key === 'Escape') setMenuOpenOn(null)
      }}
    >
      <a className={styles.skip} href="#content">
        {t`Skip to the content`}
      </a>
      <Sidebar open={menuOpen} />
      {menuOpen && (
        <button
          type="button"
          className={styles.backdrop}
          aria-label={t`Close the menu`}
          onClick={() => setMenuOpenOn(null)}
        />
      )}
      <div className={styles.main}>
        <Topbar menuOpen={menuOpen} onMenu={() => setMenuOpenOn(menuOpen ? null : pathname)} />
        <main id="content" tabIndex={-1}>
          <ErrorBoundary key={pathname}>
            <Outlet />
          </ErrorBoundary>
        </main>
      </div>
    </div>
  )
}
