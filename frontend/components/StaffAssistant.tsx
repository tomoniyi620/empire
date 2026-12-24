'use client'
import { useEffect, useRef, useState } from 'react'
import { useRouter } from 'next/navigation'
import { useQuery } from '@tanstack/react-query'
import { FilePlus2, Send, Sparkles, Trash2, X, Camera } from 'lucide-react'
import api from '@/lib/api'
import { errorMessage } from '@/lib/ops'
import { ClaudeMeterCard } from '@/components/ClaudeMeter'
import { MyAiUse } from '@/components/LabelPhoto'

/*
 * "Ask Empire": the staff assistant (Claude). Staff ask how to do something in the app, or ask for a record to be
 * drafted. A draft opens in the normal form, filled in, for them to check and save; the assistant saves nothing.
 * The conversation stays on this device for this browser session only.
 */

type Draft = { sheet: string; title: string; app: string; fields: Record<string, any>; summary: string }
type Msg = { role: 'user' | 'assistant'; text: string; draft?: Draft | null }

export type AssistantStatus = { available: boolean; configured: boolean; enabled: boolean; admin: boolean }

const KEY = 'empire_assistant_chat'
const STARTERS = ['How do I turn a lead into a sale?', 'Draft a leave request for me', 'What does "Stop work" mean on an inspection?']

/** Admin switch (Site Settings): turn Ask Empire on or off for staff. Admins and super admins always have it. */
export function AssistantSwitch() {
  const { data: status, refetch } = useQuery({
    queryKey: ['assistant-status'],
    queryFn: () => api.get<AssistantStatus>('/assistant/status').then((r) => r.data),
  })
  const [busy, setBusy] = useState(false)
  if (!status?.admin) return null
  async function flip() {
    setBusy(true)
    try {
      await api.put('/assistant/enabled', { enabled: !status!.enabled })
      await refetch()
    } catch (e) {
      alert(errorMessage(e, 'Could not change it'))
    } finally {
      setBusy(false)
    }
  }
  return (
    <section className="bg-white rounded-xl border border-gray-100 shadow-sm p-4 space-y-3">
     <div className="flex items-center gap-4">
      <Sparkles className="text-empire-gold shrink-0" />
      <div className="flex-1">
        <div className="font-semibold text-empire-navy">Ask Empire for staff (Claude assistant)</div>
        <p className="text-xs text-gray-500">
          {status.enabled ? 'On for staff: everyone sees the Ask Empire button in their app.' : 'Off for staff: their button is hidden. Admins and super admins can still use it.'}
          {!status.configured && ' The Claude API key is not on the server yet, so it stays hidden until the key is added.'}
        </p>
      </div>
      <button onClick={flip} disabled={busy} role="switch" aria-checked={status.enabled} aria-label="Turn Ask Empire on or off for staff"
        className={`relative inline-flex h-7 w-12 shrink-0 items-center rounded-full transition-colors disabled:opacity-50 ${status.enabled ? 'bg-green-600' : 'bg-gray-300'}`}>
        <span className={`inline-block h-5 w-5 rounded-full bg-white shadow transition-transform ${status.enabled ? 'translate-x-6' : 'translate-x-1'}`} />
      </button>
      <span className={`text-sm font-semibold w-8 ${status.enabled ? 'text-green-700' : 'text-gray-500'}`}>{status.enabled ? 'On' : 'Off'}</span>
     </div>
      <ClaudeMeterCard />
    </section>
  )
}

/** Shows **bold** as bold and leaves the rest as plain text (the reply is never treated as HTML). */
function Rich({ text }: { text: string }) {
  const parts = text.replace(/^#{1,6}\s+/gm, '').split(/\*\*(.+?)\*\*/g)
  return <>{parts.map((p, i) => (i % 2 ? <strong key={i}>{p}</strong> : <span key={i}>{p}</span>))}</>
}

export default function StaffAssistant() {
  const router = useRouter()
  const { data: status } = useQuery({
    queryKey: ['assistant-status'],
    queryFn: () => api.get<AssistantStatus>('/assistant/status').then((r) => r.data),
    staleTime: 5 * 60 * 1000,
  })
  const [open, setOpen] = useState(false)
  const [msgs, setMsgs] = useState<Msg[]>([])
  const [text, setText] = useState('')
  const [busy, setBusy] = useState(false)
  const end = useRef<HTMLDivElement>(null)
  // the round button sits on the left edge, out of the way of the app's own buttons; drag it up, down or to the other
  // side and it stays there (it snaps to the nearest edge)
  const [spot, setSpot] = useState<{ side: 'left' | 'right'; y: number } | null>(null)
  const drag = useRef<{ dx: number; dy: number; x: number; y: number; moved: boolean } | null>(null)
  const [live, setLive] = useState<{ x: number; y: number } | null>(null)
  useEffect(() => {
    let saved: { side: 'left' | 'right'; y: number } | null = null
    try { saved = JSON.parse(localStorage.getItem(KEY + ':spot') || 'null') } catch { /* none */ }
    const clampY = (y: number) => Math.min(Math.max(y, 60), window.innerHeight - 110)
    setSpot(saved ? { side: saved.side, y: saved.side === 'right' ? Math.min(clampY(saved.y), window.innerHeight - 200) : clampY(saved.y) } : { side: 'left', y: clampY(window.innerHeight * 0.62) })
  }, [])

  useEffect(() => {
    try { setMsgs(JSON.parse(sessionStorage.getItem(KEY) || '[]')) } catch { /* nothing saved */ }
  }, [])
  useEffect(() => {
    try { sessionStorage.setItem(KEY, JSON.stringify(msgs.slice(-30))) } catch { /* storage full */ }
    end.current?.scrollIntoView({ behavior: 'smooth' })
  }, [msgs, open])

  if (!status?.available || !status.configured || (!status.enabled && !status.admin)) return null

  async function send(q: string) {
    const question = q.trim()
    if (!question || busy) return
    const next: Msg[] = [...msgs, { role: 'user', text: question }]
    setMsgs(next)
    setText('')
    setBusy(true)
    try {
      const history = next.map((m) => ({
        role: m.role,
        text: m.draft ? `${m.text}\n(Drafted for the ${m.draft.title} tab: ${JSON.stringify(m.draft.fields)})` : m.text,
      }))
      const r = await api.post<{ text: string; draft: Draft | null }>('/assistant/chat', { messages: history })
      setMsgs([...next, { role: 'assistant', text: r.data.text, draft: r.data.draft }])
    } catch (e) {
      setMsgs([...next, { role: 'assistant', text: errorMessage(e, 'The assistant could not answer just now. Please try again.') }])
    } finally {
      setBusy(false)
    }
  }

  function openDraft(d: Draft) {
    setOpen(false)
    router.push(`${d.app}?s=${encodeURIComponent(d.sheet)}&new=1&pf=${encodeURIComponent(JSON.stringify(d.fields))}`)
  }

  return (
    <>
      {!open && (
        <button aria-label="Ask Empire" title="Ask Empire (drag to move)"
          onPointerDown={(e) => {
            const r = e.currentTarget.getBoundingClientRect()
            drag.current = { dx: e.clientX - r.left, dy: e.clientY - r.top, x: e.clientX, y: e.clientY, moved: false }
            e.currentTarget.setPointerCapture(e.pointerId)
          }}
          onPointerMove={(e) => {
            const d = drag.current
            if (!d) return
            if (!d.moved && Math.hypot(e.clientX - d.x, e.clientY - d.y) < 6) return
            d.moved = true
            setLive({ x: e.clientX - d.dx, y: e.clientY - d.dy })
          }}
          onPointerUp={(e) => {
            const d = drag.current
            drag.current = null
            if (!d?.moved) { setLive(null); setOpen(true); return }
            const side = (e.clientX < window.innerWidth / 2 ? 'left' : 'right') as 'left' | 'right'
            // on the right it stays above the page's gold + (add) button
            const y = Math.min(Math.max(e.clientY - d.dy, 60), window.innerHeight - (side === 'right' ? 200 : 110))
            const next = { side, y }
            setSpot(next)
            setLive(null)
            try { localStorage.setItem(KEY + ':spot', JSON.stringify(next)) } catch { /* storage full */ }
          }}
          style={live ? { left: live.x, top: live.y } : spot ? { [spot.side]: 8, top: spot.y } : { display: 'none' }}
          className="fixed z-40 print:hidden touch-none select-none flex items-center justify-center w-11 h-11 rounded-full bg-empire-navy/90 text-empire-gold shadow-lg ring-2 ring-white">
          <Sparkles size={20} />
        </button>
      )}
      {open && (
        <div className="fixed inset-0 z-50 print:hidden flex items-end sm:items-center justify-center bg-black/30" onClick={() => setOpen(false)}>
          <div className="w-full sm:max-w-md h-[85vh] sm:h-[75vh] bg-white rounded-t-2xl sm:rounded-2xl shadow-xl flex flex-col" onClick={(e) => e.stopPropagation()}>
            <div className="flex items-center gap-2 px-4 py-3 border-b border-gray-100">
              <Sparkles size={18} className="text-empire-gold" />
              <div className="flex-1">
                <div className="font-semibold text-empire-navy">Ask Empire</div>
                <div className="text-[11px] text-gray-500">Help with the app, and drafts for you to check. It saves nothing.</div>
              </div>
              {msgs.length > 0 && (
                <button onClick={() => setMsgs([])} aria-label="Clear the chat" className="p-1.5 text-gray-400 hover:text-gray-600"><Trash2 size={16} /></button>
              )}
              <button onClick={() => setOpen(false)} aria-label="Close" className="p-1.5 text-gray-400 hover:text-gray-600"><X size={18} /></button>
            </div>

            <div className="flex-1 overflow-y-auto px-4 py-3 space-y-3 text-sm">
              {msgs.length === 0 && (
                <div className="space-y-2">
                  <p className="text-gray-600">Ask how to do something in the app, or ask me to draft a record. Try:</p>
                  {STARTERS.map((s) => (
                    <button key={s} onClick={() => send(s)} className="block w-full text-left rounded-lg border border-gray-200 px-3 py-2 hover:bg-gray-50">{s}</button>
                  ))}
                  <p className="text-[11px] text-gray-400 pt-2">Answers come from super intelligence (AI) and can be wrong: check before you rely on them. To keep customers' and staff's details private, do not type phone numbers, emails, addresses, bank, BVN or NIN numbers or passwords: type those into the form yourself.</p>
                  <MyAiUse />
                </div>
              )}
              {msgs.map((m, i) => (
                <div key={i} className={m.role === 'user' ? 'flex justify-end' : 'flex justify-start'}>
                  <div className={m.role === 'user'
                    ? 'max-w-[85%] rounded-2xl rounded-br-sm bg-empire-navy text-white px-3 py-2 whitespace-pre-wrap'
                    : 'max-w-[90%] rounded-2xl rounded-bl-sm bg-gray-100 text-gray-800 px-3 py-2 whitespace-pre-wrap'}>
                    {m.role === 'assistant' ? <Rich text={m.text} /> : m.text}
                    {m.draft && (
                      <div className="mt-2 rounded-lg bg-white border border-gray-200 p-2">
                        <div className="text-xs font-semibold text-empire-navy">Draft: {m.draft.title}</div>
                        {m.draft.summary && <div className="text-xs text-gray-600">{m.draft.summary}</div>}
                        <ul className="mt-1 text-[11px] text-gray-500 space-y-0.5">
                          {Object.entries(m.draft.fields).slice(0, 8).map(([k, v]) => <li key={k}>{k.replace(/_/g, ' ')}: {String(v)}</li>)}
                        </ul>
                        <button onClick={() => openDraft(m.draft!)}
                          className="mt-2 inline-flex items-center gap-1 rounded-md bg-empire-gold text-empire-navy text-xs font-semibold px-2.5 py-1.5">
                          <FilePlus2 size={14} /> Open draft to check and save
                        </button>
                      </div>
                    )}
                  </div>
                </div>
              ))}
              {busy && <div className="text-xs text-gray-400">Thinking…</div>}
              <div ref={end} />
            </div>

            <form onSubmit={(e) => { e.preventDefault(); send(text) }} className="flex items-end gap-2 border-t border-gray-100 p-3">
              <textarea value={text} onChange={(e) => setText(e.target.value)} rows={1} maxLength={4000}
                onKeyDown={(e) => { if (e.key === 'Enter' && !e.shiftKey) { e.preventDefault(); send(text) } }}
                placeholder="Ask a question or describe a record…"
                className="flex-1 resize-none rounded-lg border border-gray-300 px-3 py-2 text-sm max-h-32" />
              <button type="submit" disabled={busy || !text.trim()} aria-label="Send"
                className="rounded-lg bg-empire-navy text-white p-2.5 disabled:opacity-40"><Send size={16} /></button>
            </form>
          </div>
        </div>
      )}
    </>
  )
}

type LabelStatus = { enabled: boolean; configured: boolean; canSwitch: boolean }

/** Site Settings, below Ask Empire: the label reader (Claude reading label photos in the solar audit). Only the super admin switches it. */
export function LabelReaderSwitch() {
  const { data: status, refetch } = useQuery({
    queryKey: ['label-reader'],
    queryFn: () => api.get<LabelStatus>('/assistant/label-reader').then((r) => r.data),
  })
  const [busy, setBusy] = useState(false)
  if (!status) return null
  async function flip() {
    setBusy(true)
    try {
      await api.put('/assistant/label-reader', { enabled: !status!.enabled })
      await refetch()
    } catch (e) {
      alert(errorMessage(e, 'Could not change it'))
    } finally {
      setBusy(false)
    }
  }
  return (
    <section className="bg-white rounded-xl border border-gray-100 shadow-sm p-4">
     <div className="flex items-center gap-4">
      <Camera className="text-empire-gold shrink-0" />
      <div className="flex-1">
        <div className="font-semibold text-empire-navy">Label reader in the solar audit (Claude)</div>
        <p className="text-xs text-gray-500">
          {status.enabled
            ? 'On: staff and technicians see "Photo of label" on site assessments, and Claude fills in the form from the photo. Works even when Ask Empire is off.'
            : 'Off: the photo buttons are hidden and the details are typed in.'}
          {!status.canSwitch && ' Only the super admin can turn it on or off.'}
          {!status.configured && ' The Claude API key is not on the server yet.'}
        </p>
      </div>
      <button onClick={flip} disabled={busy || !status.canSwitch} role="switch" aria-checked={status.enabled} aria-label="Turn the label reader on or off"
        className={`relative inline-flex h-7 w-12 shrink-0 items-center rounded-full transition-colors disabled:opacity-50 ${status.enabled ? 'bg-green-600' : 'bg-gray-300'}`}>
        <span className={`inline-block h-5 w-5 rounded-full bg-white shadow transition-transform ${status.enabled ? 'translate-x-6' : 'translate-x-1'}`} />
      </button>
      <span className={`text-sm font-semibold w-8 ${status.enabled ? 'text-green-700' : 'text-gray-500'}`}>{status.enabled ? 'On' : 'Off'}</span>
     </div>
    </section>
  )
}
