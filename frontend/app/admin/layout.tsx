'use client'
import { useEffect, useState } from 'react'
import { useRouter, usePathname } from 'next/navigation'
import Link from 'next/link'
import {
  LayoutDashboard, FileText, ImageIcon, BarChart2, Users,
  LogOut, ChevronLeft, Menu, Briefcase, Globe, Settings, Bell, Receipt
} from 'lucide-react'
import { getAuthUser, clearAuth, isSuperAdmin } from '@/lib/auth'
import { logout } from '@/lib/api'
import type { AuthUser } from '@/lib/types'
import { cn } from '@/lib/utils'
import toast from 'react-hot-toast'

const NAV = [
  { href: '/admin',           label: 'Dashboard',     icon: LayoutDashboard },
  { href: '/admin/content',   label: 'Content Editor', icon: FileText },
  { href: '/admin/portfolio', label: 'Portfolio',      icon: Briefcase },
  { href: '/admin/media',     label: 'Media Library',  icon: ImageIcon },
  { href: '/admin/analytics', label: 'Analytics',      icon: BarChart2 },
  { href: '/admin/invoices',  label: 'Invoices',       icon: Receipt },
  { href: '/admin/settings',  label: 'Site Settings',  icon: Settings },
  { href: '/admin/users',     label: 'Users',          icon: Users, superAdminOnly: true },
]

export default function AdminLayout({ children }: Readonly<{ children: React.ReactNode }>) {
  const router = useRouter()
  const pathname = usePathname()
  const [user, setUser] = useState<AuthUser | null>(null)
  const [collapsed, setCollapsed] = useState(false)
  const [mobileOpen, setMobileOpen] = useState(false)

  useEffect(() => {
    const u = getAuthUser()
    if (!u) { router.replace('/login'); return }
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
            <img src="/images/logo.png" alt="Empire International Limited" className="w-full h-full object-contain" />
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
      <div className="flex-1 flex flex-col min-h-screen">
        {/* Top bar */}
        <header className="bg-white border-b border-gray-100 px-6 py-4 flex items-center justify-between sticky top-0 z-30 shadow-sm">
          <div className="flex items-center gap-3">
            <button className="md:hidden p-2" onClick={() => setMobileOpen(true)} aria-label="Open menu">
              <Menu size={20} />
            </button>
            <h1 className="font-heading font-semibold text-empire-navy">{currentLabel}</h1>
          </div>
          <div className="flex items-center gap-4">
            <button className="text-gray-400 hover:text-empire-gold" aria-label="Notifications">
              <Bell size={20} />
            </button>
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
        <main className="flex-1 p-6">
          {children}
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
          <aside className="relative w-64 bg-empire-navy h-full flex flex-col">
            <div className="flex items-center gap-3 px-4 py-5 border-b border-gray-700">
              <div className="w-8 h-8 bg-empire-gold rounded-sm flex items-center justify-center">
                <span className="text-empire-navy font-heading font-bold text-sm">E</span>
              </div>
              <div>
                <div className="font-heading font-bold text-white text-sm">Empire Admin</div>
                <div className="text-empire-gold text-xs">{user.role.replace('_', ' ')}</div>
              </div>
            </div>
            <nav className="flex-1 py-4">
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
            <div className="border-t border-gray-700 py-4">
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
