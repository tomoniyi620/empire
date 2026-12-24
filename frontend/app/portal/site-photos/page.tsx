'use client'
import { Suspense } from 'react'
import Link from 'next/link'
import { useSearchParams } from 'next/navigation'
import { ArrowLeft } from 'lucide-react'
import SitePhotos from '@/components/SitePhotos'

/** The technician's before and after photos for one of their work orders. */
export default function PortalSitePhotosPage() {
  return <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}><Screen /></Suspense>
}

function Screen() {
  const wo = useSearchParams().get('wo') || ''
  return (
    <div className="space-y-2 pb-6">
      <Link href="/portal/" className="inline-flex items-center gap-1 text-sm text-empire-navy"><ArrowLeft size={16} /> My work orders</Link>
      {wo ? <SitePhotos wo={wo} /> : <p className="text-sm text-gray-500">Choose a work order from your portal.</p>}
    </div>
  )
}
