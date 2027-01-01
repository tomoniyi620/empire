import { pageMeta } from '@/lib/site'
import AreaSolarPage from '@/components/public/AreaSolarPage'

export const metadata = pageMeta(
  '/solar-installation/',
  'Solar Installation in Abuja: Gwarinpa, Kubwa, Lugbe, Maitama and More',
  'Solar panels with inverter and lithium battery backup for homes and businesses across Abuja, from Empire International Limited in Kado Estate. Site assessment, written quotation, installation and yearly maintenance.',
)

export default function Page() {
  return <AreaSolarPage />
}
