import { i18n } from '@lingui/core'
import { messages as en } from '../locales/en/messages.ts'
import { messages as es } from '../locales/es/messages.ts'

type Profile = {
  /** How the language calls itself, in the switch. */
  name: string
  /** The region whose dates, numbers and amounts it uses. */
  region: string
  decimalSeparator: '.' | ','
}

/** One profile for each language. Its texts are in src/locales/<language>/messages.po. */
export const LOCALES = {
  en: { name: 'English', region: 'en-GB', decimalSeparator: '.' },
  es: { name: 'Español', region: 'es-ES', decimalSeparator: ',' },
} satisfies Record<string, Profile>

export type Locale = keyof typeof LOCALES

i18n.load({ en, es })

export const currentLocale = () => i18n.locale as Locale
export const profile = (): Profile => LOCALES[currentLocale()]
