'use client'
// Company messages and holiday greetings, addressed to the person signed in. Shown at the top of their home screen.
import { useEffect, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { X } from 'lucide-react'
import api from '@/lib/api'

type Mine = { id: number; title: string; message: string; sentAt: string }
const KEY = 'empire_greetings_closed'

export default function Greetings() {
  const q = useQuery({ queryKey: ['broadcasts-mine'], queryFn: async () => (await api.get<Mine[]>('/broadcasts/mine')).data, staleTime: 5 * 60_000 })
  const [closed, setClosed] = useState<number[]>([])
  useEffect(() => { try { setClosed(JSON.parse(localStorage.getItem(KEY) || '[]')) } catch { /* ignore */ } }, [])
  const show = (q.data || []).filter((b) => !closed.includes(b.id))
  if (!show.length) return null
  const close = (id: number) => {
    const next = [...closed, id].slice(-50)
    setClosed(next)
    try { localStorage.setItem(KEY, JSON.stringify(next)) } catch { /* ignore */ }
  }
  return (
    <div id="greeting" className="space-y-3 scroll-mt-20">
      {show.map((b) => (
        <div key={b.id} className="relative rounded-xl bg-gradient-to-br from-empire-navy to-[#16306b] text-white p-4 shadow-sm border border-empire-gold/40">
          <button onClick={() => close(b.id)} aria-label="Close" className="absolute top-2 right-2 p-1 rounded hover:bg-white/10"><X size={16} /></button>
          <div className="text-empire-gold font-heading font-semibold text-lg pr-6">{b.title}</div>
          <p className="mt-2 text-sm leading-relaxed whitespace-pre-wrap text-white/95">{b.message}</p>
        </div>
      ))}
    </div>
  )
}
