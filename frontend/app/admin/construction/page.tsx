'use client'
// Construction is the third business. Its operations app is not built yet; this keeps its place in the menu.
import Link from 'next/link'
import { HardHat } from 'lucide-react'

export default function ConstructionComingPage() {
  return (
    <div className="max-w-xl mx-auto py-10 text-center space-y-4">
      <HardHat size={40} className="mx-auto text-empire-gold-dark" />
      <h1 className="text-xl font-semibold text-empire-navy">Construction</h1>
      <p className="text-sm text-gray-600">
        The Construction operations app is not built yet. When it is, its jobs, quotes, suppliers and payments will open from here,
        the same way Solar Operations and Automobile do.
      </p>
      <p className="text-sm text-gray-600">
        Construction projects already show on the website under Our Work. Add or change them in Portfolio.
      </p>
      <div className="flex justify-center gap-2 text-sm">
        <Link href="/admin/portfolio" className="rounded-lg bg-empire-navy text-white px-4 py-2">Open Portfolio</Link>
        <Link href="/construction" className="rounded-lg border px-4 py-2">See the Construction page</Link>
      </div>
    </div>
  )
}
