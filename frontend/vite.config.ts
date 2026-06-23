import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

const gatewayPort = process.env.API_GATEWAY_PORT || '8080'
const httpTarget = process.env.VITE_DEV_PROXY_TARGET || process.env.VITE_API_BASE_URL || `http://localhost:${gatewayPort}`
const wsTarget = httpTarget.replace(/^http/, 'ws')
const base = normalizeViteBase(process.env.VITE_ASSET_BASE || process.env.VITE_BASE_PATH || process.env.BASE_URL || '/')
const appBase = normalizeAppBasePath(process.env.VITE_APP_BASE_PATH || process.env.VITE_BASE_PATH || (base === './' ? '/' : base))
const basePrefix = appBase === '/' ? '' : appBase.replace(/\/$/, '')
const proxy: Record<string, { target: string; changeOrigin?: boolean; ws?: boolean; rewrite?: (path: string) => string }> = {
  '/api': {
    target: httpTarget,
    changeOrigin: true,
  },
  '/ws': {
    target: wsTarget,
    ws: true,
  },
}

if (basePrefix) {
  proxy[`${basePrefix}/api`] = {
    target: httpTarget,
    changeOrigin: true,
    rewrite: (path) => path.slice(basePrefix.length),
  }
  proxy[`${basePrefix}/ws`] = {
    target: wsTarget,
    ws: true,
    rewrite: (path) => path.slice(basePrefix.length),
  }
}

function normalizeViteBase(value: string) {
  const trimmed = value.trim()
  if (trimmed === '.' || trimmed === './') return './'
  if (!trimmed || trimmed === '/') return '/'
  if (/^[a-z][a-z\d+\-.]*:\/\//i.test(trimmed)) {
    return trimmed.endsWith('/') ? trimmed : `${trimmed}/`
  }
  const withLeadingSlash = trimmed.startsWith('/') ? trimmed : `/${trimmed}`
  return withLeadingSlash.endsWith('/') ? withLeadingSlash : `${withLeadingSlash}/`
}

function normalizeAppBasePath(value: string) {
  const trimmed = value.trim()
  if (!trimmed || trimmed === '/' || trimmed === '.' || trimmed === './') return '/'
  const withLeadingSlash = trimmed.startsWith('/') ? trimmed : `/${trimmed}`
  return withLeadingSlash.endsWith('/') ? withLeadingSlash : `${withLeadingSlash}/`
}

function codeServerProxyBaseRewrite(basePrefix: string) {
  return {
    name: 'code-server-proxy-base-rewrite',
    configureServer(server: { middlewares: { use: (handler: (req: { url?: string }, res: unknown, next: () => void) => void) => void } }) {
      if (!basePrefix) return
      server.middlewares.use((req, _res, next) => {
        const url = req.url || '/'
        if (url.startsWith(`${basePrefix}/`) || url === basePrefix) {
          next()
          return
        }
        if (url.startsWith('/')) {
          req.url = `${basePrefix}${url}`
        }
        next()
      })
    },
  }
}

// https://vite.dev/config/
export default defineConfig({
  base,
  plugins: [codeServerProxyBaseRewrite(basePrefix), vue()],
  server: {
    proxy,
  },
})
