import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig({
  plugins: [react()],
  server: {
    // 개발 중에는 같은 출처로 백엔드를 호출한다
    proxy: { '/api': 'http://localhost:8080' },
  },
})
