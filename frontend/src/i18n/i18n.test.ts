import assert from 'node:assert/strict'
import { test } from 'node:test'
import { messages as en } from '../locales/en/messages.ts'
import { messages as es } from '../locales/es/messages.ts'

/** The values and tags inside a compiled text, for example {money} and <0>. */
function parts(message: unknown): string[] {
  if (typeof message === 'string') return message.match(/<\/?\d+\/?>/g) ?? []
  if (!Array.isArray(message)) return []
  return message.flatMap((token) => {
    if (!Array.isArray(token)) return parts(token)
    const [value, , options] = token
    return [`{${value}}`, ...Object.values(options ?? {}).flatMap(parts)]
  })
}

test('each translation keeps the values and tags of the English text', () => {
  assert.deepEqual(Object.keys(es).sort(), Object.keys(en).sort())
  for (const [id, text] of Object.entries(en)) {
    assert.deepEqual(parts(es[id]).sort(), parts(text).sort(), JSON.stringify(es[id]))
  }
})
