import { pageMeta } from '@/lib/site'

export const metadata = pageMeta(
  '/privacy/',
  'Privacy Policy',
  'How Empire International Limited collects, uses and protects your personal information, under the Nigeria Data Protection Act 2023.',
)

export default function Layout({ children }: { children: React.ReactNode }) {
  return children
}
