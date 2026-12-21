'use client'
import { usePathname } from 'next/navigation'

/** The app a shared screen is shown in: '/auto' (Automobile) or '/staff' (Solar Operations). */
export function useAppBase(): '/auto' | '/staff' {
  const p = usePathname() || ''
  return p.startsWith('/auto') ? '/auto' : '/staff'
}

/** Automobile portal logins: car buyers, fleet clients (car owners) and fleet operators (vendors). */
export const isAutoRole = (role?: string | null) => !!role && role.startsWith('AUTO_')

/** In the Automobile app, staff screens show only Automobile portal users; in the solar app, only solar ones. */
export function usePortalRoleFilter(): (role?: string | null) => boolean {
  const auto = useAppBase() === '/auto'
  return (role) => isAutoRole(role) === auto
}
