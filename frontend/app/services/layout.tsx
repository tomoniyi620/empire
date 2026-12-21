import { pageMeta } from '@/lib/site'

export const metadata = pageMeta(
  '/services/',
  'Solar Energy Services: Installation, Batteries and Maintenance',
  'Solar design and installation, battery backup, inverter upgrades, yearly maintenance and extended warranty across Nigeria. Also from our divisions: car sales, fleet management and construction.',
)

export default function Layout({ children }: { children: React.ReactNode }) {
  return children
}
