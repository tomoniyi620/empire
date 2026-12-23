'use client'
import { useState } from 'react'
import Link from 'next/link'
import { useQuery } from '@tanstack/react-query'
import { ChevronRight, KeyRound, MessageCircle } from 'lucide-react'
import { fmtDate } from '@/lib/ops'
import { getInbox, FORM_TITLES, ROLE_LABEL, STATUS_TONE, type FormStatus } from '@/lib/portal'
import { useAppBase, usePortalRoleFilter } from '@/lib/appBase'
import BackButton from '@/components/BackButton'

const FILTERS: { key: string; label: string }[] = [
  { key: 'SUBMITTED', label: 'To review' },
  { key: 'REJECTED', label: 'Sent back' },
  { key: 'APPROVED', label: 'Approved' },
]

const SHORT: Record<FormStatus, string> = { DRAFT: 'Draft', SUBMITTED: 'To review', APPROVED: 'Approved', REJECTED: 'Sent back' }

export default function PortalInbox() {
  const [filter, setFilter] = useState('SUBMITTED')
  const { data: all = [], isLoading, isError } = useQuery({ queryKey: ['portal-inbox', filter], queryFn: () => getInbox(filter) })
  const base = useAppBase()
  const mineRole = usePortalRoleFilter()
  const data = all.filter((s) => mineRole(s.ownerRole))

  return (
    <div className="space-y-3">
      <div className="flex items-center justify-between">
        <div>
          <BackButton />
          <h1 className="font-heading text-lg font-semibold text-empire-navy">Portal forms</h1>
          <p className="text-[11px] text-gray-500">{base === '/auto'
            ? 'Feedback from car buyers, fleet clients and fleet operators.'
            : 'From customers, technicians, suppliers and marketers. Your department reviews its own forms.'}</p>
        </div>
        <div className="flex gap-1.5 shrink-0">
          <Link href={`${base}/messages/`} className="flex items-center gap-1 text-xs border border-gray-200 bg-white rounded px-2.5 py-1.5">
            <MessageCircle size={14} /> Messages
          </Link>
          <Link href={`${base}/portal/accounts/`} className="flex items-center gap-1 text-xs border border-gray-200 bg-white rounded px-2.5 py-1.5">
            <KeyRound size={14} /> Logins
          </Link>
        </div>
      </div>

      <div className="flex gap-1.5">
        {FILTERS.map((f) => (
          <button key={f.key} onClick={() => setFilter(f.key)}
            className={`text-xs rounded-full border px-3 py-1.5 ${filter === f.key ? 'bg-empire-navy text-white border-empire-navy' : 'bg-white border-gray-200 text-gray-600'}`}>
            {f.label}
          </button>
        ))}
      </div>

      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {isError && <p className="text-sm text-red-600">Could not load forms.</p>}
      {!isLoading && data.length === 0 && (
        <div className="bg-white rounded-lg border border-dashed border-gray-300 p-6 text-center text-sm text-gray-500">Nothing here.</div>
      )}

      <ul className="space-y-2">
        {data.map((s) => (
          <li key={s.id}>
            <Link href={`${base}/portal/review/?id=${s.id}`} className="flex items-center justify-between gap-2 bg-white rounded-lg border border-gray-100 p-3">
              <span className="min-w-0">
                <span className="block text-sm font-medium text-empire-navy">{FORM_TITLES[s.type]}{s.refKey ? ` · ${s.refKey}` : ''}</span>
                <span className="block text-xs text-gray-600 truncate">{ROLE_LABEL[s.ownerRole] || s.ownerRole}: {s.partyName}</span>
                <span className="block text-[11px] text-gray-400">Sent {fmtDate(s.submittedAt)}{s.reviewedBy ? ` · reviewed by ${s.reviewedBy}` : ''}</span>
              </span>
              <span className="flex items-center gap-1 shrink-0">
                <span className={`text-[11px] border rounded-full px-2 py-0.5 ${STATUS_TONE[s.status]}`}>{SHORT[s.status]}</span>
                <ChevronRight size={16} className="text-gray-400" />
              </span>
            </Link>
          </li>
        ))}
      </ul>
    </div>
  )
}
