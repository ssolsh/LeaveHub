import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

// 화면은 5173, 백엔드는 8080. /api 요청은 백엔드로 넘긴다.
export default defineConfig({
  plugins: [react()],
  server: { port: 5173, proxy: { '/api': 'http://localhost:8080' } },
})
