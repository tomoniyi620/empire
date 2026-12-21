import { pageMeta } from '@/lib/site'

export const metadata = pageMeta(
  '/automobile/',
  'Cars for Sale and Fleet Management in Abuja',
  'Buy checked cars with clear pricing and paperwork, put your car to work with our fleet management, or drive a car from our fleet. Empire Automobile, Abuja.',
)

export default function Layout({ children }: { children: React.ReactNode }) {
  return children
}
