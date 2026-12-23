'use client'

import { createRoot } from 'react-dom/client'
import { useEffect, useRef } from 'react'
import { AlertTriangle } from 'lucide-react'

interface Opts { title?: string; yes?: string; no?: string; danger?: boolean }

function Box({ message, opts, done }: { message: string; opts: Opts; done: (ok: boolean) => void }) {
  const cancelRef = useRef<HTMLButtonElement>(null)
  useEffect(() => {
    cancelRef.current?.focus()
    const key = (e: KeyboardEvent) => { if (e.key === 'Escape') done(false) }
    window.addEventListener('keydown', key)
    return () => window.removeEventListener('keydown', key)
  }, [done])
  const danger = opts.danger !== false
  return (
    <div className="fixed inset-0 z-[200] bg-black/50 flex items-end sm:items-center justify-center p-3" onClick={() => done(false)}>
      <div role="alertdialog" aria-modal="true" className="bg-white rounded-lg shadow-xl w-full max-w-sm max-h-[90dvh] overflow-y-auto p-5" onClick={(e) => e.stopPropagation()}>
        <div className="flex items-start gap-3">
          {danger && <span className="shrink-0 rounded-full bg-red-100 text-red-600 p-2"><AlertTriangle size={20} /></span>}
          <div className="min-w-0">
            <h2 className="font-semibold text-gray-900">{opts.title || (danger ? 'Confirm delete' : 'Please confirm')}</h2>
            <p className="mt-1 text-sm text-gray-600 whitespace-pre-line break-words">{message}</p>
          </div>
        </div>
        <div className="mt-5 flex gap-2">
          <button ref={cancelRef} type="button" onClick={() => done(false)} className="flex-1 border border-gray-300 rounded-md py-2.5 text-sm font-medium text-gray-700">
            {opts.no || 'Cancel'}
          </button>
          <button type="button" onClick={() => done(true)} className={`flex-1 rounded-md py-2.5 text-sm font-semibold text-white ${danger ? 'bg-red-600 hover:bg-red-700' : 'bg-empire-navy'}`}>
            {opts.yes || (danger ? 'Delete' : 'Yes')}
          </button>
        </div>
      </div>
    </div>
  )
}

/** Shows a confirm box with a red Delete button. Resolves true only when the person taps it. */
export function confirmDelete(message: string, opts: Opts = {}): Promise<boolean> {
  if (typeof document === 'undefined') return Promise.resolve(false)
  return new Promise((resolve) => {
    const host = document.createElement('div')
    document.body.appendChild(host)
    const root = createRoot(host)
    let closed = false
    const done = (ok: boolean) => {
      if (closed) return
      closed = true
      resolve(ok)
      setTimeout(() => { root.unmount(); host.remove() }, 0)
    }
    root.render(<Box message={message} opts={opts} done={done} />)
  })
}
