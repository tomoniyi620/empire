'use client'
import { useEffect, useMemo, useRef, useState } from 'react'
import { ChevronDown, Search, X } from 'lucide-react'

const LIMIT = 300

export interface PickOption {
  value: string
  /** Extra detail shown under the value: a name, description, phone ... */
  sub?: string
}

/**
 * A drop-down with a search box: tap to open the list, type to narrow it, tap a choice.
 * Only listed values can be chosen, unless allowTyped is set (then the typed text can be used as it is).
 */
export default function SearchSelect({
  options, value, onChange, disabled, required, placeholder, allowTyped, loading, className = '',
}: Readonly<{
  options: PickOption[]
  value: string
  onChange: (v: string) => void
  disabled?: boolean
  required?: boolean
  placeholder?: string
  allowTyped?: boolean
  loading?: boolean
  className?: string
}>) {
  const [open, setOpen] = useState(false)
  const [q, setQ] = useState('')
  const box = useRef<HTMLDivElement>(null)
  const input = useRef<HTMLInputElement>(null)
  const list = useRef<HTMLDivElement>(null)

  useEffect(() => {
    if (!open) return
    const close = (e: MouseEvent | TouchEvent) => {
      if (box.current && !box.current.contains(e.target as Node)) setOpen(false)
    }
    document.addEventListener('mousedown', close)
    document.addEventListener('touchstart', close)
    setTimeout(() => {
      // the list opens fully in view, even at the bottom of a long form, so it can be scrolled
      list.current?.scrollIntoView({ block: 'nearest', behavior: 'smooth' })
      input.current?.focus({ preventScroll: true })
    }, 0)
    return () => {
      document.removeEventListener('mousedown', close)
      document.removeEventListener('touchstart', close)
    }
  }, [open])

  const shown = useMemo(() => {
    const t = q.trim().toLowerCase()
    const list = t ? options.filter((o) => o.value.toLowerCase().includes(t) || (o.sub || '').toLowerCase().includes(t)) : options
    return list.slice(0, LIMIT)
  }, [options, q])
  const more = (q.trim() ? options.filter((o) => o.value.toLowerCase().includes(q.trim().toLowerCase()) || (o.sub || '').toLowerCase().includes(q.trim().toLowerCase())).length : options.length) - shown.length

  const current = options.find((o) => o.value === value)
  const pick = (v: string) => {
    onChange(v)
    setOpen(false)
    setQ('')
  }
  const typedNew = allowTyped && q.trim() && !options.some((o) => o.value.toLowerCase() === q.trim().toLowerCase())

  return (
    <div ref={box} className={`relative ${className}`}>
      {/* keeps the browser's "required" check working */}
      {required && <input tabIndex={-1} aria-hidden required value={value} onChange={() => {}} className="absolute inset-0 opacity-0 pointer-events-none" />}
      <button type="button" disabled={disabled} onClick={() => setOpen(!open)}
        className="w-full flex items-center justify-between gap-2 border border-gray-200 rounded-md px-3 py-2.5 text-sm bg-white text-left disabled:bg-gray-50 disabled:text-gray-600 focus:outline-none focus:border-empire-gold">
        <span className="min-w-0 flex-1">
          {value ? (
            <>
              <span className="block truncate text-gray-900">{value}</span>
              {current?.sub && <span className="block truncate text-[11px] text-gray-500">{current.sub}</span>}
            </>
          ) : (
            <span className="text-gray-400">{placeholder || 'Choose…'}</span>
          )}
        </span>
        {value && !disabled ? (
          <span role="button" aria-label="Clear" onClick={(e) => { e.stopPropagation(); onChange('') }} className="p-0.5 text-gray-400 hover:text-gray-600">
            <X size={14} />
          </span>
        ) : (
          <ChevronDown size={16} className="text-gray-400 shrink-0" />
        )}
      </button>
      {open && (
        <div ref={list} className="absolute z-50 left-0 right-0 mt-1 bg-white border border-gray-200 rounded-md shadow-lg scroll-mb-4">
          <div className="flex items-center gap-2 px-2.5 py-2 border-b border-gray-100">
            <Search size={14} className="text-gray-400" />
            <input ref={input} value={q} onChange={(e) => setQ(e.target.value)} placeholder="Search…"
              className="flex-1 text-sm focus:outline-none"
              onKeyDown={(e) => {
                if (e.key === 'Enter') {
                  e.preventDefault()
                  if (shown.length) pick(shown[0].value)
                  else if (typedNew) pick(q.trim())
                }
                if (e.key === 'Escape') setOpen(false)
              }} />
          </div>
          <ul className="max-h-[min(20rem,55vh)] overflow-y-auto overscroll-contain touch-pan-y py-1">
            {loading && <li className="px-3 py-2 text-xs text-gray-500">Loading…</li>}
            {!loading && shown.length === 0 && !typedNew && <li className="px-3 py-2 text-xs text-gray-500">Nothing matches.</li>}
            {shown.map((o) => (
              <li key={o.value}>
                <button type="button" onClick={() => pick(o.value)}
                  className={`w-full text-left px-3 py-2 hover:bg-empire-cream ${o.value === value ? 'bg-empire-gold/10' : ''}`}>
                  <span className="block text-sm text-gray-900">{o.value}</span>
                  {o.sub && <span className="block text-[11px] text-gray-500">{o.sub}</span>}
                </button>
              </li>
            ))}
            {more > 0 && <li className="px-3 py-2 text-[11px] text-gray-500">{more} more: type to search them</li>}
            {typedNew && (
              <li>
                <button type="button" onClick={() => pick(q.trim())} className="w-full text-left px-3 py-2 text-sm text-empire-gold-dark hover:bg-empire-cream">
                  Use “{q.trim()}” (not in the list)
                </button>
              </li>
            )}
          </ul>
        </div>
      )}
    </div>
  )
}

/** A short detail line for a row of another tab: its name, description, customer or phone, whichever it has. */
export function rowSub(row: Record<string, any>, skipKey: string): string {
  const keys = Object.keys(row).filter((k) => !k.startsWith('_') && k !== skipKey && !/guarantor|kin|referr|marketer|employee|prepared|by$/.test(k))
  const pref = [/name$/, /^description/, /^customer$/, /^full_name/, /^name/, /^client/, /^supplier$/, /^package$/, /phone/]
  const out: string[] = []
  for (const re of pref) {
    for (const k of keys) {
      const v = row[k]
      if (re.test(k) && v !== null && v !== undefined && v !== '' && typeof v !== 'object' && !/^(not required|n\/?a|none|-)$/i.test(String(v).trim())) {
        const s = String(v)
        if (!out.includes(s)) out.push(s)
        break
      }
    }
    if (out.length >= 2) break
  }
  return out.join(' · ')
}
