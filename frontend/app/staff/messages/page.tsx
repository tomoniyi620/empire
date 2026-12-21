'use client'
import { Suspense, useEffect, useRef, useState } from 'react'
import Link from 'next/link'
import { useSearchParams } from 'next/navigation'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, ChevronRight, Send } from 'lucide-react'
import toast from 'react-hot-toast'
import { errorMessage } from '@/lib/ops'
import { getThread, getThreads, msgTime, replyThread, ROLE_LABEL } from '@/lib/portal'
import { Bubbles } from '@/components/messages/Bubbles'
import { useAppBase, usePortalRoleFilter } from '@/lib/appBase'

/* Staff inbox for messages from customers, technicians, suppliers and marketers. Each department sees the people it answers. */
export default function StaffMessagesPage() {
  return (
    <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}>
      <StaffMessages />
    </Suspense>
  )
}

function StaffMessages() {
  const u = useSearchParams().get('u')
  return u ? <Conversation username={u} /> : <Threads />
}

function Threads() {
  const { data: all = [], isLoading, isError } = useQuery({ queryKey: ['staff-threads'], queryFn: getThreads, refetchInterval: 30_000 })
  const base = useAppBase()
  const mineRole = usePortalRoleFilter()
  const data = all.filter((t) => mineRole(t.role))
  const [role, setRole] = useState('')
  const roles: string[] = Array.from(new Set<string>(data.map((t) => t.role)))
  const shown = role ? data.filter((t) => t.role === role) : data
  return (
    <div className="space-y-3">
      <div className="flex items-center gap-2">
        <Link href={`${base}/portal/`} aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={20} /></Link>
        <div>
          <h1 className="font-heading text-lg font-semibold text-empire-navy">Messages</h1>
          <p className="text-[11px] text-gray-500">Replies go to the person&apos;s portal. Anyone in your department can answer.</p>
        </div>
      </div>
      {roles.length > 1 && (
        <div className="flex gap-1.5 flex-wrap">
          {['', ...roles].map((r) => (
            <button key={r || 'all'} onClick={() => setRole(r)}
              className={`text-xs rounded-full border px-3 py-1.5 ${role === r ? 'bg-empire-navy text-white border-empire-navy' : 'bg-white border-gray-200 text-gray-600'}`}>
              {r ? `${ROLE_LABEL[r] || r}s` : 'All'}
            </button>
          ))}
        </div>
      )}
      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {isError && <p className="text-sm text-red-600">Could not load messages.</p>}
      {!isLoading && shown.length === 0 && (
        <div className="bg-white rounded-lg border border-dashed border-gray-300 p-6 text-center text-sm text-gray-500">No messages yet.</div>
      )}
      <ul className="space-y-2">
        {shown.map((t) => (
          <li key={t.username}>
            <Link href={`${base}/messages/?u=${encodeURIComponent(t.username)}`} className="flex items-center justify-between gap-2 bg-white rounded-lg border border-gray-100 p-3">
              <span className="min-w-0">
                <span className="block text-sm font-medium text-empire-navy truncate">{t.partyName}</span>
                <span className="block text-[11px] text-gray-500">{ROLE_LABEL[t.role] || t.role} · {msgTime(t.lastAt)}</span>
                <span className={`block text-xs truncate ${t.unread ? 'text-gray-900 font-medium' : 'text-gray-500'}`}>{t.lastMessage}</span>
              </span>
              <span className="flex items-center gap-1 shrink-0">
                {t.unread > 0 && <span className="min-w-[20px] h-5 rounded-full bg-red-600 text-white text-[11px] flex items-center justify-center px-1">{t.unread}</span>}
                <ChevronRight size={16} className="text-gray-400" />
              </span>
            </Link>
          </li>
        ))}
      </ul>
    </div>
  )
}

function Conversation({ username }: { username: string }) {
  const base = useAppBase()
  const qc = useQueryClient()
  const { data, isLoading, isError, error, refetch } = useQuery({ queryKey: ['staff-thread', username], queryFn: () => getThread(username), refetchInterval: 20_000 })
  const [text, setText] = useState('')
  const [busy, setBusy] = useState(false)
  const endRef = useRef<HTMLDivElement>(null)
  const count = data?.messages.length || 0

  useEffect(() => { endRef.current?.scrollIntoView({ block: 'end' }) }, [count])
  useEffect(() => { qc.invalidateQueries({ queryKey: ['staff-unread'] }) }, [count, qc])

  async function send() {
    const body = text.trim()
    if (!body) return
    setBusy(true)
    try {
      await replyThread(username, body)
      setText('')
      await refetch()
      qc.invalidateQueries({ queryKey: ['staff-threads'] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not send'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="flex flex-col" style={{ minHeight: 'calc(100vh - 12rem)' }}>
      <div className="flex items-center gap-2 mb-3">
        <Link href={`${base}/messages/`} aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={20} /></Link>
        <div className="min-w-0">
          <h1 className="font-heading text-lg font-semibold text-empire-navy truncate">{data?.partyName || username}</h1>
          {data && <p className="text-[11px] text-gray-500">{ROLE_LABEL[data.role] || data.role} · {username}</p>}
        </div>
      </div>
      <div className="flex-1 space-y-2">
        {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
        {isError && <p className="text-sm text-red-600">{errorMessage(error, 'Could not load this conversation.')}</p>}
        {data && data.messages.length === 0 && <p className="text-sm text-gray-500">No messages yet. Write the first one below.</p>}
        {data && <Bubbles messages={data.messages} mine={(m) => m.fromStaff} showStaffName />}
        <div ref={endRef} />
      </div>
      {data && (
        <div className="sticky bottom-16 -mx-3 px-3 py-2 bg-empire-cream/95 border-t border-gray-200">
          <div className="flex items-end gap-2">
            <textarea rows={2} value={text} onChange={(e) => setText(e.target.value)} placeholder={`Reply to ${data.partyName}`} maxLength={2000}
              className="flex-1 border border-gray-200 rounded-md px-3 py-2 text-sm bg-white resize-none" />
            <button onClick={send} disabled={busy || !text.trim()} aria-label="Send" className="p-2.5 btn-gold rounded-md disabled:opacity-50"><Send size={18} /></button>
          </div>
        </div>
      )}
    </div>
  )
}
