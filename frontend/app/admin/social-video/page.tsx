'use client'
import { useEffect, useRef, useState } from 'react'
import {
  ArrowDown, ArrowUp, Clapperboard, Download, Eraser, Film, ImagePlus, Music, Play, Send, Sparkles, Square, Stamp, Trash2, Wand2, X,
} from 'lucide-react'
import api from '@/lib/api'
import { AUDIENCE_LABEL, sendMaterial, type Audience } from '@/lib/marketing'
import { errorMessage } from '@/lib/ops'
import { MeterBar, dollars, naira, type Meter } from '@/components/ClaudeMeter'

/*
 * Social Video Maker: photos and video clips in, a branded social media video out, to download.
 *
 * Everything is drawn and recorded in this browser: the files are never uploaded or stored. The canvas draws each item
 * (slow zoom on photos, transitions, captions, price badges, headline, logo, watermark, end card) and the browser's
 * recorder films it in real time (a 30-second video takes 30 seconds). MP4 where the browser can record it (Chrome or
 * Edge on a computer, Safari on iPhone), otherwise WebM.
 *
 * Lettering is painted out from its surroundings (boxes drawn by hand, or found by Claude); on clips, for writing that
 * stays in one place. Commands: a plain-words request goes to Claude with small copies of the pictures, and the plan it
 * answers with is applied here (order, timing, captions, badges, style, transitions, watermark, lettering to remove).
 */

type Box = { x: number; y: number; w: number; h: number }
type Item = {
  id: number; kind: 'image' | 'video'; name: string; url: string; el: HTMLImageElement | HTMLVideoElement
  length: number; seconds: number; caption: string; badge: string; boxes: Box[]; erase: boolean
  clean: HTMLCanvasElement | null; thumb: string
}
type Format = 'portrait' | 'square' | 'landscape'
type Style = 'bold' | 'clean' | 'luxury'
type Transition = 'fade' | 'slide' | 'zoom' | 'cut'
type Mark = { mode: 'none' | 'logo' | 'text'; text: string; position: 'top-left' | 'top-right' | 'bottom-left' | 'bottom-right' | 'center' | 'tiled'; opacity: number; size: number }
type Result = { url: string; name: string; size: number; format: Format }
type Chat = { role: 'user' | 'assistant'; text: string; cost?: number }


const SIZES: Record<Format, { w: number; h: number; label: string; hint: string }> = {
  portrait: { w: 1080, h: 1920, label: 'Portrait 9:16', hint: 'WhatsApp Status, Reels, TikTok, Stories' },
  square: { w: 1080, h: 1080, label: 'Square 1:1', hint: 'Instagram and Facebook feed' },
  landscape: { w: 1920, h: 1080, label: 'Landscape 16:9', hint: 'YouTube, Facebook, website' },
}
const NAVY = '#0B2A5B', NAVY_DARK = '#06183A', GOLD = '#E0B23A'
const FADE = 0.6
const END = 3.5
const FPS = 30
const SANS = 'Inter, "Segoe UI", Arial, sans-serif'
const SERIF = 'Georgia, "Times New Roman", serif'
const EXAMPLES = [
  'Make a 20-second WhatsApp Status for our 5kVA solar package at ₦2,450,000',
  'Remove the writing on all the pictures',
  'Write a short caption for each picture and put the best one first',
  'Add our @Empire_Intl watermark, bottom right, see-through',
  'Make it luxury style with zoom transitions',
  'Make it 15 seconds, square, for Instagram',
]

function pickMime(): string {
  const options = ['video/mp4;codecs=avc1.42E01E,mp4a.40.2', 'video/mp4;codecs=avc1', 'video/mp4', 'video/webm;codecs=vp9,opus', 'video/webm;codecs=vp8,opus', 'video/webm']
  return options.find((m) => typeof MediaRecorder !== 'undefined' && MediaRecorder.isTypeSupported(m)) || ''
}

function wrap(ctx: CanvasRenderingContext2D, text: string, width: number): string[] {
  const out: string[] = []
  for (const para of text.split('\n')) {
    let line = ''
    for (const word of para.split(/\s+/).filter(Boolean)) {
      const t = line ? line + ' ' + word : word
      if (ctx.measureText(t).width > width && line) { out.push(line); line = word } else line = t
    }
    if (line) out.push(line)
  }
  return out
}

function roundRect(ctx: CanvasRenderingContext2D, x: number, y: number, w: number, h: number, r: number) {
  ctx.beginPath()
  ctx.moveTo(x + r, y)
  ctx.arcTo(x + w, y, x + w, y + h, r)
  ctx.arcTo(x + w, y + h, x, y + h, r)
  ctx.arcTo(x, y + h, x, y, r)
  ctx.arcTo(x, y, x + w, y, r)
  ctx.closePath()
}

const ease = (t: number) => (t < 0 ? 0 : t > 1 ? 1 : 1 - Math.pow(1 - t, 3))

/**
 * Paints out the boxes from their surroundings (onion-peel fill: each pass fills the masked pixels next to known ones
 * with a distance-weighted average of known pixels around them), then smooths the filled area so no streaks show.
 */
function inpaint(src: CanvasImageSource, sw: number, sh: number, boxes: Box[], maxSide: number): HTMLCanvasElement {
  const k = Math.min(1, maxSide / Math.max(sw, sh))
  const W = Math.max(1, Math.round(sw * k)), H = Math.max(1, Math.round(sh * k))
  const c = document.createElement('canvas')
  c.width = W; c.height = H
  const ctx = c.getContext('2d', { willReadFrequently: true })!
  ctx.drawImage(src, 0, 0, W, H)
  if (!boxes.length) return c
  const img = ctx.getImageData(0, 0, W, H)
  const d = img.data
  const mask = new Uint8Array(W * H)
  let x0 = W, y0 = H, x1 = 0, y1 = 0
  for (const b of boxes) {
    const bx0 = Math.max(0, Math.floor(b.x * W)), by0 = Math.max(0, Math.floor(b.y * H))
    const bx1 = Math.min(W - 1, Math.ceil((b.x + b.w) * W)), by1 = Math.min(H - 1, Math.ceil((b.y + b.h) * H))
    for (let y = by0; y <= by1; y++) for (let x = bx0; x <= bx1; x++) mask[y * W + x] = 1
    x0 = Math.min(x0, bx0); y0 = Math.min(y0, by0); x1 = Math.max(x1, bx1); y1 = Math.max(y1, by1)
  }
  if (x1 < x0) return c
  const filled = new Uint8Array(mask) // remember the whole area for smoothing
  const R = 3
  let remaining = 0
  for (let i = 0; i < mask.length; i++) remaining += mask[i]
  for (let pass = 0; remaining > 0 && pass < 2000; pass++) {
    const layer: number[] = []
    for (let y = y0; y <= y1; y++) for (let x = x0; x <= x1; x++) {
      const i = y * W + x
      if (!mask[i]) continue
      if ((x > 0 && !mask[i - 1]) || (x < W - 1 && !mask[i + 1]) || (y > 0 && !mask[i - W]) || (y < H - 1 && !mask[i + W])
        || (x > 0 && y > 0 && !mask[i - W - 1]) || (x < W - 1 && y < H - 1 && !mask[i + W + 1])) layer.push(i)
    }
    if (!layer.length) break
    const vals: number[] = []
    for (const i of layer) {
      const x = i % W, y = (i - x) / W
      let r = 0, g = 0, b = 0, ws = 0
      for (let dy = -R; dy <= R; dy++) {
        const yy = y + dy
        if (yy < 0 || yy >= H) continue
        for (let dx = -R; dx <= R; dx++) {
          const xx = x + dx
          if (xx < 0 || xx >= W || (dx === 0 && dy === 0)) continue
          const j = yy * W + xx
          if (mask[j]) continue
          const w = 1 / (dx * dx + dy * dy)
          r += d[j * 4] * w; g += d[j * 4 + 1] * w; b += d[j * 4 + 2] * w; ws += w
        }
      }
      vals.push(ws ? r / ws : 0, ws ? g / ws : 0, ws ? b / ws : 0)
    }
    layer.forEach((i, n) => { d[i * 4] = vals[n * 3]; d[i * 4 + 1] = vals[n * 3 + 1]; d[i * 4 + 2] = vals[n * 3 + 2]; d[i * 4 + 3] = 255; mask[i] = 0 })
    remaining -= layer.length
  }
  // two light box blurs over the filled area only
  for (let pass = 0; pass < 2; pass++) {
    const copy = new Uint8ClampedArray(d)
    for (let y = Math.max(1, y0); y <= Math.min(H - 2, y1); y++) for (let x = Math.max(1, x0); x <= Math.min(W - 2, x1); x++) {
      const i = y * W + x
      if (!filled[i]) continue
      for (let ch = 0; ch < 3; ch++) {
        let s = 0
        for (let dy = -1; dy <= 1; dy++) for (let dx = -1; dx <= 1; dx++) s += copy[((y + dy) * W + x + dx) * 4 + ch]
        d[i * 4 + ch] = s / 9
      }
    }
  }
  ctx.putImageData(img, 0, 0)
  return c
}

function sizeOf(el: HTMLImageElement | HTMLVideoElement | HTMLCanvasElement): [number, number] {
  if (el instanceof HTMLImageElement) return [el.naturalWidth, el.naturalHeight]
  if (el instanceof HTMLVideoElement) return [el.videoWidth, el.videoHeight]
  return [el.width, el.height]
}

function thumbOf(el: CanvasImageSource, w: number, h: number): string {
  const k = Math.min(1, 640 / Math.max(w, h))
  const c = document.createElement('canvas')
  c.width = Math.round(w * k); c.height = Math.round(h * k)
  c.getContext('2d')!.drawImage(el, 0, 0, c.width, c.height)
  return c.toDataURL('image/jpeg', 0.72)
}

export default function SocialVideoPage() {
  const [items, setItems] = useState<Item[]>([])
  const [format, setFormat] = useState<Format>('portrait')
  const [style, setStyle] = useState<Style>('bold')
  const [transition, setTransition] = useState<Transition>('fade')
  const [motion, setMotion] = useState(true)
  const [headline, setHeadline] = useState('')
  const [endTitle, setEndTitle] = useState('Empire International Limited')
  const [endLine, setEndLine] = useState('Powering progress. Moving possibilities. Building legacies.')
  const [contact, setContact] = useState('www.empireinvestmentsintl.com')
  const [logo, setLogo] = useState(true)
  const [mark, setMark] = useState<Mark>({ mode: 'text', text: '@Empire_Intl', position: 'bottom-right', opacity: 0.35, size: 0.22 })
  const [clipSound, setClipSound] = useState(true)
  const [music, setMusic] = useState<{ name: string; buffer: AudioBuffer } | null>(null)
  const [musicVol, setMusicVol] = useState(0.6)
  const [busy, setBusy] = useState<'' | 'preview' | 'record'>('')
  const [progress, setProgress] = useState(0)
  const [scrub, setScrub] = useState(0)
  const [results, setResults] = useState<Result[]>([])
  const [error, setError] = useState('')
  const [chat, setChat] = useState<Chat[]>([])
  const [command, setCommand] = useState('')
  const [thinking, setThinking] = useState(false)
  const [mood, setMood] = useState('')
  const [ideas, setIdeas] = useState('')
  const [ideasBusy, setIdeasBusy] = useState(false)
  const [editing, setEditing] = useState<number | null>(null)
  const [meter, setMeter] = useState<Meter | null>(null)
  const [ideasCost, setIdeasCost] = useState<number | null>(null)
  const canvas = useRef<HTMLCanvasElement>(null)
  const logoImg = useRef<HTMLImageElement | null>(null)
  const audio = useRef<{ ctx: AudioContext; dest: MediaStreamAudioDestinationNode; clip: GainNode; wired: WeakSet<HTMLVideoElement> } | null>(null)
  const stopRef = useRef(false)
  const nextId = useRef(1)
  const fmtRef = useRef<Format>('portrait')
  const work = useRef(new Map<number, HTMLCanvasElement>())

  useEffect(() => {
    const img = new Image()
    img.src = '/images/empire-logo.png'
    img.onload = () => { logoImg.current = img; draw(scrub) }
  }, []) // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => { fmtRef.current = format }, [format])
  useEffect(() => { api.get<Meter>('/assistant/meter').then((r) => setMeter(r.data)).catch(() => {}) }, [])

  const timeline = (() => {
    let t = 0
    const segs = items.map((it, i) => {
      const start = i === 0 ? 0 : t - (transition === 'cut' ? 0 : FADE)
      const end = start + Math.max(1, it.seconds)
      t = end
      return { it, start, end }
    })
    const endStart = segs.length ? t - FADE : 0
    return { segs, endStart, total: segs.length ? endStart + END : 0 }
  })()

  useEffect(() => { if (!busy) draw(Math.min(scrub, Math.max(0, timeline.total - 0.01))) })

  // ------------------------------------------------------------------ files

  async function addFiles(files: FileList | null) {
    if (!files) return
    setError('')
    const added: Item[] = []
    for (const f of Array.from(files)) {
      const url = URL.createObjectURL(f)
      const base = { id: nextId.current++, name: f.name, url, caption: '', badge: '', boxes: [] as Box[], erase: false, clean: null }
      if (f.type.startsWith('image/')) {
        const img = new Image()
        img.src = url
        try { await img.decode() } catch { setError(`Could not open ${f.name}.`); continue }
        added.push({ ...base, kind: 'image', el: img, length: 0, seconds: 3, thumb: thumbOf(img, img.naturalWidth, img.naturalHeight) })
      } else if (f.type.startsWith('video/')) {
        const v = document.createElement('video')
        v.src = url
        v.playsInline = true
        v.preload = 'auto'
        const ok = await new Promise<boolean>((res) => { v.onloadeddata = () => res(true); v.onerror = () => res(false) })
        if (!ok || !(v.duration > 0)) { setError(`Could not open ${f.name}: this browser cannot play that video type.`); continue }
        await new Promise<void>((res) => { v.onseeked = () => res(); v.currentTime = Math.min(1, v.duration / 2) })
        const thumb = thumbOf(v, v.videoWidth, v.videoHeight)
        await new Promise<void>((res) => { v.onseeked = () => res(); v.currentTime = 0 })
        v.onseeked = null
        added.push({ ...base, kind: 'video', el: v, length: v.duration, seconds: Math.min(v.duration, 8), thumb })
      } else setError(`${f.name} is not a picture or a video.`)
    }
    setItems((x) => [...x, ...added].slice(0, 30))
    setResults([])
  }

  function ensureAudio() {
    if (!audio.current) {
      const ctx = new AudioContext()
      const dest = ctx.createMediaStreamDestination()
      const clip = ctx.createGain()
      clip.connect(dest)
      clip.connect(ctx.destination)
      audio.current = { ctx, dest, clip, wired: new WeakSet() }
    }
    return audio.current
  }

  async function addMusic(f: File | undefined) {
    if (!f) return
    try { setMusic({ name: f.name, buffer: await ensureAudio().ctx.decodeAudioData(await f.arrayBuffer()) }) } catch { setError(`Could not open ${f.name} as music.`) }
  }

  function update(id: number, patch: Partial<Item>) { setItems((x) => x.map((i) => (i.id === id ? { ...i, ...patch } : i))); setResults([]) }
  function move(id: number, dlt: number) {
    setItems((x) => {
      const i = x.findIndex((y) => y.id === id), j = i + dlt
      if (j < 0 || j >= x.length) return x
      const c = [...x]; [c[i], c[j]] = [c[j], c[i]]; return c
    })
    setResults([])
  }
  function remove(id: number) { setItems((x) => { const it = x.find((y) => y.id === id); if (it) URL.revokeObjectURL(it.url); return x.filter((y) => y.id !== id) }); setResults([]) }

  /** Paints out an item's boxes: once for a photo; a clip is cleaned frame by frame while it plays. */
  function cleanItem(it: Item, boxes: Box[], erase: boolean): Partial<Item> {
    if (!erase || !boxes.length) return { boxes, erase, clean: null }
    if (it.kind === 'image') {
      const [w, h] = sizeOf(it.el)
      return { boxes, erase, clean: inpaint(it.el, w, h, boxes, 1600) }
    }
    return { boxes, erase, clean: null }
  }

  // ------------------------------------------------------------------ drawing

  function source(it: Item): [CanvasImageSource, number, number] | null {
    if (it.kind === 'image') {
      const s = it.erase && it.clean ? it.clean : it.el
      const [w, h] = sizeOf(s as HTMLImageElement | HTMLCanvasElement)
      return w && h ? [s, w, h] : null
    }
    const v = it.el as HTMLVideoElement
    if (!v.videoWidth) return null
    if (it.erase && it.boxes.length) {
      const c = inpaint(v, v.videoWidth, v.videoHeight, it.boxes, 720)
      work.current.set(it.id, c)
      return [c, c.width, c.height]
    }
    return [v, v.videoWidth, v.videoHeight]
  }

  function drawMedia(ctx: CanvasRenderingContext2D, fmt: Format, it: Item, local: number, index: number) {
    const { w, h } = SIZES[fmt]
    const src = source(it)
    if (!src) return
    const [el, sw, sh] = src
    const cover = Math.max(w / sw, h / sh)
    ctx.save()
    ctx.filter = 'blur(40px) brightness(0.5)'
    ctx.drawImage(el, (w - sw * cover * 1.1) / 2, (h - sh * cover * 1.1) / 2, sw * cover * 1.1, sh * cover * 1.1)
    ctx.restore()
    const fit = Math.min(w / sw, h / sh)
    const fill = Math.abs(sw / sh - w / h) < 0.35 ? cover : fit
    const p = Math.min(1, local / Math.max(1, it.seconds))
    const zoom = it.kind === 'image' && motion ? 1 + 0.08 * (index % 2 ? 1 - p : p) : 1
    const dw = sw * fill * zoom, dh = sh * fill * zoom
    const pan = it.kind === 'image' && motion ? (index % 2 ? -1 : 1) * 0.02 * w * (p - 0.5) : 0
    ctx.drawImage(el, (w - dw) / 2 + pan, (h - dh) / 2, dw, dh)
  }

  function drawCaption(ctx: CanvasRenderingContext2D, fmt: Format, text: string, local: number, alpha: number) {
    if (!text.trim() || alpha <= 0) return
    const { w, h } = SIZES[fmt]
    const m = Math.min(w, h)
    const fs = Math.round(m * (style === 'clean' ? 0.048 : 0.055))
    ctx.save()
    ctx.globalAlpha = alpha
    ctx.font = `${style === 'luxury' ? 'italic 600' : '600'} ${fs}px ${style === 'luxury' ? SERIF : SANS}`
    const lines = wrap(ctx, text, w * 0.8).slice(0, 4)
    const lh = fs * 1.25, pad = fs * 0.6
    const bh = lines.length * lh + pad * 2, bw = Math.min(w * 0.9, Math.max(...lines.map((l) => ctx.measureText(l).width)) + pad * 2)
    const rise = (1 - ease(local / 0.5)) * fs * 0.8 // slides up as it appears
    const x = (w - bw) / 2, y = h - bh - h * (fmt === 'portrait' ? 0.14 : 0.07) + rise
    if (style === 'clean') { ctx.fillStyle = 'rgba(255,255,255,0.92)' } else if (style === 'luxury') { ctx.fillStyle = 'rgba(6,24,58,0.7)' } else { ctx.fillStyle = 'rgba(6,24,58,0.85)' }
    roundRect(ctx, x, y, bw, bh, fs * (style === 'luxury' ? 0.15 : 0.4)); ctx.fill()
    if (style === 'luxury') { ctx.strokeStyle = GOLD; ctx.lineWidth = Math.max(2, fs * 0.05); ctx.stroke() }
    else { ctx.fillStyle = GOLD; ctx.fillRect(x, y + fs * 0.4, fs * 0.18, bh - fs * 0.8) }
    ctx.fillStyle = style === 'clean' ? NAVY : style === 'luxury' ? '#F5E6B8' : '#ffffff'
    ctx.textAlign = 'center'; ctx.textBaseline = 'top'
    lines.forEach((l, i) => ctx.fillText(l, w / 2, y + pad + i * lh))
    ctx.restore()
  }

  function drawBadge(ctx: CanvasRenderingContext2D, fmt: Format, text: string, local: number) {
    if (!text.trim()) return
    const { w, h } = SIZES[fmt]
    const m = Math.min(w, h)
    const fs = Math.round(m * 0.05)
    const pop = local < 0.35 ? 0.6 + 0.4 * ease(local / 0.35) + Math.sin((local / 0.35) * Math.PI) * 0.12 : 1
    ctx.save()
    ctx.font = `800 ${fs}px ${SANS}`
    const tw = ctx.measureText(text).width
    const bw = tw + fs * 1.2, bh = fs * 1.7
    const cx = w - bw / 2 - w * 0.05, cy = h * (fmt === 'portrait' ? 0.27 : 0.22)
    ctx.translate(cx, cy); ctx.rotate(-0.06); ctx.scale(pop, pop)
    ctx.shadowColor = 'rgba(0,0,0,0.4)'; ctx.shadowBlur = fs * 0.5
    ctx.fillStyle = GOLD
    roundRect(ctx, -bw / 2, -bh / 2, bw, bh, bh / 2); ctx.fill()
    ctx.shadowBlur = 0
    ctx.fillStyle = NAVY; ctx.textAlign = 'center'; ctx.textBaseline = 'middle'
    ctx.fillText(text, 0, fs * 0.05)
    ctx.restore()
  }

  function drawHeadline(ctx: CanvasRenderingContext2D, fmt: Format, T: number, alpha: number) {
    if (!headline.trim() || alpha <= 0) return
    const { w, h } = SIZES[fmt]
    const m = Math.min(w, h)
    const fs = Math.round(m * (style === 'clean' ? 0.065 : 0.078))
    ctx.save()
    ctx.globalAlpha = alpha
    ctx.font = style === 'luxury' ? `700 ${fs}px ${SERIF}` : `${style === 'clean' ? 700 : 900} ${fs}px ${SANS}`
    const text = style === 'bold' ? headline.toUpperCase() : headline
    const lines = wrap(ctx, text, w * 0.84).slice(0, 3)
    const lh = fs * 1.15
    const top = h * (fmt === 'portrait' ? 0.13 : 0.1)
    ctx.textAlign = 'center'; ctx.textBaseline = 'top'
    ctx.shadowColor = 'rgba(0,0,0,0.6)'; ctx.shadowBlur = fs * 0.4
    lines.forEach((l, i) => {
      const k = ease((T - i * 0.12) / 0.45) // lines arrive one after another
      ctx.globalAlpha = alpha * k
      ctx.fillStyle = style === 'luxury' ? GOLD : '#ffffff'
      ctx.fillText(l, w / 2, top + i * lh + (1 - k) * fs * 0.6)
    })
    ctx.shadowBlur = 0
    ctx.globalAlpha = alpha
    const bar = fs * 2.4 * ease((T - 0.2) / 0.5)
    ctx.fillStyle = GOLD
    ctx.fillRect(w / 2 - bar / 2, top + lines.length * lh + fs * 0.25, bar, fs * 0.12)
    ctx.restore()
  }

  function drawLogo(ctx: CanvasRenderingContext2D, fmt: Format) {
    const img = logoImg.current
    if (!logo || !img) return
    const { w, h } = SIZES[fmt]
    const lw = Math.min(w, h) * 0.2, lh = lw * (img.naturalHeight / img.naturalWidth)
    ctx.save()
    ctx.shadowColor = 'rgba(0,0,0,0.5)'; ctx.shadowBlur = 12
    ctx.drawImage(img, w * 0.04, h * 0.03, lw, lh)
    ctx.restore()
  }

  function drawWatermark(ctx: CanvasRenderingContext2D, fmt: Format) {
    if (mark.mode === 'none') return
    const { w, h } = SIZES[fmt]
    const img = logoImg.current
    const mw = w * Math.max(0.05, Math.min(0.6, mark.size))
    ctx.save()
    ctx.globalAlpha = Math.max(0.05, Math.min(1, mark.opacity))
    let mh: number
    const fs = Math.round(mw / Math.max(4, mark.text.length) * 1.7)
    if (mark.mode === 'logo') { if (!img) { ctx.restore(); return } mh = mw * (img.naturalHeight / img.naturalWidth) }
    else { ctx.font = `800 ${fs}px ${SANS}`; mh = fs }
    const put = (x: number, y: number) => {
      if (mark.mode === 'logo') ctx.drawImage(img!, x, y, mw, mh)
      else {
        ctx.fillStyle = '#ffffff'; ctx.strokeStyle = 'rgba(0,0,0,0.35)'; ctx.lineWidth = Math.max(1, fs * 0.04)
        ctx.textAlign = 'left'; ctx.textBaseline = 'top'
        ctx.strokeText(mark.text, x, y); ctx.fillText(mark.text, x, y)
      }
    }
    const width = mark.mode === 'logo' ? mw : ctx.measureText(mark.text).width
    const pad = Math.min(w, h) * 0.04
    if (mark.position === 'tiled') {
      ctx.translate(w / 2, h / 2); ctx.rotate(-Math.PI / 7); ctx.translate(-w, -h)
      for (let y = 0; y < h * 2; y += mh * 4) for (let x = (y / (mh * 4)) % 2 ? width * 0.8 : 0; x < w * 2; x += width * 1.6) put(x, y)
    } else {
      const pos = {
        'top-left': [pad, pad], 'top-right': [w - width - pad, pad], 'bottom-left': [pad, h - mh - pad],
        'bottom-right': [w - width - pad, h - mh - pad], center: [(w - width) / 2, (h - mh) / 2],
      }[mark.position]
      put(pos[0], pos[1])
    }
    ctx.restore()
  }

  function drawEnd(ctx: CanvasRenderingContext2D, fmt: Format, local: number, alpha: number) {
    const { w, h } = SIZES[fmt]
    ctx.save()
    ctx.globalAlpha = alpha
    const g = ctx.createLinearGradient(0, 0, w * 0.3, h)
    g.addColorStop(0, NAVY); g.addColorStop(1, NAVY_DARK)
    ctx.fillStyle = g; ctx.fillRect(0, 0, w, h)
    // a slow gold glow behind the logo
    const m = Math.min(w, h)
    const glow = ctx.createRadialGradient(w / 2, h * 0.32, 0, w / 2, h * 0.32, m * (0.45 + 0.05 * Math.sin(local * 2)))
    glow.addColorStop(0, 'rgba(224,178,58,0.28)'); glow.addColorStop(1, 'rgba(224,178,58,0)')
    ctx.fillStyle = glow; ctx.fillRect(0, 0, w, h)
    let y = h * 0.32
    const img = logoImg.current
    if (img) {
      const s = 0.9 + 0.1 * ease(local / 0.8)
      const lw = m * 0.45 * s, lh = lw * (img.naturalHeight / img.naturalWidth)
      ctx.drawImage(img, (w - lw) / 2, y - lh / 2, lw, lh)
      y += lh / 2 + m * 0.06
    }
    ctx.textAlign = 'center'; ctx.textBaseline = 'top'
    const put = (text: string, fs: number, color: string, weight: number, delay: number, font = SANS) => {
      if (!text.trim()) return
      ctx.font = `${weight} ${fs}px ${font}`
      const k = ease((local - delay) / 0.5)
      ctx.globalAlpha = alpha * k
      ctx.fillStyle = color
      for (const l of wrap(ctx, text, w * 0.84)) { ctx.fillText(l, w / 2, y + (1 - k) * fs * 0.5); y += fs * 1.25 }
      y += fs * 0.5
    }
    put(endTitle, Math.round(m * 0.06), '#ffffff', 800, 0.2, style === 'luxury' ? SERIF : SANS)
    ctx.globalAlpha = alpha
    const bar = m * 0.16 * ease((local - 0.4) / 0.5)
    ctx.fillStyle = GOLD; ctx.fillRect(w / 2 - bar / 2, y, bar, m * 0.008); y += m * 0.04
    put(endLine, Math.round(m * 0.036), GOLD, 600, 0.6)
    put(contact, Math.round(m * 0.045), '#ffffff', 700, 0.9)
    ctx.restore()
  }

  function draw(T: number, fmt: Format = fmtRef.current) {
    const c = canvas.current
    if (!c) return
    const { w, h } = SIZES[fmt]
    if (c.width !== w || c.height !== h) { c.width = w; c.height = h }
    const ctx = c.getContext('2d')!
    ctx.fillStyle = NAVY_DARK
    ctx.fillRect(0, 0, w, h)
    const { segs, endStart } = timeline
    if (!segs.length) {
      ctx.fillStyle = '#ffffff'; ctx.textAlign = 'center'; ctx.textBaseline = 'middle'
      ctx.font = `600 ${Math.round(Math.min(w, h) * 0.045)}px ${SANS}`
      ctx.fillText('Add pictures or videos to start', w / 2, h / 2)
      return
    }
    segs.forEach((s, i) => {
      const last = i === segs.length - 1
      if (T < s.start || T >= s.end + (last ? END : 0)) return
      const local = T - s.start
      const q = i === 0 || transition === 'cut' ? 1 : ease(local / FADE)
      ctx.save()
      if (transition === 'slide' && q < 1) ctx.translate((1 - q) * w, 0)
      else if (transition === 'zoom' && q < 1) { ctx.globalAlpha = q; const z = 1 + 0.15 * (1 - q); ctx.translate(w / 2, h / 2); ctx.scale(z, z); ctx.translate(-w / 2, -h / 2) }
      else ctx.globalAlpha = q
      drawMedia(ctx, fmt, s.it, local, i)
      ctx.restore()
      const capA = Math.min(1, local / 0.5, Math.max(0, (s.end - T) / 0.4))
      drawCaption(ctx, fmt, s.it.caption, local, capA)
      if (T < s.end - 0.2) drawBadge(ctx, fmt, s.it.badge, local)
    })
    if (T < segs[0].end) drawHeadline(ctx, fmt, T, Math.min(1, Math.max(0, (segs[0].end - T) / 0.4)))
    if (T < endStart + FADE / 2) { drawLogo(ctx, fmt); drawWatermark(ctx, fmt) }
    if (T >= endStart) drawEnd(ctx, fmt, T - endStart, Math.min(1, (T - endStart) / FADE))
  }

  /** Shows one moment: clips jump to the right frame first. */
  function showAt(T: number) {
    setScrub(T)
    const s = timeline.segs.find((x) => T >= x.start && T < x.end && x.it.kind === 'video')
    if (s) {
      const v = s.it.el as HTMLVideoElement
      v.onseeked = () => { v.onseeked = null; draw(T) }
      v.currentTime = Math.min(v.duration - 0.05, T - s.start)
    } else draw(T)
  }

  // ------------------------------------------------------------------ playing and recording

  async function run(record: boolean, fmt: Format): Promise<Result | null> {
    if (!items.length) return null
    const a = ensureAudio()
    await a.ctx.resume()
    a.clip.gain.value = clipSound ? 1 : 0
    const videos = items.filter((i) => i.kind === 'video').map((i) => i.el as HTMLVideoElement)
    for (const v of videos) {
      if (!a.wired.has(v)) { a.ctx.createMediaElementSource(v).connect(a.clip); a.wired.add(v) }
      v.pause(); v.currentTime = 0
    }
    const { segs, total } = timeline
    let musicNode: AudioBufferSourceNode | null = null, musicGain: GainNode | null = null
    if (music) {
      musicNode = a.ctx.createBufferSource()
      musicNode.buffer = music.buffer
      musicNode.loop = true
      musicGain = a.ctx.createGain()
      const t0 = a.ctx.currentTime
      musicGain.gain.setValueAtTime(0, t0)
      musicGain.gain.linearRampToValueAtTime(musicVol, t0 + 0.6)
      musicGain.gain.setValueAtTime(musicVol, t0 + Math.max(0.7, total - 1.5))
      musicGain.gain.linearRampToValueAtTime(0, t0 + total)
      musicNode.connect(musicGain)
      musicGain.connect(a.dest)
      musicGain.connect(a.ctx.destination)
    }
    draw(0, fmt)
    let recorder: MediaRecorder | null = null
    const chunks: Blob[] = []
    const mime = pickMime()
    if (record) {
      const stream = canvas.current!.captureStream(FPS)
      a.dest.stream.getAudioTracks().forEach((t) => stream.addTrack(t))
      recorder = new MediaRecorder(stream, { mimeType: mime, videoBitsPerSecond: fmt === 'landscape' ? 10_000_000 : 8_000_000, audioBitsPerSecond: 160_000 })
      recorder.ondataavailable = (e) => { if (e.data.size) chunks.push(e.data) }
      recorder.start(500)
    }
    musicNode?.start()
    const start = performance.now()
    await new Promise<void>((resolve) => {
      const tick = () => {
        const T = (performance.now() - start) / 1000
        if (stopRef.current || T >= total) { resolve(); return }
        for (const s of segs) {
          if (s.it.kind !== 'video') continue
          const v = s.it.el as HTMLVideoElement
          const inside = T >= s.start && T < s.end
          if (inside && v.paused) { v.currentTime = Math.min(v.duration, T - s.start); v.play().catch(() => {}) }
          if (!inside && !v.paused) v.pause()
        }
        draw(T, fmt)
        setProgress(T / total)
        requestAnimationFrame(tick)
      }
      requestAnimationFrame(tick)
    })
    videos.forEach((v) => v.pause())
    try { musicNode?.stop() } catch { /* already stopped */ }
    musicGain?.disconnect()
    if (!recorder) return null
    await new Promise<void>((res) => { recorder!.onstop = () => res(); recorder!.stop() })
    if (stopRef.current) return null
    const blob = new Blob(chunks, { type: mime.split(';')[0] })
    return { url: URL.createObjectURL(blob), name: `Empire-${fmt}-${new Date().toISOString().slice(0, 10)}.${mime.includes('mp4') ? 'mp4' : 'webm'}`, size: blob.size, format: fmt }
  }

  async function play() {
    if (busy || !items.length) return
    setError(''); stopRef.current = false; setBusy('preview')
    try { await run(false, format) } finally { setBusy(''); setProgress(0); draw(scrub) }
  }

  async function make(formats: Format[]) {
    if (busy || !items.length) return
    if (!pickMime()) { setError('This browser cannot record video. Use Chrome or Edge on a computer, or Safari on an iPhone.'); return }
    setError(''); stopRef.current = false; setBusy('record'); setResults([])
    const out: Result[] = []
    try {
      for (const f of formats) {
        fmtRef.current = f
        const r = await run(true, f)
        if (!r) break
        out.push(r)
        setResults([...out])
      }
    } finally {
      fmtRef.current = format
      setBusy(''); setProgress(0); draw(scrub, format)
    }
  }

  // ------------------------------------------------------------------ Claude: commands and music

  function settingsNow() {
    return { format, headline, end_title: endTitle, end_line: endLine, logo, clip_sound: clipSound, style, transition, motion, watermark: mark }
  }

  /* eslint-disable @typescript-eslint/no-explicit-any */
  function applyPlan(plan: any) {
    const s = plan?.settings || {}
    if (s.format && SIZES[s.format as Format]) setFormat(s.format)
    if (typeof s.headline === 'string') setHeadline(s.headline)
    if (typeof s.end_title === 'string') setEndTitle(s.end_title)
    if (typeof s.end_line === 'string') setEndLine(s.end_line)
    if (typeof s.logo === 'boolean') setLogo(s.logo)
    if (typeof s.clip_sound === 'boolean') setClipSound(s.clip_sound)
    if (['bold', 'clean', 'luxury'].includes(s.style)) setStyle(s.style)
    if (['fade', 'slide', 'zoom', 'cut'].includes(s.transition)) setTransition(s.transition)
    if (typeof s.motion === 'boolean') setMotion(s.motion)
    if (s.watermark && typeof s.watermark === 'object') {
      const wm = s.watermark
      setMark((m) => ({
        mode: ['none', 'logo', 'text'].includes(wm.mode) ? wm.mode : m.mode,
        text: typeof wm.text === 'string' && wm.text.trim() ? wm.text.slice(0, 40) : m.text,
        position: ['top-left', 'top-right', 'bottom-left', 'bottom-right', 'center', 'tiled'].includes(wm.position) ? wm.position : m.position,
        opacity: Number.isFinite(wm.opacity) ? Math.max(0.05, Math.min(1, wm.opacity)) : m.opacity,
        size: Number.isFinite(wm.size) ? Math.max(0.05, Math.min(0.6, wm.size)) : m.size,
      }))
    }
    setItems((current) => {
      let next = [...current]
      const changes: any[] = Array.isArray(plan?.items) ? plan.items : []
      next = next.map((it, idx) => {
        const c = changes.find((x) => Number(x?.item) === idx + 1)
        if (!c) return it
        let patch: Partial<Item> = {}
        if (Number.isFinite(c.seconds)) patch.seconds = Math.max(1, Math.min(it.kind === 'video' ? it.length : 15, Number(c.seconds)))
        if (typeof c.caption === 'string') patch.caption = c.caption.slice(0, 120)
        if (typeof c.badge === 'string') patch.badge = c.badge.slice(0, 30)
        if (c.remove_text === false) patch = { ...patch, ...cleanItem(it, it.boxes, false) }
        if (c.remove_text === true && Array.isArray(c.text_boxes)) {
          const boxes: Box[] = c.text_boxes
            .filter((b: any) => [b?.x, b?.y, b?.w, b?.h].every(Number.isFinite))
            .map((b: any) => {
              const pad = 0.012 // a little extra round the letters
              const x = Math.max(0, b.x - pad), y = Math.max(0, b.y - pad)
              return { x, y, w: Math.min(1 - x, b.w + pad * 2), h: Math.min(1 - y, b.h + pad * 2) }
            })
            .filter((b: Box) => b.w > 0 && b.h > 0 && b.w * b.h < 0.6)
          patch = { ...patch, ...cleanItem(it, boxes, boxes.length > 0) }
        }
        if (c.drop === true) patch = { ...patch, seconds: -1 }
        return { ...it, ...patch }
      }).filter((it) => it.seconds !== -1)
      if (Array.isArray(plan?.order) && plan.order.length) {
        const byNum = new Map(current.map((it, i) => [i + 1, it.id]))
        const ids = plan.order.map((n: any) => byNum.get(Number(n))).filter((x: any) => x != null)
        const seen = new Set<number>()
        const ordered: Item[] = []
        for (const id of ids) { const it = next.find((x) => x.id === id); if (it && !seen.has(id)) { ordered.push(it); seen.add(id) } }
        for (const it of next) if (!seen.has(it.id)) ordered.push(it)
        next = ordered
      }
      return next
    })
    setResults([])
  }

  async function send(text: string) {
    const q = text.trim()
    if (!q || thinking) return
    if (!items.length) { setError('Add pictures or videos first, then tell me what you want.'); return }
    setError(''); setThinking(true); setCommand('')
    const history = chat.slice(-8)
    setChat((c) => [...c, { role: 'user', text: q }])
    try {
      const r = await api.post<{ message: string; plan: any; cost?: { usd: number; meter: Meter } }>('/assistant/video-plan', {
        command: q, settings: settingsNow(), history,
        items: items.map((it, i) => ({ item: i + 1, kind: it.kind, name: it.name, seconds: it.seconds, length: it.length, caption: it.caption, badge: it.badge, image: it.thumb })),
      })
      applyPlan(r.data.plan)
      setChat((c) => [...c, { role: 'assistant', text: r.data.message, cost: r.data.cost?.usd }])
      if (r.data.cost?.meter) setMeter(r.data.cost.meter)
    } catch (e) {
      setChat((c) => [...c, { role: 'assistant', text: errorMessage(e, 'Claude could not answer just now. Please try again.') }])
    } finally {
      setThinking(false)
    }
  }
  /* eslint-enable @typescript-eslint/no-explicit-any */

  async function musicIdeas() {
    if (ideasBusy) return
    setIdeasBusy(true); setIdeas(''); setIdeasCost(null)
    try {
      const r = await api.post<{ text: string; cost?: { usd: number; meter: Meter } }>('/assistant/video-music', {
        command: mood || headline || 'upbeat, confident, modern',
        items: items.map((it, i) => ({ item: i + 1, kind: it.kind, name: '', seconds: it.seconds, length: it.length, caption: it.caption, badge: '', image: '' })),
      })
      setIdeas(r.data.text)
      if (r.data.cost) { setIdeasCost(r.data.cost.usd); setMeter(r.data.cost.meter) }
    } catch (e) {
      setIdeas(errorMessage(e, 'Could not look up music just now. Please try again.'))
    } finally {
      setIdeasBusy(false)
    }
  }

  const total = timeline.total
  const mp4 = typeof window !== 'undefined' && pickMime().includes('mp4')
  const preview = format === 'landscape' ? 'w-full' : format === 'square' ? 'w-full max-w-md' : 'w-full max-w-[300px]'
  const editItem = items.find((i) => i.id === editing) || null
  const input = 'mt-1 w-full border border-gray-200 rounded px-2 py-1.5 text-sm'

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-2xl font-display font-bold text-empire-navy flex items-center gap-2"><Clapperboard className="text-empire-gold-dark" /> Social Video Maker</h1>
        <p className="text-sm text-gray-500 mt-1 max-w-3xl">
          Add pictures and clips, tell Claude what you want, or set it yourself. Preview it, then make the video and download it. Your files stay on this
          device; only small copies of the pictures go to Claude when you give a command. Use photos of customers or staff only if they agreed to be in
          your adverts, and remove lettering only from Empire&apos;s own pictures.
        </p>
      </div>

      <div className="grid xl:grid-cols-[1fr_400px] gap-6 items-start">
        <div className="space-y-5">
          {/* 1. media */}
          <section className="bg-white rounded-xl border border-gray-100 p-4 space-y-3">
            <h2 className="font-semibold text-empire-navy">1. Pictures and videos</h2>
            <label className="flex items-center justify-center gap-2 border-2 border-dashed border-gray-200 rounded-lg p-5 cursor-pointer text-sm text-gray-600 hover:border-empire-gold"
              onDragOver={(e) => e.preventDefault()} onDrop={(e) => { e.preventDefault(); addFiles(e.dataTransfer.files) }}>
              <ImagePlus size={18} /> Choose or drop pictures and videos (several at once)
              <input type="file" accept="image/*,video/*" multiple className="hidden" onChange={(e) => { addFiles(e.target.files); e.target.value = '' }} />
            </label>
            {items.length > 0 && (
              <ul className="space-y-2">
                {items.map((it, i) => (
                  <li key={it.id} className="flex gap-3 items-start border border-gray-100 rounded-lg p-2">
                    <button onClick={() => setEditing(it.id)} className="relative shrink-0" title="Remove lettering">
                      <img src={it.erase && it.clean ? it.clean.toDataURL('image/jpeg', 0.6) : it.thumb} alt="" className="w-16 h-16 object-cover rounded" />
                      {it.kind === 'video' && <span className="absolute bottom-0.5 left-0.5 bg-black/60 rounded p-0.5"><Film size={12} className="text-white" /></span>}
                      {it.erase && <span className="absolute top-0.5 right-0.5 bg-green-600 rounded p-0.5"><Eraser size={12} className="text-white" /></span>}
                    </button>
                    <div className="flex-1 min-w-0 space-y-1.5">
                      <div className="flex flex-wrap items-center gap-2 text-xs text-gray-500">
                        <span className="truncate max-w-[12rem]">{i + 1}. {it.name}</span>
                        <span className="ml-auto flex items-center gap-1 shrink-0">
                          Show for
                          <input type="number" min={1} max={it.kind === 'video' ? Math.floor(it.length) : 15} step={0.5} value={it.seconds}
                            onChange={(e) => update(it.id, { seconds: Math.max(1, Math.min(it.kind === 'video' ? it.length : 15, Number(e.target.value) || 1)) })}
                            className="w-16 border border-gray-200 rounded px-1.5 py-0.5 text-gray-800" /> s
                          {it.kind === 'video' && <span className="text-gray-400">of {it.length.toFixed(0)}</span>}
                        </span>
                      </div>
                      <div className="flex gap-2">
                        <input value={it.caption} onChange={(e) => update(it.id, { caption: e.target.value })} maxLength={120}
                          placeholder="Caption (optional)" className="flex-1 min-w-0 border border-gray-200 rounded px-2 py-1 text-sm" />
                        <input value={it.badge} onChange={(e) => update(it.id, { badge: e.target.value })} maxLength={30}
                          placeholder="Badge e.g. ₦2.45m" className="w-32 border border-gray-200 rounded px-2 py-1 text-sm" />
                      </div>
                      <button onClick={() => setEditing(it.id)} className="text-xs text-empire-navy flex items-center gap-1"><Eraser size={13} /> {it.erase ? `Lettering removed (${it.boxes.length} area${it.boxes.length === 1 ? '' : 's'}): edit` : 'Remove lettering'}</button>
                    </div>
                    <div className="flex flex-col gap-1">
                      <button onClick={() => move(it.id, -1)} disabled={i === 0} aria-label="Move up" className="p-1 text-gray-500 disabled:opacity-30"><ArrowUp size={16} /></button>
                      <button onClick={() => move(it.id, 1)} disabled={i === items.length - 1} aria-label="Move down" className="p-1 text-gray-500 disabled:opacity-30"><ArrowDown size={16} /></button>
                      <button onClick={() => remove(it.id)} aria-label="Remove" className="p-1 text-red-500"><Trash2 size={16} /></button>
                    </div>
                  </li>
                ))}
              </ul>
            )}
          </section>

          {/* 2. command */}
          <section className="bg-gradient-to-br from-empire-navy to-empire-navy-dark rounded-xl p-4 space-y-3 text-white">
            <h2 className="font-semibold flex items-center gap-2"><Sparkles size={18} className="text-empire-gold" /> 2. Tell Claude what you want</h2>
            {chat.length > 0 && (
              <div className="space-y-2 max-h-64 overflow-y-auto pr-1">
                {chat.map((m, i) => (
                  <div key={i} className={`text-sm rounded-lg px-3 py-2 ${m.role === 'user' ? 'bg-white/10 ml-8' : 'bg-white text-empire-navy mr-8'}`}>
                    {m.text}
                    {m.cost != null && meter && <div className="mt-1 text-[11px] text-gray-500">This command cost {naira(m.cost, meter.ngnPerUsd)} ({dollars(m.cost)})</div>}
                  </div>
                ))}
                {thinking && <div className="text-sm rounded-lg px-3 py-2 bg-white/70 text-empire-navy mr-8 animate-pulse">Looking at your pictures…</div>}
              </div>
            )}
            <div className="flex gap-2">
              <textarea value={command} onChange={(e) => setCommand(e.target.value)} rows={2} maxLength={2000}
                onKeyDown={(e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); send(command) } }}
                placeholder="e.g. Make a 20-second WhatsApp Status for our 5kVA package at ₦2,450,000. Remove the writing on photo 2."
                className="flex-1 rounded-lg px-3 py-2 text-sm text-gray-800" />
              <button onClick={() => send(command)} disabled={thinking || !command.trim()} className="self-end flex items-center gap-1.5 rounded-lg bg-empire-gold text-empire-navy font-semibold px-4 py-2 text-sm disabled:opacity-50"><Send size={16} /> Do it</button>
            </div>
            <div className="flex flex-wrap gap-1.5">
              {EXAMPLES.map((x) => <button key={x} onClick={() => send(x)} disabled={thinking} className="text-xs rounded-full border border-white/30 px-2.5 py-1 hover:bg-white/10 disabled:opacity-50">{x}</button>)}
            </div>
            {meter && <MeterBar meter={meter} onChange={setMeter} dark />}
            <p className="text-[11px] text-white/60">Contact details go in the Contact box, not in commands. Making, previewing, watermarks and lettering you mark yourself are free.</p>
          </section>

          {/* 3. look */}
          <section className="bg-white rounded-xl border border-gray-100 p-4 space-y-4">
            <h2 className="font-semibold text-empire-navy">3. Size and look</h2>
            <div className="grid sm:grid-cols-3 gap-2">
              {(Object.keys(SIZES) as Format[]).map((f) => (
                <button key={f} onClick={() => { setFormat(f); setResults([]) }}
                  className={`text-left rounded-lg border p-3 ${format === f ? 'border-empire-gold bg-empire-gold/10' : 'border-gray-200'}`}>
                  <div className="font-medium text-sm text-empire-navy">{SIZES[f].label}</div>
                  <div className="text-xs text-gray-500">{SIZES[f].hint}</div>
                </button>
              ))}
            </div>
            <div className="grid sm:grid-cols-3 gap-3 text-sm">
              <label>Style
                <select value={style} onChange={(e) => setStyle(e.target.value as Style)} className={input}>
                  <option value="bold">Bold</option><option value="clean">Clean</option><option value="luxury">Luxury (gold)</option>
                </select>
              </label>
              <label>Transition
                <select value={transition} onChange={(e) => setTransition(e.target.value as Transition)} className={input}>
                  <option value="fade">Fade</option><option value="slide">Slide</option><option value="zoom">Zoom</option><option value="cut">Straight cut</option>
                </select>
              </label>
              <label className="flex items-center gap-2 mt-6"><input type="checkbox" checked={motion} onChange={(e) => setMotion(e.target.checked)} /> Slow zoom on photos</label>
            </div>
          </section>

          {/* 4. words */}
          <section className="bg-white rounded-xl border border-gray-100 p-4 space-y-3 text-sm">
            <h2 className="font-semibold text-empire-navy">4. Words</h2>
            <label className="block">Headline on the first picture
              <input value={headline} onChange={(e) => setHeadline(e.target.value)} maxLength={80} placeholder="e.g. Power your home 24/7" className={input} />
            </label>
            <div className="grid sm:grid-cols-2 gap-3">
              <label className="block">End card title<input value={endTitle} onChange={(e) => setEndTitle(e.target.value)} maxLength={60} className={input} /></label>
              <label className="block">End card line<input value={endLine} onChange={(e) => setEndLine(e.target.value)} maxLength={90} className={input} /></label>
            </div>
            <label className="block">Contact on the end card (phone, WhatsApp, website)<input value={contact} onChange={(e) => setContact(e.target.value)} maxLength={90} className={input} /></label>
            <label className="flex items-center gap-2"><input type="checkbox" checked={logo} onChange={(e) => setLogo(e.target.checked)} /> Empire logo in the corner</label>
          </section>

          {/* 5. watermark */}
          <section className="bg-white rounded-xl border border-gray-100 p-4 space-y-3 text-sm">
            <h2 className="font-semibold text-empire-navy flex items-center gap-2"><Stamp size={17} /> 5. Watermark</h2>
            <div className="grid sm:grid-cols-3 gap-3">
              <label>Watermark
                <select value={mark.mode} onChange={(e) => setMark({ ...mark, mode: e.target.value as Mark['mode'] })} className={input}>
                  <option value="none">None</option><option value="logo">Empire logo</option><option value="text">Text</option>
                </select>
              </label>
              <label>Where
                <select value={mark.position} onChange={(e) => setMark({ ...mark, position: e.target.value as Mark['position'] })} className={input} disabled={mark.mode === 'none'}>
                  <option value="bottom-right">Bottom right</option><option value="bottom-left">Bottom left</option><option value="top-right">Top right</option>
                  <option value="top-left">Top left</option><option value="center">Centre</option><option value="tiled">Repeated across</option>
                </select>
              </label>
              {mark.mode === 'text' && <label>Text<input value={mark.text} onChange={(e) => setMark({ ...mark, text: e.target.value })} maxLength={40} className={input} /></label>}
            </div>
            {mark.mode !== 'none' && (
              <div className="grid sm:grid-cols-2 gap-3">
                <label>See-through: {Math.round(mark.opacity * 100)}% visible
                  <input type="range" min={0.05} max={1} step={0.05} value={mark.opacity} onChange={(e) => setMark({ ...mark, opacity: Number(e.target.value) })} className="w-full" />
                </label>
                <label>Size: {Math.round(mark.size * 100)}% of the width
                  <input type="range" min={0.05} max={0.6} step={0.01} value={mark.size} onChange={(e) => setMark({ ...mark, size: Number(e.target.value) })} className="w-full" />
                </label>
              </div>
            )}
          </section>

          {/* 6. sound */}
          <section className="bg-white rounded-xl border border-gray-100 p-4 space-y-3 text-sm">
            <h2 className="font-semibold text-empire-navy flex items-center gap-2"><Music size={17} /> 6. Sound</h2>
            <label className="flex items-center gap-2"><input type="checkbox" checked={clipSound} onChange={(e) => setClipSound(e.target.checked)} /> Keep the sound of the video clips</label>
            <div className="flex flex-wrap items-center gap-3">
              <label className="flex items-center gap-2 cursor-pointer border border-gray-200 rounded px-3 py-1.5">
                <Music size={16} /> {music ? `Music: ${music.name}` : 'Add music (optional)'}
                <input type="file" accept="audio/*" className="hidden" onChange={(e) => { addMusic(e.target.files?.[0]); e.target.value = '' }} />
              </label>
              {music && <>
                <span className="flex items-center gap-2">Volume <input type="range" min={0} max={1} step={0.05} value={musicVol} onChange={(e) => setMusicVol(Number(e.target.value))} /></span>
                <button onClick={() => setMusic(null)} className="text-red-600 text-xs">Remove music</button>
              </>}
            </div>
            <div className="rounded-lg bg-gray-50 p-3 space-y-2">
              <div className="flex flex-wrap gap-2 items-center">
                <input value={mood} onChange={(e) => setMood(e.target.value)} maxLength={300} placeholder="Mood, e.g. upbeat Afrobeats, proud, family"
                  className="flex-1 min-w-[12rem] border border-gray-200 rounded px-2 py-1.5" />
                <button onClick={musicIdeas} disabled={ideasBusy} className="flex items-center gap-1.5 rounded-lg border border-empire-navy text-empire-navy px-3 py-1.5 disabled:opacity-50">
                  <Wand2 size={15} /> {ideasBusy ? 'Searching what is trending…' : 'Music ideas (trending in Nigeria)'}
                </button>
              </div>
              {ideas && <pre className="whitespace-pre-wrap font-sans text-sm text-gray-700">{ideas}</pre>}
              {ideasCost != null && meter && <p className="text-[11px] text-gray-500">This search cost {naira(ideasCost, meter.ngnPerUsd)} ({dollars(ideasCost)})</p>}
              <p className="text-xs text-gray-500">Popular songs are copyrighted: add them when you post, from TikTok&apos;s, Instagram&apos;s or Facebook&apos;s own music library. Put only music you have the right to use into the video file.</p>
            </div>
          </section>
        </div>

        {/* preview */}
        <aside className="xl:sticky xl:top-4 space-y-3">
          <div className={`${preview} mx-auto rounded-xl overflow-hidden shadow-lg bg-empire-navy-dark`}>
            <canvas ref={canvas} width={SIZES[format].w} height={SIZES[format].h} className="w-full h-auto block" />
          </div>
          {items.length > 0 && !busy && (
            <div className="flex items-center gap-2 text-xs text-gray-500">
              <span className="w-10 text-right">{scrub.toFixed(1)}s</span>
              <input type="range" min={0} max={Math.max(0, total - 0.01)} step={0.05} value={Math.min(scrub, total)} onChange={(e) => showAt(Number(e.target.value))} className="flex-1" aria-label="Jump to a moment" />
              <span className="w-10">{total.toFixed(1)}s</span>
            </div>
          )}
          {busy && (
            <div className="space-y-1">
              <div className="h-2 rounded bg-gray-100 overflow-hidden"><div className="h-full bg-empire-gold" style={{ width: `${Math.round(progress * 100)}%` }} /></div>
              <p className="text-xs text-gray-500 text-center">{busy === 'record' ? `Making the ${SIZES[fmtRef.current].label} video in real time: keep this tab open and on screen.` : 'Playing the preview'}</p>
            </div>
          )}
          <div className="flex flex-wrap gap-2 justify-center">
            {busy ? (
              <button onClick={() => { stopRef.current = true }} className="flex items-center gap-1.5 rounded-lg border border-gray-300 px-4 py-2 text-sm"><Square size={16} /> Stop</button>
            ) : (
              <>
                <button onClick={play} disabled={!items.length} className="flex items-center gap-1.5 rounded-lg border border-empire-navy text-empire-navy px-4 py-2 text-sm disabled:opacity-40"><Play size={16} /> Preview</button>
                <button onClick={() => make([format])} disabled={!items.length} className="flex items-center gap-1.5 rounded-lg bg-empire-gold text-empire-navy font-semibold px-4 py-2 text-sm disabled:opacity-40"><Clapperboard size={16} /> Make video</button>
                <button onClick={() => make(['portrait', 'square', 'landscape'])} disabled={!items.length} className="flex items-center gap-1.5 rounded-lg bg-empire-navy text-white px-4 py-2 text-sm disabled:opacity-40" title="Portrait, square and landscape, one after another">All 3 sizes</button>
              </>
            )}
          </div>
          {results.map((r) => (
            <div key={r.url} className="rounded-lg border border-green-200 bg-green-50 p-3 space-y-2 text-center">
              <div className="text-xs font-medium text-green-800">{SIZES[r.format].label} · ready</div>
              <video src={r.url} controls playsInline className="w-full max-h-72 rounded bg-black" />
              <a href={r.url} download={r.name} className="inline-flex items-center gap-1.5 rounded-lg bg-empire-navy text-white px-4 py-2 text-sm"><Download size={16} /> Download {r.name.split('.').pop()?.toUpperCase()} ({(r.size / 1048576).toFixed(1)} MB)</a>
              <SendToMarketers url={r.url} name={r.name} />
            </div>
          ))}
          {!mp4 && <p className="text-xs text-amber-700 text-center">This browser saves WebM. For MP4 (best for WhatsApp and Instagram) use Chrome or Edge on a computer, or Safari on an iPhone.</p>}
          {error && <p className="text-sm text-red-600 text-center">{error}</p>}
        </aside>
      </div>

      {editItem && <LetteringEditor item={editItem} onClose={() => setEditing(null)}
        onApply={(boxes, erase) => { update(editItem.id, cleanItem(editItem, boxes, erase)); setEditing(null) }} />}
    </div>
  )
}

/** Draw boxes over lettering (or adjust Claude's), see before and after, then paint it out. */
function LetteringEditor({ item, onClose, onApply }: { item: Item; onClose: () => void; onApply: (boxes: Box[], erase: boolean) => void }) {
  const [boxes, setBoxes] = useState<Box[]>(item.boxes)
  const [after, setAfter] = useState(false)
  const [drag, setDrag] = useState<{ x: number; y: number; x2: number; y2: number } | null>(null)
  const [frame, setFrame] = useState<string>(item.thumb)
  const view = useRef<HTMLDivElement>(null)
  const [afterUrl, setAfterUrl] = useState('')

  useEffect(() => {
    if (item.kind === 'video') {
      const v = item.el as HTMLVideoElement
      setFrame(thumbOf(v, v.videoWidth, v.videoHeight))
    }
  }, [item])

  useEffect(() => {
    if (!after) return
    const img = new Image()
    img.onload = () => setAfterUrl(inpaint(img, img.naturalWidth, img.naturalHeight, boxes, 1600).toDataURL('image/jpeg', 0.9))
    if (item.kind === 'image') {
      const el = item.el as HTMLImageElement
      setAfterUrl(inpaint(el, el.naturalWidth, el.naturalHeight, boxes, 1600).toDataURL('image/jpeg', 0.9))
    } else img.src = frame
  }, [after, boxes, frame, item])

  const pos = (e: React.PointerEvent) => {
    const r = view.current!.getBoundingClientRect()
    return { x: Math.max(0, Math.min(1, (e.clientX - r.left) / r.width)), y: Math.max(0, Math.min(1, (e.clientY - r.top) / r.height)) }
  }
  const src = item.kind === 'image' ? item.url : frame

  return (
    <div className="fixed inset-0 z-[90] bg-black/70 flex items-center justify-center p-3" onClick={onClose}>
      <div className="bg-white rounded-xl max-w-3xl w-full max-h-[95vh] overflow-y-auto p-4 space-y-3" onClick={(e) => e.stopPropagation()}>
        <div className="flex items-center">
          <h3 className="font-semibold text-empire-navy flex items-center gap-2"><Eraser size={18} /> Remove lettering: {item.name}</h3>
          <button onClick={onClose} className="ml-auto p-1" aria-label="Close"><X size={20} /></button>
        </div>
        <p className="text-sm text-gray-600">
          Drag a box over each piece of writing (a little bigger than the letters). Tap a box to delete it. Hold <b>Before / after</b> to compare.
          {item.kind === 'video' && ' On a clip this works for writing that stays in the same place.'} Or ask Claude: &quot;remove the writing on picture {''}…&quot;.
        </p>
        <div ref={view} className="relative select-none touch-none mx-auto w-fit max-w-full"
          onPointerDown={(e) => { if (after) return; const p = pos(e); setDrag({ x: p.x, y: p.y, x2: p.x, y2: p.y }); (e.target as HTMLElement).setPointerCapture?.(e.pointerId) }}
          onPointerMove={(e) => { if (drag) { const p = pos(e); setDrag({ ...drag, x2: p.x, y2: p.y }) } }}
          onPointerUp={() => {
            if (!drag) return
            const b = { x: Math.min(drag.x, drag.x2), y: Math.min(drag.y, drag.y2), w: Math.abs(drag.x2 - drag.x), h: Math.abs(drag.y2 - drag.y) }
            if (b.w > 0.01 && b.h > 0.01) setBoxes((x) => [...x, b])
            setDrag(null)
          }}>
          <img src={after && afterUrl ? afterUrl : src} alt="" className="max-h-[60vh] max-w-full block rounded" draggable={false} />
          {!after && boxes.map((b, i) => (
            <button key={i} onPointerDown={(e) => e.stopPropagation()} onClick={() => setBoxes((x) => x.filter((_, j) => j !== i))}
              className="absolute border-2 border-red-500 bg-red-500/20 hover:bg-red-500/40" title="Delete this box"
              style={{ left: `${b.x * 100}%`, top: `${b.y * 100}%`, width: `${b.w * 100}%`, height: `${b.h * 100}%` }} />
          ))}
          {drag && <div className="absolute border-2 border-empire-gold bg-empire-gold/20 pointer-events-none"
            style={{ left: `${Math.min(drag.x, drag.x2) * 100}%`, top: `${Math.min(drag.y, drag.y2) * 100}%`, width: `${Math.abs(drag.x2 - drag.x) * 100}%`, height: `${Math.abs(drag.y2 - drag.y) * 100}%` }} />}
        </div>
        <div className="flex flex-wrap gap-2 items-center">
          <button onPointerDown={() => setAfter(true)} onPointerUp={() => setAfter(false)} onPointerLeave={() => setAfter(false)} disabled={!boxes.length}
            className="rounded-lg border border-empire-navy text-empire-navy px-3 py-1.5 text-sm disabled:opacity-40">Before / after (hold)</button>
          <button onClick={() => setBoxes([])} disabled={!boxes.length} className="rounded-lg border border-gray-300 px-3 py-1.5 text-sm disabled:opacity-40">Clear boxes</button>
          <span className="text-xs text-gray-500">{boxes.length} area{boxes.length === 1 ? '' : 's'}</span>
          <div className="ml-auto flex gap-2">
            {item.erase && <button onClick={() => onApply([], false)} className="rounded-lg border border-red-300 text-red-600 px-3 py-1.5 text-sm">Put lettering back</button>}
            <button onClick={() => onApply(boxes, boxes.length > 0)} className="rounded-lg bg-empire-gold text-empire-navy font-semibold px-4 py-1.5 text-sm">Paint it out</button>
          </div>
        </div>
      </div>
    </div>
  )
}


/** Puts a finished video in Marketing materials, so marketers and the Sales team can download and share it. */
function SendToMarketers({ url, name }: { url: string; name: string }) {
  const [open, setOpen] = useState(false)
  const [title, setTitle] = useState('')
  const [caption, setCaption] = useState('')
  const [audience, setAudience] = useState<Audience>('SOLAR')
  const [progress, setProgress] = useState<number | null>(null)
  const [done, setDone] = useState('')

  async function send() {
    if (!title.trim()) { setDone('Give it a title'); return }
    setProgress(0); setDone('')
    try {
      const blob = await (await fetch(url)).blob()
      const r = await sendMaterial(blob, name, { title, caption, audience, notify: true }, setProgress)
      setDone(`Sent. ${r.notified} people told. See it under Staff → Marketing materials.`)
      setOpen(false)
    } catch (e) {
      setDone(errorMessage(e, 'Could not send it. Check your connection and try again.'))
    } finally { setProgress(null) }
  }

  if (!open) return (
    <div className="space-y-1">
      <button onClick={() => setOpen(true)} className="inline-flex items-center gap-1.5 rounded-lg bg-empire-gold text-empire-navy font-semibold px-4 py-2 text-sm">Send to marketers</button>
      {done && <p className="text-xs text-green-800">{done}</p>}
    </div>
  )
  return (
    <div className="text-left space-y-2 rounded border border-gray-200 bg-white p-2 text-sm">
      <input value={title} onChange={(e) => setTitle(e.target.value)} maxLength={150} placeholder="Title, e.g. Christmas solar offer" className="w-full rounded border px-2 py-1.5" />
      <textarea value={caption} onChange={(e) => setCaption(e.target.value)} maxLength={2000} rows={3} placeholder="Suggested caption for their post" className="w-full rounded border px-2 py-1.5" />
      <select value={audience} onChange={(e) => setAudience(e.target.value as Audience)} className="rounded border px-2 py-1.5">
        {(Object.keys(AUDIENCE_LABEL) as Audience[]).map((a) => <option key={a} value={a}>{AUDIENCE_LABEL[a]}</option>)}
      </select>
      <div className="flex gap-2">
        <button onClick={send} disabled={progress !== null} className="rounded bg-empire-navy text-white px-3 py-1.5 disabled:opacity-50">{progress === null ? 'Send' : `Sending… ${Math.round(progress * 100)}%`}</button>
        <button onClick={() => setOpen(false)} disabled={progress !== null} className="rounded border px-3 py-1.5">Cancel</button>
      </div>
      {done && <p className="text-xs text-red-600">{done}</p>}
      <p className="text-xs text-gray-500">Marketers and the Sales team are told, and can download it, share it and copy the caption.</p>
    </div>
  )
}
