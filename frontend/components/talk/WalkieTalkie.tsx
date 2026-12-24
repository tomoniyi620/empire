'use client'
// Walkie-talkie: hold the button, talk, let go, and the voice message goes to everyone in the channel. Messages that
// arrive while the screen is open play by themselves (once you have turned that on); the rest wait, marked new.
// Kept for 90 days, then deleted.
import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import { useSearchParams, useRouter } from 'next/navigation'
import Link from 'next/link'
import toast from 'react-hot-toast'
import { ArrowLeft, Check, Headphones, Mic, Pause, Play, Plus, Radio, Square, Users, Volume2, VolumeX, X } from 'lucide-react'
import api from '@/lib/api'
import { errorMessage } from '@/lib/ops'
import { getAuthUser } from '@/lib/auth'

type Channel = { id: string; title: string; kind: 'group' | 'help' | 'direct' | 'job'; unread: number; lastAt: string | null; lastFrom: string | null }
type Clip = { id: number; from: string; fromUser: string; at: string; seconds: number; mine: boolean; heardByMe: boolean; heardBy: number }
type People = { direct: { channel: string; name: string; about: string }[]; help: { channel: string; name: string; about: string }[] }

const MAX_SECONDS = 180
const pickType = () => {
  if (typeof MediaRecorder === 'undefined') return ''
  for (const t of ['audio/mp4', 'audio/webm;codecs=opus', 'audio/webm', 'audio/ogg;codecs=opus']) if (MediaRecorder.isTypeSupported?.(t)) return t
  return ''
}
const when = (iso: string) => {
  const d = new Date(iso)
  const today = new Date().toDateString() === d.toDateString()
  return today ? d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }) : d.toLocaleString([], { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })
}

export default function WalkieTalkie({ base }: { base: '/staff' | '/auto' | '/portal' }) {
  const sp = useSearchParams()
  const router = useRouter()
  const current = sp.get('c') || ''
  const [channels, setChannels] = useState<Channel[] | null>(null)
  const [err, setErr] = useState('')
  const me = typeof window !== 'undefined' ? getAuthUser() : null
  const admin = me?.role === 'ADMIN' || me?.role === 'SUPER_ADMIN'

  const loadChannels = useCallback(async () => {
    try { setChannels((await api.get<Channel[]>('/talk/channels')).data); setErr('') } catch (e) { setErr(errorMessage(e, 'Could not open the walkie-talkie')) }
  }, [])
  useEffect(() => {
    loadChannels()
    const t = setInterval(() => { if (document.visibilityState === 'visible') loadChannels() }, 15000)
    return () => clearInterval(t)
  }, [loadChannels])

  // close the phone keyboard (from the name search) so it cannot cover the talk button, and carry the person's name
  const open = (id: string, name?: string) => {
    if (typeof document !== 'undefined' && document.activeElement instanceof HTMLElement) document.activeElement.blur()
    router.push(`${base}/talk/?c=${encodeURIComponent(id)}${name ? `&n=${encodeURIComponent(name)}` : ''}`)
  }
  const ch = channels?.find((c) => c.id === current)

  if (err) return <p className="text-sm text-gray-600">{err}</p>
  if (!channels) return <p className="text-sm text-gray-500">Loading…</p>
  if (current) return <ChannelView key={current} id={current} title={ch?.title || sp.get('n') || 'Walkie-talkie'} back={() => router.push(`${base}/talk/`)} onHeard={loadChannels} />

  return (
    <div className="max-w-2xl mx-auto space-y-4 pb-20">
      <div className="flex items-center justify-between gap-2">
        <h1 className="text-xl font-semibold text-empire-navy flex items-center gap-2"><Radio size={22} /> Walkie-talkie</h1>
        {admin && <Link href="/admin/talk-log/" className="text-xs border rounded px-2.5 py-1.5 text-empire-navy">Log of all messages</Link>}
      </div>
      <p className="text-sm text-gray-600">Choose a channel, then hold the big button, talk, and let go. Everyone in the channel hears it. Messages are kept for 90 days, then deleted.</p>
      {channels.length === 0 && <p className="text-sm text-gray-500">You have no channels yet.</p>}
      <ul className="bg-white rounded-lg border divide-y">
        {channels.map((c) => (
          <li key={c.id}>
            <button onClick={() => open(c.id)} className="w-full flex items-center gap-3 p-3 text-left hover:bg-gray-50">
              <span className="shrink-0 rounded-full bg-empire-navy/10 text-empire-navy p-2">{c.kind === 'group' ? <Users size={18} /> : c.kind === 'help' ? <Headphones size={18} /> : <Radio size={18} />}</span>
              <span className="min-w-0 flex-1">
                <span className="block font-medium text-empire-navy truncate">{c.title}</span>
                <span className="block text-xs text-gray-500 truncate">{c.lastAt ? `${c.lastFrom} · ${when(c.lastAt)}` : 'No messages yet'}</span>
              </span>
              {c.unread > 0 && <span className="shrink-0 rounded-full bg-red-600 text-white text-xs font-semibold px-2 py-0.5">{c.unread}</span>}
            </button>
          </li>
        ))}
      </ul>
      <NewChannel onOpen={open} />
    </div>
  )
}

function NewChannel({ onOpen }: { onOpen: (id: string, name?: string) => void }) {
  const [p, setP] = useState<People | null>(null)
  const [show, setShow] = useState(false)
  const [q, setQ] = useState('')
  useEffect(() => { if (show && !p) api.get<People>('/talk/people').then((r) => setP(r.data)).catch(() => setP({ direct: [], help: [] })) }, [show, p])
  if (!show) return <button onClick={() => setShow(true)} className="inline-flex items-center gap-1.5 rounded-lg border border-empire-navy text-empire-navy px-4 py-2 text-sm"><Plus size={16} /> Talk to one person</button>
  const f = (xs: People['direct']) => xs.filter((x) => (x.name + ' ' + x.about).toLowerCase().includes(q.trim().toLowerCase()))
  return (
    <section className="bg-white rounded-lg border p-3 space-y-2 text-sm">
      <div className="flex items-center justify-between"><h2 className="font-semibold text-empire-navy">Talk to one person</h2><button onClick={() => setShow(false)} aria-label="Close" className="p-1"><X size={16} /></button></div>
      <input value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search by name" className="w-full rounded border px-2 py-1.5" />
      {!p && <p className="text-gray-500">Loading…</p>}
      {p && p.direct.length === 0 && p.help.length === 0 && <p className="text-gray-500">There is nobody else you can talk to one-to-one.</p>}
      {p && f(p.direct).length > 0 && (
        <ul className="divide-y max-h-64 overflow-y-auto">{f(p.direct).map((x) => <li key={x.channel}><button onClick={() => onOpen(x.channel, x.name)} className="w-full text-left py-2"><b className="text-empire-navy">{x.name}</b> <span className="text-xs text-gray-500">{x.about}</span></button></li>)}</ul>
      )}
      {p && f(p.help).length > 0 && (
        <>
          <h3 className="text-xs font-semibold uppercase text-gray-500 pt-2">Their helpdesk line (customers, marketers, technicians…)</h3>
          <ul className="divide-y max-h-64 overflow-y-auto">{f(p.help).map((x) => <li key={x.channel}><button onClick={() => onOpen(x.channel, `Helpdesk: ${x.name}`)} className="w-full text-left py-2"><b className="text-empire-navy">{x.name}</b> <span className="text-xs text-gray-500">{x.about}</span></button></li>)}</ul>
        </>
      )}
    </section>
  )
}

function ChannelView({ id, title, back, onHeard }: { id: string; title: string; back: () => void; onHeard: () => void }) {
  const [clips, setClips] = useState<Clip[]>([])
  const [loaded, setLoaded] = useState(false)
  const [auto, setAuto] = useState(false)
  const [playing, setPlaying] = useState<number | null>(null)
  const last = useRef(0)
  const queue = useRef<number[]>([])
  const audio = useRef<HTMLAudioElement | null>(null)
  const urls = useRef<Map<number, string>>(new Map())
  const autoRef = useRef(false)
  autoRef.current = auto
  const listEnd = useRef<HTMLDivElement>(null)

  const playNext = useCallback(() => {
    if (audio.current && !audio.current.paused) return
    const next = queue.current.shift()
    if (next != null) play(next) // eslint-disable-line @typescript-eslint/no-use-before-define
  }, []) // eslint-disable-line react-hooks/exhaustive-deps

  async function src(clipId: number) {
    let u = urls.current.get(clipId)
    if (!u) {
      const r = await api.get(`/talk/clips/${clipId}/audio`, { responseType: 'blob' })
      u = URL.createObjectURL(r.data as Blob)
      urls.current.set(clipId, u)
    }
    return u
  }

  async function play(clipId: number) {
    try {
      if (audio.current) { audio.current.pause(); audio.current.onended = null }
      const a = new Audio(await src(clipId))
      audio.current = a
      setPlaying(clipId)
      a.onended = () => { setPlaying(null); playNext() }
      await a.play()
      setClips((cs) => cs.map((c) => c.id === clipId ? { ...c, heardByMe: true } : c))
      onHeard()
    } catch (e: any) {
      setPlaying(null)
      if (e?.name === 'NotAllowedError') toast('Tap “Play new messages by themselves” first, then they play as they arrive.')
      else toast.error(errorMessage(e, 'Could not play that message'))
    }
  }

  function stop() {
    queue.current = []
    if (audio.current) { audio.current.pause(); audio.current.onended = null }
    setPlaying(null)
  }

  const load = useCallback(async () => {
    try {
      const r = (await api.get<{ clips: Clip[] }>('/talk/clips', { params: { channel: id, after: last.current } })).data
      if (r.clips.length) {
        const fresh = last.current > 0
        last.current = Math.max(last.current, ...r.clips.map((c) => c.id))
        setClips((cs) => [...cs, ...r.clips.filter((c) => !cs.some((x) => x.id === c.id))])
        if (fresh && autoRef.current) {
          for (const c of r.clips) if (!c.mine && !c.heardByMe) queue.current.push(c.id)
          playNext()
        }
        setTimeout(() => listEnd.current?.scrollIntoView({ behavior: 'smooth', block: 'end' }), 50)
      }
      setLoaded(true)
    } catch (e) { toast.error(errorMessage(e, 'Could not load this channel')); setLoaded(true) }
  }, [id, playNext])

  useEffect(() => {
    load()
    const t = setInterval(() => { if (document.visibilityState === 'visible') load() }, 3000)
    const u = urls.current
    return () => { clearInterval(t); audio.current?.pause(); u.forEach((x) => URL.revokeObjectURL(x)) }
  }, [load])

  function turnOnAuto() {
    // a tap lets the browser play sound; then new messages play as they arrive, oldest first
    setAuto(true)
    const waiting = clips.filter((c) => !c.mine && !c.heardByMe).map((c) => c.id)
    queue.current = waiting
    if (waiting.length) playNext()
    else { const a = new Audio(); a.play().catch(() => {}) }
  }

  const unheard = useMemo(() => clips.filter((c) => !c.mine && !c.heardByMe).length, [clips])

  return (
    <div className="max-w-2xl mx-auto flex flex-col min-h-[calc(100dvh-13rem)] pb-4">
      <div className="flex items-center gap-2 mb-3">
        <button onClick={back} className="flex items-center gap-1 text-sm text-empire-navy"><ArrowLeft size={16} /> Channels</button>
      </div>
      <h1 className="text-lg font-semibold text-empire-navy">{title}</h1>
      <div className="flex flex-wrap items-center gap-2 mt-1 mb-3 text-xs">
        {auto ? (
          <button onClick={() => { setAuto(false); stop() }} className="inline-flex items-center gap-1 rounded-full border border-green-600 text-green-700 px-3 py-1"><Volume2 size={14} /> New messages play by themselves · tap to stop</button>
        ) : (
          <button onClick={turnOnAuto} className="inline-flex items-center gap-1 rounded-full border border-empire-navy text-empire-navy px-3 py-1"><VolumeX size={14} /> Play new messages by themselves{unheard ? ` (${unheard} waiting)` : ''}</button>
        )}
        <span className="text-gray-500">Kept 90 days</span>
      </div>

      {!loaded && <p className="text-sm text-gray-500">Loading…</p>}
      {loaded && clips.length === 0 && <p className="text-sm text-gray-500">No messages yet. Hold the button below and say hello.</p>}
      <ul className="space-y-2 flex-1">
        {clips.map((c) => (
          <li key={c.id} className={`flex ${c.mine ? 'justify-end' : 'justify-start'}`}>
            <div className={`max-w-[85%] rounded-2xl px-3 py-2 shadow-sm ${c.mine ? 'bg-empire-navy text-white' : c.heardByMe ? 'bg-white border' : 'bg-amber-50 border border-amber-300'}`}>
              <div className={`text-[11px] ${c.mine ? 'text-gray-300' : 'text-gray-500'}`}>{c.mine ? 'You' : c.from} · {when(c.at)}{!c.mine && !c.heardByMe ? ' · new' : ''}</div>
              <button onClick={() => (playing === c.id ? stop() : play(c.id))} className="mt-1 flex items-center gap-2 font-medium">
                <span className={`rounded-full p-2 ${c.mine ? 'bg-white/15' : 'bg-empire-navy text-white'}`}>{playing === c.id ? <Pause size={16} /> : <Play size={16} />}</span>
                {Math.max(1, Math.round(c.seconds))}s
              </button>
              {c.mine && <div className="text-[10px] text-gray-300 mt-0.5 flex items-center gap-1">{c.heardBy > 0 ? <><Check size={11} /> Heard by {c.heardBy}</> : 'Not heard yet'}</div>}
            </div>
          </li>
        ))}
      </ul>
      <div ref={listEnd} />
      <TalkButton channel={id} onSent={load} />
    </div>
  )
}

/** Hold to talk; a quick tap starts a recording that a second tap sends. */
function TalkButton({ channel, onSent }: { channel: string; onSent: () => void }) {
  const [state, setState] = useState<'idle' | 'recording' | 'sending'>('idle')
  const [secs, setSecs] = useState(0)
  const rec = useRef<MediaRecorder | null>(null)
  const chunks = useRef<Blob[]>([])
  const started = useRef(0)
  const pressAt = useRef(0)
  const tapMode = useRef(false)
  const holding = useRef(false)
  const cancelled = useRef(false)
  const timer = useRef<ReturnType<typeof setInterval> | null>(null)

  async function start() {
    if (state !== 'idle') return
    if (!navigator.mediaDevices?.getUserMedia || typeof MediaRecorder === 'undefined') {
      toast.error('This phone or browser cannot record sound. Update the browser, or open the app in Chrome or Safari.')
      return
    }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: { echoCancellation: true, noiseSuppression: true } })
      const type = pickType()
      const r = type ? new MediaRecorder(stream, { mimeType: type, audioBitsPerSecond: 32000 }) : new MediaRecorder(stream)
      chunks.current = []
      cancelled.current = false
      r.ondataavailable = (e) => { if (e.data.size) chunks.current.push(e.data) }
      r.onstop = () => { stream.getTracks().forEach((t) => t.stop()); finish(r.mimeType || type || 'audio/webm') }
      rec.current = r
      started.current = Date.now()
      r.start()
      setSecs(0)
      setState('recording')
      timer.current = setInterval(() => {
        const s = Math.floor((Date.now() - started.current) / 1000)
        setSecs(s)
        if (s >= MAX_SECONDS) stopRec()
      }, 250)
      navigator.vibrate?.(30)
      // let go while the phone was asking for the microphone: keep recording until a tap sends it
      if (!holding.current) tapMode.current = true
    } catch (e: any) {
      toast.error(e?.name === 'NotAllowedError' ? 'Allow the microphone for this app (in the browser or phone settings), then try again.' : 'Could not start the microphone')
    }
  }

  function stopRec(cancel = false) {
    cancelled.current = cancel
    if (timer.current) clearInterval(timer.current)
    if (rec.current && rec.current.state !== 'inactive') rec.current.stop()
    tapMode.current = false
  }

  async function finish(type: string) {
    const ms = Date.now() - started.current
    rec.current = null
    if (cancelled.current) { setState('idle'); return }
    if (ms < 700) { setState('idle'); toast('Hold the button while you talk'); return }
    setState('sending')
    try {
      const blob = new Blob(chunks.current, { type })
      const fd = new FormData()
      const ext = type.includes('mp4') ? 'm4a' : type.includes('ogg') ? 'ogg' : 'webm'
      fd.append('file', blob, `voice.${ext}`)
      fd.append('channel', channel)
      fd.append('durationMs', String(ms))
      await api.post('/talk/clips', fd, { headers: { 'Content-Type': 'multipart/form-data' } })
      navigator.vibrate?.([20, 40, 20])
      onSent()
    } catch (e) {
      toast.error(errorMessage(e, 'The message was not sent. Try again.'))
    } finally { setState('idle') }
  }

  function down(e: React.PointerEvent) {
    e.preventDefault()
    // keep the press on this button until it is let go, even if a finger slides a little
    try { (e.currentTarget as HTMLElement).setPointerCapture(e.pointerId) } catch { /* older browsers */ }
    holding.current = true
    pressAt.current = Date.now()
    if (state === 'recording' && tapMode.current) { stopRec(); return }
    start()
  }
  function up() {
    holding.current = false
    if (state !== 'recording' && !rec.current) return
    if (tapMode.current) return
    // a quick tap: keep recording until the next tap
    if (Date.now() - pressAt.current < 400) { tapMode.current = true; return }
    stopRec()
  }

  // part of the page (sticky), so a wrongly sized screen can never push it out of sight; lifted above the phone keyboard
  const [lift, setLift] = useState(0)
  useEffect(() => {
    const vv = typeof window !== 'undefined' ? window.visualViewport : null
    if (!vv) return
    const fit = () => setLift(Math.max(0, Math.round(window.innerHeight - vv.height - vv.offsetTop)))
    fit()
    vv.addEventListener('resize', fit); vv.addEventListener('scroll', fit); window.addEventListener('orientationchange', fit)
    return () => { vv.removeEventListener('resize', fit); vv.removeEventListener('scroll', fit); window.removeEventListener('orientationchange', fit) }
  }, [])

  const label = state === 'recording' ? (tapMode.current ? `Recording ${secs}s · tap to send` : `Talking ${secs}s · let go to send`) : state === 'sending' ? 'Sending…' : 'Hold to talk'
  return (
    <div className="sticky z-20 mt-4 pt-2" style={{ bottom: `calc(4.5rem + env(safe-area-inset-bottom) + ${lift}px)` }}>
      <div className="flex flex-col items-center gap-1">
        {state === 'recording' && (
          <button type="button" onPointerDown={(e) => e.stopPropagation()} onClick={() => stopRec(true)} className="text-xs bg-white/90 border rounded-full px-3 py-1 text-gray-700">Cancel, do not send</button>
        )}
        <button
          type="button"
          onPointerDown={down}
          onPointerUp={up}
          onPointerLeave={() => { holding.current = false; if (state === 'recording' && !tapMode.current) stopRec() }}
          onContextMenu={(e) => e.preventDefault()}
          disabled={state === 'sending'}
          aria-label={label}
          className={`select-none touch-none w-full max-w-sm rounded-full py-4 font-semibold text-base shadow-lg flex items-center justify-center gap-2 transition ${state === 'recording' ? 'bg-red-600 text-white scale-105 animate-pulse' : 'bg-empire-gold text-empire-navy'} disabled:opacity-60`}
        >
          {state === 'recording' ? <Square size={20} /> : <Mic size={22} />} {label}
        </button>
      </div>
    </div>
  )
}
