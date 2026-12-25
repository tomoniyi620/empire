'use client'
import { X } from 'lucide-react'

/**
 * A clear (×) button for a date box. The phone's own date picker cannot empty one: on an iPhone its Reset puts back the
 * date the box was opened with, which in these forms is always the current one, so it seems to do nothing.
 */
export default function ClearDate({ value, onClear, disabled }: { value?: string | null; onClear: () => void; disabled?: boolean }) {
  if (!value || disabled) return null
  return (
    <button type="button" aria-label="Clear the date" title="Clear the date"
      onClick={(e) => { e.preventDefault(); e.stopPropagation(); onClear() }}
      className="tap shrink-0 rounded-md border border-gray-200 bg-white px-2 text-gray-500 hover:text-red-600">
      <X size={16} />
    </button>
  )
}
