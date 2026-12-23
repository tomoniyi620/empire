'use client'
// Marketing materials: videos, pictures and PDFs for marketers and the Sales team to download and share on social media.
import { useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import { Copy, Download, FileText, Pencil, Share2, Trash2, Upload } from 'lucide-react'
import api from '@/lib/api'
import BackButton from '@/components/BackButton'
import { errorMessage, fmtDate } from '@/lib/ops'
import { whatsappUrl } from '@/lib/share'
import { mb, publicLink } from '@/app/portal/Materials'
import { AUDIENCE_LABEL, sendMaterial, type Audience, type StaffMaterial } from '@/lib/marketing'
import { confirmDelete } from '@/lib/confirm'

export default function MarketingPage() {
  const qc = useQueryClient()
  const q = useQuery({ queryKey: ['marketing-materials'], queryFn: async () => (await api.get<StaffMaterial[]>('/marketing/materials')).data })
  const [file, setFile] = useState<File | null>(null)
  const [title, setTitle] = useState('')
  const [caption, setCaption] = useState('')
  const [audience, setAudience] = useState<Audience>('SOLAR')
  const [notify, setNotify] = useState(true)
  const [progress, setProgress] = useState<number | null>(null)

  async function send() {
    if (!file) return toast.error('Choose a video, picture or PDF')
    if (!title.trim()) return toast.error('Give it a title')
    setProgress(0)
    try {
      const r = await sendMaterial(file, file.name, { title, caption, audience, notify }, setProgress)
      toast.success(notify ? `Sent: ${r.notified} people told` : 'Added')
      setFile(null); setTitle(''); setCaption('')
      qc.invalidateQueries({ queryKey: ['marketing-materials'] })
    } catch (e) {
      toast.error(errorMessage(e, 'Could not send it. Check your connection and try again.'))
    } finally { setProgress(null) }
  }

  if (q.isError) return <p className="text-sm text-gray-600">Only admins and the Sales team can open marketing materials.</p>
  return (
    <div className="max-w-3xl mx-auto space-y-5">
      <BackButton fallback="/staff/tabs/" />
      <div>
        <h1 className="text-xl font-semibold text-empire-navy">Marketing materials</h1>
        <p className="text-sm text-gray-600">Videos, pictures and PDFs for marketers and the Sales team to download and share on social media. They see them in their portal, with your caption to copy.</p>
      </div>

      <section className="bg-white rounded-lg border p-4 space-y-3">
        <h2 className="font-medium text-empire-navy">Add new</h2>
        <input type="file" accept="video/mp4,video/quicktime,video/webm,image/jpeg,image/png,image/webp,image/gif,application/pdf"
          onChange={(e) => { const f = e.target.files?.[0] || null; setFile(f); if (f && !title) setTitle(f.name.replace(/\.[^.]+$/, '').replace(/[-_]+/g, ' ')) }}
          className="block w-full text-sm" />
        {file && <p className="text-xs text-gray-500">{file.name} · {mb(file.size)}</p>}
        <label className="block text-sm">Title
          <input value={title} onChange={(e) => setTitle(e.target.value)} maxLength={150} className="mt-1 w-full rounded border px-3 py-2" placeholder="e.g. Own Your Power: Christmas offer" />
        </label>
        <label className="block text-sm">Suggested caption (marketers copy this into their post)
          <textarea value={caption} onChange={(e) => setCaption(e.target.value)} maxLength={2000} rows={4} className="mt-1 w-full rounded border px-3 py-2"
            placeholder="e.g. No more NEPA wahala! Solar for your home from Empire. Call me to book a free assessment. #solar #EmpireIntl" />
        </label>
        <div className="flex flex-wrap items-center gap-4 text-sm">
          <label>For&nbsp;
            <select value={audience} onChange={(e) => setAudience(e.target.value as Audience)} className="rounded border px-2 py-1.5">
              {(Object.keys(AUDIENCE_LABEL) as Audience[]).map((a) => <option key={a} value={a}>{AUDIENCE_LABEL[a]}</option>)}
            </select>
          </label>
          <label className="flex items-center gap-2"><input type="checkbox" checked={notify} onChange={(e) => setNotify(e.target.checked)} /> Tell them now (marketers and Sales team)</label>
        </div>
        <button onClick={send} disabled={progress !== null} className="inline-flex items-center gap-1.5 rounded-lg bg-empire-gold text-empire-navy font-semibold px-4 py-2 text-sm disabled:opacity-50">
          <Upload size={16} /> {progress === null ? 'Send to marketers' : `Sending… ${Math.round(progress * 100)}%`}
        </button>
        {progress !== null && <div className="h-2 rounded bg-gray-100"><div className="h-2 rounded bg-empire-gold" style={{ width: `${Math.round(progress * 100)}%` }} /></div>}
      </section>

      <section className="space-y-3">
        <h2 className="font-medium text-empire-navy">Sent ({q.data?.length ?? 0})</h2>
        {q.isLoading && <p className="text-sm text-gray-500">Loading…</p>}
        {q.data?.length === 0 && <p className="text-sm text-gray-500">Nothing yet. Make a video in the Social Video Maker and tap “Send to marketers”, or add a file above.</p>}
        {q.data?.map((m) => <Row key={m.id} m={m} />)}
      </section>
    </div>
  )
}

function Row({ m }: { m: StaffMaterial }) {
  const qc = useQueryClient()
  const [edit, setEdit] = useState(false)
  const [title, setTitle] = useState(m.title)
  const [caption, setCaption] = useState(m.caption)
  const [audience, setAudience] = useState<Audience>(m.audience as Audience)
  const [busy, setBusy] = useState('')
  const link = publicLink(m.url)
  const refresh = () => qc.invalidateQueries({ queryKey: ['marketing-materials'] })

  async function getFile() {
    const r = await api.get(`/portal/marketing/${m.id}/file`, { responseType: 'blob', timeout: 0 })
    return new File([r.data], m.fileName, { type: m.contentType })
  }
  async function download() {
    setBusy('save')
    try {
      const f = await getFile()
      const url = URL.createObjectURL(f)
      const a = document.createElement('a'); a.href = url; a.download = f.name; document.body.appendChild(a); a.click(); a.remove()
      setTimeout(() => URL.revokeObjectURL(url), 60_000)
    } catch (e) { toast.error(errorMessage(e, 'Could not download it')) } finally { setBusy('') }
  }
  async function share() {
    setBusy('share')
    try {
      const f = await getFile()
      const text = m.caption || m.title
      if (navigator.canShare?.({ files: [f] })) {
        if (m.caption) navigator.clipboard?.writeText(m.caption).catch(() => undefined)
        await navigator.share({ files: [f], text, title: m.title })
      } else if (navigator.share) await navigator.share({ title: m.title, text, url: link })
      else window.open(whatsappUrl(`${text}\n\n${link}`), '_blank')
    } catch (e: any) { if (e?.name !== 'AbortError') toast.error(errorMessage(e, 'Could not share it')) } finally { setBusy('') }
  }
  async function save() {
    try { await api.put(`/marketing/materials/${m.id}`, { title, caption, audience }); toast.success('Saved'); setEdit(false); refresh() } catch (e) { toast.error(errorMessage(e)) }
  }
  async function remove() {
    if (!(await confirmDelete(`Remove “${m.title}”? Marketers will no longer see it.`, { yes: 'Remove' }))) return
    try { await api.delete(`/marketing/materials/${m.id}`); toast.success('Removed'); refresh() } catch (e) { toast.error(errorMessage(e)) }
  }

  return (
    <div className="bg-white rounded-lg border p-3 space-y-2">
      <div className="flex items-start justify-between gap-2">
        <div className="min-w-0">
          <div className="font-medium text-empire-navy">{m.title}</div>
          <div className="text-xs text-gray-500">
            {AUDIENCE_LABEL[m.audience as Audience] || m.audience} · {m.kind === 'VIDEO' ? 'Video' : m.kind === 'IMAGE' ? 'Picture' : 'PDF'} · {mb(m.size)}
            {m.createdAt ? ` · ${fmtDate(m.createdAt.slice(0, 10))}` : ''}{m.createdBy ? ` · by ${m.createdBy}` : ''} · {m.downloads ?? 0} downloads/shares
          </div>
        </div>
        <div className="flex gap-1 shrink-0">
          <button onClick={() => setEdit(!edit)} title="Change title, caption or who sees it" className="p-1.5 rounded hover:bg-gray-100"><Pencil size={16} /></button>
          <button onClick={remove} title="Remove" className="p-1.5 rounded hover:bg-red-50 text-red-600"><Trash2 size={16} /></button>
        </div>
      </div>
      {m.kind === 'VIDEO' && <video src={m.url} controls playsInline preload="metadata" className="w-full max-h-72 rounded bg-black" />}
      {m.kind === 'IMAGE' && <img src={m.url} alt={m.title} className="w-full max-h-72 object-contain rounded bg-gray-50" />}
      {m.kind === 'PDF' && <a href={m.url} target="_blank" rel="noreferrer" className="flex items-center gap-2 text-sm underline text-empire-navy"><FileText size={16} /> Open the PDF</a>}
      {edit ? (
        <div className="space-y-2 text-sm">
          <input value={title} onChange={(e) => setTitle(e.target.value)} maxLength={150} className="w-full rounded border px-3 py-2" />
          <textarea value={caption} onChange={(e) => setCaption(e.target.value)} maxLength={2000} rows={3} className="w-full rounded border px-3 py-2" />
          <select value={audience} onChange={(e) => setAudience(e.target.value as Audience)} className="rounded border px-2 py-1.5">
            {(Object.keys(AUDIENCE_LABEL) as Audience[]).map((a) => <option key={a} value={a}>{AUDIENCE_LABEL[a]}</option>)}
          </select>
          <div className="flex gap-2"><button onClick={save} className="rounded bg-empire-navy text-white px-3 py-1.5">Save</button><button onClick={() => setEdit(false)} className="rounded border px-3 py-1.5">Cancel</button></div>
        </div>
      ) : m.caption ? (
        <div className="rounded bg-gray-50 border p-2">
          <p className="text-sm text-gray-700 whitespace-pre-wrap">{m.caption}</p>
          <button onClick={() => navigator.clipboard.writeText(m.caption).then(() => toast.success('Caption copied'), () => toast.error('Could not copy'))}
            className="mt-1 inline-flex items-center gap-1 text-xs text-empire-gold-dark"><Copy size={14} /> Copy caption</button>
        </div>
      ) : null}
      <div className="flex flex-wrap gap-2">
        <button onClick={share} disabled={!!busy} className="inline-flex items-center gap-1.5 rounded-lg bg-empire-gold text-empire-navy font-semibold px-3 py-1.5 text-sm disabled:opacity-50"><Share2 size={15} /> {busy === 'share' ? 'Getting it ready…' : 'Share'}</button>
        <button onClick={download} disabled={!!busy} className="inline-flex items-center gap-1.5 rounded-lg bg-empire-navy text-white px-3 py-1.5 text-sm disabled:opacity-50"><Download size={15} /> {busy === 'save' ? 'Downloading…' : 'Download'}</button>
      </div>
    </div>
  )
}
