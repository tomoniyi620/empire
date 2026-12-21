import { pageMeta } from '@/lib/site'

export const metadata = pageMeta(
  '/solar-energy/',
  'Solar Installation in Abuja and Nigeria: Packages and Prices',
  'Solar power systems with inverter and lithium battery backup for 1 to 5 bedroom homes and businesses in Nigeria. Clear package prices from ₦2.6 million, professional installation, warranties and yearly maintenance.',
)

export default function Layout({ children }: { children: React.ReactNode }) {
  return children
}
