import assert from 'node:assert/strict'
import { beforeEach, test } from 'node:test'
import { i18n } from '@lingui/core'
import '../i18n/i18n.ts'
import { addDays, dayOf, formatAge, formatDateTime, formatShortDateTime, formatTime } from './dates.ts'

const MADRID = 'Europe/Madrid'

beforeEach(() => i18n.activate('en'))

test('shows an instant in the time zone of the merchant', () => {
  assert.equal(formatDateTime('2026-12-11T14:05:00Z', MADRID), '11 Dec 2026, 15:05')
  assert.equal(formatTime('2026-12-11T14:05:03Z', MADRID), '15:05:03')
  assert.equal(formatTime('2026-12-10T23:00:00Z', MADRID), '00:00:00')
})

test('the list leaves out the year only when it is this one', () => {
  const now = new Date('2026-12-27T10:00:00Z')
  assert.equal(formatShortDateTime('2026-12-11T14:05:00Z', MADRID, now), '11 Dec, 15:05')
  assert.equal(formatShortDateTime('2025-12-11T14:05:00Z', MADRID, now), '11 Dec 2025, 15:05')
})

test('the day changes at midnight of the merchant, not of UTC', () => {
  assert.equal(dayOf(new Date('2026-12-10T23:30:00Z'), MADRID), '2026-12-11')
  assert.equal(dayOf(new Date('2026-12-10T23:30:00Z'), 'UTC'), '2026-12-10')
})

test('adds days over the end of a month and a change of the clock', () => {
  assert.equal(addDays('2026-12-31', 1), '2027-01-01')
  assert.equal(addDays('2026-03-30', -2), '2026-03-28')
})

test('says how long something has waited', () => {
  const now = new Date('2026-12-11T14:14:00Z')
  assert.equal(formatAge('2026-12-11T13:32:00Z', now), '42 min')
  assert.equal(formatAge('2026-12-11T09:00:00Z', now), '5 h')
  assert.equal(formatAge('2026-12-10T13:00:00Z', now), '1 day')
  assert.equal(formatAge('2026-12-05T14:00:00Z', now), '6 days')
})

test('writes dates as each language does, also after changing it', () => {
  const now = new Date('2026-12-27T10:00:00Z')
  assert.equal(formatShortDateTime('2026-12-11T14:05:00Z', MADRID, now), '11 Dec, 15:05')
  i18n.activate('es')
  assert.equal(formatShortDateTime('2026-12-11T14:05:00Z', MADRID, now), '11 dic, 15:05')
  assert.equal(formatAge('2026-12-20T10:00:00Z', now), '7 días')
  assert.equal(dayOf(now, MADRID), '2026-12-27')
})
