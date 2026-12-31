import react from '@vitejs/plugin-react'
import { defineConfig } from 'vitest/config'

export default defineConfig({
  plugins: [react()],
  server: {
    proxy: Object.fromEntries(['/api', '/auth', '/swagger-ui', '/v3/api-docs'].map((path) =>
      [path, { target: 'http://localhost:3000' }])),
  },
  build: {
    rollupOptions: { output: { manualChunks: {
      charts: ['recharts'],
      react: ['react', 'react-dom', 'react-router-dom'],
    } } },
  },
  test: { environment: 'jsdom', include: ['src/**/*.test.tsx'] },
})
