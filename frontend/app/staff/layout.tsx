'use client'

import MailIcon from '@/components/mail/MailIcon'
import SiteShare from '@/components/SiteShare'
import InstallAppCard from '@/components/InstallApp'
import { useEffect, useState } from 'react'
import { useRouter, usePathname } from 'next/navigation'
import Link from 'next/link'
import NotificationBell from '@/components/NotificationBell'
import TalkIcon from '@/components/talk/TalkIcon'
import StaffAssistant from '@/components/StaffAssistant'
import { Calculator, FileBarChart, Home, Inbox, LayoutGrid, LogOut, MessageCircle, Settings2 } from 'lucide-react'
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

const DEPT_LABEL: Record<string, string> = { SALES: 'Sales', FINANCE: 'Finance', OPERATIONS: 'Operations', LEGAL_HR: 'Legal, HR and Compliance', AUTOMOBILE: 'Automobile (all)', AUTO_SALES: 'Automobile Sales', AUTO_FINANCE: 'Automobile Finance', AUTO_OPERATIONS: 'Automobile Operations', ACCOUNTS: 'Accounts and Audit', SAFETY: 'Health, Safety and Environment' }

export default function StaffLayout({ children }: { children: React.ReactNode }) {
  const img = useSiteImages()
  const router = useRouter()
  const pathname = usePathname()
  const [user, setUser] = useState<AuthUser | null>(null)

  useEffect(() => {
    const u = getAuthUser()
    if (!u) { router.replace('/login'); return }
    if (u.role !== 'STAFF' && u.role !== 'ADMIN' && u.role !== 'SUPER_ADMIN') { router.replace('/portal/'); return }
    if (needsWelcome(u)) { router.replace('/welcome/'); return }
    // Automobile-only staff work in the Automobile app; the shared portal and message pages there reuse these screens
    if (u.role === 'STAFF' && !worksInSolar(u) && worksInAuto(u)) {
      // an email notice links to /staff/email/: open the same email in the Automobile app
      const p = window.location.pathname
      router.replace(p.startsWith('/staff/email') ? '/auto/email/' + window.location.search : '/auto/'); return
    }
    setUser(u)
  }, [router])

  // Installable app: register the service worker once
  useEffect(() => {
    if (typeof window !== 'undefined' && 'serviceWorker' in navigator) {
      navigator.serviceWorker.register('/sw.js').catch(() => {})
    }
  }, [])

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
    { href: '/staff/', label: 'Home', icon: Home, match: (p: string) => p === '/staff' || p === '/staff/' },
    { href: '/staff/tabs/', label: 'Tabs', icon: LayoutGrid, match: (p: string) => p.startsWith('/staff/tabs') || p.startsWith('/staff/sheet') },
    { href: '/staff/simulator/', label: 'Tools', icon: Calculator, match: (p: string) => p.startsWith('/staff/simulator') },
    ...(admin || departmentsOf(user).includes('FINANCE') || departmentsOf(user).includes('ACCOUNTS')
      ? [{ href: '/staff/reports/', label: 'Reports', icon: FileBarChart, match: (p: string) => p.startsWith('/staff/report') || p.startsWith('/staff/items') }]
      : []),
    { href: '/staff/portal/', label: 'Portals', icon: Inbox, match: (p: string) => p.startsWith('/staff/portal') },
    ...(admin ? [{ href: '/staff/settings/', label: 'Settings', icon: Settings2, match: (p: string) => p.startsWith('/staff/settings') }] : []),
  ]

  return (
    <div className="min-h-screen bg-empire-cream pb-20 print:bg-white print:pb-0" style={{ paddingBottom: 'calc(5rem + env(safe-area-inset-bottom))' }}>
      <header className="sticky top-0 z-30 bg-empire-navy text-white print:hidden" style={{ paddingTop: 'env(safe-area-inset-top)' }}>
        <div className={cn(appWidth(pathname), 'mx-auto flex items-center justify-between px-4 h-14')}>
          <Link href="/staff/" className="flex items-center gap-2 min-w-0">
            <span className="w-9 h-9 rounded-full bg-white flex items-center justify-center shrink-0 overflow-hidden">
              <img src={img('emblem')} alt="" className="w-8 h-8 object-contain" />
            </span>
            <span className="leading-tight min-w-0">
              <span className="block font-heading font-semibold text-sm truncate">Empire International</span>
              <span className="block text-[11px] text-gray-300 truncate">
                {admin ? 'All departments' : departmentsOf(user).filter((d) => !isAutoDept(d)).map((d) => DEPT_LABEL[d] || d).join(', ') || 'No department'} · {user.username}
              </span>
            </span>
          </Link>
          {/* on a phone the switch links get their own row, so the header never runs off the screen */}
          <div className="flex items-center gap-0.5 shrink-0">
            <div className="hidden sm:flex items-center gap-0.5">
              {admin && <Link href="/admin" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">Admin</Link>}
              {(admin || worksInAuto(user)) && <Link href="/staff/" aria-current="page" className="tap text-xs font-semibold text-empire-gold px-1.5 py-1">Solar</Link>}
              {(admin || worksInAuto(user)) && <Link href="/auto/" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">Automobile</Link>}
              {hasPortal(user) && <Link href="/portal/" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">My portal</Link>}
              <Link href="/" aria-label="Website" title="Go to the website (you stay signed in)" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">Website</Link>
              <Link href="/staff/account/" title="My account: password and signature" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">My account</Link>
            </div>
            <SiteShare withDocs />
            <TalkIcon base="/staff" />
            <MailIcon />
            <MessagesIcon />
            <NotificationBell home="/staff/" />
            <button onClick={handleLogout} aria-label="Sign out" className="p-2 text-gray-300 hover:text-empire-gold"><LogOut size={18} /></button>
          </div>
        </div>
        <div className="sm:hidden flex items-center gap-1 overflow-x-auto px-3 pb-1 -mt-1">
          {admin && <Link href="/admin" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">Admin</Link>}
          {(admin || worksInAuto(user)) && <Link href="/staff/" aria-current="page" className="tap text-xs font-semibold text-empire-gold px-1.5 py-1">Solar</Link>}
          {(admin || worksInAuto(user)) && <Link href="/auto/" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">Automobile</Link>}
          {hasPortal(user) && <Link href="/portal/" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">My portal</Link>}
          <Link href="/" aria-label="Website" title="Go to the website (you stay signed in)" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">Website</Link>
          <Link href="/staff/account/" className="tap text-xs text-gray-300 px-1.5 py-1 hover:text-empire-gold">My account</Link>
        </div>
      </header>

      <main className={cn(appWidth(pathname), 'mx-auto px-3 py-4 print:max-w-none print:p-0')}><InstallAppCard who="your work" />{children}<Tagline variant="app" className="pt-8 pb-2" /></main>
      <StaffAssistant />

      <nav className="fixed bottom-0 inset-x-0 z-30 bg-white border-t border-gray-200 print:hidden" style={{ paddingBottom: 'env(safe-area-inset-bottom)' }}>
        <div className={cn(appWidth(pathname), 'mx-auto flex')}>
          {tabs.map(({ href, label, icon: Icon, match }) => (
            <Link key={href} href={href}
              className={cn('flex-1 flex flex-col items-center gap-0.5 py-2 text-[11px]',
                match(pathname) ? 'text-empire-gold-dark font-semibold' : 'text-gray-500')}>
              <Icon size={20} />
              {label}
            </Link>
          ))}
        </div>
      </nav>
    </div>
  )
}

/** Header link to portal messages, with the number waiting for this department. */
function MessagesIcon() {
  const { data: unread = 0 } = useQuery({ queryKey: ['staff-unread'], queryFn: getStaffUnread, refetchInterval: 60_000, retry: false })
  return (
    <Link href="/staff/messages/" aria-label="Messages" className="relative p-2 text-gray-300 hover:text-empire-gold">
      <MessageCircle size={18} />
      {unread > 0 && <span className="absolute top-0.5 right-0.5 min-w-[16px] h-4 rounded-full bg-red-600 text-white text-[10px] flex items-center justify-center px-1">{unread}</span>}
    </Link>
  )
}

/** Header link to staff email, with the unread count across this login's mailboxes (shown only if they have one). */
