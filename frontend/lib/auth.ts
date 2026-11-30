import Cookies from 'js-cookie'
import type { AuthUser } from './types'

const TOKEN_KEY = 'empire_token'
const USER_KEY = 'empire_user'
const COOKIE_OPTS = { expires: 1, sameSite: 'strict' as const }

export function saveAuth(data: { token: string; username: string; email: string; role: string }) {
  Cookies.set(TOKEN_KEY, data.token, COOKIE_OPTS)
  Cookies.set(USER_KEY, JSON.stringify({
    username: data.username,
    email: data.email,
    role: data.role,
    token: data.token,
  }), COOKIE_OPTS)
}

export function clearAuth() {
  Cookies.remove(TOKEN_KEY)
  Cookies.remove(USER_KEY)
}

export function getAuthUser(): AuthUser | null {
  if (typeof window === 'undefined') return null
  const raw = Cookies.get(USER_KEY)
  if (!raw) return null
  try {
    return JSON.parse(raw) as AuthUser
  } catch {
    return null
  }
}

export function getToken(): string | undefined {
  return Cookies.get(TOKEN_KEY)
}

export function isAdmin(user: AuthUser | null): boolean {
  return user?.role === 'ADMIN' || user?.role === 'SUPER_ADMIN'
}

export function isSuperAdmin(user: AuthUser | null): boolean {
  return user?.role === 'SUPER_ADMIN'
}
