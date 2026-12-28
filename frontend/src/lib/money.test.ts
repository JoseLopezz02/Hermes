import assert from 'node:assert/strict'
import { beforeEach, test } from 'node:test'
import { i18n } from '@lingui/core'
import '../i18n/i18n.ts'
import { amountExample, formatMoney, parseMoney, toTyped } from './money.ts'

beforeEach(() => i18n.activate('en'))

test('formats minor units with the digits of each currency', () => {
  assert.equal(formatMoney(10000, 'EUR'), '€100.00')
  assert.equal(formatMoney(5, 'EUR'), '€0.05')
  assert.equal(formatMoney(1500, 'JPY'), '¥1,500')
  assert.equal(formatMoney(3200, 'GBP'), '£32.00')
})

test('keeps every digit of an amount that a double would round', () => {
  assert.equal(formatMoney(9007199254740991, 'EUR'), '€90,071,992,547,409.91')
})

test('reads an amount with a point or a comma', () => {
  assert.equal(parseMoney('19.99', 'EUR'), 1999)
  assert.equal(parseMoney('19,99', 'EUR'), 1999)
  assert.equal(parseMoney(' 40 ', 'EUR'), 4000)
  assert.equal(parseMoney('40.5', 'EUR'), 4050)
  assert.equal(parseMoney('1500', 'JPY'), 1500)
})

test('refuses an amount that is not clear', () => {
  for (const text of ['', 'abc', '-5', '1,500', '1.234,56', '19.999', '1e3', '.5', '99999999999999999']) {
    assert.equal(parseMoney(text, 'EUR'), null, text)
  }
  assert.equal(parseMoney('15.5', 'JPY'), null)
})

test('writes amounts as each language does', () => {
  i18n.activate('es')
  // Intl puts a no-break space before the symbol
  assert.equal(formatMoney(123456789, 'EUR'), '1.234.567,89\u00a0€')
  assert.equal(toTyped(1999, 'EUR'), '19,99')
  assert.equal(amountExample('JPY'), '1500')
})

test('what the refund form shows is read back as the same amount, in every language', () => {
  for (const locale of ['en', 'es']) {
    i18n.activate(locale)
    for (const amount of [1, 10, 99, 100, 1999, 123456]) {
      assert.equal(parseMoney(toTyped(amount, 'EUR'), 'EUR'), amount)
    }
  }
})
