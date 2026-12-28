import { lingui } from '@lingui/vite-plugin'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  // Lingui's plugin turns the `t`, `msg` and `<Trans>` macros into code
  plugins: [lingui({ macroTransform: true }), react()],
  server: {
    proxy: {
      // Forward API calls to the Spring Boot backend during development. The last slash keeps /api-keys, a page, here.
      // Docker Compose sets BACKEND_URL, because there the backend is another container.
      '/api/': process.env.BACKEND_URL ?? 'http://localhost:8080',
    },
  },
})
