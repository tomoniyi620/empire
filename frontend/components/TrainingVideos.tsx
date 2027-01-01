'use client'
import { useEffect, useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { CheckCircle2, FileText, GraduationCap, Play, X } from 'lucide-react'
import api from '@/lib/api'
import TrainingSlides from './TrainingSlides'

/*
 * Staff training videos: the onboarding video for everyone, then the videos for the person's own departments,
 * grouped by business (Solar, Automobile, Company-wide, Construction). Admins see them all.
 * The list (and who must watch what) comes from the server (TrainingTracker.VIDEOS); a video is added there only once it
 * has been reviewed and approved. Files: /videos/staff-<key>.mp4 with a cover picture /videos/staff-<key>.jpg.
 * What is actually played is reported every few seconds, so admins can see who has watched (90% played = watched).
 */

type Video = { key: string; title: string; group: string; required: boolean; percent: number; watched: boolean; kind?: 'video' | 'slides'; pages?: number }

export default function TrainingVideos() {
  const qc = useQueryClient()
  const { data: list = [] } = useQuery({
    queryKey: ['training-videos'],
    queryFn: () => api.get<Video[]>('/training/videos').then((r) => r.data),
    staleTime: 60_000,
  })
  const [playing, setPlaying] = useState<Video | null>(null)
  const played = useRef(0) // seconds played and not yet reported
  const last = useRef<number | null>(null)

  async function report(v: HTMLVideoElement | null, key: string) {
    const s = played.current
    if (!v || !(v.duration > 0) || s < 0.5) return
    played.current = 0
    try { await api.post(`/training/videos/${key}/progress`, { seconds: s, duration: v.duration }) } catch { played.current += s }
  }
  const ref = useRef<HTMLVideoElement>(null)
  useEffect(() => {
    if (!playing || playing.kind === 'slides') return
    const t = setInterval(() => report(ref.current, playing.key), 10_000)
    return () => { clearInterval(t); report(ref.current, playing.key).then(() => qc.invalidateQueries({ queryKey: ['training-videos'] })) }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [playing])

  if (!list.length) return null
  const groups = [...new Set(list.map((v) => v.group))]
  const mine = list.filter((v) => v.required)
  const done = mine.filter((v) => v.watched).length

  return (
    <section className="bg-white rounded-lg border border-gray-100 p-3 space-y-3">
      <h2 className="flex items-center gap-2 text-sm font-semibold uppercase tracking-wide text-empire-navy">
        <GraduationCap size={16} className="text-empire-gold-dark" /> Training
        {mine.length > 0 && <span className="ml-auto text-[11px] font-medium normal-case text-gray-500">{done} of {mine.length} done</span>}
      </h2>
      {groups.map((g) => (
        <div key={g}>
          <p className="text-[11px] font-semibold uppercase tracking-wide text-gray-400 mb-1.5">{g}</p>
          <div className="grid grid-cols-2 gap-2">
            {list.filter((v) => v.group === g).map((v) => (
              <button key={v.key} type="button" onClick={() => { played.current = 0; last.current = null; setPlaying(v) }}
                className="flex items-center gap-2 text-left rounded-md border border-gray-100 p-1.5">
                {v.kind === 'slides' ? (
                  <span className="shrink-0 w-10 h-16 rounded bg-empire-cream flex items-center justify-center"><FileText className="w-5 h-5 text-empire-navy" /></span>
                ) : (
                  <span className="relative shrink-0">
                    <img src={`/videos/staff-${v.key}.jpg`} alt="" className="w-10 h-16 object-cover rounded" />
                    <span className="absolute inset-0 flex items-center justify-center">
                      <span className="w-6 h-6 rounded-full bg-white/90 flex items-center justify-center"><Play className="w-3 h-3 text-empire-navy" /></span>
                    </span>
                  </span>
                )}
                <span className="min-w-0">
                  <span className="block text-xs font-medium text-empire-navy leading-tight">{v.title}</span>
                  {v.watched ? (
                    <span className="mt-0.5 inline-flex items-center gap-0.5 text-[10px] font-medium text-green-700"><CheckCircle2 size={11} /> {v.kind === 'slides' ? 'Read' : 'Watched'}</span>
                  ) : v.percent > 0 ? (
                    <span className="mt-0.5 block text-[10px] font-medium text-amber-700">{v.percent}% {v.kind === 'slides' ? 'read' : 'watched'}</span>
                  ) : v.required ? (
                    <span className="mt-0.5 block text-[10px] text-gray-400">{v.kind === 'slides' ? 'Required: not read yet' : 'Not watched yet'}</span>
                  ) : null}
                </span>
              </button>
            ))}
          </div>
        </div>
      ))}
      {playing && playing.kind === 'slides' && (
        <TrainingSlides itemKey={playing.key} title={playing.title} pages={playing.pages || 1}
          onClose={() => { setPlaying(null); setTimeout(() => qc.invalidateQueries({ queryKey: ['training-videos'] }), 800) }} />
      )}
      {playing && playing.kind !== 'slides' && (
        <div className="fixed inset-0 z-[80] flex items-center justify-center bg-black/80 p-3" onClick={() => setPlaying(null)}>
          <div className="relative w-full max-w-sm" onClick={(e) => e.stopPropagation()}>
            <button onClick={() => setPlaying(null)} aria-label="Close" className="absolute -top-10 right-0 p-2 text-white"><X size={22} /></button>
            <video ref={ref} src={`/videos/staff-${playing.key}.mp4`} poster={`/videos/staff-${playing.key}.jpg`} controls autoPlay playsInline preload="metadata"
              className="w-full max-h-[85vh] rounded-lg bg-empire-navy"
              onTimeUpdate={(e) => {
                // only normal playback counts: a jump forward (skipping) or back adds nothing
                const t = e.currentTarget.currentTime
                if (last.current != null) { const d = t - last.current; if (d > 0 && d < 2) played.current += d }
                last.current = t
              }}
              onSeeking={(e) => { last.current = e.currentTarget.currentTime }}
              onPause={(e) => report(e.currentTarget, playing.key)}
              onEnded={(e) => report(e.currentTarget, playing.key).then(() => qc.invalidateQueries({ queryKey: ['training-videos'] }))} />
            <p className="mt-2 text-center text-sm text-white">{playing.title}</p>
          </div>
        </div>
      )}
    </section>
  )
}
