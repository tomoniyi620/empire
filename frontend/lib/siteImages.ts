'use client'
import { useQuery } from '@tanstack/react-query'
import { getContentSection } from '@/lib/api'

/**
 * Every image on the website that an admin can replace in
 * Admin → Site Settings → Website Images.
 * `section`/`key` is where the URL is stored in site_content.
 * An empty value means "use the built-in default" (`fallback`).
 * A fallback of '' means the slot shows a built-in illustration instead.
 */
export const IMAGE_SLOTS = [
  { id: 'logo',         section: 'images', key: 'logo',         label: 'Logo (icon)',                 where: 'Website header, footer and admin sidebar. Square works best.', fallback: '/images/logo.png' },
  { id: 'logo_full',    section: 'images', key: 'logo_full',    label: 'Full logo',                   where: 'Login page and "Get the app" page.',                             fallback: '/images/empire-logo.png' },
  { id: 'emblem',       section: 'images', key: 'emblem',       label: 'App emblem',                  where: 'Header of the customer portal and staff app.',                   fallback: '/images/empire-emblem.png' },
  { id: 'hero_bg',      section: 'hero',   key: 'bg_image',     label: 'Homepage banner background',  where: 'Shown softly behind the blue homepage banner. Optional.',       fallback: '' },
  { id: 'hero_side',    section: 'images', key: 'hero_side',    label: 'Homepage banner picture',     where: 'Right side of the homepage banner. Default: solar diagram.',    fallback: '' },
  { id: 'about',        section: 'about',  key: 'image',        label: 'About section photo',         where: 'Homepage and About page.',                                       fallback: '' },
  { id: 'portal_promo', section: 'images', key: 'portal_promo', label: 'Customer portal picture',     where: 'Homepage "Customer portal" section. Default: sample screen.',   fallback: '' },
  { id: 'solar_page',   section: 'images', key: 'solar_page',   label: 'Solar Energy page picture',   where: 'Top of the Solar Energy page. Default: solar diagram.',         fallback: '' },
  { id: 'construction_page', section: 'images', key: 'construction_page', label: 'Construction page picture', where: 'Top of the Construction page. Default: the buildings photo from the Company page.', fallback: '/images/construction-buildings.webp' },
  { id: 'automobile_page',   section: 'images', key: 'automobile_page',   label: 'Automobile page picture',   where: 'Top of the Automobile page. Default: the car photo from the Company page.', fallback: '/images/automobile-cars.webp' },
  { id: 'qr_get_app',   section: 'images', key: 'qr_get_app',   label: 'App download QR code',        where: '"Get the app" page.',                                            fallback: '/images/qr-get-app.png' },
] as const

export type ImageSlotId = (typeof IMAGE_SLOTS)[number]['id']

const SECTIONS = Array.from(new Set(IMAGE_SLOTS.map((s) => s.section)))

/** Returns a lookup: img('logo') → URL to use (admin choice or default). */
export function useSiteImages() {
  const results = useQuery({
    queryKey: ['content', 'site-images'],
    queryFn: async () => {
      const entries = await Promise.all(
        SECTIONS.map(async (sec) => [sec, await getContentSection(sec).catch(() => ({}))] as const)
      )
      return Object.fromEntries(entries) as Record<string, Record<string, string>>
    },
    staleTime: 5 * 60_000,
  })

  return (id: ImageSlotId): string => {
    const slot = IMAGE_SLOTS.find((s) => s.id === id)!
    const value = results.data?.[slot.section]?.[slot.key]
    return value && value.trim() ? value : slot.fallback
  }
}
