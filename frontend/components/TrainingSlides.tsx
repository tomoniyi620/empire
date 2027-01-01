'use client'
import { useEffect, useRef, useState } from 'react'
import { ChevronLeft, ChevronRight, X } from 'lucide-react'
import api from '@/lib/api'

/*
 * Slides read in the app (for example the SCUML anti-money laundering sensitization). The pictures come from the server
 * for signed-in staff only. Reading time counts only while the app is on screen, and at most 20 seconds per slide
 * (the server's SECONDS_PER_SLIDE), so paging straight through, or leaving one slide open, does not complete it.
 */
const PER_SLIDE = 20

export default function TrainingSlides({ itemKey, title, pages, onClose }: {
  itemKey: string; title: string; pages: number; onClose: () => void
}) {
  const [page, setPage] = useState(1)
  const [src, setSrc] = useState<Record<number, string>>({})
  const [failed, setFailed] = useState(false)
  const spent = useRef<Record<number, number>>({}) // seconds counted per slide
  const unsent = useRef(0)

  // the picture for this slide and the next (loaded with the sign-in, so not by a plain <img src>)
  useEffect(() => {
    let live = true
    for (const p of [page, page + 1]) {
      if (p > pages || src[p]) continue
      api.get(`/training/slides/${itemKey}/${p}`, { responseType: 'blob' })
        .then((r) => { if (live) setSrc((m) => ({ ...m, [p]: URL.createObjectURL(r.data) })) })
        .catch(() => { if (live && p === page) setFailed(true) })
    }
    return () => { live = false }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [page, itemKey, pages])
  useEffect(() => () => { Object.values(src).forEach((u) => URL.revokeObjectURL(u)) }, []) // eslint-disable-line react-hooks/exhaustive-deps

  async function send() {
    const s = unsent.current
    if (s < 0.5) return
    unsent.current = 0
    try { await api.post(`/training/videos/${itemKey}/progress`, { seconds: s, duration: pages * PER_SLIDE }) } catch { unsent.current += s }
  }

  // count reading time on the slide on screen
  useEffect(() => {
    const tick = setInterval(() => {
      if (document.visibilityState !== 'visible' || !src[page]) return
      const had = spent.current[page] || 0
      if (had >= PER_SLIDE) return
      spent.current[page] = had + 1
      unsent.current += 1
    }, 1000)
    return () => clearInterval(tick)
  }, [page, src])
  useEffect(() => {
    const t = setInterval(send, 10_000)
    return () => { clearInterval(t); send() }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [])

  const read = Math.min(PER_SLIDE, spent.current[page] || 0)
  return (
    <div className="fixed inset-0 z-[80] flex items-center justify-center bg-black/85 p-2" onClick={onClose}>
      <div className="relative w-full max-w-4xl" onClick={(e) => e.stopPropagation()}>
        <button onClick={onClose} aria-label="Close" className="absolute -top-10 right-0 p-2 text-white"><X size={22} /></button>
        <div className="rounded-lg bg-white overflow-hidden">
          {failed ? (
            <p className="p-8 text-center text-sm text-gray-600">These slides could not be loaded. Please try again later.</p>
          ) : src[page] ? (
            <img src={src[page]} alt={`${title}, slide ${page}`} className="w-full max-h-[75vh] object-contain bg-white" />
          ) : (
            <div className="aspect-video flex items-center justify-center text-sm text-gray-400">Loading slide {page}…</div>
          )}
        </div>
        <div className="mt-2 flex items-center justify-between gap-2 text-white">
          <button type="button" disabled={page <= 1} onClick={() => setPage((p) => p - 1)}
            className="flex items-center gap-1 rounded-full bg-white/15 px-3 py-2 text-sm disabled:opacity-30"><ChevronLeft size={16} /> Back</button>
          <div className="text-center text-xs">
            <p className="font-medium">{title}</p>
            <p className="text-white/70">Slide {page} of {pages}{read < PER_SLIDE ? ' · keep reading' : ''}</p>
          </div>
          <button type="button" disabled={page >= pages} onClick={() => setPage((p) => p + 1)}
            className="flex items-center gap-1 rounded-full bg-empire-gold px-3 py-2 text-sm font-semibold text-empire-navy disabled:opacity-30">Next <ChevronRight size={16} /></button>
        </div>
      </div>
    </div>
  )
}
