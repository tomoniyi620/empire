'use client'
import NotificationBell from '@/components/NotificationBell'
import MailIcon from '@/components/mail/MailIcon'
import { useEffect, useState } from 'react'
import { useRouter, usePathname } from 'next/navigation'
import Link from 'next/link'
import {
  Award,
  Radio,
  Lightbulb,
  LayoutDashboard, FileText, ImageIcon, BarChart2, Users,
  LogOut, ChevronLeft, Menu, Briefcase, Globe, Settings, Bell, Sun, Car, TrendingUp, FolderOpen, ScrollText, Wallet, Trash2, Clapperboard, Megaphone, Camera, HardHat, Landmark } from 'lucide-react'
import { getAuthUser, clearAuth, isSuperAdmin, needsWelcome } from '@/lib/auth'
import { logout } from '@/lib/api'
import type { AuthUser } from '@/lib/types'
import { cn } from '@/lib/utils'
import toast from 'react-hot-toast'
import { useSiteImages } from '@/lib/siteImages'
import { useQuery } from '@tanstack/react-query'
import { getAdminAlerts } from '@/lib/ops'
import Tagline from '@/components/Tagline'

const NAV = [
  // in the order the owner works through them; everything else follows
  { href: '/admin',           label: 'Dashboard',     icon: LayoutDashboard },
  { href: '/admin/analytics', label: 'Analytics',      icon: BarChart2 },
  { href: '/admin/performance', label: 'Company Performance', icon: TrendingUp },
  { href: '/admin/insights', label: 'Business Insights & Projections', icon: Lightbulb },
  { href: '/staff/',          label: 'Solar Operations', icon: Sun },
  { href: '/auto/', label: 'Automobile',     icon: Car },
  { href: '/admin/construction', label: 'Construction (coming)', icon: HardHat },
  { href: '/admin/payment-documents', label: 'Payment Documents', icon: FolderOpen },
  { href: '/admin/social-video', label: 'Social Video Maker', icon: Clapperboard },
  { href: '/admin/broadcast', label: 'Broadcasts & greetings', icon: Bell },
  { href: '/staff/talk', label: 'Walkie-talkie', icon: Radio },
  { href: '/admin/label-log', label: 'Label reader log (GPS photos)', icon: Camera },
  { href: '/admin/delete-test-data', label: 'Delete Test Data', icon: Trash2 },
  { href: '/admin/content',   label: 'Content Editor', icon: FileText },
  { href: '/staff/marketer-payouts', label: 'Marketers owed money', icon: Wallet },
  { href: '/staff/technician-bonus', label: 'Technician performance & bonuses', icon: Award },
  // the others
  { href: '/admin/portfolio', label: 'Portfolio',      icon: Briefcase },
  { href: '/admin/media',     label: 'Media Library',  icon: ImageIcon },
  { href: '/staff/marketing', label: 'Marketing materials', icon: Megaphone },
  { href: '/admin/talk-log', label: 'Walkie-talkie log & report', icon: Radio },
  { href: '/staff/report/?r=payroll', label: 'Payroll', icon: Wallet },
  { href: '/admin/settings',  label: 'Site Settings',  icon: Settings },
  { href: '/admin/loan-letter', label: 'Loan letter',  icon: Landmark, superAdminOnly: true },
  { href: '/admin/audit',     label: 'Audit Log',      icon: ScrollText, superAdminOnly: true },
  { href: '/admin/users',     label: 'Users',          icon: Users, superAdminOnly: true },
]

export default function AdminLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  const img = useSiteImages()
  const router = useRouter()
  const pathname = usePathname()
  const [user, setUser] = useState<AuthUser | null>(null)
  const [collapsed, setCollapsed] = useState(false)
  const [mobileOpen, setMobileOpen] = useState(false)
  // on a tablet (768 to 1023 wide) the menu starts as icons, so the page keeps most of the screen; the arrow opens it
  useEffect(() => { if (window.innerWidth < 1024) setCollapsed(true) }, [])

  useEffect(() => {
    const u = getAuthUser()
    if (!u) { router.replace('/login'); return }
    if (u.role !== 'ADMIN' && u.role !== 'SUPER_ADMIN') { router.replace(u.role === 'STAFF' ? '/staff/' : '/portal/'); return }
    if (needsWelcome(u)) { router.replace('/welcome/'); return }
    setUser(u)
  }, [router])

  async function handleLogout() {
    await logout().catch(() => {})
    clearAuth()
    toast.success('Logged out successfully')
    router.push('/login')
  }

  if (!user) return (
    <div className="min-h-screen bg-empire-navy flex items-center justify-center">
      <div className="text-empire-gold">Loading...</div>
    </div>
  )

  const visibleNav = NAV.filter((n) => !n.superAdminOnly || isSuperAdmin(user))
  const currentLabel = visibleNav.find((n) => pathname.startsWith(n.href) && (n.href !== '/admin' || pathname === '/admin'))?.label || 'Admin'

  return (
    <div className="min-h-screen bg-gray-50 flex">
      {/* Sidebar */}
      <aside className={cn(
        'hidden md:flex flex-col bg-empire-navy h-screen sticky top-0 transition-all duration-300',
        collapsed ? 'w-16' : 'w-64'
      )}>
        {/* Logo */}
        <div className={cn('flex items-center gap-3 px-4 py-5 border-b border-gray-700', collapsed && 'justify-center px-2')}>
          <div className="w-10 h-10 bg-white rounded-sm flex items-center justify-center flex-shrink-0 p-0.5">
            <img src={img('logo')} alt="Empire International Limited" className="w-full h-full object-contain" />
          </div>
          {!collapsed && (
            <div>
              <div className="font-heading font-bold text-white text-sm">Empire Admin</div>
              <div className="text-empire-gold text-xs">{user.role.replace('_', ' ')}</div>
            </div>
          )}
        </div>

        {/* Nav */}
        <nav className="flex-1 py-4 overflow-y-auto">
          {visibleNav.map(({ href, label, icon: Icon }) => (
            <Link
              key={href}
              href={href}
              className={cn(
                'flex items-center gap-3 px-4 py-3 text-sm font-medium transition-colors mx-2 rounded-sm',
                collapsed && 'justify-center px-2',
                pathname === href
                  ? 'bg-empire-gold text-empire-navy'
                  : 'text-gray-300 hover:bg-empire-navy-light hover:text-white'
              )}
              title={collapsed ? label : undefined}
            >
              <Icon size={18} className="flex-shrink-0" />
              {!collapsed && <span>{label}</span>}
            </Link>
          ))}
        </nav>

        {/* Bottom */}
        <div className="border-t border-gray-700 py-4">
          <Link
            href="/"
            className={cn('flex items-center gap-3 px-4 py-2 text-gray-400 hover:text-empire-gold text-sm mx-2 rounded-sm', collapsed && 'justify-center')}
            title={collapsed ? 'View Site' : undefined}
          >
            <Globe size={16} />
            {!collapsed && 'View Site'}
          </Link>
          <button
            onClick={handleLogout}
            className={cn('flex items-center gap-3 px-4 py-2 text-gray-400 hover:text-red-400 text-sm w-full mx-2 rounded-sm transition-colors', collapsed && 'justify-center')}
            title={collapsed ? 'Logout' : undefined}
          >
            <LogOut size={16} />
            {!collapsed && 'Logout'}
          </button>
        </div>

        {/* Collapse toggle */}
        <button
          onClick={() => setCollapsed(!collapsed)}
          className="absolute -right-3 top-20 w-6 h-6 bg-empire-gold rounded-full flex items-center justify-center shadow-md hover:bg-empire-gold-light transition-colors"
          aria-label={collapsed ? 'Expand sidebar' : 'Collapse sidebar'}
        >
          <ChevronLeft size={12} className={cn('text-empire-navy transition-transform', collapsed && 'rotate-180')} />
        </button>
      </aside>

      {/* Main content */}
      <div className="flex-1 min-w-0 flex flex-col min-h-screen">
        {/* Top bar */}
        <header className="bg-white border-b border-gray-100 px-3 sm:px-6 py-3 sm:py-4 flex items-center justify-between gap-2 sticky top-0 z-30 shadow-sm">
          <div className="flex items-center gap-2 min-w-0">
            <button className="md:hidden p-2 -ml-1 shrink-0" onClick={() => setMobileOpen(true)} aria-label="Open menu">
              <Menu size={22} />
            </button>
            <h1 className="font-heading font-semibold text-empire-navy truncate">{currentLabel}</h1>
          </div>
          <div className="flex items-center gap-2 sm:gap-4 shrink-0">
            <MailIcon tone="light" />
            <NotificationBell tone="light" home="/admin" />
            <AlertsBell />
            <div className="flex items-center gap-2">
              <div className="w-8 h-8 bg-empire-navy rounded-full flex items-center justify-center">
                <span className="text-empire-gold text-xs font-bold">
                  {user.username.charAt(0).toUpperCase()}
                </span>
              </div>
              <div className="hidden sm:block">
                <div className="text-sm font-medium text-empire-navy">{user.username}</div>
                <div className="text-xs text-gray-400">{user.role.replace('_', ' ')}</div>
              </div>
            </div>
          </div>
        </header>

        {/* Page content */}
        <main className="flex-1 min-w-0 p-3 sm:p-6 overflow-x-hidden">
          {children}
          <Tagline variant="app" className="pt-10" />
        </main>
      </div>

      {/* Mobile sidebar overlay */}
      {mobileOpen && (
        <div className="md:hidden fixed inset-0 z-50 flex">
          {/* Backdrop as button for accessibility */}
          <button
            className="fixed inset-0 bg-black/50 cursor-default"
            onClick={() => setMobileOpen(false)}
            aria-label="Close menu"
          />
          <aside className="relative w-72 max-w-[85vw] bg-empire-navy h-[100dvh] flex flex-col overflow-hidden">
            <div className="flex items-center gap-3 px-4 py-5 border-b border-gray-700">
              <div className="w-8 h-8 bg-empire-gold rounded-sm flex items-center justify-center">
                <span className="text-empire-navy font-heading font-bold text-sm">E</span>
              </div>
              <div>
                <div className="font-heading font-bold text-white text-sm">Empire Admin</div>
                <div className="text-empire-gold text-xs">{user.role.replace('_', ' ')}</div>
              </div>
            </div>
            <nav className="flex-1 min-h-0 py-2 overflow-y-auto overscroll-contain touch-pan-y">
              {visibleNav.map(({ href, label, icon: Icon }) => (
                <Link key={href} href={href} onClick={() => setMobileOpen(false)}
                  className={cn('flex items-center gap-3 px-4 py-3 text-sm font-medium mx-2 rounded-sm',
                    pathname === href ? 'bg-empire-gold text-empire-navy' : 'text-gray-300 hover:bg-empire-navy-light'
                  )}>
                  <Icon size={18} />
                  {label}
                </Link>
              ))}
            </nav>
            <div className="border-t border-gray-700 py-2 shrink-0 pb-[max(0.5rem,env(safe-area-inset-bottom))]">
              <Link href="/" onClick={() => setMobileOpen(false)} className="flex items-center gap-3 px-4 py-2 text-gray-400 text-sm">
                <Globe size={16} /> View Site
              </Link>
              <button onClick={handleLogout} className="flex items-center gap-3 px-4 py-2 text-gray-400 text-sm">
                <LogOut size={16} /> Logout
              </button>
            </div>
          </aside>
        </div>
      )}
    </div>
  )
}

/** Where each alert's link goes: to the people or records it is about. */
function alertLink(a: string): [string, string] {
  if (a.includes('training video')) return ['/staff/report/?r=training_videos', 'See who still has to watch']
  if (a.includes('compliance deadline')) return ['/staff/sheet/?s=Compliance_Register', 'Open the Compliance register']
  if (a.includes('client statement')) return ['/auto/statements/', 'Open Client statements']
  if (a.includes('safety inspection')) return ['/staff/sheet/?s=Safety_Inspections', 'Open the failed inspections']
  if (a.includes('safety equipment')) return ['/staff/sheet/?s=Safety_Equipment', 'Open Fire and safety equipment']
  return ['/admin/performance/', 'Open Company Performance']
}

/** Notifications: company alerts (income tax thresholds reached, tax overdue), checked every 10 minutes. */
function AlertsBell() {
  const [open, setOpen] = useState(false)
  const { data: alerts = [] } = useQuery({ queryKey: ['admin-alerts'], queryFn: getAdminAlerts, refetchInterval: 600_000, retry: false })
  return (
    <div className="relative">
      <button onClick={() => setOpen(!open)} className="relative text-gray-400 hover:text-empire-gold p-1" aria-label="Notifications">
        <Bell size={20} />
        {alerts.length > 0 && (
          <span className="absolute -top-0.5 -right-0.5 min-w-[16px] h-4 rounded-full bg-red-600 text-white text-[10px] flex items-center justify-center px-1">{alerts.length}</span>
        )}
      </button>
      {open && (
        <div className="absolute right-0 mt-2 w-80 max-w-[90vw] bg-white rounded-lg border border-gray-200 shadow-lg z-40 p-3 space-y-2">
          <p className="text-xs font-semibold uppercase tracking-wide text-empire-navy">Notifications</p>
          {alerts.length === 0 && <p className="text-sm text-gray-500">Nothing needs your attention.</p>}
          {alerts.map((a) => {
            const [href, label] = alertLink(a)
            return (
              <div key={a} className="border-l-2 border-amber-400 pl-2">
                <p className="text-sm text-gray-700">{a}</p>
                <Link href={href} onClick={() => setOpen(false)} className="text-xs text-empire-gold-dark underline">{label}</Link>
              </div>
            )
          })}
        </div>
      )}
    </div>
  )
}
