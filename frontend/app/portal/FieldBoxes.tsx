'use client'
import { useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import { HelpCircle, Power, PowerOff, RefreshCw, Settings2 } from 'lucide-react'
import { errorMessage } from '@/lib/ops'
import { fieldBoxAction } from '@/lib/portal'

/*
 * A technician's shutdown boxes: the ones on their open jobs, or allowed by an admin. The SIM number comes from the
 * office. They run the setup, check the box's replies, and switch the home ON or OFF to test and for safety. ON/OFF
 * pauses the app's own codes until "Done testing", the job is completed, or 4 hours pass.
 */

const STEPS = ['Make Simbase the box\'s administrator', 'Turn on the box\'s replies']
const MSG: Record<string, string> = {
  setup: 'Sent to the box. Wait a minute, then check its replies.',
  replies: 'Replies checked',
  check: 'Asked the box its state. Check its replies in a minute.',
  factory: 'The app now uses 1234 for this box',
  on: 'Home ON sent. Automatic codes are paused while you test.',
  off: 'Home OFF sent. Automatic codes are paused while you test.',
  done: 'Done testing: the box is set back to what it should be',
}

function Box({ box }: { box: Record<string, any> }) {
  const qc = useQueryClient()
  const [b, setB] = useState(box)
  const [busy, setBusy] = useState('')
  const step = Number(b.next_step) || 0
  const locked = !!b.locked
  const hold = !!b.field_hold_until && !locked
  const btn = 'inline-flex items-center justify-center gap-1.5 min-h-[44px] px-3 rounded-md text-xs font-semibold disabled:opacity-50'

  async function run(action: string, s?: number) {
    if (action === 'off' && !window.confirm('Switch the customer\'s home power OFF now, for testing or safety?')) return
    if (action === 'factory' && !window.confirm('Use the factory password 1234 for this box (it did not take the new password)?')) return
    setBusy(action)
    try {
      setB(await fieldBoxAction(String(b.key), action, s))
      qc.invalidateQueries({ queryKey: ['portal-me'] })
      toast.success(MSG[action] || 'Done')
    } catch (e) {
      toast.error(errorMessage(e))
    } finally {
      setBusy('')
    }
  }

  return (
    <li className="px-3 py-3 space-y-2">
      <div className="flex items-start justify-between gap-2">
        <div className="min-w-0">
          <div className="text-sm font-medium text-empire-navy">{b.key}{b.box_serial ? ` · ${b.box_serial}` : ''}</div>
          <div className="text-xs text-gray-600">{b.customer}</div>
        </div>
        <span className="text-[11px] border rounded-full px-2 py-0.5 bg-gray-50 border-gray-200 text-gray-600 shrink-0">
          {b.via && String(b.via).startsWith('WO-') ? b.via : `Allowed until ${b.tech_access_until}`}
        </span>
      </div>
      <dl className="text-xs grid grid-cols-[auto,1fr] gap-x-3 gap-y-1">
        <dt className="text-gray-500">SIM</dt><dd className="break-all">{b.sim_iccid || 'Not entered yet: ask the office'}</dd>
        <dt className="text-gray-500">Box</dt><dd>{b.box_state || '—'}</dd>
        <dt className="text-gray-500">Last reply</dt><dd>{b.last_box_reply ? `${b.last_box_reply} · ${b.last_reply_at}` : '—'}</dd>
        {b.should_be && (<><dt className="text-gray-500">Should be</dt><dd>{b.should_be}</dd></>)}
        {b.send_error && (<><dt className="text-red-700">Problem</dt><dd className="text-red-700">{b.send_error}</dd></>)}
      </dl>
      {!b.configured && <p className="text-[11px] text-amber-700">The office has not connected Simbase yet, so nothing can be sent.</p>}
      {b.sim_iccid && b.configured && (
        step > 0 ? (
          <div className="space-y-1.5">
            <ol className="text-xs space-y-1">
              {STEPS.map((label, i) => (
                <li key={label} className={i + 1 === step ? 'font-semibold text-empire-navy' : i + 1 < step ? 'text-gray-400 line-through' : 'text-gray-500'}>{i + 1}. {label}</li>
              ))}
            </ol>
            <div className="flex flex-wrap gap-2">
              <button type="button" disabled={!!busy} onClick={() => run('setup')} className={`${btn} bg-empire-navy text-white`}>
                <Settings2 size={14} /> {busy === 'setup' ? 'Sending…' : `Send step ${step}`}
              </button>
            </div>
          </div>
        ) : locked ? (
          <p className="text-xs text-red-700 font-semibold">The office has locked this box OFF. Ask the office to release it before you test it.</p>
        ) : (
          <div className="flex flex-wrap gap-2">
            <button type="button" disabled={!!busy} onClick={() => run('on')} className={`${btn} bg-green-600 text-white`}>
              <Power size={14} /> {busy === 'on' ? 'Sending…' : 'Home ON'}
            </button>
            <button type="button" disabled={!!busy} onClick={() => run('off')} className={`${btn} bg-red-600 text-white`}>
              <PowerOff size={14} /> {busy === 'off' ? 'Sending…' : 'Home OFF'}
            </button>
            <button type="button" disabled={!!busy} onClick={() => run('check')} className={`${btn} border border-gray-200 text-gray-700`}>
              <HelpCircle size={14} /> Ask its state
            </button>
            {hold && (
              <button type="button" disabled={!!busy} onClick={() => run('done')} className={`${btn} bg-empire-gold text-empire-navy`}>
                {busy === 'done' ? 'Saving…' : 'Done testing'}
              </button>
            )}
          </div>
        )
      )}
      {b.sim_iccid && b.configured && (
        <button type="button" disabled={!!busy} onClick={() => run('replies')} className={`${btn} border border-gray-200 text-gray-700`}>
          <RefreshCw size={14} /> {busy === 'replies' ? 'Checking…' : 'Check the box\'s replies'}
        </button>
      )}
      {hold && <p className="text-[11px] text-gray-600">On test until {b.field_hold_until}: the app sends nothing to this box. Press Done testing when you finish; the box is then set back to what it should be.</p>}
    </li>
  )
}

export default function FieldBoxes({ boxes }: { boxes?: Record<string, any>[] }) {
  if (!boxes?.length) return null
  return (
    <section id="shutdown-boxes" data-portal-card="Shutdown boxes" className="scroll-mt-20">
      <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy mb-1">Shutdown boxes</h2>
      <p className="text-[11px] text-gray-500 mb-2">Set up the box, then switch the home ON and OFF to test it. You can do this until the job is completed, or while an admin allows it.</p>
      <div className="bg-white rounded-lg border border-gray-100">
        <ul className="divide-y divide-gray-100">{boxes.map((b) => <Box key={b.key} box={b} />)}</ul>
      </div>
    </section>
  )
}
