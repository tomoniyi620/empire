'use client'
import { useEffect, useMemo, useRef, useState } from 'react'
import { Camera, Check, ChevronRight, ImagePlus, Loader2, MapPin, Trash2 } from 'lucide-react'
import toast from 'react-hot-toast'
import api from '@/lib/api'
import { errorMessage } from '@/lib/ops'
import { confirmDelete } from '@/lib/confirm'
import { shrink, stampText, whereAmI } from '@/components/LabelPhoto'
import { readPhotoInfo } from '@/lib/exif'

type Shot = { id: number; at: string; name: string; lat?: number; lng?: number; accuracyM?: number; noGps?: string; photo: boolean; uploaded?: boolean; takenAt?: string }
type Step = { key: string; title: string; hint: string; required: boolean; photos: Shot[] }
type Phase = { phase: 'BEFORE' | 'AFTER'; steps: Step[]; need: number; have: number }
type View = { wo: string; customer: string; site: string; technician: string; status: string; canTake: boolean; canDelete: boolean; required: boolean; phases: Phase[]; missing: string[]; system?: string; systemFrom?: string }

const PHASE_NAME = { BEFORE: 'Before the job', AFTER: 'After the job' } as const

function Thumb({ id }: { id: number }) {
  const [src, setSrc] = useState('')
  useEffect(() => {
    let url = ''
    api.get(`/site-photos/photo/${id}`, { responseType: 'blob' }).then((r) => { url = URL.createObjectURL(r.data); setSrc(url) }).catch(() => {})
    return () => { if (url) URL.revokeObjectURL(url) }
  }, [id])
  if (!src) return <div className="w-20 h-20 rounded bg-gray-100" />
  return <a href={src} target="_blank" rel="noreferrer"><img src={src} alt="Site photo" className="w-20 h-20 rounded object-cover" /></a>
}

/**
 * Guided before and after photos on a work order: one step at a time, what to photograph and how, the camera opens,
 * the photo is compressed, stamped and geotagged, then the next step comes up. Kept forever; only a super admin deletes.
 */
export default function SitePhotos({ wo }: { wo: string }) {
  const [v, setV] = useState<View | null>(null)
  const [err, setErr] = useState('')
  const [phase, setPhase] = useState<'BEFORE' | 'AFTER'>('BEFORE')
  const [busy, setBusy] = useState<string | null>(null)
  const [current, setCurrent] = useState<string | null>(null)
  const input = useRef<HTMLInputElement>(null)
  const gallery = useRef<HTMLInputElement>(null)
  const target = useRef<Step | null>(null)

  const load = () => api.get<View>(`/site-photos/${encodeURIComponent(wo)}`).then((r) => { setV(r.data); setErr('') }).catch((e) => setErr(errorMessage(e, 'Could not open the photos')))
  useEffect(() => { load() }, [wo]) // eslint-disable-line react-hooks/exhaustive-deps
  // start on After once the Before photos are all in
  useEffect(() => {
    if (!v) return
    const b = v.phases.find((p) => p.phase === 'BEFORE')
    if (b && b.have >= b.need && phase === 'BEFORE' && current === null) setPhase('AFTER')
  }, [v]) // eslint-disable-line react-hooks/exhaustive-deps

  const ph = v?.phases.find((p) => p.phase === phase)
  // the next step to do: the first required one with no photo, then the optional ones
  const next = useMemo(() => {
    if (!ph) return null
    return ph.steps.find((s) => s.required && s.photos.length === 0) || ph.steps.find((s) => s.photos.length === 0) || null
  }, [ph])
  const shown = ph?.steps.find((s) => s.key === current) || next

  function take(s: Step, from: 'camera' | 'gallery' = 'camera') {
    target.current = s
    ;(from === 'camera' ? input : gallery).current?.click()
  }

  /** One or more photos for the step: taken now (the phone's position) or uploaded (the position and time inside each photo). */
  async function pick(list: FileList | null, uploaded: boolean) {
    const s = target.current
    const files = Array.from(list || [])
    if (!files.length || !s || !v) return
    setBusy(s.key)
    const label = `${v.wo} · ${phase === 'BEFORE' ? 'Before' : 'After'}: ${s.title}`
    let saved = 0, noPlace = 0, last: View | null = null
    try {
      const here = uploaded ? null : await whereAmI()
      for (const file of files) {
        try {
          let body: Record<string, any>, stamp: string
          if (uploaded) {
            const info = await readPhotoInfo(file)
            const fix = info.lat != null ? { lat: info.lat, lng: info.lng } : { noGps: 'The uploaded photo has no location in it' }
            const when = info.takenAt ? new Date(info.takenAt).toLocaleString('en-NG', { dateStyle: 'medium', timeStyle: 'short' }) : 'date unknown'
            const where = info.lat != null ? `${info.lat.toFixed(5)}, ${info.lng!.toFixed(5)}` : 'No location in photo'
            stamp = [label, where, `Uploaded · taken ${when}`, 'Empire'].join('  ·  ')
            body = { ...fix, uploaded: true, takenAt: info.takenAt }
            if (info.lat == null) noPlace++
          } else {
            stamp = stampText(here!, label)
            body = { ...here }
            if (here!.noGps) noPlace++
          }
          const image = await shrink(file, stamp)
          last = (await api.post<View>(`/site-photos/${encodeURIComponent(v.wo)}/${phase}/${s.key}`, { image, ...body })).data
          saved++
        } catch (e) {
          toast.error(`${file.name || 'A photo'}: ${errorMessage(e, 'could not be saved')}`)
        }
      }
      if (last) { setV(last); setCurrent(null) }
      if (saved) toast.success(`${s.title}: ${saved} photo${saved === 1 ? '' : 's'} saved`)
      if (noPlace) toast(uploaded
        ? `${noPlace} uploaded photo${noPlace === 1 ? ' has' : 's have'} no location saved in it. Taking them in the app records where you are.`
        : `${here?.noGps}: saved without a position. Turn on location for the next one.`, { icon: '📍', duration: 7000 })
      const after = last?.phases.find((p) => p.phase === phase)
      if (after && after.have >= after.need && phase === 'BEFORE') toast.success('All the before photos are in. Take the after photos when the job is finished.', { duration: 6000 })
      if (after && after.have >= after.need && phase === 'AFTER') toast.success('All the required after photos are in. The job can now be finished.', { duration: 6000 })
    } finally {
      setBusy(null)
      if (input.current) input.current.value = ''
      if (gallery.current) gallery.current.value = ''
    }
  }

  async function remove(s: Shot, step: Step) {
    if (!(await confirmDelete(`Delete this photo of "${step.title}" taken by ${s.name} on ${s.at.slice(0, 10)}? Installation photos are kept as proof of the work. This is recorded in the audit log.`))) return
    try { setV((await api.delete<View>(`/site-photos/photo/${s.id}`)).data) } catch (e) { toast.error(errorMessage(e, 'Could not delete')) }
  }

  if (err) return <p className="text-sm text-red-600">{err}</p>
  if (!v || !ph) return <p className="text-sm text-gray-500">Loading…</p>

  return (
    <div className="space-y-3">
      <div>
        <h1 className="font-semibold text-empire-navy">Before and after photos · {v.wo}</h1>
        <p className="text-xs text-gray-600">{[v.customer, v.site, v.technician && `Technician: ${v.technician}`, v.status].filter(Boolean).join(' · ')}</p>
        <p className="mt-1 text-xs text-empire-navy">
          {v.system
            ? <>Installing: <span className="font-semibold">{v.system}</span>{v.systemFrom && <span className="text-gray-500"> (from {v.systemFrom})</span>}. Only the photos for this system are asked for.</>
            : <span className="text-gray-500">The parts on this job are not known yet, so every photo is listed. Add the parts to the work order to see only what applies.</span>}
        </p>
      </div>

      <div className="grid grid-cols-2 gap-2">
        {v.phases.map((p) => (
          <button key={p.phase} onClick={() => { setPhase(p.phase); setCurrent(null) }}
            className={`rounded-lg border px-3 py-2 text-left ${phase === p.phase ? 'border-empire-navy bg-empire-navy text-white' : 'border-gray-200 bg-white text-empire-navy'}`}>
            <div className="text-sm font-semibold">{PHASE_NAME[p.phase]}</div>
            <div className={`text-[11px] ${phase === p.phase ? 'text-gray-200' : 'text-gray-500'}`}>{p.have} of {p.need} required{p.have >= p.need ? ' ✓' : ''}</div>
          </button>
        ))}
      </div>

      {v.required && v.missing.length > 0 && (
        <p className="rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-800">
          The job cannot be marked complete until the required photos are in ({v.missing.length} to go).
        </p>
      )}

      {v.canTake && shown && (
        <section className="rounded-xl border-2 border-empire-gold bg-white p-4 space-y-2">
          <div className="text-[11px] font-semibold uppercase tracking-wide text-empire-gold-dark">
            {shown.photos.length ? 'Retake or add another' : 'Next photo'} · step {ph.steps.indexOf(shown) + 1} of {ph.steps.length}{shown.required ? '' : ' (optional)'}
          </div>
          <div className="text-base font-semibold text-empire-navy">{shown.title}</div>
          <p className="text-sm text-gray-600">{shown.hint}</p>
          <div className="flex flex-wrap gap-2 pt-1">
            <button onClick={() => take(shown)} disabled={!!busy}
              className="inline-flex items-center gap-2 rounded-full bg-empire-gold px-5 py-3 font-semibold text-empire-navy disabled:opacity-60">
              {busy === shown.key ? <Loader2 size={18} className="animate-spin" /> : <Camera size={18} />} {busy === shown.key ? 'Saving…' : 'Take photo'}
            </button>
            <button onClick={() => take(shown, 'gallery')} disabled={!!busy}
              className="inline-flex items-center gap-2 rounded-full border border-empire-navy px-4 py-3 text-sm font-semibold text-empire-navy disabled:opacity-60">
              <ImagePlus size={18} /> Upload
            </button>
            {!shown.required && shown.photos.length === 0 && (
              <button onClick={() => {
                const i = ph.steps.indexOf(shown)
                const later = ph.steps.slice(i + 1).find((s) => s.photos.length === 0)
                setCurrent(later ? later.key : null)
              }} className="rounded-full border border-gray-300 px-4 py-3 text-sm text-gray-600">Skip</button>
            )}
          </div>
          <p className="text-[11px] text-gray-500">You can take or upload several at once. Turn on location: each photo is stamped with the place and time (uploads keep the place and time saved in the photo, if any).</p>
        </section>
      )}
      {v.canTake && !shown && <p className="rounded-md bg-green-50 border border-green-200 px-3 py-2 text-sm text-green-800">Every {phase === 'BEFORE' ? 'before' : 'after'} photo is done. Tap a step below to add another.</p>}
      {!v.canTake && <p className="text-xs text-gray-500">You can look at these photos. Operations, Sales, admins and this job's technician take them.</p>}

      <ol className="divide-y divide-gray-100 rounded-lg border border-gray-100 bg-white">
        {ph.steps.map((s, i) => (
          <li key={s.key} className="px-3 py-2.5 space-y-2">
            <button onClick={() => setCurrent(s.key)} className="flex w-full items-center gap-2 text-left">
              <span className={`flex h-6 w-6 shrink-0 items-center justify-center rounded-full text-xs font-semibold ${s.photos.length ? 'bg-green-600 text-white' : 'bg-gray-100 text-gray-500'}`}>
                {s.photos.length ? <Check size={14} /> : i + 1}
              </span>
              <span className="min-w-0 flex-1">
                <span className="block text-sm font-medium text-empire-navy">{s.title}{!s.required && <span className="font-normal text-gray-400"> (optional)</span>}</span>
                {s.photos.length > 0 && <span className="block text-[11px] text-gray-500">{s.photos.length} photo{s.photos.length === 1 ? '' : 's'}</span>}
              </span>
              {v.canTake && <ChevronRight size={16} className="text-gray-400" />}
            </button>
            {s.photos.length > 0 && (
              <div className="flex flex-wrap gap-3 pl-8">
                {s.photos.map((p) => (
                  <div key={p.id} className="space-y-0.5 text-[10px] text-gray-500 w-20">
                    {p.photo ? <Thumb id={p.id} /> : <div className="w-20 h-20 rounded bg-gray-50" />}
                    <div className="truncate">{p.name}</div>
                    <div>{(p.takenAt || p.at).replace('T', ' ').slice(0, 16)}</div>
                    {p.uploaded && <div className="text-gray-600">Uploaded</div>}
                    {p.lat != null
                      ? <a href={`https://www.google.com/maps?q=${p.lat},${p.lng}`} target="_blank" rel="noreferrer" className="flex items-center gap-0.5 text-empire-navy underline"><MapPin size={10} /> Map{p.accuracyM ? ` ±${Math.round(p.accuracyM)}m` : ''}</a>
                      : <div className="text-red-600">No GPS</div>}
                    {v.canDelete && <button onClick={() => remove(p, s)} className="flex items-center gap-0.5 text-red-600"><Trash2 size={10} /> Delete</button>}
                  </div>
                ))}
              </div>
            )}
          </li>
        ))}
      </ol>
      <p className="text-[11px] text-gray-500">Photos are kept as proof of the work. Only the super admin can delete one.</p>
      <input ref={input} type="file" accept="image/*" capture="environment" multiple className="hidden" onChange={(e) => pick(e.target.files, false)} />
      <input ref={gallery} type="file" accept="image/jpeg,image/png,image/*" multiple className="hidden" onChange={(e) => pick(e.target.files, true)} />
    </div>
  )
}
