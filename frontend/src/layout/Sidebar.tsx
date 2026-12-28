import { i18n } from '@lingui/core'
import { t } from '@lingui/core/macro'
import { NavLink } from 'react-router'
import { Icon } from '../components/Icon.tsx'
import { LanguageSwitch } from '../components/LanguageSwitch.tsx'
import { Mark } from '../components/Logo.tsx'
import { useSession } from '../session/context.ts'
import { MAIN, PLANNED } from './navigation.ts'
import styles from './Sidebar.module.css'

export function Sidebar({ open }: { open: boolean }) {
  const { state } = useSession()

  return (
    <div className={styles.sidebar} data-open={open || undefined}>
      <div className={styles.brand}>
        <Mark height={20} />
        <span className={styles.name}>Hermes</span>
        <span className={styles.mode}>{t`Test mode`}</span>
      </div>
      {state.status === 'signed-in' && <p className={styles.merchant}>{state.session.merchant.name}</p>}

      <nav className={styles.nav} aria-label={t`Main`}>
        <ul>
          {MAIN.map((item) => (
            <li key={item.path}>
              <NavLink to={item.path} end={item.path === '/'}>
                {item.icon && <Icon name={item.icon} />}
                {i18n._(item.label)}
              </NavLink>
            </li>
          ))}
        </ul>
        {PLANNED.map((group) => (
          <section key={group.icon}>
            <h2>
              <Icon name={group.icon} size={16} />
              {i18n._(group.label)}
            </h2>
            <ul className={styles.planned}>
              {group.items.map((item) => (
                <li key={item.path}>
                  <NavLink to={item.path}>
                    {i18n._(item.label)}
                    <span className="sr-only"> {t`(not implemented yet)`}</span>
                  </NavLink>
                </li>
              ))}
            </ul>
          </section>
        ))}
      </nav>
      <div className={styles.language}>
        <LanguageSwitch onNavy />
      </div>
    </div>
  )
}
