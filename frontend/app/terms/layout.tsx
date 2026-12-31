import { pageMeta } from '@/lib/site'

export const metadata = pageMeta(
  '/terms/',
  'Terms of Service',
  'The terms for using the Empire International Limited website, customer portal and app.',
)

export default function Layout({ children }: { children: React.ReactNode }) {
  return children
}
