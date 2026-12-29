'use client'
import { useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { FileCheck2, Paperclip, Plus, Upload, X } from 'lucide-react'
import toast from 'react-hot-toast'
import { docsForRecord, linkPayDoc, openPayDoc, uploadPayDoc } from '@/lib/paydocs'
import { errorMessage } from '@/lib/ops'

/* Proof of payment (receipt or transfer slip) on the form of any record that pays money in or out of the company.
   Saved row: the file is uploaded, filed under the record's business and linked at once. New row: the file is kept
   and attached right after saving. Records that cover several payments (a PO's deposit and balance, a work order's
   technician pay, a car's purchase, shipping and duty) take several receipts. */

export const PROOF_SHEETS = [
  // Solar
  'Payments', 'Referral_Payments', 'Expenses', 'Misc_Costs', 'Payroll', 'Loan_Payments', 'Purchase_Orders', 'Deliveries', 'Work_Orders',
  'PDC_Register', 'Loans',
  // Automobile
  'Auto_Buyer_Payments', 'Auto_Vendor_Payments', 'Auto_Client_Loan_Repayments', 'Auto_Supplier_Payments', 'Auto_Client_Payments',
  'Auto_Client_Loans', 'Auto_Marketer_Payments', 'Auto_Payroll', 'Auto_Repayments', 'Auto_Expenses', 'Auto_Vehicles', 'Auto_Loans',
  // Company
  'Company_Entries', 'Company_VAT_Payments', 'Company_Tax_Payments', 'Company_Fixed_Assets',
]
const ACCEPT = 'image/*,application/pdf'
const MAX = 10 * 1024 * 1024

/** Upload the file under the record's business and link it to the record; fills the reference and date where blank. */
export async function attachProof(file: File, sheet: string, key: string): Promise<string> {
  const p = await docsForRecord(sheet, key)
  const doc = await uploadPayDoc(file, p.business)
  const linked = await linkPayDoc(doc.id, sheet, key, true)
  const filled = linked.filledNow?.length ? ` (filled in: ${linked.filledNow.join(', ')})` : ''
  const note = linked.linkNotes?.length ? ` ${linked.linkNotes.join(' ')}` : ''
  return `Proof of payment attached${filled}.${note}`
}

export default function ProofOfPayment({ sheet, rowKey, editable, pending, onPending }: {
  sheet: string
  /** null for a new entry */
  rowKey: string | null
  editable: boolean
  pending: File | null
  onPending: (f: File | null) => void
}) {
  const qc = useQueryClient()
  const input = useRef<HTMLInputElement>(null)
  const [busy, setBusy] = useState(false)
  // a new entry asks with a key that matches nothing; 403 means no access to payment documents
  const q = useQuery({
    queryKey: ['proof', sheet, rowKey || ''],
    queryFn: () => docsForRecord(sheet, rowKey || '__new__'),
    retry: false,
    staleTime: 30_000,
  })
  if (q.isLoading || q.isError || !q.data) return null
  const { multi, canUpload } = q.data
  const docs = rowKey ? q.data.docs : []
  const canAdd = editable && canUpload && !pending && (docs.length === 0 || multi)

  async function chosen(f: File | undefined) {
    if (!f) return
    if (f.size > MAX) { toast.error('That file is over 10 MB'); return }
    if (!rowKey) { onPending(f); return }
    setBusy(true)
    try {
      toast.success(await attachProof(f, sheet, rowKey), { duration: 6000 })
      qc.invalidateQueries({ queryKey: ['proof', sheet, rowKey] })
      qc.invalidateQueries({ queryKey: ['ops-rows', sheet] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not attach the file'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="bg-white border border-gray-200 rounded-md px-3 py-2.5 text-sm">
      <div className="flex items-center justify-between gap-2">
        <span className="flex items-center gap-2 text-empire-navy font-medium">
          <Paperclip size={15} /> Proof of payment{docs.length > 1 ? ` (${docs.length})` : ''}
        </span>
        {canAdd && (
          <button type="button" disabled={busy} onClick={() => input.current?.click()}
            className="flex items-center gap-1.5 text-xs font-semibold bg-empire-navy text-white rounded-md px-2.5 py-1.5 disabled:opacity-50">
            {docs.length ? <Plus size={13} /> : <Upload size={13} />} {busy ? 'Uploading…' : docs.length ? 'Add another receipt' : 'Upload receipt or slip'}
          </button>
        )}
      </div>
      <input ref={input} type="file" accept={ACCEPT} className="hidden"
        onChange={(e) => { chosen(e.target.files?.[0]); e.target.value = '' }} />
      {docs.map((doc) => (
        <button key={doc.id} type="button" onClick={() => openPayDoc(doc).catch((e) => toast.error(errorMessage(e, 'Could not open the file')))}
          className="mt-1.5 flex items-center gap-2 text-emerald-700 underline text-left">
          <FileCheck2 size={15} className="shrink-0" /> <span className="truncate">{doc.fileName}</span>
          <span className="text-gray-500 no-underline whitespace-nowrap">
            {doc.amount ? `₦${Number(doc.amount).toLocaleString('en-NG')} · ` : ''}#{doc.id}
          </span>
        </button>
      ))}
      {pending && (
        <div className="mt-1.5 flex items-center justify-between gap-2 text-gray-700">
          <span className="truncate">{pending.name}: attached when you save</span>
          <button type="button" onClick={() => onPending(null)} aria-label="Remove the file" className="p-1 text-gray-500"><X size={15} /></button>
        </div>
      )}
      {docs.length === 0 && !pending && (
        <p className="mt-1 text-[11px] text-gray-500">
          A photo or PDF of the receipt or bank transfer slip (up to 10 MB). It is filed under Payment documents too.
          {multi ? ' This record can hold several receipts, one for each payment.' : ''}
        </p>
      )}
      {multi && docs.length > 0 && (
        <p className="mt-1 text-[11px] text-gray-500">One receipt for each payment made on this record.</p>
      )}
    </div>
  )
}
