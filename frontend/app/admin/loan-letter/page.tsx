'use client'
import { useEffect, useState } from 'react'
import { useRouter } from 'next/navigation'
import { useQuery } from '@tanstack/react-query'
import { Download, Landmark, Loader2 } from 'lucide-react'
import toast from 'react-hot-toast'
import api from '@/lib/api'
import { getAuthUser } from '@/lib/auth'

const year = new Date().getFullYear()

/**
 * The loan letter: one letter for the whole company confirming the loans it received in a period (solar and Automobile
 * Loans tabs together), for one lender or all of them, as a PDF or Word document. Super admins only.
 */
export default function LoanLetterPage() {
  const router = useRouter()
  const me = getAuthUser()
  const [lender, setLender] = useState('')
  const [from, setFrom] = useState(`${year}-01-01`)
  const [to, setTo] = useState(`${year}-12-31`)
  const [busy, setBusy] = useState('')

  useEffect(() => { if (me && me.role !== 'SUPER_ADMIN') router.replace('/admin') }, [me, router])

  const { data: lenders = [] } = useQuery({
    queryKey: ['loan-letter-lenders'],
    queryFn: () => api.get<string[]>('/loan-letter/lenders').then((r) => r.data),
    enabled: me?.role === 'SUPER_ADMIN',
  })

  async function get(ext: 'pdf' | 'docx') {
    if (!from || !to) { toast.error('Choose the start and end dates'); return }
    if (to < from) { toast.error('The end date is before the start date'); return }
    setBusy(ext)
    try {
      const r = await api.get(`/loan-letter/letter.${ext}`, { params: { from, to, lender: lender || undefined }, responseType: 'blob', timeout: 0 })
      const name = `Loan-letter-${from}-to-${to}${lender ? '-' + lender.replace(/[^A-Za-z0-9]+/g, '-').replace(/^-|-$/g, '') : ''}.${ext}`
      const url = URL.createObjectURL(r.data as Blob)
      const a = document.createElement('a')
      a.href = url
      a.download = name
      a.click()
      setTimeout(() => URL.revokeObjectURL(url), 10000)
    } catch { toast.error('Could not make the loan letter') } finally { setBusy('') }
  }

  if (me?.role !== 'SUPER_ADMIN') return null

  return (
    <div className="space-y-4 max-w-2xl">
      <div>
        <h1 className="text-2xl font-bold text-empire-navy flex items-center gap-2"><Landmark size={22} /> Loan letter</h1>
        <p className="text-sm text-gray-500">
          One letter for the whole company confirming the loans it received in a period, from the solar and Automobile Loans tabs together:
          each loan, the totals, what was repaid by the end of the period and what was still owed then, with lines for the company and the lender to sign.
        </p>
      </div>

      <div className="admin-card space-y-3">
        <label className="block text-sm">
          <span className="text-gray-600">Lender</span>
          <select value={lender} onChange={(e) => setLender(e.target.value)} className="mt-1 w-full border rounded-md px-2 py-1.5 text-sm">
            <option value="">All lenders</option>
            {lenders.map((l) => <option key={l} value={l}>{l}</option>)}
          </select>
        </label>
        <div className="flex flex-wrap gap-3">
          <label className="text-sm">
            <span className="text-gray-600">From</span>
            <input type="date" value={from} onChange={(e) => setFrom(e.target.value)} className="mt-1 block border rounded-md px-2 py-1.5 text-sm" />
          </label>
          <label className="text-sm">
            <span className="text-gray-600">To</span>
            <input type="date" value={to} onChange={(e) => setTo(e.target.value)} className="mt-1 block border rounded-md px-2 py-1.5 text-sm" />
          </label>
        </div>
        <div className="flex flex-wrap gap-2 pt-1">
          {(['pdf', 'docx'] as const).map((ext) => (
            <button key={ext} onClick={() => get(ext)} disabled={!!busy}
              className="flex items-center gap-1.5 rounded-md bg-empire-navy px-4 py-2 text-sm font-medium text-white disabled:opacity-60">
              {busy === ext ? <Loader2 size={15} className="animate-spin" /> : <Download size={15} />} {ext === 'pdf' ? 'Download PDF' : 'Download Word'}
            </button>
          ))}
        </div>
        <p className="text-xs text-gray-500">Only loans recorded on the Loans tabs appear. A loan missing from the letter needs adding to its Loans tab first.</p>
      </div>
    </div>
  )
}
