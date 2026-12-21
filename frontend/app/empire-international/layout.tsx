import { pageMeta } from '@/lib/site'

export const metadata = pageMeta(
  '/empire-international/',
  'About Empire International',
  'Empire International is an integrated enterprise building a global legacy through energy, mobility and shelter: powering progress, moving possibilities and building legacies.',
)

export default function Layout({ children }: { children: React.ReactNode }) {
  return children
}
