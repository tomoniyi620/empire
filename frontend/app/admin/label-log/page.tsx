'use client'
import { useState } from 'react'
import { LabelReads } from '@/components/LabelPhoto'

const day = (d: Date) => d.toISOString().slice(0, 10)

/** Admins: every use of the label reader, with who, when, where (GPS) and the geotagged photo. */
export default function LabelLogPage() {
  const [from, setFrom] = useState(day(new Date(Date.now() - 30 * 86400000)))
  const [to, setTo] = useState(day(new Date()))
  return (
    <div className="space-y-3 max-w-3xl">
      <div>
        <h1 className="text-xl font-semibold text-empire-navy">Label reader log</h1>
        <p className="text-sm text-gray-500">Every photo of a label taken on a site assessment: who took it, when, where (GPS) and what was read. Admins can save a photo with a reason so it is not deleted; only a super admin can delete one.</p>
      </div>
      <div className="flex flex-wrap gap-3 items-end text-sm">
        <label>From<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} className="block mt-0.5 rounded border border-gray-200 px-2 py-1" /></label>
        <label>To<input type="date" value={to} onChange={(e) => setTo(e.target.value)} className="block mt-0.5 rounded border border-gray-200 px-2 py-1" /></label>
      </div>
      <LabelReads from={from} to={to} empty="No label photos in these dates." />
    </div>
  )
}
