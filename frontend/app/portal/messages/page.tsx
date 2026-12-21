'use client'
import { useEffect, useRef, useState } from 'react'
import Link from 'next/link'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, Image as ImageIcon, Send } from 'lucide-react'
import toast from 'react-hot-toast'
import { errorMessage } from '@/lib/ops'
import { getMessages, sendMessage, uploadDoc } from '@/lib/portal'
import { Bubbles } from '@/components/messages/Bubbles'

/* A portal user's conversation with Empire. Checks for replies every 20 seconds while open. */
export default function PortalMessages() {
  const qc = useQueryClient()
  const { data = [], isLoading, isError, refetch } = useQuery({ queryKey: ['portal-messages'], queryFn: getMessages, refetchInterval: 20_000 })
  const [text, setText] = useState('')
  const [busy, setBusy] = useState(false)
  const fileRef = useRef<HTMLInputElement>(null)
  const endRef = useRef<HTMLDivElement>(null)

  useEffect(() => { endRef.current?.scrollIntoView({ block: 'end' }) }, [data.length])
  useEffect(() => { qc.invalidateQueries({ queryKey: ['portal-me'] }) }, [data.length, qc]) // clears the unread badge

  async function send(body: string, documentId?: number) {
    setBusy(true)
    try {
      await sendMessage(body, documentId)
      setText('')
      await refetch()
    } catch (err) {
      toast.error(errorMessage(err, 'Could not send'))
    } finally {
      setBusy(false)
    }
  }

  async function photo(e: React.ChangeEvent<HTMLInputElement>) {
    const f = e.target.files?.[0]
    e.target.value = ''
    if (!f) return
    if (f.size > 10 * 1024 * 1024) { toast.error('Photos must be 10 MB or smaller'); return }
    setBusy(true)
    try {
      const doc = await uploadDoc(f, 'MESSAGE_PHOTO')
      await sendMessage(text.trim(), doc.id)
      setText('')
      await refetch()
    } catch (err) {
      toast.error(errorMessage(err, 'Could not send the photo'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="flex flex-col" style={{ minHeight: 'calc(100vh - 9rem)' }}>
      <div className="flex items-center gap-2 mb-3">
        <Link href="/portal/" aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={20} /></Link>
        <div>
          <h1 className="font-heading text-lg font-semibold text-empire-navy">Messages</h1>
          <p className="text-[11px] text-gray-500">Empire usually replies within one working day. For emergencies call 09066059936.</p>
        </div>
      </div>

      <div className="flex-1 space-y-2">
        {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
        {isError && <p className="text-sm text-red-600">Could not load messages.</p>}
        {!isLoading && data.length === 0 && (
          <div className="bg-white rounded-lg border border-dashed border-gray-300 p-6 text-center text-sm text-gray-500">
            Ask a question, send a photo or tell us anything. Empire&apos;s team will reply here.
          </div>
        )}
        <Bubbles messages={data} mine={(m) => !m.fromStaff} />
        <div ref={endRef} />
      </div>

      <div className="sticky bottom-0 -mx-3 px-3 pt-2 bg-empire-cream/95 border-t border-gray-200"
        style={{ paddingBottom: 'calc(0.75rem + env(safe-area-inset-bottom))' }}>
        <div className="flex items-end gap-2">
          <button type="button" onClick={() => fileRef.current?.click()} disabled={busy} aria-label="Send a photo"
            className="p-2.5 border border-gray-300 bg-white rounded-md text-gray-600"><ImageIcon size={18} /></button>
          <input ref={fileRef} type="file" accept="image/*,application/pdf" className="hidden" onChange={photo} />
          <textarea rows={1} value={text} onChange={(e) => setText(e.target.value)} placeholder="Type a message" maxLength={2000}
            className="flex-1 border border-gray-200 rounded-md px-3 py-2.5 text-sm bg-white resize-none max-h-32" />
          <button type="button" onClick={() => text.trim() && send(text.trim())} disabled={busy || !text.trim()} aria-label="Send"
            className="p-2.5 btn-gold rounded-md disabled:opacity-50"><Send size={18} /></button>
        </div>
      </div>
    </div>
  )
}
