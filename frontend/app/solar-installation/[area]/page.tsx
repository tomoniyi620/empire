import { notFound } from 'next/navigation'
import { pageMeta } from '@/lib/site'
import { AREAS, areaBySlug } from '@/lib/areas'
import AreaSolarPage from '@/components/public/AreaSolarPage'

export const dynamicParams = false

export function generateStaticParams() {
  return AREAS.map((a) => ({ area: a.slug }))
}

export function generateMetadata({ params }: { params: { area: string } }) {
  const a = areaBySlug(params.area)
  if (!a) return {}
  return pageMeta(
    `/solar-installation/${a.slug}/`,
    `Solar Installation in ${a.name}, Abuja: Packages and Prices`,
    `Solar panels with inverter and lithium battery backup for homes and businesses in ${a.name}, Abuja. Packages for 1 to 5 bedroom homes, site assessment, installation and yearly maintenance from Empire International Limited.`,
  )
}

export default function Page({ params }: { params: { area: string } }) {
  const a = areaBySlug(params.area)
  if (!a) notFound()
  return <AreaSolarPage area={a} />
}
