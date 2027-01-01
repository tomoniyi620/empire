import { AREAS } from '@/lib/areas'

// Public facts about the business, used for search engines (page titles,
// sitemap, robots.txt and the business details Google reads).
// If the website moves to a new address, change SITE_URL here and rebuild.
export const SITE_URL = 'https://www.empireinvestmentsintl.com'

/** The address to put in links people send to others: always the public website, so a link copied
 *  while using the office address (192.168.x.x) still opens for the person who gets it. Local testing keeps its own. */
export function shareOrigin(): string {
  if (typeof window === 'undefined') return SITE_URL
  const h = window.location.hostname
  return h === 'localhost' || h === '127.0.0.1' ? window.location.origin : SITE_URL
}
export const SITE_NAME = 'Empire International Limited'
export const PHONE = '+2349066059936'
export const EMAIL = 'info@empireinvestmentsintl.com'
export const ADDRESS = {
  street: '11 Crescent C Close, House 7, Kado Estate',
  city: 'Abuja',
  region: 'Federal Capital Territory',
  country: 'NG',
}

// Public pages listed in the sitemap, most important first.
export const PUBLIC_PAGES: { path: string; priority: number; changeFrequency: 'weekly' | 'monthly' }[] = [
  { path: '/', priority: 1.0, changeFrequency: 'weekly' },
  { path: '/solar-energy/', priority: 0.9, changeFrequency: 'weekly' },
  { path: '/automobile/', priority: 0.8, changeFrequency: 'weekly' },
  { path: '/construction/', priority: 0.8, changeFrequency: 'monthly' },
  { path: '/portfolio/', priority: 0.7, changeFrequency: 'weekly' },
  { path: '/services/', priority: 0.7, changeFrequency: 'monthly' },
  { path: '/about/', priority: 0.6, changeFrequency: 'monthly' },
  { path: '/empire-international/', priority: 0.6, changeFrequency: 'monthly' },
  { path: '/contact/', priority: 0.6, changeFrequency: 'monthly' },
  { path: '/solar-installation/', priority: 0.8, changeFrequency: 'monthly' },
  ...AREAS.map((a) => ({ path: `/solar-installation/${a.slug}/`, priority: 0.7, changeFrequency: 'monthly' as const })),
  { path: '/get-app/', priority: 0.4, changeFrequency: 'monthly' },
  { path: '/privacy/', priority: 0.3, changeFrequency: 'monthly' },
  { path: '/terms/', priority: 0.3, changeFrequency: 'monthly' },
]

/** Title, description and link preview for one public page. */
export function pageMeta(path: string, title: string, description: string) {
  return {
    title,
    description,
    alternates: { canonical: path },
    openGraph: { title: `${title} | ${SITE_NAME}`, description, url: path },
  }
}
