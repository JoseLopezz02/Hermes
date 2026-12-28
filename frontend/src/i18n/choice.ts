import { i18n } from '@lingui/core'
import { LOCALES, type Locale } from './i18n.ts'

const SAVED = 'hermes.locale'
const isLocale = (value: string | null): value is Locale => value !== null && Object.hasOwn(LOCALES, value)

/** The language chosen before, or else the first one of the browser that the panel speaks. */
export function startLocale() {
  const saved = localStorage.getItem(SAVED)
  const wanted = navigator.languages.map((tag) => tag.split('-')[0])
  show(isLocale(saved) ? saved : (wanted.find(isLocale) ?? 'en'))
}

export function changeLocale(locale: Locale) {
  localStorage.setItem(SAVED, locale)
  show(locale)
}

function show(locale: Locale) {
  // Screen readers choose their voice from it, and browsers decide whether to offer a translation
  document.documentElement.lang = locale
  i18n.activate(locale)
}
