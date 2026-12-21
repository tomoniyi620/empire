'use client'
import Link from 'next/link'
import { useRouter } from 'next/navigation'
import { ArrowLeft } from 'lucide-react'
import SolarNeeds, { SIM_KEY } from '@/components/ops/SolarNeeds'

/**
 * Green Energy marketers: the solar needs simulator, to size a system for a prospect and share it with them.
 * "Attach to a new lead" opens the lead form with the simulation attached; Sales gets it with the lead.
 */
export default function PortalSolarNeeds() {
  const router = useRouter()
  return (
    <div className="space-y-3">
      <Link href="/portal/" className="inline-flex items-center gap-1 text-sm text-gray-500"><ArrowLeft size={16} /> Back</Link>
      <SolarNeeds onAttach={(sim) => {
        try { sessionStorage.setItem(SIM_KEY, JSON.stringify(sim)) } catch { /* private mode */ }
        router.push('/portal/form/?t=LEAD')
      }} />
      <p className="text-[11px] text-gray-500">
        Attach it to a lead and Empire&apos;s team gets the appliance list and the suggested system with it: the basis for the site assessment and the quote.
      </p>
    </div>
  )
}
