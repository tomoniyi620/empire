'use client'
import { useState, useEffect } from 'react'
import Link from 'next/link'
import { usePathname } from 'next/navigation'
import { Menu, X, ArrowRight, UserRound } from 'lucide-react'
import { cn } from '@/lib/utils'
import { useSiteImages } from '@/lib/siteImages'
import GetAppButton from './GetAppButton'
import { getAuthUser, getToken, homeFor, isPortalUser } from '@/lib/auth'

const NAV_LINKS = [
  { href: '/solar-energy', label: 'Solar Energy' },
  { href: '/services', label: 'Solutions' },
  { href: '/about', label: 'Company' },
  { href: '/automobile', label: 'Automobile' },
  { href: '/construction', label: 'Construction' },
  { href: '/portfolio', label: 'Projects' },
  { href: '/contact', label: 'Contact' },
]

export default function Navbar() {
  const img = useSiteImages()
  const [open, setOpen] = useState(false)
  const [scrolled, setScrolled] = useState(false)
  const pathname = usePathname()

  useEffect(() => {
    const handleScroll = () => setScrolled(window.scrollY > 10)
    handleScroll()
    window.addEventListener('scroll', handleScroll, { passive: true })
    return () => window.removeEventListener('scroll', handleScroll)
  }, [])

  const isActive = (href: string) => pathname?.replace(/\/$/, '') === href

  // signed in already (staff, admin or a portal user): straight back to their app, still signed in
  const [me, setMe] = useState<{ href: string; label: string } | null>(null)
  useEffect(() => {
    const u = getAuthUser()
    if (u && getToken()) setMe({ href: homeFor(u), label: isPortalUser(u) ? 'My portal' : 'My app' })
  }, [])
  const account = me || { href: '/portal', label: 'Login' }

  return (
    <header className="fixed top-0 left-0 right-0 z-50">
      {/* Announcement strip */}
      <div className="bg-empire-navy text-white text-xs sm:text-sm">
        <Link
          href="/solar-energy"
          className="container mx-auto px-4 h-9 flex items-center justify-center gap-2 hover:text-empire-sun transition-colors"
        >
          <span className="truncate">Already have solar? Add battery backup and keep the power on through outages.</span>
          <ArrowRight size={14} className="flex-shrink-0" />
        </Link>
      </div>

      {/* Main bar */}
      <div className={cn('bg-white transition-shadow duration-300', scrolled ? 'shadow-md' : 'border-b border-gray-100')}>
        <div className="container mx-auto px-4 h-16 md:h-[72px] flex items-center justify-between gap-2 md:gap-6">
          <Link href="/" className="flex items-center gap-3 flex-shrink-0">
            <img src={img('logo')} alt="Empire International Limited" className="w-10 h-10 object-contain" />
            <div className="leading-tight">
              <div className="font-heading font-extrabold text-empire-navy text-lg">Empire</div>
              <div className="text-empire-gold-dark text-[10px] font-semibold tracking-[0.2em] uppercase">Own your power</div>
            </div>
          </Link>

          {/* Desktop nav */}
          <nav className="hidden xl:flex items-center gap-0.5">
            {NAV_LINKS.map((link) => (
              <Link
                key={link.href}
                href={link.href}
                className={cn(
                  'px-3.5 py-2 rounded-full text-[15px] font-semibold transition-colors',
                  isActive(link.href)
                    ? 'text-empire-gold-dark'
                    : 'text-empire-navy hover:bg-empire-cream'
                )}
              >
                {link.label}
              </Link>
            ))}
          </nav>

          <div className="hidden xl:flex items-center gap-5">
            <GetAppButton variant="nav" />
            <Link
              href={account.href}
              className="flex items-center gap-1.5 text-sm font-semibold text-empire-navy hover:text-empire-gold transition-colors"
            >
              <UserRound size={16} />
              {account.label}
            </Link>
            <Link href="/contact#contact" className="btn-gold text-sm px-6 py-2.5">
              Get a quote
            </Link>
          </div>

          {/* Mobile */}
          <div className="flex items-center gap-1.5 xl:hidden">
            {me ? (
              <Link href={me.href} className="flex items-center gap-1 rounded-full border border-empire-navy px-2.5 py-1.5 text-xs font-semibold text-empire-navy whitespace-nowrap">
                <UserRound size={14} /> {me.label}
              </Link>
            ) : <GetAppButton variant="icon" />}
            <Link href="/contact#contact" className="btn-gold text-sm px-3 py-2 whitespace-nowrap">
              Get a quote
            </Link>
            <button
              className="text-empire-navy p-2 rounded-full hover:bg-empire-cream"
              onClick={() => setOpen(!open)}
              aria-label="Toggle menu"
              aria-expanded={open}
            >
              {open ? <X size={24} /> : <Menu size={24} />}
            </button>
          </div>
        </div>

        {open && (
          <div className="xl:hidden border-t border-gray-100 bg-white pb-4">
            {NAV_LINKS.map((link) => (
              <Link
                key={link.href}
                href={link.href}
                className="block px-6 py-3.5 text-empire-navy font-semibold hover:bg-empire-cream"
                onClick={() => setOpen(false)}
              >
                {link.label}
              </Link>
            ))}
            <Link
              href={account.href}
              className="flex items-center gap-2 px-6 py-3.5 text-empire-navy font-semibold hover:bg-empire-cream"
              onClick={() => setOpen(false)}
            >
              <UserRound size={18} /> {account.label}
            </Link>
            <GetAppButton variant="menu" onDone={() => setOpen(false)} />
          </div>
        )}
      </div>
    </header>
  )
}
