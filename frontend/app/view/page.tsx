'use client'
import { Suspense, useEffect, useState } from 'react'
import { useSearchParams } from 'next/navigation'
import { Download, ExternalLink, FileText, Phone } from 'lucide-react'
import { getAuthUser, isPortalUser } from '@/lib/auth'
import { PHONE } from '@/lib/site'
import { useSiteImages } from '@/lib/siteImages'
import Tagline from '@/components/Tagline'

/*
 * A document sent to a customer as a link (quotation, invoice, receipt). Opening it tells the staff member who sent
 * it that it was read. A signed-in staff member opening the link to check it is not counted.
 */
export default function ViewDocPage() {
  return (
    <Suspense fallback={<Centered>Loading…</Centered>}>
      <ViewDoc />
    </Suspense>
  )
}

type Info = { docName: string; number: string; fileName: string; business: string }

function ViewDoc() {
  const token = useSearchParams().get('t') ?? ''
  const img = useSiteImages()
  const [info, setInfo] = useState<Info | null>(null)
  const [error, setError] = useState(false)

  useEffect(() => {
    if (!token) { setError(true); return }
    const u = getAuthUser()
    const staff = !!u && !isPortalUser(u)
    fetch(`/api/public/doc/${encodeURIComponent(token)}${staff ? '?preview=1' : ''}`)
      .then((r) => (r.ok ? r.json() : Promise.reject(new Error(String(r.status)))))
      .then(setInfo)
      .catch(() => setError(true))
  }, [token])

  if (error) return <Centered>This link is not valid or has been removed. Please call us on {PHONE} for a new copy.</Centered>
  if (!info) return <Centered>Loading…</Centered>

  const file = `/api/public/doc/${encodeURIComponent(token)}/file`
  const company = info.business === 'AUTOMOBILE' ? 'Empire Automobile' : 'Empire International Limited'
  return (
    <div className="min-h-screen bg-empire-cream">
      <header className="bg-empire-navy text-white">
        <div className="max-w-3xl mx-auto flex items-center gap-3 px-4 py-3">
          <span className="w-10 h-10 rounded-full bg-white flex items-center justify-center overflow-hidden shrink-0">
            <img src={img('emblem')} alt="" className="w-9 h-9 object-contain" />
          </span>
          <div className="min-w-0">
            <p className="font-heading font-semibold truncate">{company}</p>
            <p className="text-xs text-gray-300 truncate">{info.docName} {info.number}</p>
          </div>
        </div>
      </header>
      <main className="max-w-3xl mx-auto px-4 py-5 space-y-4">
        <div className="bg-white rounded-xl border border-gray-100 p-4 flex items-start gap-3">
          <FileText className="text-empire-gold-dark shrink-0 mt-0.5" />
          <div className="min-w-0 flex-1">
            <h1 className="font-semibold text-empire-navy">Your {info.docName.toLowerCase()} {info.number}</h1>
            <p className="text-sm text-gray-600">Open it to read it, or save it to your phone.</p>
            <div className="mt-3 flex flex-wrap gap-2">
              <a href={file} target="_blank" rel="noopener" className="btn-gold text-sm px-4 py-2 inline-flex items-center gap-1.5"><ExternalLink size={16} /> Open</a>
              <a href={`${file}?download=1`} className="inline-flex items-center gap-1.5 rounded-full border border-gray-300 bg-white px-4 py-2 text-sm text-empire-navy"><Download size={16} /> Save</a>
              <a href={`tel:${PHONE}`} className="inline-flex items-center gap-1.5 rounded-full border border-gray-300 bg-white px-4 py-2 text-sm text-empire-navy"><Phone size={16} /> Call us</a>
            </div>
          </div>
        </div>
        {/* phones usually open the PDF with the Open button; larger screens show it here */}
        <iframe title={`${info.docName} ${info.number}`} src={file} className="hidden sm:block w-full h-[80vh] rounded-xl border border-gray-200 bg-white" />
        <Tagline className="pt-4" />
      </main>
    </div>
  )
}

function Centered({ children }: { children: React.ReactNode }) {
  return <div className="min-h-screen flex items-center justify-center p-6 text-center text-sm text-gray-600 bg-empire-cream">{children}</div>
}
