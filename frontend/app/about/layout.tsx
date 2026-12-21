import { pageMeta } from '@/lib/site'

export const metadata = pageMeta(
  '/about/',
  'About Us',
  'Empire International Limited is a solar energy company helping Nigerian homes and businesses own their power with reliable solar systems. Our divisions, Empire Automobile and Empire Construction, serve the same customers. Based in Abuja.',
)

export default function Layout({ children }: { children: React.ReactNode }) {
  return children
}
