'use client'
// Back to the screen before, or (opened from a link or a notification) to the given home screen.
import { usePathname, useRouter } from 'next/navigation'
import { ArrowLeft } from 'lucide-react'

export default function BackButton({ fallback, label = 'Back' }: { fallback?: string; label?: string }) {
  const router = useRouter()
  const path = usePathname() || ''
  const home = fallback || (path.startsWith('/auto') ? '/auto/tabs/' : path.startsWith('/admin') ? '/admin/' : path.startsWith('/portal') ? '/portal/' : '/staff/tabs/')
  function back() {
    const fromHere = typeof document !== 'undefined' && document.referrer.startsWith(window.location.origin)
    if (fromHere && window.history.length > 1) router.back()
    else router.push(home)
  }
  return (
    <button type="button" onClick={back} aria-label={label}
      className="inline-flex items-center gap-1 rounded-lg border border-gray-200 bg-white px-2.5 py-1.5 text-sm text-gray-600 hover:text-empire-navy shrink-0">
      <ArrowLeft size={16} /> {label}
    </button>
  )
}
