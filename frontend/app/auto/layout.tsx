'use client'

import SiteShare from '@/components/SiteShare'
import InstallAppCard from '@/components/InstallApp'
import { useEffect, useState } from 'react'
import { useRouter, usePathname } from 'next/navigation'
import Link from 'next/link'
import NotificationBell from '@/components/NotificationBell'
import TalkIcon from '@/components/talk/TalkIcon'
import MailIcon from '@/components/mail/MailIcon'
import StaffAssistant from '@/components/StaffAssistant'
import { CalendarClock, FileBarChart, Home, Inbox, LayoutGrid, LogOut, Settings2 } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import { getStaffUnread } from '@/lib/portal'
import toast from 'react-hot-toast'
import { getAuthUser, clearAuth, departmentsOf, hasPortal, isAutoDept, worksInAuto, worksInSolar, needsWelcome } from '@/lib/auth'
import { logout } from '@/lib/api'
import type { AuthUser } from '@/lib/types'
import { cn } from '@/lib/utils'
import { useSiteImages } from '@/lib/siteImages'
import Tagline from '@/components/Tagline'
import { appWidth } from '@/lib/screen'

const AUTO_DEPT_LABEL: Record<string, string> = { AUTOMOBILE: 'All Automobile departments', AUTO_SALES: 'Sales', AUTO_FINANCE: 'Finance', AUTO_OPERATIONS: 'Operations' }

/** Automobile app: laid out like the Solar Operations app (/staff/), for admins and Automobile staff. */
export default function AutoLayout({ children }: { children: React.ReactNode }) {
  const img = useSiteImages()
  const router = useRouter()
  const pathname = usePathname()
  const [user, setUser] = useState<AuthUser | null>(null)

  useEffect(() => {
    const u = getAuthUser()
    if (!u) { router.replace('/login'); return }
    const allowed = u.role === 'ADMIN' || u.role === 'SUPER_ADMIN' || worksInAuto(u)
    if (!allowed) { router.replace(u.role === 'STAFF' ? '/staff/' : '/portal/'); return }
    if (needsWelcome(u)) { router.replace('/welcome/'); return }
    setUser(u)
  }, [router])

  const { data: unread } = useQuery({ queryKey: ['staff-unread'], queryFn: getStaffUnread, enabled: !!user, refetchInterval: 60_000 })

  async function handleLogout() {
    await logout().catch(() => {})
    clearAuth()
    toast.success('Signed out')
    router.push('/login')
  }

  if (!user) {
    return <div className="min-h-screen bg-empire-cream flex items-center justify-center text-gray-500 text-sm">Loading…</div>
  }

  const admin = user.role === 'ADMIN' || user.role === 'SUPER_ADMIN'
  const tabs = [
    { href: '/auto/', label: 'Home', icon: Home, match: (p: string) => p === '/auto' || p === '/auto/' },
    { href: '/auto/tabs/', label: 'Tabs', icon: LayoutGrid, match: (p: string) => p.startsWith('/auto/tabs') || p.startsWith('/auto/sheet') || p.startsWith('/auto/print')
      || p.startsWith('/auto/receipts') || p.startsWith('/auto/vouchers') || p.startsWith('/auto/statements') },
    // the company's own bank loans stay with admins
    ...(admin ? [{ href: '/auto/loans/', label: 'Loans', icon: CalendarClock, match: (p: string) => p.startsWith('/auto/loans') }] : []),
    { href: '/auto/reports/', label: 'Reports', icon: FileBarChart, match: (p: string) => p.startsWith('/auto/report') },
    { href: '/auto/portal/', label: 'Portals', icon: Inbox, badge: Number(unread || 0),
      match: (p: string) => p.startsWith('/auto/portal') || p.startsWith('/auto/messages') },
    ...(admin ? [{ href: '/auto/settings/', label: 'Settings', icon: Settings2, match: (p: string) => p.startsWith('/auto/settings') }] : []),
  ]

  return (
    <div className="min-h-screen bg-empire-cream pb-20 print:bg-white print:pb-0" style={{ paddingBottom: 'calc(5rem + env(safe-area-inset-bottom))' }}>
      <header className="sticky top-0 z-30 bg-empire-navy text-white print:hidden" style={{ paddingTop: 'env(safe-area-inset-top)' }}>
        <div className={cn(appWidth(pathname), 'mx-auto flex items-center justify-between px-4 h-14')}>
          <Link href="/auto/" className="flex items-center gap-2 min-w-0">
            <span className="w-9 h-9 rounded-full bg-white flex items-center justify-center shrink-0 overflow-hidden">
              <img src={img('emblem')} alt="" className="w-8 h-8 object-contain" />
            </span>
            <span className="leading-tight min-w-0">
              <span className="block font-heading font-semibold text-sm truncate">Empire Automobile</span>
              <span className="block text-[11px] text-gray-300 truncate">
                {admin ? 'Car trading, fleet and loans' : departmentsOf(user).filter(isAutoDept).map((d) => AUTO_DEPT_LABEL[d] || d).join(', ')} · {user.username}
              </span>
            </span>
          </Link>
          {/* on a phone the switch links get their own row, so the header never runs off the screen */}
          <div className="flex items-center gap-0.5 shrink-0">
            <div className="hidden sm:flex items-center gap-0.5">
              {admin && <Link href="/admin" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">Admin</Link>}
              {(admin || worksInSolar(user)) && <Link href="/staff/" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">Solar</Link>}
              {(admin || worksInSolar(user)) && <Link href="/auto/" aria-current="page" className="tap text-xs font-semibold text-empire-gold px-1.5 py-1">Automobile</Link>}
              {hasPortal(user) && <Link href="/portal/" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">My portal</Link>}
              <Link href="/" aria-label="Website" title="Go to the website (you stay signed in)" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">Website</Link>
              <Link href="/staff/account/" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">My account</Link>
            </div>
            <SiteShare withDocs />
            <MailIcon base="/auto" />
            <TalkIcon base="/auto" />
            <NotificationBell home="/auto/" />
            <button onClick={handleLogout} aria-label="Sign out" className="p-2 text-gray-300 hover:text-empire-gold"><LogOut size={18} /></button>
          </div>
        </div>
        <div className="sm:hidden flex items-center gap-1 overflow-x-auto px-3 pb-1 -mt-1">
          {admin && <Link href="/admin" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">Admin</Link>}
          {(admin || worksInSolar(user)) && <Link href="/staff/" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">Solar</Link>}
          {(admin || worksInSolar(user)) && <Link href="/auto/" aria-current="page" className="tap text-xs font-semibold text-empire-gold px-1.5 py-1">Automobile</Link>}
          {hasPortal(user) && <Link href="/portal/" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">My portal</Link>}
          <Link href="/" aria-label="Website" title="Go to the website (you stay signed in)" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">Website</Link>
              <Link href="/staff/account/" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">My account</Link>
        </div>
      </header>

      <main className={cn(appWidth(pathname), 'mx-auto px-3 py-4 print:max-w-none print:p-0')}><InstallAppCard who="your work" />{children}<Tagline variant="app" className="pt-8 pb-2" /></main>
      <StaffAssistant />

      <nav className="fixed bottom-0 inset-x-0 z-30 bg-white border-t border-gray-200 print:hidden" style={{ paddingBottom: 'env(safe-area-inset-bottom)' }}>
        <div className={cn(appWidth(pathname), 'mx-auto flex')}>
          {tabs.map(({ href, label, icon: Icon, match, ...t }) => {
            const badge = 'badge' in t ? Number(t.badge) : 0
            return (
              <Link key={href} href={href}
                className={cn('relative flex-1 flex flex-col items-center gap-0.5 py-2 text-[11px]',
                  match(pathname) ? 'text-empire-gold-dark font-semibold' : 'text-gray-500')}>
                <Icon size={20} />
                {label}
                {badge > 0 && <span className="absolute top-1 left-1/2 ml-2 min-w-[16px] h-[16px] rounded-full bg-red-600 text-white text-[10px] flex items-center justify-center px-1">{badge}</span>}
              </Link>
            )
          })}
        </div>
      </nav>
    </div>
  )
}
