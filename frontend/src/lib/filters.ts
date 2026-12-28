import type { Currency, PaymentFilters, PaymentStatus } from '../api/types.ts'
import { CURRENCIES } from './money.ts'
import { GROUPS, STATUSES, statusesOf, type Group } from './status.ts'

/** The filters live in the address bar, so Back, reload and a shared link keep them. */
export type UrlFilters = Omit<PaymentFilters, 'statuses'> & {
  /** The open tab, or null for "All". */
  group: Group | null
  /** The statuses picked inside the tab. Empty means all of the tab. */
  picked: PaymentStatus[]
}

/** The address can be typed by hand, so a value that makes no sense is ignored. */
export function readFilters(params: URLSearchParams): UrlFilters {
  const text = (name: string) => params.get(name) || undefined
  const day = (name: string) => (/^\d{4}-\d{2}-\d{2}$/.test(params.get(name) ?? '') ? params.get(name)! : undefined)
  const amount = (name: string) => (/^\d{1,15}$/.test(params.get(name) ?? '') ? Number(params.get(name)) : undefined)

  const group = GROUPS.find((id) => id === params.get('group')) ?? null
  const choices = group ? statusesOf(group) : STATUSES
  const currency = CURRENCIES.find((code) => code === params.get('currency')) as Currency | undefined

  return {
    group,
    picked: choices.filter((status) => params.getAll('status').includes(status)),
    currency,
    acquirer: text('acquirer'),
    from: day('from'),
    to: day('to'),
    // 1000 is €10.00 or ¥1,000: without a currency, a limit has no meaning
    minAmount: currency && amount('minAmount'),
    maxAmount: currency && amount('maxAmount'),
    q: text('q'),
  }
}

/** The backend knows statuses, not tabs. */
export function toApi({ group, picked, ...rest }: UrlFilters): PaymentFilters {
  return { ...rest, statuses: picked.length > 0 || !group ? picked : statusesOf(group) }
}

export function hasFilters(filters: UrlFilters): boolean {
  const { group: _, picked, ...rest } = filters
  return picked.length > 0 || Object.values(rest).some((value) => value !== undefined)
}
