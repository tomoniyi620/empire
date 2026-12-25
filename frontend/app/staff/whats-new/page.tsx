'use client'
import { useQuery } from '@tanstack/react-query'
import api from '@/lib/api'
import { fmtDate } from '@/lib/ops'

interface Release { version: string; date: string; title: string; notes: string[] }

/** What changed in each update, newest first (admins are notified when each one goes live). */
export default function WhatsNewPage() {
  const { data, isLoading, isError } = useQuery({ queryKey: ['release-notes'], queryFn: async () => (await api.get<Release[]>('/ops/release-notes')).data })
  return (
    <div className="mx-auto max-w-3xl space-y-4 pb-10">
      <h1 className="text-xl font-bold text-empire-navy">What&apos;s new</h1>
      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {isError && <p className="text-sm text-red-600">Could not load the update notes.</p>}
      {(data || []).map((r) => (
        <section key={r.version} className="rounded-lg border border-gray-100 bg-white p-4">
          <p className="text-xs text-gray-500">{fmtDate(r.date)}</p>
          <h2 className="font-semibold text-empire-navy">{r.title}</h2>
          <ul className="mt-2 ml-5 list-disc space-y-1 text-sm text-gray-800">{r.notes.map((n) => <li key={n}>{n}</li>)}</ul>
        </section>
      ))}
    </div>
  )
}
