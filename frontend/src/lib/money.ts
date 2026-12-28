import type { Currency } from '../api/types.ts'
import { profile } from '../i18n/i18n.ts'

export const CURRENCIES: Currency[] = ['EUR', 'USD', 'GBP', 'JPY', 'CHF']

/** ISO 4217: how many digits of the amount are after the decimal point. */
const MINOR_DIGITS: Record<Currency, number> = { EUR: 2, USD: 2, GBP: 2, JPY: 0, CHF: 2 }

/** Minor units as decimal text, for example 1999 EUR as "19.99". No floating point on the way. */
export function toDecimal(amount: number, currency: Currency): string {
  const digits = MINOR_DIGITS[currency]
  if (digits === 0) return String(amount)
  const text = String(amount).padStart(digits + 1, '0')
  return `${text.slice(0, -digits)}.${text.slice(-digits)}`
}

export function formatMoney(amount: number, currency: Currency): string {
  const format = new Intl.NumberFormat(profile().region, { style: 'currency', currency, currencyDisplay: 'narrowSymbol' })
  // A string keeps every digit. A number would be rounded to a double first.
  return format.format(toDecimal(amount, currency) as `${number}`)
}

/** An amount as a person types it: "19.99" in English and "19,99" in Spanish. */
export const toTyped = (amount: number, currency: Currency) =>
  toDecimal(amount, currency).replace('.', profile().decimalSeparator)

/**
 * What a person typed, in minor units, or null when it isn't clear. Both "19.99" and "19,99" are
 * accepted. "1,500" EUR is refused, because it can be read as 1.5 or as 1500.
 */
export function parseMoney(text: string, currency: Currency): number | null {
  const digits = MINOR_DIGITS[currency]
  const match = /^(\d+)(?:[.,](\d+))?$/.exec(text.trim())
  if (!match) return null
  const [, whole, fraction = ''] = match
  if (fraction.length > digits) return null
  const amount = Number(whole + fraction.padEnd(digits, '0'))
  return Number.isSafeInteger(amount) ? amount : null
}

export const amountExample = (currency: Currency) => toTyped(MINOR_DIGITS[currency] === 0 ? 1500 : 1999, currency)
