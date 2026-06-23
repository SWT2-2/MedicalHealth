import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

const gatewayPort = process.env.API_GATEWAY_PORT || '8080'
const httpTarget = process.env.VITE_DEV_PROXY_TARGET || process.env.VITE_API_BASE_URL || `http://localhost:${gatewayPort}`
const wsTarget = httpTarget.replace(/^http/, 'ws')

// https://vite.dev/config/
export default defineConfig({
  plugins: [vue()],
  server: {
    proxy: {
      '/api': {
        target: httpTarget,
        changeOrigin: true,
      },
      '/ws': {
        target: wsTarget,
        ws: true,
      },
    },
  },
})
