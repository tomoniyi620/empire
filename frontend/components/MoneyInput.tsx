'use client'
import { useLayoutEffect, useRef } from 'react'

/** "1000000.5" shown as "1,000,000.5" (a leading minus and the decimals are kept). */
export function withCommas(raw: string) {
  const m = String(raw ?? '').match(/^(-?)(\d*)(\.\d*)?$/)
  if (!m) return String(raw ?? '')
  return m[1] + m[2].replace(/\B(?=(\d{3})+(?!\d))/g, ',') + (m[3] || '')
}

/** What was typed, back to a plain number string: "₦1,000,000" -> "1000000". */
export function plainNumber(typed: string) {
  let s = String(typed ?? '').replace(/[^\d.-]/g, '')
  const neg = s.startsWith('-')
  s = s.replace(/-/g, '')
  const dot = s.indexOf('.')
  if (dot >= 0) s = s.slice(0, dot + 1) + s.slice(dot + 1).replace(/\./g, '')
  return (neg ? '-' : '') + s
}

/**
 * An amount box that shows the figure with commas as it is typed (1,000,000), so a missing or extra zero is easy to
 * see before it is saved. The value kept and saved is the plain number.
 */
export default function MoneyInput({ value, onChange, className, disabled, required, placeholder, ...rest }: {
  value: string; onChange: (plain: string) => void; className?: string; disabled?: boolean; required?: boolean; placeholder?: string
} & Omit<React.InputHTMLAttributes<HTMLInputElement>, 'value' | 'onChange'>) {
  const ref = useRef<HTMLInputElement>(null)
  const caret = useRef<number | null>(null)  // digits (and dot or minus) to the left of the cursor
  const shown = withCommas(plainNumber(value))
  useLayoutEffect(() => {
    const el = ref.current
    if (!el || caret.current === null || document.activeElement !== el) return
    let seen = 0, pos = 0
    while (pos < shown.length && seen < caret.current) { if (shown[pos] !== ',') seen++; pos++ }
    el.setSelectionRange(pos, pos)
    caret.current = null
  }, [shown])
  return (
    <input ref={ref} {...rest} type="text" inputMode="decimal" value={shown} disabled={disabled} required={required} placeholder={placeholder}
      className={className}
      onChange={(e) => {
        const at = e.target.selectionStart ?? e.target.value.length
        caret.current = e.target.value.slice(0, at).replace(/[^\d.-]/g, '').length
        onChange(plainNumber(e.target.value))
      }} />
  )
}
