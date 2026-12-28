import type { Day, Instant } from '../api/types.ts'
import { profile } from '../i18n/i18n.ts'

const formats = new Map<string, Intl.DateTimeFormat>()

/** Making a formatter is slow, and a table needs the same one in every row. */
function format(timeZone: string, name: string, options: Intl.DateTimeFormatOptions): Intl.DateTimeFormat {
  const { region } = profile()
  const key = `${name} ${timeZone} ${region}`
  let found = formats.get(key)
  if (!found) {
    found = new Intl.DateTimeFormat(region, { ...options, timeZone })
    formats.set(key, found)
  }
  return found
}

const TIME: Intl.DateTimeFormatOptions = { hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }

/** 11 Dec 2026, 15:05, or 11 dic 2026, 15:05 */
export const formatDateTime = (at: Instant, timeZone: string) =>
  format(timeZone, 'date-time', { day: 'numeric', month: 'short', year: 'numeric', ...TIME }).format(new Date(at))

/** 11 Dec, 15:05, for the list. The year appears only when it isn't this one. */
export function formatShortDateTime(at: Instant, timeZone: string, now = new Date()): string {
  const year = format(timeZone, 'year', { year: 'numeric' })
  const date = new Date(at)
  if (year.format(date) !== year.format(now)) return formatDateTime(at, timeZone)
  return format(timeZone, 'short', { day: 'numeric', month: 'short', ...TIME }).format(date)
}

/** 15:05:03 */
export const formatTime = (at: Instant, timeZone: string) =>
  format(timeZone, 'time', { ...TIME, second: '2-digit' }).format(new Date(at))

/** 11 Dec. A day has no time zone, so it is read and written in UTC. */
export const formatDay = (day: Day) =>
  format('UTC', 'day', { day: 'numeric', month: 'short' }).format(new Date(`${day}T00:00:00Z`))

export function dayOf(at: Date, timeZone: string): Day {
  const parts = format(timeZone, 'parts', { year: 'numeric', month: '2-digit', day: '2-digit' }).formatToParts(at)
  const part = (type: string) => parts.find((p) => p.type === type)?.value
  return `${part('year')}-${part('month')}-${part('day')}`
}

export function addDays(day: Day, days: number): Day {
  const date = new Date(`${day}T00:00:00Z`)
  date.setUTCDate(date.getUTCDate() + days)
  return date.toISOString().slice(0, 10)
}

/** How long ago: 42 min, 5 h, 6 days. */
export function formatAge(since: Instant, now = new Date()): string {
  const minutes = Math.max(0, Math.floor((now.getTime() - new Date(since).getTime()) / 60_000))
  if (minutes < 60) return `${minutes} min`
  const hours = Math.floor(minutes / 60)
  if (hours < 24) return `${hours} h`
  const days = Math.floor(hours / 24)
  return days.toLocaleString(profile().region, { style: 'unit', unit: 'day', unitDisplay: 'long' })
}
