'use client'
import { useEffect, useRef, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Eraser, PenLine, Save, Trash2 } from 'lucide-react'
import toast from 'react-hot-toast'
import api from '@/lib/api'
import { errorMessage } from '@/lib/ops'

export type MySignatureData = { name: string; image?: string; savedAt?: string }
export const getMySignature = () => api.get<MySignatureData>('/account/signature').then((r) => r.data)

/** A box to sign in with a finger, stylus or mouse. Gives the signature as a PNG data URL, cropped to the ink. */
export function SignaturePad({ onDone, onCancel }: { onDone: (png: string) => void; onCancel?: () => void }) {
  const ref = useRef<HTMLCanvasElement>(null)
  const drawing = useRef(false)
  const [inked, setInked] = useState(false)

  useEffect(() => {
    const c = ref.current
    if (!c) return
    const r = c.getBoundingClientRect()
    const dpr = window.devicePixelRatio || 1
    c.width = r.width * dpr
    c.height = r.height * dpr
    const g = c.getContext('2d')!
    g.scale(dpr, dpr)
    g.lineWidth = 2.4
    g.lineCap = 'round'
    g.lineJoin = 'round'
    g.strokeStyle = '#0b1f4b'
  }, [])

  const at = (e: React.PointerEvent) => {
    const r = ref.current!.getBoundingClientRect()
    return [e.clientX - r.left, e.clientY - r.top] as const
  }
  function down(e: React.PointerEvent) {
    e.preventDefault()
    ref.current!.setPointerCapture(e.pointerId)
    drawing.current = true
    const g = ref.current!.getContext('2d')!
    const [x, y] = at(e)
    g.beginPath()
    g.moveTo(x, y)
    g.lineTo(x + 0.1, y + 0.1)
    g.stroke()
  }
  function move(e: React.PointerEvent) {
    if (!drawing.current) return
    e.preventDefault()
    const g = ref.current!.getContext('2d')!
    const [x, y] = at(e)
    g.lineTo(x, y)
    g.stroke()
    setInked(true)
  }
  const up = () => { drawing.current = false }

  function clear() {
    const c = ref.current!
    c.getContext('2d')!.clearRect(0, 0, c.width, c.height)
    setInked(false)
  }

  function done() {
    const c = ref.current!
    const g = c.getContext('2d')!
    const { data, width, height } = g.getImageData(0, 0, c.width, c.height)
    let x0 = width, y0 = height, x1 = -1, y1 = -1
    for (let y = 0; y < height; y++) for (let x = 0; x < width; x++) if (data[(y * width + x) * 4 + 3] > 0) {
      if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
    }
    if (x1 < 0) return toast.error('Sign in the box first')
    const pad = 6
    x0 = Math.max(0, x0 - pad); y0 = Math.max(0, y0 - pad); x1 = Math.min(width - 1, x1 + pad); y1 = Math.min(height - 1, y1 + pad)
    const out = document.createElement('canvas')
    out.width = x1 - x0 + 1
    out.height = y1 - y0 + 1
    out.getContext('2d')!.drawImage(c, x0, y0, out.width, out.height, 0, 0, out.width, out.height)
    onDone(out.toDataURL('image/png'))
  }

  return (
    <div className="space-y-2">
      <canvas ref={ref} onPointerDown={down} onPointerMove={move} onPointerUp={up} onPointerCancel={up} onPointerLeave={up}
        className="w-full h-40 rounded-lg border-2 border-dashed border-gray-300 bg-white touch-none cursor-crosshair" aria-label="Sign here" />
      <p className="text-[11px] text-gray-500">Sign in the box with your finger (or a mouse), as you sign on paper.</p>
      <div className="flex flex-wrap gap-2">
        <button type="button" onClick={done} disabled={!inked} className="btn-gold text-sm disabled:opacity-50"><Save size={14} /> Use this signature</button>
        <button type="button" onClick={clear} className="flex items-center gap-1 text-sm border rounded-md px-3 py-1.5"><Eraser size={14} /> Clear</button>
        {onCancel && <button type="button" onClick={onCancel} className="text-sm text-gray-600 underline">Cancel</button>}
      </div>
    </div>
  )
}

/** Your saved signature: drawn once, then added to the documents you sign. */
export default function MySignature() {
  const qc = useQueryClient()
  const { data, isLoading } = useQuery({ queryKey: ['my-signature'], queryFn: getMySignature })
  const [editing, setEditing] = useState(false)

  async function save(png: string) {
    try {
      await api.put('/account/signature', { image: png })
      await qc.invalidateQueries({ queryKey: ['my-signature'] })
      setEditing(false)
      toast.success('Signature saved')
    } catch (e) { toast.error(errorMessage(e, 'Could not save')) }
  }
  async function remove() {
    if (!window.confirm('Remove your signature? Documents will show your name only until you sign again.')) return
    try {
      await api.delete('/account/signature')
      await qc.invalidateQueries({ queryKey: ['my-signature'] })
    } catch (e) { toast.error(errorMessage(e, 'Could not remove')) }
  }

  return (
    <section className="bg-white rounded-lg border border-gray-100 p-4 space-y-3">
      <div>
        <h2 className="font-semibold text-empire-navy flex items-center gap-1.5"><PenLine size={16} /> Your signature</h2>
        <p className="text-xs text-gray-500">Sign once. It is added, with your full name and the date, to the documents you sign
          (for example a receipt for a payment you confirmed). Without it, documents show your full name only.</p>
      </div>
      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {!isLoading && !editing && data?.image && (
        <div className="space-y-2">
          <img src={data.image} alt="Your signature" className="h-16 max-w-full object-contain border-b border-gray-300" />
          <p className="text-xs text-gray-600">{data.name}</p>
          <div className="flex gap-3">
            <button onClick={() => setEditing(true)} className="text-sm text-empire-navy underline">Sign again</button>
            <button onClick={remove} className="flex items-center gap-1 text-sm text-red-600"><Trash2 size={14} /> Remove</button>
          </div>
        </div>
      )}
      {!isLoading && (editing || !data?.image) && <SignaturePad onDone={save} onCancel={data?.image ? () => setEditing(false) : undefined} />}
    </section>
  )
}
