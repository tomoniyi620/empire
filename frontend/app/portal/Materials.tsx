'use client'
// Marketers: videos, pictures and PDFs from Empire to download and share on social media, each with a caption to copy.
import { useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import { Copy, Download, FileText, Share2 } from 'lucide-react'
import api from '@/lib/api'
import { errorMessage, fmtDate } from '@/lib/ops'
import { whatsappUrl } from '@/lib/share'

export type Material = {
  id: number; title: string; caption: string; kind: 'VIDEO' | 'IMAGE' | 'PDF'; audience: string
  fileName: string; contentType: string; size: number; url: string; createdAt?: string
}

/** A link anyone can open: stored files have a full address; the preview server gives a path on this site. */
export const publicLink = (url: string) => (url.startsWith('/') && typeof window !== 'undefined' ? window.location.origin + url : url)
export const mb = (n: number) => (n < 1048576 ? `${Math.max(1, Math.round(n / 1024))} KB` : `${(n / 1048576).toFixed(n < 10 * 1048576 ? 1 : 0)} MB`)

async function fetchFile(m: Material): Promise<File> {
  const r = await api.get(`/portal/marketing/${m.id}/file`, { responseType: 'blob', timeout: 0 })
  return new File([r.data], m.fileName, { type: m.contentType })
}

function saveFile(f: File) {
  const url = URL.createObjectURL(f)
  const a = document.createElement('a')
  a.href = url
  a.download = f.name
  document.body.appendChild(a)
  a.click()
  a.remove()
  setTimeout(() => URL.revokeObjectURL(url), 60_000)
}

async function copyText(t: string) {
  try {
    await navigator.clipboard.writeText(t)
    toast.success('Caption copied: paste it into your post')
  } catch {
    toast.error('Could not copy: press and hold the caption to copy it')
  }
}

export default function MarketingMaterials({ business }: { business: 'SOLAR' | 'AUTO' }) {
  const q = useQuery({
    queryKey: ['portal-marketing', business],
    queryFn: async () => (await api.get<Material[]>('/portal/marketing', { params: { business } })).data,
  })
  const list = q.data || []
  if (q.isLoading || q.isError || !list.length) return null
  return (
    <section id="p-marketing-materials" data-portal-card="Marketing materials" className="scroll-mt-20">
      <div className="flex items-center justify-between mb-2">
        <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy">Marketing materials</h2>
        <span className="text-xs text-gray-500">{list.length} to share</span>
      </div>
      <p className="text-xs text-gray-600 mb-2">Download these and post them on WhatsApp, Facebook, Instagram or TikTok. Copy the caption to go with them.</p>
      <div className="space-y-3">
        {list.map((m) => <Item key={m.id} m={m} />)}
      </div>
    </section>
  )
}

function Item({ m }: { m: Material }) {
  const [busy, setBusy] = useState<'' | 'save' | 'share'>('')
  const link = publicLink(m.url)

  async function download() {
    setBusy('save')
    try { saveFile(await fetchFile(m)); toast.success('Saved to your downloads') } catch (e) { toast.error(errorMessage(e, 'Could not download it')) } finally { setBusy('') }
  }

  async function share() {
    setBusy('share')
    try {
      const f = await fetchFile(m)
      const text = m.caption || m.title
      if (navigator.canShare?.({ files: [f] })) {
        // copy the caption too: some apps (Instagram, TikTok) drop the text that comes with a shared file
        if (m.caption) navigator.clipboard?.writeText(m.caption).catch(() => undefined)
        await navigator.share({ files: [f], text, title: m.title })
      } else if (navigator.share) {
        await navigator.share({ title: m.title, text, url: link })
      } else {
        window.open(whatsappUrl(`${text}\n\n${link}`), '_blank')
      }
    } catch (e: any) {
      if (e?.name !== 'AbortError') toast.error(errorMessage(e, 'Could not share it: download it, then share it from your gallery'))
    } finally { setBusy('') }
  }

  return (
    <div className="bg-white rounded-lg border border-gray-100 p-3 space-y-2">
      <div className="flex items-start justify-between gap-2">
        <div className="min-w-0">
          <div className="font-medium text-empire-navy text-sm">{m.title}</div>
          <div className="text-xs text-gray-500">{m.kind === 'VIDEO' ? 'Video' : m.kind === 'IMAGE' ? 'Picture' : 'PDF'} · {mb(m.size)}{m.createdAt ? ` · ${fmtDate(m.createdAt.slice(0, 10))}` : ''}</div>
        </div>
      </div>
      {m.kind === 'VIDEO' && <video src={m.url} controls playsInline preload="metadata" className="w-full max-h-80 rounded bg-black" />}
      {m.kind === 'IMAGE' && <img src={m.url} alt={m.title} className="w-full max-h-80 object-contain rounded bg-gray-50" />}
      {m.kind === 'PDF' && (
        <a href={m.url} target="_blank" rel="noreferrer" className="flex items-center gap-2 text-sm text-empire-navy underline"><FileText size={16} /> Open the PDF</a>
      )}
      {m.caption && (
        <div className="rounded bg-gray-50 border border-gray-100 p-2">
          <p className="text-sm text-gray-700 whitespace-pre-wrap select-all">{m.caption}</p>
          <button onClick={() => copyText(m.caption)} className="mt-1 inline-flex items-center gap-1 text-xs text-empire-gold-dark"><Copy size={14} /> Copy caption</button>
        </div>
      )}
      <div className="flex flex-wrap gap-2">
        <button onClick={share} disabled={!!busy} className="inline-flex items-center gap-1.5 rounded-lg bg-empire-gold text-empire-navy font-semibold px-4 py-2 text-sm disabled:opacity-50">
          <Share2 size={16} /> {busy === 'share' ? 'Getting it ready…' : 'Share'}
        </button>
        <button onClick={download} disabled={!!busy} className="inline-flex items-center gap-1.5 rounded-lg bg-empire-navy text-white px-4 py-2 text-sm disabled:opacity-50">
          <Download size={16} /> {busy === 'save' ? 'Downloading…' : 'Download'}
        </button>
      </div>
    </div>
  )
}
