'use client'
import { useState } from 'react'
import { Download, Loader2 } from 'lucide-react'
import toast from 'react-hot-toast'
import api from '@/lib/api'

/** A request for quotation, made from Empire's RFQ template: the PDF to send to the supplier, the Word copy to keep. */
export default function RfqFiles({ no, dirty }: { no: string; dirty: boolean }) {
  const [busy, setBusy] = useState('')
  async function get(ext: 'pdf' | 'docx') {
    if (dirty) { toast.error('Save the RFQ first, so the document has your changes'); return }
    setBusy(ext)
    try {
      const r = await api.get(`/rfq/${encodeURIComponent(no)}.${ext}`, { responseType: 'blob', timeout: 0 })
      const name = /filename="?([^";]+)"?/.exec(String(r.headers['content-disposition'] || ''))?.[1] || `${no}-Request-for-Quotation.${ext}`
      const url = URL.createObjectURL(r.data as Blob)
      const a = document.createElement('a'); a.href = url; a.download = name
      document.body.appendChild(a); a.click(); a.remove()
      setTimeout(() => URL.revokeObjectURL(url), 60000)
    } catch { toast.error('Could not make the RFQ document') } finally { setBusy('') }
  }
  return (
    <div className="rounded-md border border-gray-200 bg-white px-3 py-2.5 space-y-2">
      <div className="text-sm font-medium text-empire-navy">Request for quotation document</div>
      <div className="flex gap-2">
        {(['pdf', 'docx'] as const).map((ext) => (
          <button key={ext} type="button" onClick={() => get(ext)} disabled={!!busy}
            className="flex-1 flex items-center justify-center gap-1.5 rounded-md border border-gray-300 py-2 text-sm text-empire-navy">
            {busy === ext ? <Loader2 size={15} className="animate-spin" /> : <Download size={15} />} {ext === 'pdf' ? 'PDF (to send)' : 'Word (to keep)'}
          </button>
        ))}
      </div>
      <p className="text-[11px] text-gray-500">Once the supplier replies: set the status to Returned, enter their prices on the lines, and attach their returned RFQ under Documents. The Word copy then shows their prices in Schedule 1.</p>
    </div>
  )
}
