import { pageMeta } from '@/lib/site'

export const metadata = pageMeta(
  '/construction/',
  'Construction and Renovation in Abuja',
  'New builds, renovations and solar-ready buildings in Abuja and across Nigeria, planned and delivered by Empire Construction.',
)

export default function Layout({ children }: { children: React.ReactNode }) {
  return children
}
