import { pageMeta } from '@/lib/site'

export const metadata = pageMeta(
  '/contact/',
  'Contact Us: Get a Free Solar Quote',
  'Call or WhatsApp 09066059936, email us, or visit 11 Crescent C Close, House 7, Kado Estate, Abuja for a free site assessment and solar quote.',
)

export default function Layout({ children }: { children: React.ReactNode }) {
  return children
}
