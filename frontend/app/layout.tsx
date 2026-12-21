import './globals.css'
import type { Metadata } from 'next'
import Providers from '@/components/Providers'
import { SITE_URL, SITE_NAME, PHONE, EMAIL, ADDRESS } from '@/lib/site'

const DESCRIPTION =
  'Solar power systems with battery backup, installed and maintained across Nigeria. ' +
  'Packages from 1 to 5 bedrooms, custom systems for businesses and homes, payment plans, yearly maintenance and extended warranty. Based in Abuja.'

export const metadata: Metadata = {
  metadataBase: new URL(SITE_URL),
  title: {
    default: `${SITE_NAME} | Solar Installation in Abuja and Across Nigeria`,
    template: `%s | ${SITE_NAME}`,
  },
  description: DESCRIPTION,
  applicationName: SITE_NAME,
  keywords: [
    'solar installation Abuja', 'solar installers in Nigeria', 'solar panels Nigeria', 'inverter and battery Abuja',
    'solar for home Nigeria', 'solar price in Nigeria', 'battery backup Nigeria', 'solar on installment Nigeria',
    'solar maintenance Abuja', 'solar company Abuja',
  ],
  alternates: { canonical: '/' },
  openGraph: {
    type: 'website',
    locale: 'en_NG',
    siteName: SITE_NAME,
    url: '/',
    title: `${SITE_NAME} | Own Your Power`,
    description: DESCRIPTION,
    images: [{ url: '/images/logo.png', width: 900, height: 828, alt: SITE_NAME }],
  },
  twitter: { card: 'summary', title: SITE_NAME, description: DESCRIPTION, images: ['/images/logo.png'] },
  robots: { index: true, follow: true },
  icons: {
    icon: [{ url: '/icons/icon-192.png', sizes: '192x192', type: 'image/png' }],
    apple: '/icons/apple-touch-icon.png',
  },
  manifest: '/manifest.webmanifest',
  formatDetection: { telephone: true },
}

// Business details in the format Google reads (shown in search and Maps).
const businessJsonLd = {
  '@context': 'https://schema.org',
  // Solar is the main business; cars and construction are divisions (listed below as departments).
  '@type': 'LocalBusiness',
  '@id': `${SITE_URL}/#business`,
  name: SITE_NAME,
  alternateName: 'Empire Investments',
  slogan: 'Own Your Power',
  description: DESCRIPTION,
  url: `${SITE_URL}/`,
  logo: `${SITE_URL}/images/logo.png`,
  image: `${SITE_URL}/images/logo.png`,
  telephone: PHONE,
  email: EMAIL,
  priceRange: '₦₦₦',
  currenciesAccepted: 'NGN',
  address: {
    '@type': 'PostalAddress',
    streetAddress: ADDRESS.street,
    addressLocality: ADDRESS.city,
    addressRegion: ADDRESS.region,
    addressCountry: ADDRESS.country,
  },
  areaServed: { '@type': 'Country', name: 'Nigeria' },
  knowsAbout: ['Solar energy', 'Solar power installation', 'Solar panels', 'Battery storage', 'Inverters', 'Solar maintenance'],
  makesOffer: {
    '@type': 'Offer',
    itemOffered: { '@type': 'Service', name: 'Solar energy systems: design, installation and maintenance', serviceType: 'Solar energy company' },
  },
  department: [
    { '@type': 'AutoDealer', name: 'Empire Automobile', url: `${SITE_URL}/automobile/` },
    { '@type': 'HomeAndConstructionBusiness', name: 'Empire Construction', url: `${SITE_URL}/construction/` },
  ],
  contactPoint: {
    '@type': 'ContactPoint',
    telephone: PHONE,
    email: EMAIL,
    contactType: 'customer service',
    areaServed: 'NG',
    availableLanguage: ['English'],
  },
}

export default function RootLayout({ children }: { children: React.ReactNode }) {
  return (
    <html lang="en-NG">
      <head>
        <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover" />
        <meta name="theme-color" content="#0B2A5B" />
        <meta name="apple-mobile-web-app-capable" content="yes" />
        <meta name="mobile-web-app-capable" content="yes" />
        <meta name="apple-mobile-web-app-status-bar-style" content="black-translucent" />
        <meta name="apple-mobile-web-app-title" content="Empire Ops" />
        <script
          type="application/ld+json"
          dangerouslySetInnerHTML={{ __html: JSON.stringify(businessJsonLd) }}
        />
      </head>
      <body>
        <Providers>{children}</Providers>
      </body>
    </html>
  )
}
