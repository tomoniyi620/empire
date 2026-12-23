'use client'
import { useState } from 'react'
import toast from 'react-hot-toast'
import { errorMessage } from '@/lib/ops'
import { openPaidProof } from '@/lib/portal'

/** Opens the transfer receipt Empire attached to a commission payment. */
export default function PaidProofButton({ no }: { no: string }) {
  const [busy, setBusy] = useState(false)
  return (
    <button type="button" disabled={busy} className="rounded border border-empire-gold bg-empire-gold/10 px-2 py-0.5 text-[11px] font-medium text-empire-navy"
      onClick={async () => {
        setBusy(true)
        try { await openPaidProof(no) } catch (e) { toast.error(errorMessage(e, 'Could not open the proof of payment')) } finally { setBusy(false) }
      }}>
      {busy ? 'Opening…' : 'Proof'}
    </button>
  )
}
