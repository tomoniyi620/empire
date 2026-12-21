import type { MetadataRoute } from 'next'
import { SITE_URL } from '@/lib/site'

export const dynamic = 'force-static'

export default function robots(): MetadataRoute.Robots {
  return {
    rules: {
      userAgent: '*',
      allow: '/',
      // private areas: staff app, portals, logins and customer invoices
      disallow: ['/admin/', '/staff/', '/auto/', '/portal/', '/login/', '/invoice/', '/api/', '/open/'],
    },
    sitemap: `${SITE_URL}/sitemap.xml`,
    host: SITE_URL,
  }
}
