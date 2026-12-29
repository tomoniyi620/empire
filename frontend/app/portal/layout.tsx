'use client'

import SiteShare from '@/components/SiteShare'
import InstallAppCard from '@/components/InstallApp'
import NotificationBell from '@/components/NotificationBell'
import TalkIcon from '@/components/talk/TalkIcon'
import { useEffect, useState } from 'react'
import { useRouter } from 'next/navigation'
import Link from 'next/link'
import { Car, CarFront, KeyRound, LogOut, Megaphone, Package, ShieldCheck, Sun, Truck, Wrench, type LucideIcon } from 'lucide-react'
import { clearAuth, getAuthUser, hasPortal, homeFor } from '@/lib/auth'
import { logout } from '@/lib/api'
import type { AuthUser } from '@/lib/types'
import { ChoosePassword } from './ui'
import { useSiteImages } from '@/lib/siteImages'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { getActingName, getActingRole, getOverview, setActingName, setActingRole } from '@/lib/portal'
import Tagline from '@/components/Tagline'

const ROLE_TITLE: Record<string, string> = {
  CUSTOMER: 'Customer portal', TECHNICIAN: 'Technician portal', SUPPLIER: 'Supplier portal', MARKETER: 'Marketer portal',
  AUTO_CUSTOMER: 'Empire Automobile', AUTO_CLIENT: 'Empire Automobile: my cars', AUTO_VENDOR: 'Empire Automobile: fleet operator', AUTO_MARKETER: 'Empire Automobile: marketer',
  GUARANTOR: 'Guarantor portal',
}

const ROLE_SHORT: Record<string, string> = {
  CUSTOMER: 'Solar customer', TECHNICIAN: 'Technician', SUPPLIER: 'Supplier', MARKETER: 'Solar marketer',
  AUTO_CUSTOMER: 'Car buyer', AUTO_CLIENT: 'Car owner', AUTO_VENDOR: 'Fleet operator', AUTO_MARKETER: 'Auto marketer',
  GUARANTOR: 'Guarantor',
}

const ROLE_ICON: Record<string, LucideIcon> = {
  CUSTOMER: Sun, TECHNICIAN: Wrench, SUPPLIER: Package, MARKETER: Megaphone,
  AUTO_CUSTOMER: Car, AUTO_CLIENT: CarFront, AUTO_VENDOR: Truck, AUTO_MARKETER: Megaphone,
  GUARANTOR: ShieldCheck,
}

export default function PortalLayout({ children }: { children: React.ReactNode }) {
  const img = useSiteImages()
  const router = useRouter()
  const qc = useQueryClient()
  const [tab, setTab] = useState<string | null>(null)
  const [user, setUser] = useState<AuthUser | null>(null)

  useEffect(() => {
    const u = getAuthUser()
    if (!u) { router.replace('/login'); return }
    if (!hasPortal(u)) { router.replace(homeFor(u)); return }
    setUser(u)
  }, [router])

  useEffect(() => {
    if ('serviceWorker' in navigator) navigator.serviceWorker.register('/sw.js').catch(() => {})
  }, [])

  // the Automobile business shows its own contact details (Automobile settings)
  const { data: o } = useQuery({ queryKey: ['portal-me'], queryFn: getOverview, enabled: !!user && !user.mustChangePassword })
  const st = o?.business === 'AUTOMOBILE' ? o.settings : null
  const roles: string[] = o?.roles || user?.roles || []
  const acting = tab || o?.role || getActingRole() || user?.role || ''
  const multi = roles.length > 1
  const names: string[] = o?.names || []
  const [nameTab, setNameTab] = useState<string | null>(null)
  const actingName = nameTab || o?.partyName || getActingName() || ''

  // Opened from a notification for one of their portals (?as=ROLE): show that tab
  useEffect(() => {
    if (!user || !roles.length) return
    const url = new URL(window.location.href)
    const want = url.searchParams.get('as')
    if (!want) return
    url.searchParams.delete('as')
    window.history.replaceState(window.history.state, '', url.pathname + url.search + url.hash)
    if (roles.includes(want) && want !== acting) {
      setActingRole(want)
      setTab(want)
      qc.removeQueries({ predicate: (q) => q.queryKey[0] !== 'notice-count' })
    }
  }, [user, roles.join(','), acting]) // eslint-disable-line react-hooks/exhaustive-deps

  /** Switch portal tab: every portal screen depends on the role, so its data is fetched again. */
  function viewAs(role: string) {
    if (role === acting) return
    setActingRole(role)
    setTab(role)
    qc.removeQueries()
    router.push('/portal/')
    window.scrollTo(0, 0)
  }

  /** Switch between the names coupled in this role (their own account, their school's). */
  function viewName(name: string) {
    if (name === actingName) return
    setActingName(name)
    setNameTab(name)
    qc.removeQueries()
    router.push('/portal/')
    window.scrollTo(0, 0)
  }

  async function signOut() {
    await logout().catch(() => {})
    clearAuth()
    router.push('/login')
  }

  if (!user) return <div className="min-h-screen bg-empire-cream flex items-center justify-center text-sm text-gray-500">Loading…</div>

  return (
    <div className="min-h-screen bg-empire-cream">
      <header className="sticky top-0 z-30 bg-empire-navy text-white" style={{ paddingTop: 'env(safe-area-inset-top)' }}>
        <div className="max-w-3xl mx-auto flex items-center justify-between px-4 h-14">
          <Link href="/portal/" className="flex items-center gap-2 min-w-0">
            <span className="w-9 h-9 rounded-full bg-white flex items-center justify-center shrink-0 overflow-hidden">
              <img src={img('emblem')} alt="" className="w-8 h-8 object-contain" />
            </span>
            <span className="leading-tight min-w-0">
              <span className="block font-heading font-semibold text-sm">{multi ? 'My Empire portal' : ROLE_TITLE[acting] || 'Portal'}</span>
              <span className="block text-[11px] text-gray-300 truncate">{o?.partyName || user.partyName || user.username}</span>
            </span>
          </Link>
          <div className="flex items-center">
            {o?.staffApp && <Link href={homeFor(user)} className="text-xs text-gray-300 px-2 py-1 hover:text-empire-gold">Staff app</Link>}
            <Link href="/" aria-label="Website" title="Go to the website (you stay signed in)" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">Website</Link>
            <SiteShare />
            <TalkIcon base="/portal" />
            <NotificationBell home="/portal/" />
            <Link href="/portal/password/" aria-label="Change password" className="p-2 text-gray-300 hover:text-empire-gold"><KeyRound size={18} /></Link>
            <button onClick={signOut} aria-label="Sign out" className="p-2 text-gray-300 hover:text-empire-gold"><LogOut size={18} /></button>
          </div>
        </div>
        {multi && !user.mustChangePassword && (
          <nav className="max-w-3xl mx-auto px-2 flex overflow-x-auto" role="tablist" aria-label="Your portals">
            {roles.map((r) => {
              const Icon = ROLE_ICON[r] || Sun
              const on = r === acting
              return (
                <button key={r} role="tab" aria-selected={on} onClick={() => viewAs(r)}
                  className={`flex-1 min-w-[6.5rem] shrink-0 flex items-center justify-center gap-1.5 px-3 py-2.5 text-xs font-medium border-b-[3px] transition-colors ${
                    on ? 'border-empire-gold text-white' : 'border-transparent text-gray-300 hover:text-white'}`}>
                  <Icon size={15} aria-hidden="true" className={on ? 'text-empire-gold' : ''} />
                  <span className="whitespace-nowrap">{ROLE_SHORT[r] || r}</span>
                </button>
              )
            })}
          </nav>
        )}
        {names.length > 1 && !user.mustChangePassword && (
          <div className="max-w-3xl mx-auto px-3 pb-2 flex gap-1.5 overflow-x-auto" role="tablist" aria-label="Your names">
            {names.map((n) => {
              const on = n.toLowerCase() === actingName.toLowerCase()
              return (
                <button key={n} role="tab" aria-selected={on} onClick={() => viewName(n)}
                  className={`shrink-0 rounded-full px-3 py-1 text-xs font-medium border ${on ? 'bg-empire-gold text-empire-navy border-empire-gold' : 'border-gray-500 text-gray-200 hover:text-white'}`}>
                  {n}
                </button>
              )
            })}
          </div>
        )}
      </header>
      <main className="max-w-3xl mx-auto px-3 py-4" style={{ paddingBottom: 'calc(1.5rem + env(safe-area-inset-bottom))' }}>
        {user.mustChangePassword ? <ChoosePassword needCurrent={false} onDone={() => setUser({ ...user, mustChangePassword: false })} /> : <div key={acting + '|' + actingName}><InstallAppCard who="your account, documents and messages" />{children}</div>}
        <Tagline variant="app" className="pt-8 pb-2" />
      </main>
      <footer className="max-w-3xl mx-auto px-4 pb-6 text-[11px] text-gray-500">
        {st
          ? [st.companyName, st.rcNumber, st.phone && `Call or chat ${st.phone}`, st.email].filter(Boolean).join(' · ')
          : 'Empire International Limited · RC 1224024 · Call or chat 09066059936 · info@empireinvestmentsintl.com'}
      </footer>
    </div>
  )
}
