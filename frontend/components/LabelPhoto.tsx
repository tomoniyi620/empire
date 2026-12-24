'use client'
import { useEffect, useRef, useState } from 'react'
import { Camera, Loader2 } from 'lucide-react'
import toast from 'react-hot-toast'
import api from '@/lib/api'
import { useQuery } from '@tanstack/react-query'
import { errorMessage } from '@/lib/ops'
import { getAuthUser } from '@/lib/auth'
import { confirmDelete } from '@/lib/confirm'
import { Bookmark, Trash2 } from 'lucide-react'

export type LabelKind = 'appliance' | 'inverter' | 'battery' | 'panel' | 'meter' | 'generator'
export type LabelFields = Record<string, string | number>

export type Fix = { lat?: number; lng?: number; accuracyM?: number; noGps?: string }

/** The phone's position now (best effort, up to 12 seconds). */
export function whereAmI(): Promise<Fix> {
  return new Promise((ok) => {
    if (typeof navigator === 'undefined' || !navigator.geolocation) return ok({ noGps: 'This phone or browser has no location' })
    navigator.geolocation.getCurrentPosition(
      (p) => ok({ lat: p.coords.latitude, lng: p.coords.longitude, accuracyM: p.coords.accuracy }),
      (e) => ok({ noGps: e.code === 1 ? 'Location permission refused' : e.code === 3 ? 'No GPS fix in time' : 'Location not available' }),
      { enableHighAccuracy: true, timeout: 12000, maximumAge: 30000 })
  })
}

/**
 * A small copy of the photo (long side 1600 px, JPEG) so it uploads quickly on a phone, stamped along the bottom with
 * where and when it was taken (the server also writes the position into the photo's GPS data).
 */
export async function shrink(file: File, stamp?: string): Promise<string> {
  const url = URL.createObjectURL(file)
  try {
    const img = await new Promise<HTMLImageElement>((ok, bad) => {
      const i = new Image()
      i.onload = () => ok(i)
      i.onerror = bad
      i.src = url
    })
    const scale = Math.min(1, 1600 / Math.max(img.width, img.height))
    const c = document.createElement('canvas')
    c.width = Math.round(img.width * scale)
    c.height = Math.round(img.height * scale)
    const g = c.getContext('2d')!
    g.drawImage(img, 0, 0, c.width, c.height)
    if (stamp) {
      const fs = Math.max(12, Math.round(c.width / 55))
      g.font = `${fs}px sans-serif`
      const h = fs * 1.7
      g.fillStyle = 'rgba(0,0,0,0.55)'
      g.fillRect(0, c.height - h, c.width, h)
      g.fillStyle = '#fff'
      g.fillText(stamp, fs * 0.6, c.height - h / 2 + fs / 3, c.width - fs * 1.2)
    }
    return c.toDataURL('image/jpeg', 0.85)
  } finally {
    URL.revokeObjectURL(url)
  }
}

export function stampText(fix: Fix, ref?: string | null) {
  const when = new Date().toLocaleString('en-NG', { dateStyle: 'medium', timeStyle: 'short' })
  const where = fix.lat != null ? `${fix.lat.toFixed(5)}, ${fix.lng!.toFixed(5)}${fix.accuracyM ? ` ±${Math.round(fix.accuracyM)} m` : ''}` : (fix.noGps || 'No location')
  return [ref, where, when, 'Empire'].filter(Boolean).join('  ·  ')
}

/**
 * "Photo of label": opens the camera, super intelligence (Claude) reads the label, and onRead gets the fields to put in the form.
 * Nothing is saved: the person checks what was filled in.
 */
export function LabelPhoto({ assessment, kind, onRead, disabled, label = 'Photo of label' }: {
  assessment?: string | null; kind: LabelKind; onRead: (f: LabelFields) => void; disabled?: boolean; label?: string
}) {
  const input = useRef<HTMLInputElement>(null)
  const [busy, setBusy] = useState(false)
  const { data: reader } = useQuery({ queryKey: ['label-reader'], staleTime: 5 * 60 * 1000,
    queryFn: () => api.get<{ enabled: boolean; configured: boolean }>('/assistant/label-reader').then((r) => r.data) })
  const pick = async (file?: File) => {
    if (!file) return
    setBusy(true)
    try {
      const fix = await whereAmI()
      const image = await shrink(file, stampText(fix, assessment))
      const r = await api.post('/assistant/read-label', { assessment, kind, image, ...fix })
      if (fix.noGps) toast(`${fix.noGps}: the photo is kept without a position. Turn on location for the next one.`, { icon: '📍', duration: 6000 })
      const fields: LabelFields = r.data?.fields || {}
      const note: string = r.data?.note || ''
      const cost = Number(r.data?.costNgn) > 0 ? ` (₦${Number(r.data.costNgn).toLocaleString('en-NG')})` : ''
      window.dispatchEvent(new Event('ai-use'))
      if (Object.keys(fields).length) {
        onRead(fields)
        toast.success(`Filled in from the label${cost}. Please check it.` + (note ? ` ${note}` : ''), { duration: 6000 })
      } else toast.error(note || 'Could not read the label. Please type it in.', { duration: 6000 })
    } catch (e) {
      toast.error(errorMessage(e, 'Could not read the label. Please type it in.'))
    } finally {
      setBusy(false)
      if (input.current) input.current.value = ''
    }
  }
  if (disabled || !assessment || !reader?.enabled || !reader?.configured) return null
  return (
    <>
      <button type="button" onClick={() => input.current?.click()} disabled={busy}
        className="inline-flex items-center gap-1 rounded-md border border-empire-gold/50 px-2 py-1 text-[11px] font-medium text-empire-gold-dark disabled:opacity-60">
        {busy ? <Loader2 size={13} className="animate-spin" /> : <Camera size={13} />} {busy ? 'Reading…' : label}
      </button>
      <input ref={input} type="file" accept="image/*" capture="environment" className="hidden" onChange={(e) => pick(e.target.files?.[0])} />
    </>
  )
}

type Use = { todayNgn: number; todayCalls: number; monthNgn: number; monthCalls: number }
const ngn = (v: number) => '₦' + Math.round(v || 0).toLocaleString('en-NG')

/** The person's own "Super intelligence use" today and this month (label reader, Ask Empire), in naira. */
export function MyAiUse({ className = '' }: { className?: string }) {
  const [use, setUse] = useState<Use | null>(null)
  useEffect(() => {
    const load = () => api.get<Use>('/assistant/my-use').then((r) => setUse(r.data)).catch(() => {})
    load()
    window.addEventListener('ai-use', load)
    return () => window.removeEventListener('ai-use', load)
  }, [])
  if (!use || use.todayCalls === undefined) return null
  return (
    <div className={`rounded-md bg-gray-50 border border-gray-100 px-3 py-1.5 text-[11px] text-gray-600 ${className}`}>
      <span className="font-medium text-empire-navy">Super intelligence use</span>
      {' · '}today <b>{ngn(use.todayNgn)}</b> ({use.todayCalls} {use.todayCalls === 1 ? 'use' : 'uses'})
      {' · '}this month <b>{ngn(use.monthNgn)}</b> ({use.monthCalls})
    </div>
  )
}

type Read = { id: number; at: string; name: string; assessment: string; kind: string; lat?: number; lng?: number; accuracyM?: number; noGps?: string
  photo: boolean; photoDeletedAt?: string; outcome: string; costNgn: number; fields: Record<string, any>; kept?: boolean; keptBy?: string; keptReason?: string }

function Thumb({ id }: { id: number }) {
  const [src, setSrc] = useState('')
  useEffect(() => {
    let url = ''
    api.get(`/assistant/label-reads/${id}/photo`, { responseType: 'blob' }).then((r) => { url = URL.createObjectURL(r.data); setSrc(url) }).catch(() => {})
    return () => { if (url) URL.revokeObjectURL(url) }
  }, [id])
  if (!src) return <div className="w-16 h-16 rounded bg-gray-100 shrink-0" />
  return <a href={src} target="_blank" rel="noreferrer" className="shrink-0"><img src={src} alt="Label" className="w-16 h-16 rounded object-cover" /></a>
}

/** Every label-reader use on one site assessment: who, when, where (GPS, with a map link), what was read, and the geotagged photo. */
export function LabelReads({ assessment, from, to, empty }: { assessment?: string; from?: string; to?: string; empty?: string }) {
  const [rows, setRows] = useState<Read[] | null>(null)
  const load = () => api.get<Read[]>('/assistant/label-reads', { params: assessment ? { assessment } : { from, to } }).then((r) => setRows(r.data)).catch(() => setRows([]))
  useEffect(() => { load() }, [assessment, from, to]) // eslint-disable-line react-hooks/exhaustive-deps
  const role = getAuthUser()?.role
  const isAdmin = role === 'ADMIN' || role === 'SUPER_ADMIN'
  async function keep(r: Read) {
    try {
      if (r.kept) {
        if (!(await confirmDelete('Stop saving this photo? It will then be deleted by the usual rule (30 days after installation, or 60 days after the assessment).', { title: 'Stop saving', yes: 'Stop saving' }))) return
        await api.post(`/assistant/label-reads/${r.id}/keep`, { keep: false })
      } else {
        const reason = window.prompt('Why save this photo? (e.g. warranty claim, customer dispute, safety issue)')
        if (!reason || !reason.trim()) return
        await api.post(`/assistant/label-reads/${r.id}/keep`, { keep: true, reason })
      }
      load()
    } catch (e) { toast.error(errorMessage(e, 'Could not save')) }
  }
  async function remove(r: Read) {
    if (!(await confirmDelete(`Delete the ${r.kind} label photo taken by ${r.name} on ${r.at.slice(0, 10)}? The photo and its log entry are removed. This is recorded in the audit log.`))) return
    try { await api.delete(`/assistant/label-reads/${r.id}`); load() } catch (e) { toast.error(errorMessage(e, 'Could not delete')) }
  }
  if (!rows) return null
  if (rows.length === 0) return empty ? <p className="text-sm text-gray-500">{empty}</p> : null
  return (
    <section className="bg-white rounded-lg border border-gray-100 px-3 py-2">
      <h2 className="text-sm font-semibold text-empire-navy py-1">Label photos ({rows.length})</h2>
      <p className="text-[11px] text-gray-500 pb-1">Each photo is geotagged. Photos are deleted 30 days after the installation is complete, or 60 days after the assessment if there is no installation, unless an admin saves them.</p>
      <ul className="divide-y divide-gray-100">
        {rows.map((r) => (
          <li key={r.id} className="flex gap-2 py-2 text-xs">
            {r.photo ? <Thumb id={r.id} /> : <div className="w-16 h-16 rounded bg-gray-50 text-[10px] text-gray-400 flex items-center justify-center text-center shrink-0">{r.photoDeletedAt ? 'Photo deleted' : 'No photo'}</div>}
            <div className="min-w-0 flex-1 space-y-0.5">
              <div>{!assessment && r.assessment && <><a className="underline" href={`/staff/assessment/?id=${encodeURIComponent(r.assessment)}`}>{r.assessment}</a> · </>}<b className="capitalize">{r.kind}</b> · {r.name} · {r.at.replace('T', ' ').slice(0, 16)} · <span className={r.outcome === 'Read' ? 'text-green-700' : 'text-amber-700'}>{r.outcome}</span>{r.costNgn > 0 ? ` · ₦${r.costNgn.toLocaleString('en-NG')}` : ''}</div>
              <div>{r.lat != null
                ? <a className="underline text-empire-navy" target="_blank" rel="noreferrer" href={`https://www.google.com/maps?q=${r.lat},${r.lng}`}>📍 {r.lat.toFixed(5)}, {r.lng!.toFixed(5)}{r.accuracyM ? ` ±${Math.round(r.accuracyM)} m` : ''}</a>
                : <span className="text-red-600">No GPS: {r.noGps || 'no position'}</span>}</div>
              {r.kept && <div className="text-empire-gold-dark">Saved by {r.keptBy}: {r.keptReason}</div>}
              {Object.keys(r.fields || {}).length > 0 && <div className="text-gray-500 truncate">{Object.entries(r.fields).map(([k, v]) => `${k.replace(/_/g, ' ')} ${v}`).join(' · ')}</div>}
            </div>
            {isAdmin && (
              <div className="flex flex-col gap-1 shrink-0">
                <button onClick={() => keep(r)} aria-label={r.kept ? 'Stop saving' : 'Save'} title={r.kept ? 'Stop saving' : 'Save (not deleted automatically)'}
                  className={`p-1.5 rounded ${r.kept ? 'text-empire-gold-dark bg-empire-cream' : 'text-gray-400'}`}><Bookmark size={15} fill={r.kept ? 'currentColor' : 'none'} /></button>
                {role === 'SUPER_ADMIN' && <button onClick={() => remove(r)} aria-label="Delete" className="p-1.5 rounded text-red-500"><Trash2 size={15} /></button>}
              </div>
            )}
          </li>
        ))}
      </ul>
    </section>
  )
}
