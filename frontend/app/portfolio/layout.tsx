import { pageMeta } from '@/lib/site'

export const metadata = pageMeta(
  '/portfolio/',
  'Our Solar Installations and Projects',
  'Solar systems and projects we have installed for homes and businesses across Nigeria, with photos and system details.',
)

export default function Layout({ children }: { children: React.ReactNode }) {
  return children
}
