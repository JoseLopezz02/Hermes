import { t } from '@lingui/core/macro'
import type { ReactNode } from 'react'
import { LanguageSwitch } from '../components/LanguageSwitch.tsx'
import { LONG_MARK } from '../components/markPaths.ts'
import styles from './Welcome.module.css'

/** The two pages a person sees before the panel: signing in and choosing a password. */
export function WelcomeLayout({ children }: { children: ReactNode }) {
  return (
    <div className={styles.welcome}>
      <div className={styles.brand}>
        <Wing />
        <p className={styles.promise}>{t`Every payment, and who has it right now.`}</p>
      </div>
      <div className={styles.side}>
        <LanguageSwitch />
        <main>{children}</main>
      </div>
    </div>
  )
}

/** The winged H, with its feathers drawn out to the edge of the window like three payment routes. */
function Wing() {
  return (
    <svg className={styles.wing} viewBox="0 0 1254 840" preserveAspectRatio="xMaxYMid meet" role="img" aria-label="Hermes">
      <defs>
        <linearGradient id="wing-gold" x1="0" y1="418" x2="0" y2="835" gradientUnits="userSpaceOnUse">
          <stop offset="0" stopColor="#ffdd7f" />
          <stop offset="0.5" stopColor="#f6b64a" />
          <stop offset="1" stopColor="#cf8330" />
        </linearGradient>
      </defs>
      <g transform="translate(0 -210)">
        <path className={styles.mark} fill="url(#wing-gold)" d={LONG_MARK} />
      </g>
    </svg>
  )
}
