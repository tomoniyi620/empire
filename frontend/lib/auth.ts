import Cookies from 'js-cookie'
import type { AuthUser } from './types'

const TOKEN_KEY = 'empire_token'
const USER_KEY = 'empire_user'
export const SIGNED_IN_KEY = 'empire_has_signed_in'
const COOKIE_OPTS = { expires: 1, sameSite: 'strict' as const }

export function saveAuth(data: { token: string; username: string; email: string; role: string; department?: string | null; departments?: string[]; roles?: string[]; partyName?: string | null; mustChangePassword?: boolean }) {
  // the installed app opens at /open/: people who have signed in on this device go to their app, others to the website
  try { localStorage.setItem(SIGNED_IN_KEY, '1') } catch { /* private mode */ }
  Cookies.set(TOKEN_KEY, data.token, COOKIE_OPTS)
  Cookies.set(USER_KEY, JSON.stringify({
    username: data.username,
    email: data.email,
    role: data.role,
    department: data.department ?? null,
    departments: data.departments ?? (data.department ? [data.department] : []),
    roles: data.roles ?? (PORTAL_ROLES.includes(data.role) ? [data.role] : []),
    partyName: data.partyName ?? null,
    mustChangePassword: !!data.mustChangePassword,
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

export function isStaff(user: AuthUser | null): boolean {
  return user?.role === 'STAFF'
}

export const PORTAL_ROLES = ['CUSTOMER', 'TECHNICIAN', 'SUPPLIER', 'MARKETER', 'AUTO_CUSTOMER', 'AUTO_CLIENT', 'AUTO_VENDOR', 'AUTO_MARKETER', 'GUARANTOR']

/** Staff and admins who still have a temporary password go to the welcome page first (the super admin never does). */
export function needsWelcome(user: { role?: string; mustChangePassword?: boolean } | null): boolean {
  return !!user?.mustChangePassword && (user.role === 'STAFF' || user.role === 'ADMIN')
}

export function isPortalUser(user: { role?: string } | null): boolean {
  return !!user?.role && PORTAL_ROLES.includes(user.role)
}

/** Every department of a staff user (older sign-ins only stored the main one). */
export function departmentsOf(user: { department?: string | null; departments?: string[] } | null): string[] {
  if (!user) return []
  if (user.departments && user.departments.length) return user.departments
  return user.department ? [user.department] : []
}

/** True when this login also has a portal (customer, marketer, technician ...). */
export function hasPortal(user: { role?: string; roles?: string[] } | null): boolean {
  return isPortalUser(user) || !!user?.roles?.length
}

/** The Automobile business's departments: Automobile (all of it) and its Sales, Finance and Operations. */
export const AUTO_DEPTS = ['AUTOMOBILE', 'AUTO_SALES', 'AUTO_FINANCE', 'AUTO_OPERATIONS']
export const isAutoDept = (d: string) => AUTO_DEPTS.includes(d)

/** Staff who work in the Solar business, or across both (Legal, HR and Compliance; Accounts and Audit). */
export function worksInSolar(user: { role?: string; department?: string | null; departments?: string[] } | null): boolean {
  return user?.role === 'STAFF' && departmentsOf(user).some((d) => !isAutoDept(d))
}

export function worksInAuto(user: { role?: string; department?: string | null; departments?: string[] } | null): boolean {
  return user?.role === 'STAFF' && departmentsOf(user).some(isAutoDept)
}

/** Where a user lands after signing in: portal users to their portal, staff to the app of their main department
 *  (Automobile app or Solar staff app), admins to the admin portal. */
export function homeFor(user: { role?: string; department?: string | null; departments?: string[] } | null): string {
  if (isPortalUser(user)) return '/portal/'
  if (user?.role === 'STAFF') {
    if (!departmentsOf(user).length) return '/staff/'
    return isAutoDept(departmentsOf(user)[0]) ? '/auto/' : '/staff/'
  }
  return '/admin'
}

/** Clears the "change your password" flag after the user picks a new one. */
export function markPasswordChanged() {
  const u = getAuthUser()
  if (!u) return
  Cookies.set(USER_KEY, JSON.stringify({ ...u, mustChangePassword: false }), COOKIE_OPTS)
}
