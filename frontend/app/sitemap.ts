import type { MetadataRoute } from 'next'
import { SITE_URL, PUBLIC_PAGES } from '@/lib/site'

export const dynamic = 'force-static'

export default function sitemap(): MetadataRoute.Sitemap {
  const built = new Date()
  return PUBLIC_PAGES.map((p) => ({
    url: `${SITE_URL}${p.path}`,
    lastModified: built,
    changeFrequency: p.changeFrequency,
    priority: p.priority,
  }))
}
