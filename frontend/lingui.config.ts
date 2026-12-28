import { defineConfig } from '@lingui/cli'

/** `make extract` and `make compile` use this. A new language also needs its profile in src/i18n/i18n.ts. */
export default defineConfig({
  sourceLocale: 'en',
  locales: ['en', 'es'],
  catalogs: [
    {
      path: '<rootDir>/src/locales/{locale}/messages',
      include: ['<rootDir>/src'],
      exclude: ['**/locales/**', '**/*.test.ts'],
    },
  ],
  compileNamespace: 'ts',
})
