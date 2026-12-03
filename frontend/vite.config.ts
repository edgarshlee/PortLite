import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig({
  plugins: [react()],
  server: {
    // 개발 중에는 같은 출처로 백엔드를 호출한다. 다른 워크트리를 함께 띄울 때는 API_PROXY로 백엔드 주소를 바꾼다
    proxy: { '/api': process.env.API_PROXY ?? 'http://localhost:8080' },
  },
})
