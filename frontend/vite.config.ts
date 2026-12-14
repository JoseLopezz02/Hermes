import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  server: {
    proxy: {
      // Forward API calls to the Spring Boot backend during development.
      // Docker Compose sets BACKEND_URL, because there the backend is another container.
      '/api': process.env.BACKEND_URL ?? 'http://localhost:8080',
    },
  },
})
