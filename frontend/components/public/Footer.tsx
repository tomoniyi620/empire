'use client'
import Link from 'next/link'
import { Mail, Phone, MapPin } from 'lucide-react'
import type { ContentSection } from '@/lib/types'
import { useSiteImages } from '@/lib/siteImages'
import { useFinancing, mentionsFinance } from '@/lib/financing'
import GetAppButton from './GetAppButton'
import Tagline from '@/components/Tagline'

// Inline SVGs for social platforms (Lucide deprecated branded icons)
const SocialSVGs: Record<string, React.ReactNode> = {
  whatsapp: (
    <svg viewBox="0 0 24 24" fill="currentColor" width="16" height="16">
      <path d="M17.472 14.382c-.297-.149-1.758-.867-2.03-.967-.273-.099-.471-.148-.67.15-.197.297-.767.966-.94 1.164-.173.199-.347.223-.644.075-.297-.15-1.255-.463-2.39-1.475-.883-.788-1.48-1.761-1.653-2.059-.173-.297-.018-.458.13-.606.134-.133.298-.347.446-.52.149-.174.198-.298.298-.497.099-.198.05-.371-.025-.52-.075-.149-.669-1.612-.916-2.207-.242-.579-.487-.5-.669-.51-.173-.008-.371-.01-.57-.01-.198 0-.52.074-.792.372-.272.297-1.04 1.016-1.04 2.479 0 1.462 1.065 2.875 1.213 3.074.149.198 2.096 3.2 5.077 4.487.709.306 1.262.489 1.694.625.712.227 1.36.195 1.871.118.571-.085 1.758-.719 2.006-1.413.248-.694.248-1.289.173-1.413-.074-.124-.272-.198-.57-.347z"/>
      <path d="M12 0C5.373 0 0 5.373 0 12c0 2.113.549 4.09 1.515 5.813L.057 23.884l6.27-1.44A11.945 11.945 0 0 0 12 24c6.627 0 12-5.373 12-12S18.627 0 12 0zm0 21.818a9.818 9.818 0 0 1-5.007-1.378l-.36-.214-3.721.853.873-3.63-.234-.374A9.818 9.818 0 1 1 12 21.818z"/>
    </svg>
  ),
  instagram: (
    <svg viewBox="0 0 24 24" fill="currentColor" width="16" height="16">
      <path d="M12 2.163c3.204 0 3.584.012 4.85.07 3.252.148 4.771 1.691 4.919 4.919.058 1.265.069 1.645.069 4.849 0 3.205-.012 3.584-.069 4.849-.149 3.225-1.664 4.771-4.919 4.919-1.266.058-1.644.07-4.85.07-3.204 0-3.584-.012-4.849-.07-3.26-.149-4.771-1.699-4.919-4.92-.058-1.265-.07-1.644-.07-4.849 0-3.204.013-3.583.07-4.849.149-3.227 1.664-4.771 4.919-4.919 1.266-.057 1.645-.069 4.849-.069zM12 0C8.741 0 8.333.014 7.053.072 2.695.272.273 2.69.073 7.052.014 8.333 0 8.741 0 12c0 3.259.014 3.668.072 4.948.2 4.358 2.618 6.78 6.98 6.98C8.333 23.986 8.741 24 12 24c3.259 0 3.668-.014 4.948-.072 4.354-.2 6.782-2.618 6.979-6.98.059-1.28.073-1.689.073-4.948 0-3.259-.014-3.667-.072-4.947-.196-4.354-2.617-6.78-6.979-6.98C15.668.014 15.259 0 12 0zm0 5.838a6.162 6.162 0 1 0 0 12.324 6.162 6.162 0 0 0 0-12.324zM12 16a4 4 0 1 1 0-8 4 4 0 0 1 0 8zm6.406-11.845a1.44 1.44 0 1 0 0 2.881 1.44 1.44 0 0 0 0-2.881z"/>
    </svg>
  ),
  facebook: (
    <svg viewBox="0 0 24 24" fill="currentColor" width="16" height="16">
      <path d="M24 12.073C24 5.405 18.627 0 12 0S0 5.405 0 12.073C0 18.1 4.388 23.094 10.125 24v-8.437H7.078v-3.49h3.047V9.41c0-3.025 1.793-4.697 4.533-4.697 1.312 0 2.686.235 2.686.235v2.97h-1.513c-1.491 0-1.956.93-1.956 1.874v2.25h3.328l-.532 3.49h-2.796V24C19.612 23.094 24 18.1 24 12.073z"/>
    </svg>
  ),
  twitter: (
    <svg viewBox="0 0 24 24" fill="currentColor" width="16" height="16">
      <path d="M18.244 2.25h3.308l-7.227 8.26 8.502 11.24H16.17l-5.214-6.817L4.99 21.75H1.68l7.73-8.835L1.254 2.25H8.08l4.713 6.231zm-1.161 17.52h1.833L7.084 4.126H5.117z"/>
    </svg>
  ),
  linkedin: (
    <svg viewBox="0 0 24 24" fill="currentColor" width="16" height="16">
      <path d="M20.447 20.452h-3.554v-5.569c0-1.328-.027-3.037-1.852-3.037-1.853 0-2.136 1.445-2.136 2.939v5.667H9.351V9h3.414v1.561h.046c.477-.9 1.637-1.85 3.37-1.85 3.601 0 4.267 2.37 4.267 5.455v6.286zM5.337 7.433a2.062 2.062 0 0 1-2.063-2.065 2.064 2.064 0 1 1 2.063 2.065zm1.782 13.019H3.555V9h3.564v11.452zM22.225 0H1.771C.792 0 0 .774 0 1.729v20.542C0 23.227.792 24 1.771 24h20.451C23.2 24 24 23.227 24 22.271V1.729C24 .774 23.2 0 22.222 0h.003z"/>
    </svg>
  ),
  youtube: (
    <svg viewBox="0 0 24 24" fill="currentColor" width="16" height="16">
      <path d="M23.498 6.186a3.016 3.016 0 0 0-2.122-2.136C19.505 3.545 12 3.545 12 3.545s-7.505 0-9.377.505A3.017 3.017 0 0 0 .502 6.186C0 8.07 0 12 0 12s0 3.93.502 5.814a3.016 3.016 0 0 0 2.122 2.136c1.871.505 9.376.505 9.376.505s7.505 0 9.377-.505a3.015 3.015 0 0 0 2.122-2.136C24 15.93 24 12 24 12s0-3.93-.502-5.814zM9.545 15.568V8.432L15.818 12l-6.273 3.568z"/>
    </svg>
  ),
  tiktok: (
    <svg viewBox="0 0 24 24" fill="currentColor" width="16" height="16">
      <path d="M12.525.02c1.31-.02 2.61-.01 3.91-.02.08 1.53.63 3.09 1.75 4.17 1.12 1.11 2.7 1.62 4.24 1.79v4.03c-1.44-.05-2.89-.35-4.2-.97-.57-.26-1.1-.59-1.62-.93-.01 2.92.01 5.84-.02 8.75-.08 1.4-.54 2.79-1.35 3.94-1.31 1.92-3.58 3.17-5.91 3.21-1.43.08-2.86-.31-4.08-1.03-2.02-1.19-3.44-3.37-3.65-5.71-.02-.5-.03-1-.01-1.49.18-1.9 1.12-3.72 2.58-4.96 1.66-1.44 3.98-2.13 6.15-1.72.02 1.48-.04 2.96-.04 4.44-.99-.32-2.15-.23-3.02.37-.63.41-1.11 1.04-1.36 1.75-.21.51-.15 1.07-.14 1.61.24 1.64 1.82 3.02 3.5 2.87 1.12-.01 2.19-.66 2.77-1.61.19-.33.4-.67.41-1.06.1-1.79.06-3.57.07-5.36.01-4.03-.01-8.05.02-12.07z"/>
    </svg>
  ),
  telegram: (
    <svg viewBox="0 0 24 24" fill="currentColor" width="16" height="16">
      <path d="M11.944 0A12 12 0 0 0 0 12a12 12 0 0 0 12 12 12 12 0 0 0 12-12A12 12 0 0 0 12 0a12 12 0 0 0-.056 0zm4.962 7.224c.1-.002.321.023.465.14a.506.506 0 0 1 .171.325c.016.093.036.306.02.472-.18 1.898-.962 6.502-1.36 8.627-.168.9-.499 1.201-.82 1.23-.696.065-1.225-.46-1.9-.902-1.056-.693-1.653-1.124-2.678-1.8-1.185-.78-.417-1.21.258-1.91.177-.184 3.247-2.977 3.307-3.23.007-.032.014-.15-.056-.212s-.174-.041-.249-.024c-.106.024-1.793 1.14-5.061 3.345-.48.33-.913.49-1.302.48-.428-.008-1.252-.241-1.865-.44-.752-.245-1.349-.374-1.297-.789.027-.216.325-.437.893-.663 3.498-1.524 5.83-2.529 6.998-3.014 3.332-1.386 4.025-1.627 4.476-1.635z"/>
    </svg>
  ),
}

const SOCIAL_LINKS = [
  { key: 'whatsapp_url',  name: 'WhatsApp',  svgKey: 'whatsapp' },
  { key: 'instagram_url', name: 'Instagram', svgKey: 'instagram' },
  { key: 'facebook_url',  name: 'Facebook',  svgKey: 'facebook' },
  { key: 'twitter_url',   name: 'Twitter/X', svgKey: 'twitter' },
  { key: 'linkedin_url',  name: 'LinkedIn',  svgKey: 'linkedin' },
  { key: 'youtube_url',   name: 'YouTube',   svgKey: 'youtube' },
  { key: 'tiktok_url',    name: 'TikTok',    svgKey: 'tiktok' },
  { key: 'telegram_url',  name: 'Telegram',  svgKey: 'telegram' },
]

const NAV_LINKS = [
  { href: '/',          label: 'Home' },
  { href: '/about',     label: 'About Us' },
  { href: '/services',  label: 'Services' },
  { href: '/solar-energy', label: 'Solar Energy' },
  { href: '/solar-installation', label: 'Solar installation in Abuja' },
  { href: '/portfolio', label: 'Portfolio' },
  { href: '/contact',   label: 'Contact' },
]

const OTHER_BUSINESSES = [
  { href: '/automobile', label: 'Automobile' },
  { href: '/construction', label: 'Construction' },
]

const SERVICES = [
  'Residential Solar', 'Commercial Solar',
  'Battery Storage & Backup', 'Inverters & Hybrid Systems',
  'Maintenance & Monitoring', 'Extended Warranty', 'Solar Financing',
]

interface FooterProps {
  content: ContentSection
  contactContent: ContentSection
}

export default function Footer({ content, contactContent }: Readonly<FooterProps>) {
  const financing = useFinancing()
  const services = SERVICES.filter((s) => financing || !mentionsFinance(s))
  const img = useSiteImages()
  const activeSocials = SOCIAL_LINKS.filter(({ key }) => content[key] && content[key] !== '#')

  return (
    <footer className="bg-empire-navy-dark text-blue-50/80">
      {/* Top CTA bar */}
      <div className="bg-gold-gradient py-12">
        <div className="container mx-auto px-4 text-center">
          <h2 className="font-heading text-2xl md:text-3xl font-extrabold text-empire-navy mb-3">
            Ready to own your power?
          </h2>
          <p className="text-empire-navy/80 mb-6">Book a free site assessment and get a tailored solar quote.</p>
          <Link href="/contact" className="btn-navy">
            Book Free Assessment
          </Link>
        </div>
      </div>

      {/* Main footer */}
      <div className="container mx-auto px-4 py-16">
        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-4 gap-10">
          {/* Brand */}
          <div>
            <div className="flex items-center gap-3 mb-4">
              <div className="w-12 h-12 bg-white rounded-xl flex items-center justify-center p-0.5">
                <img src={img('logo')} alt="Empire International Limited" className="w-full h-full object-contain" />
              </div>
              <div>
                <div className="font-heading font-bold text-white text-lg">Empire</div>
                <div className="text-empire-gold-light text-[11px] tracking-[0.2em] uppercase">Own your power</div>
              </div>
            </div>
            <p className="text-gray-400 text-sm leading-relaxed mb-6">
              {content.tagline || 'Own your power.'}
            </p>
            <div className="mb-6">
              <GetAppButton variant="footer" />
              <p className="text-gray-500 text-xs mt-2">Keep Empire on your phone: packages, prices, chat and quotes.</p>
            </div>
            {activeSocials.length > 0 && (
              <div className="flex flex-wrap gap-2">
                {activeSocials.map(({ key, name, svgKey }) => (
                  <a
                    key={key}
                    href={content[key]}
                    target="_blank"
                    rel="noopener noreferrer"
                    aria-label={name}
                    className="w-9 h-9 bg-white/10 rounded-full flex items-center justify-center hover:bg-empire-gold hover:text-empire-navy transition-colors"
                  >
                    {SocialSVGs[svgKey]}
                  </a>
                ))}
              </div>
            )}
          </div>

          {/* Quick Links */}
          <div>
            <h4 className="font-heading font-semibold text-white mb-4">Quick Links</h4>
            <ul className="space-y-2">
              {NAV_LINKS.map(({ href, label }) => (
                <li key={href}>
                  <Link href={href} className="text-gray-400 hover:text-empire-gold transition-colors text-sm">
                    {label}
                  </Link>
                </li>
              ))}
            </ul>
            <h4 className="font-heading font-semibold text-white mt-6 mb-3 text-sm">Other Empire businesses</h4>
            <ul className="space-y-2">
              {OTHER_BUSINESSES.map(({ href, label }) => (
                <li key={href}>
                  <Link href={href} className="text-gray-400 hover:text-empire-gold transition-colors text-sm">
                    {label}
                  </Link>
                </li>
              ))}
            </ul>
          </div>

          {/* Services */}
          <div>
            <h4 className="font-heading font-semibold text-white mb-4">Services</h4>
            <ul className="space-y-2 text-sm text-gray-400">
              {services.map((s) => (
                <li key={s}>{s}</li>
              ))}
            </ul>
          </div>

          {/* Contact */}
          <div>
            <h4 className="font-heading font-semibold text-white mb-4">Contact</h4>
            <ul className="space-y-3 text-sm">
              <li className="flex gap-2 text-gray-400">
                <MapPin size={14} className="text-empire-gold flex-shrink-0 mt-0.5" />
                {contactContent.address || '11 Crescent C Close House 7, Kado Estate, Abuja'}
              </li>
              {contactContent.phone && (
                <li className="flex gap-2 text-gray-400">
                  <Phone size={14} className="text-empire-gold flex-shrink-0 mt-0.5" />
                  {contactContent.phone}
                </li>
              )}
              {contactContent.email && (
                <li className="flex gap-2 text-gray-400">
                  <Mail size={14} className="text-empire-gold flex-shrink-0 mt-0.5" />
                  {contactContent.email}
                </li>
              )}
            </ul>
          </div>
        </div>
      </div>

      {/* Tagline */}
      <div className="border-t border-white/10 py-6 text-center">
        <Tagline variant="dark" className="container mx-auto px-4 text-base md:text-lg" />
      </div>

      {/* Bottom bar */}
      <div className="border-t border-white/10 py-6">
        <div className="container mx-auto px-4 flex flex-col md:flex-row items-center justify-between gap-4 text-sm text-gray-500">
          <div>{content.copyright || `© ${new Date().getFullYear()} Empire International Limited. All rights reserved.`}</div>
          <div className="flex gap-6">
            <Link href="/privacy" className="hover:text-empire-gold transition-colors">Privacy Policy</Link>
            <Link href="/terms" className="hover:text-empire-gold transition-colors">Terms of Service</Link>
          </div>
        </div>
      </div>
    </footer>
  )
}
