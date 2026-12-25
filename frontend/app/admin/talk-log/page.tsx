'use client'
// The walkie-talkie log (admins): every voice message, who sent it where and when, how long, and who has heard it.
// Messages delete themselves after 90 days; a super admin can delete one sooner.
import { useMemo, useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import { ArrowDown, ArrowUp, Bookmark, BookmarkCheck, Download, Pause, Play, Radio, Trash2 } from 'lucide-react'
import api from '@/lib/api'
import { errorMessage, fmtDate } from '@/lib/ops'
import { confirmDelete } from '@/lib/confirm'

type Row = { id: number; channel: string; channelTitle: string; from: string; fromUser: string; at: string; seconds: number; heardBy: string[]; deletesOn: string | null
  kept: boolean; keptReason: string | null; keptBy: string | null; keptAt: string | null; contentType: string }
type Data = { clips: Row[]; canDelete: boolean; keepDays: number }
type Key = 'at' | 'from' | 'channelTitle' | 'seconds' | 'heard'

const iso = (d: Date) => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10)

export default function TalkLogPage() {
  const qc = useQueryClient()
  const [from, setFrom] = useState(iso(new Date(Date.now() - 30 * 86400000)))
  const [to, setTo] = useState(iso(new Date()))
  const [q, setQ] = useState('')
  const [keptOnly, setKeptOnly] = useState(false)
  const [view, setView] = useState<'all' | 'people'>('people')
  const [sort, setSort] = useState<{ k: Key; dir: 1 | -1 }>({ k: 'at', dir: -1 })
  const [playing, setPlaying] = useState<number | null>(null)
  const audio = useRef<HTMLAudioElement | null>(null)
  const res = useQuery({ queryKey: ['talk-log', from, to, keptOnly], queryFn: async () => (await api.get<Data>('/talk/log', { params: { from, to, kept: keptOnly } })).data })

  const rows = useMemo(() => {
    const words = q.trim().toLowerCase().split(/\s+/).filter(Boolean)
    const list = (res.data?.clips || []).filter((r) => {
      const hay = `${r.from} ${r.channelTitle} ${r.heardBy.join(' ')}`.toLowerCase()
      return words.every((w) => hay.includes(w))
    })
    const val = (r: Row) => sort.k === 'heard' ? r.heardBy.length : r[sort.k]
    return [...list].sort((a, b) => {
      const x = val(a), y = val(b)
      return (typeof x === 'number' ? (x as number) - (y as number) : String(x).localeCompare(String(y))) * sort.dir
    })
  }, [res.data, q, sort])

  async function play(r: Row) {
    if (playing === r.id) { audio.current?.pause(); setPlaying(null); return }
    try {
      audio.current?.pause()
      const b = (await api.get(`/talk/clips/${r.id}/audio`, { responseType: 'blob' })).data as Blob
      const a = new Audio(URL.createObjectURL(b))
      audio.current = a
      a.onended = () => setPlaying(null)
      setPlaying(r.id)
      await a.play()
    } catch (e) { setPlaying(null); toast.error(errorMessage(e, 'Could not play it')) }
  }

  async function keep(r: Row) {
    try {
      if (r.kept) {
        if (!(await confirmDelete(`Stop saving this message? It will then be deleted ${'90 days after it was sent'}${new Date(r.at) < new Date(Date.now() - 90 * 86400000) ? ', which is tonight' : ''}.`, { title: 'Stop saving', yes: 'Stop saving' }))) return
        await api.post(`/talk/clips/${r.id}/keep`, { keep: false })
      } else {
        const reason = window.prompt('Why save this message? (e.g. customer complaint, safety incident, agreement)')
        if (!reason || !reason.trim()) return
        await api.post(`/talk/clips/${r.id}/keep`, { keep: true, reason })
        toast.success('Saved: it will not be deleted after 90 days')
      }
      qc.invalidateQueries({ queryKey: ['talk-log'] })
    } catch (e) { toast.error(errorMessage(e)) }
  }

  async function download(r: Row) {
    try {
      const b = (await api.get(`/talk/clips/${r.id}/audio`, { responseType: 'blob' })).data as Blob
      const ext = r.contentType?.includes('mp4') ? 'm4a' : r.contentType?.includes('ogg') ? 'ogg' : r.contentType?.includes('mpeg') ? 'mp3' : 'webm'
      const a = document.createElement('a')
      a.href = URL.createObjectURL(b)
      a.download = `voice-${r.from.replace(/[^A-Za-z0-9]+/g, '-')}-${r.at.slice(0, 16).replace(/[:T]/g, '-')}.${ext}`
      a.click()
      setTimeout(() => URL.revokeObjectURL(a.href), 5000)
    } catch (e) { toast.error(errorMessage(e, 'Could not download it')) }
  }

  async function remove(r: Row) {
    if (!(await confirmDelete(`Delete the voice message from ${r.from} in ${r.channelTitle} (${new Date(r.at).toLocaleString()})? It cannot be played again. This is recorded in the audit log.`))) return
    try { await api.delete(`/talk/clips/${r.id}`); toast.success('Deleted'); qc.invalidateQueries({ queryKey: ['talk-log'] }) } catch (e) { toast.error(errorMessage(e)) }
  }

  const head = (k: Key, label: string, right = false) => (
    <th className={`px-2 py-2 font-medium whitespace-nowrap ${right ? 'text-right' : 'text-left'}`}>
      <button type="button" onClick={() => setSort((s) => s.k === k ? { k, dir: (s.dir * -1) as 1 | -1 } : { k, dir: k === 'at' || right ? -1 : 1 })} className="tap inline-flex items-center gap-0.5">
        {label}{sort.k === k && (sort.dir === 1 ? <ArrowUp size={11} /> : <ArrowDown size={11} />)}
      </button>
    </th>
  )

  return (
    <div className="space-y-4">
      <div>
        <h1 className="text-xl font-semibold text-empire-navy flex items-center gap-2"><Radio size={20} /> Walkie-talkie log</h1>
        <p className="text-sm text-gray-600">Every voice message: who sent it, where, when, how long, and who has listened. Messages are deleted automatically after 90 days unless you save them (the bookmark); saved ones stay, with the reason{res.data?.canDelete ? '. You can delete any message sooner' : '. Only a super admin can delete a message'}.</p>
      </div>
      <div className="flex flex-wrap items-end gap-2 text-sm">
        <label>From<input type="date" value={from} onChange={(e) => setFrom(e.target.value)} className="block rounded border px-2 py-1" /></label>
        <label>To<input type="date" value={to} onChange={(e) => setTo(e.target.value)} className="block rounded border px-2 py-1" /></label>
        <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search name or channel" className="flex-1 min-w-[12rem] rounded border px-2 py-1.5" />
        <label className="flex items-center gap-1.5 py-1.5"><input type="checkbox" checked={keptOnly} onChange={(e) => setKeptOnly(e.target.checked)} /> Saved messages only (any date)</label>
      </div>
      <div className="flex gap-2 text-sm">
        {([['people', 'Who talks with whom'], ['all', 'Every message']] as const).map(([k, l]) => (
          <button key={k} onClick={() => setView(k)} className={`rounded-full border px-3 py-1 ${view === k ? 'bg-empire-navy text-white border-empire-navy' : ''}`}>{l}</button>
        ))}
      </div>
      {res.isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {res.data && view === 'people' && <PeopleSummary rows={rows} />}
      {res.isError && <p className="text-sm text-red-600">{errorMessage(res.error)}</p>}
      {res.data && view === 'all' && (
        <div className="bg-white rounded-lg border overflow-x-auto">
          <table className="min-w-full text-xs">
            <thead className="bg-empire-cream text-gray-600">
              <tr>
                <th className="px-2 py-2" />
                {head('at', 'When')}
                {head('from', 'From')}
                {head('channelTitle', 'Channel')}
                {head('seconds', 'Length', true)}
                {head('heard', 'Heard by')}
                <th className="px-2 py-2 text-left font-medium">Kept until</th>
                <th className="px-2 py-2" />
                {res.data.canDelete && <th className="px-2 py-2" />}
              </tr>
            </thead>
            <tbody className="divide-y">
              {rows.length === 0 && <tr><td colSpan={9} className="p-3 text-gray-500">No voice messages in these dates.</td></tr>}
              {rows.map((r) => (
                <tr key={r.id}>
                  <td className="px-2 py-1.5"><button onClick={() => play(r)} aria-label="Play" className="rounded-full bg-empire-navy text-white p-1.5">{playing === r.id ? <Pause size={12} /> : <Play size={12} />}</button></td>
                  <td className="px-2 py-1.5 whitespace-nowrap">{new Date(r.at).toLocaleString([], { day: 'numeric', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' })}</td>
                  <td className="px-2 py-1.5 whitespace-nowrap font-medium text-empire-navy">{r.from}</td>
                  <td className="px-2 py-1.5">{r.channelTitle}</td>
                  <td className="px-2 py-1.5 text-right">{Math.max(1, Math.round(r.seconds))}s</td>
                  <td className="px-2 py-1.5 min-w-[10rem]">{r.heardBy.length ? r.heardBy.join(', ') : <span className="text-amber-700">Nobody yet</span>}</td>
                  <td className="px-2 py-1.5 text-gray-500 min-w-[8rem]">{r.kept
                    ? <span className="text-green-700"><b>Saved</b>{r.keptReason ? `: ${r.keptReason}` : ''}<span className="block text-[10px] text-gray-500">by {r.keptBy}{r.keptAt ? `, ${fmtDate(r.keptAt.slice(0, 10))}` : ''}</span></span>
                    : <span className="whitespace-nowrap">{fmtDate(r.deletesOn || '')}</span>}</td>
                  <td className="px-2 py-1.5 whitespace-nowrap">
                    <button onClick={() => keep(r)} title={r.kept ? 'Stop saving' : 'Save (keep past 90 days)'} className={`p-1 ${r.kept ? 'text-green-700' : 'text-gray-500'}`}>{r.kept ? <BookmarkCheck size={15} /> : <Bookmark size={15} />}</button>
                    <button onClick={() => download(r)} title="Download" className="p-1 text-gray-500"><Download size={15} /></button>
                  </td>
                  {res.data!.canDelete && <td className="px-2 py-1.5"><button onClick={() => remove(r)} aria-label="Delete" className="p-1 text-red-600"><Trash2 size={14} /></button></td>}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
    </div>
  )
}

type Sum = { key: string; from: string; channel: string; messages: number; seconds: number; first: string; last: string; unheard: number; listeners: string[] }
type SKey = 'from' | 'channel' | 'messages' | 'seconds' | 'first' | 'last' | 'unheard'

/** One row per person and channel: how often they talk there, for how long, and whether they are heard. */
function PeopleSummary({ rows }: { rows: Row[] }) {
  const [sort, setSort] = useState<{ k: SKey; dir: 1 | -1 }>({ k: 'messages', dir: -1 })
  const sums = useMemo(() => {
    const m = new Map<string, Sum>()
    for (const r of rows) {
      const key = `${r.fromUser}|${r.channel}`
      const x = m.get(key) || { key, from: r.from, channel: r.channelTitle, messages: 0, seconds: 0, first: r.at, last: r.at, unheard: 0, listeners: [] }
      x.messages++
      x.seconds += r.seconds
      if (r.at < x.first) x.first = r.at
      if (r.at > x.last) x.last = r.at
      if (!r.heardBy.length) x.unheard++
      for (const h of r.heardBy) if (!x.listeners.includes(h)) x.listeners.push(h)
      m.set(key, x)
    }
    return [...m.values()].sort((a, b) => {
      const x = a[sort.k], y = b[sort.k]
      return (typeof x === 'number' ? (x as number) - (y as number) : String(x).localeCompare(String(y))) * sort.dir
    })
  }, [rows, sort])
  const mins = (s: number) => s < 60 ? `${Math.round(s)}s` : `${Math.floor(s / 60)}m ${Math.round(s % 60)}s`
  const head = (k: SKey, label: string, right = false) => (
    <th className={`px-2 py-2 font-medium whitespace-nowrap ${right ? 'text-right' : 'text-left'}`}>
      <button type="button" onClick={() => setSort((s) => s.k === k ? { k, dir: (s.dir * -1) as 1 | -1 } : { k, dir: right || k === 'last' || k === 'first' ? -1 : 1 })} className="tap inline-flex items-center gap-0.5">
        {label}{sort.k === k && (sort.dir === 1 ? <ArrowUp size={11} /> : <ArrowDown size={11} />)}
      </button>
    </th>
  )
  const total = sums.reduce((n, x) => n + x.messages, 0), secs = sums.reduce((n, x) => n + x.seconds, 0)
  return (
    <div className="bg-white rounded-lg border overflow-x-auto">
      <p className="px-3 pt-3 text-xs text-gray-500">{total} messages, {mins(secs)} of talking. Tap a column heading to sort.</p>
      <table className="min-w-full text-xs mt-2">
        <thead className="bg-empire-cream text-gray-600">
          <tr>{head('from', 'Who')}{head('channel', 'Talking with (channel)')}{head('messages', 'Messages', true)}{head('seconds', 'Talk time', true)}{head('first', 'First')}{head('last', 'Last')}{head('unheard', 'Not heard', true)}<th className="px-2 py-2 text-left font-medium">Heard by</th></tr>
        </thead>
        <tbody className="divide-y">
          {sums.length === 0 && <tr><td colSpan={8} className="p-3 text-gray-500">No voice messages in these dates.</td></tr>}
          {sums.map((x) => (
            <tr key={x.key}>
              <td className="px-2 py-1.5 whitespace-nowrap font-medium text-empire-navy">{x.from}</td>
              <td className="px-2 py-1.5">{x.channel}</td>
              <td className="px-2 py-1.5 text-right">{x.messages}</td>
              <td className="px-2 py-1.5 text-right whitespace-nowrap">{mins(x.seconds)}</td>
              <td className="px-2 py-1.5 whitespace-nowrap">{fmtDate(x.first.slice(0, 10))}</td>
              <td className="px-2 py-1.5 whitespace-nowrap">{fmtDate(x.last.slice(0, 10))}</td>
              <td className={`px-2 py-1.5 text-right ${x.unheard ? 'text-amber-700 font-medium' : ''}`}>{x.unheard}</td>
              <td className="px-2 py-1.5 min-w-[10rem]">{x.listeners.join(', ') || '-'}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
