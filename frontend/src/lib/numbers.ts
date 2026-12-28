import { profile } from '../i18n/i18n.ts'

export const formatNumber = (value: number) => value.toLocaleString(profile().region)

/** 91.9 as "91.9%" in English and "91,9 %" in Spanish. */
export function formatPercent(value: number, decimals = 1): string {
  const digits = { minimumFractionDigits: decimals, maximumFractionDigits: decimals }
  return (value / 100).toLocaleString(profile().region, { style: 'percent', ...digits })
}

export const formatList = (texts: string[]) => new Intl.ListFormat(profile().region).format(texts)
