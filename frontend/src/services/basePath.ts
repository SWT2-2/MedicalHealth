export const appBasePath = resolveAppBasePath(
  import.meta.env.VITE_APP_BASE_PATH || import.meta.env.VITE_BASE_PATH || import.meta.env.BASE_URL || '/',
)

export function resolveAppUrl(path: string) {
  const base = new URL(appBasePath, window.location.origin)
  return new URL(path.replace(/^\/+/, ''), base).toString()
}

function resolveAppBasePath(value: string) {
  const trimmed = value.trim()
  if (trimmed === '.' || trimmed === './') {
    return inferRuntimeBasePath()
  }
  if (/^[a-z][a-z\d+\-.]*:\/\//i.test(trimmed)) {
    try {
      return normalizeAbsolutePath(new URL(trimmed).pathname)
    } catch {
      return '/'
    }
  }
  if (!trimmed || trimmed === '/') return '/'
  return normalizeAbsolutePath(trimmed)
}

function normalizeAbsolutePath(value: string) {
  const withLeadingSlash = value.startsWith('/') ? value : `/${value}`
  return withLeadingSlash.endsWith('/') ? withLeadingSlash : `${withLeadingSlash}/`
}

function inferRuntimeBasePath() {
  const proxyMatch = window.location.pathname.match(/^\/proxy\/\d+(?=\/|$)/)
  if (proxyMatch) {
    return `${proxyMatch[0]}/`
  }
  return '/'
}
