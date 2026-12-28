import { t } from '@lingui/core/macro'
import { changeLocale } from '../i18n/choice.ts'
import { currentLocale, LOCALES, type Locale } from '../i18n/i18n.ts'
import styles from './LanguageSwitch.module.css'

export function LanguageSwitch({ onNavy }: { onNavy?: boolean }) {
  return (
    <div className={styles.switch} role="group" aria-label={t`Language`} data-on-navy={onNavy}>
      {(Object.keys(LOCALES) as Locale[]).map((locale) => (
        <button
          key={locale}
          type="button"
          lang={locale}
          aria-pressed={locale === currentLocale()}
          onClick={() => changeLocale(locale)}
        >
          {LOCALES[locale].name}
        </button>
      ))}
    </div>
  )
}
