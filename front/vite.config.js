import vue from '@vitejs/plugin-vue'
import { defineConfig } from 'vite'

// https://vite.dev/config/
export default defineConfig({
  devtools: {
    // Remove this `apply` property to enable devtools for build as well
    apply: 'serve',
  },
  plugins: [vue()],
  server: {
    // 브라우저는 5173만 보게 하고 API·이미지는 개발 서버가 8080으로 넘긴다.
    // 같은 출처가 되므로 백엔드에 CORS 설정이 필요 없다. (배포 때는 nginx 등에서 같은 역할)
    proxy: {
      '/api': 'http://localhost:8080',
      '/images': 'http://localhost:8080',
    },
  },
})
