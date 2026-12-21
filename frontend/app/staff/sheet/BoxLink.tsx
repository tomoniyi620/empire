'use client'
import { useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { HelpCircle, Power, PowerOff, RefreshCw, RotateCcw, Send, Settings2 } from 'lucide-react'
import toast from 'react-hot-toast'
import { errorMessage } from '@/lib/ops'
import { boxAction, getBoxLinkStatus, type BoxAction, type BoxState } from '@/lib/shutdownBoxes'

const STEPS = ['Make Simbase the box\'s administrator', 'Turn on the box\'s replies']

/** The step the box needs next (1 or 2), or 0 when setup is done (same rule as the server). */
function nextStep(stage: string) {
  if (stage.trim().toLowerCase() === 'done') return 0
  const m = /^Step (\d)/.exec(stage)
  const done = m ? Number(m[1]) : 0
  return done >= STEPS.length ? 0 : done + 1
}

/**
 * The box's link through Simbase: the three setup steps, "send the power code now" and "check the box's replies".
 * Shown on a saved shutdown box; only Finance, managers and admins can press the buttons.
 */
export default function BoxLink({ row }: { row: Record<string, any> }) {
  const qc = useQueryClient()
  const { data: link } = useQuery({ queryKey: ['box-link'], queryFn: getBoxLinkStatus, staleTime: 60_000 })
  const [state, setState] = useState<BoxState>({})
  const [busy, setBusy] = useState('')
  const [oldPwd, setOldPwd] = useState('')
  const v = (k: keyof BoxState) => String(state[k] ?? row[k] ?? '')
  const step = nextStep(v('setup_stage'))
  const power = String(row.power ?? '')
  const wantOff = power.startsWith('Off')

  const held = v('field_hold_until')
  const locked = v('field_hold_wo') === 'Locked OFF by the office'
  async function run(action: BoxAction, s?: number, old?: string) {
    setBusy(action + (s || ''))
    try {
      const r = await boxAction(String(row._key), action, s, old)
      setState(r)
      qc.invalidateQueries({ queryKey: ['ops-rows', 'Shutdown_Boxes'] })
      toast.success(action === 'replies' ? (r.last_box_reply ? 'Replies checked' : 'No reply from the box yet')
        : action === 'check' ? 'Asked the box its state. Check its replies in a minute.'
        : action === 'factory' ? 'Sent: the box is told to use 1234, and the app now uses 1234 for it'
        : action === 'auto' ? 'Back to automatic: the box is set to what the payments say'
        : action === 'off' ? 'Power OFF sent. The box stays locked OFF until someone turns it ON or presses Back to automatic.'
        : action === 'on' ? 'Power ON sent. Automatic codes are paused for 24 hours.' : 'Sent to the box')
    } catch (e) {
      toast.error(errorMessage(e))
    } finally {
      setBusy('')
    }
  }

  if (!link) return null
  const can = link.canSend && link.configured
  const btn = 'inline-flex items-center gap-1.5 rounded-md px-3 py-2 text-xs font-semibold disabled:opacity-50'
  return (
    <section className="rounded-lg border border-gray-200 bg-white p-3 space-y-2">
      <h3 className="text-sm font-semibold text-empire-navy">Box link (Simbase)</h3>
      {!link.configured && <p className="text-[11px] text-amber-700">The Simbase API key is not on the server yet, so nothing can be sent.</p>}
      {link.configured && !link.canSend && <p className="text-[11px] text-gray-500">Only Finance, a manager or an admin sends codes to the box.</p>}
      <p className="text-[11px] text-gray-600">
        {link.auto ? 'Automatic sending is on: the app sends the power code every 15 minutes when it is due.'
          : 'Automatic sending is off (Settings): press "Send the power code now" to tell the box.'}
      </p>
      <dl className="text-xs grid grid-cols-[auto,1fr] gap-x-3 gap-y-1">
        <dt className="text-gray-500">Box</dt><dd>{v('box_state') || '—'}</dd>
        <dt className="text-gray-500">Last code</dt><dd>{v('last_code_sent') ? `${v('last_code_sent')} · ${v('last_code_at')}` : '—'}</dd>
        <dt className="text-gray-500">Last reply</dt><dd>{v('last_box_reply') ? `${v('last_box_reply')} · ${v('last_reply_at')}` : '—'}</dd>
        <dt className="text-gray-500">Last asked</dt><dd>{v('last_check_at') || '—'}</dd>
        {v('send_error') && (<><dt className="text-red-700">Problem</dt><dd className="text-red-700">{v('send_error')}</dd></>)}
        {v('state_alert') && (<><dt className="text-red-700 font-semibold">Alert</dt><dd className="text-red-700 font-semibold">
          {v('state_alert')}. {v('state_alert').includes('should be Home power OFF') ? 'Possible tampering or bypass: inspect the box on site.' : 'It may have lost power: check it on site.'}
        </dd></>)}
      </dl>

      {step > 0 ? (
        <div className="space-y-1.5">
          <p className="text-[11px] text-gray-600">Setup, one step at a time. After each step, wait for the box, then check its replies (from step 2 on, the box answers).</p>
          <ol className="text-xs space-y-1">
            {STEPS.map((label, i) => (
              <li key={label} className={i + 1 === step ? 'font-semibold text-empire-navy' : i + 1 < step ? 'text-gray-400 line-through' : 'text-gray-500'}>
                {i + 1}. {label}
              </li>
            ))}
          </ol>
          <button type="button" disabled={!can || !!busy} onClick={() => run('setup')} className={`${btn} bg-empire-navy text-white`}>
            <Settings2 size={14} /> {busy === 'setup' ? 'Sending…' : `Send step ${step}`}
          </button>
        </div>
      ) : (
        <div className="space-y-2">
        <div className="flex flex-wrap gap-2">
          <button type="button" disabled={!can || !!busy} onClick={() => {
            if (!window.confirm('Lock the customer\'s power OFF? It stays OFF, whatever the payments say, until someone with approval presses Turn power ON or Back to automatic. If the box reports ON, the app tells it OFF again and alerts the office. The customer is not messaged.')) return
            run('off')
          }} className={`${btn} bg-red-600 text-white`}>
            <PowerOff size={14} /> {busy === 'off' ? 'Sending…' : locked ? 'Send OFF again' : 'Turn power OFF (lock)'}
          </button>
          <button type="button" disabled={!can || !!busy} onClick={() => {
            if (!window.confirm(locked ? 'Release the lock and turn the customer\'s power ON now? Automatic codes pause for 24 hours (or until Back to automatic).' : 'Turn the customer\'s power ON now? Automatic codes pause for 24 hours (or until Back to automatic).')) return
            run('on')
          }} className={`${btn} bg-green-600 text-white`}>
            <Power size={14} /> {busy === 'on' ? 'Sending…' : 'Turn power ON'}
          </button>
          {held && (
            <button type="button" disabled={!can || !!busy} onClick={() => run('auto')} className={`${btn} border border-gray-300 text-empire-navy`}>
              <RotateCcw size={14} /> {busy === 'auto' ? 'Sending…' : 'Back to automatic'}
            </button>
          )}
        </div>
        {locked ? (
          <p className="text-[11px] text-red-700 font-semibold">Locked OFF by {v('field_hold_by')} until someone turns it on. Payments do not turn it back on; the app tells the box OFF again if it reports ON.</p>
        ) : held && <p className="text-[11px] text-amber-700">Held by hand ({v('field_hold_by')}) until {held}: the app sends no automatic codes until then.</p>}
        <div className="flex flex-wrap gap-2">
          <button type="button" disabled={!can || !!busy || locked || !power || power.startsWith('Not in use')} onClick={() => {
            if (wantOff && !window.confirm('This switches the customer\'s power OFF. Send it now?')) return
            run('send')
          }} className={`${btn} ${wantOff ? 'bg-red-600' : 'bg-green-600'} text-white`}>
            <Send size={14} /> {busy === 'send' ? 'Sending…' : wantOff ? 'Send the power code now (home OFF)' : 'Send the power code now (home ON)'}
          </button>
          <button type="button" disabled={!can || !!busy} onClick={() => run('check')} className={`${btn} border border-gray-200 text-gray-700`}>
            <HelpCircle size={14} /> {busy === 'check' ? 'Asking…' : 'Ask the box its state'}
          </button>
          <select disabled={!can || !!busy} value="" onChange={(e) => { const n = Number(e.target.value); if (n) run('setup', n) }}
            className="border border-gray-200 rounded-md px-2 py-2 text-xs bg-white">
            <option value="">Repeat a setup step…</option>
            {STEPS.map((label, i) => <option key={label} value={i + 1}>{i + 1}. {label}</option>)}
          </select>
        </div>
        </div>
      )}
      {step === 0 && String(row.box_password || '1234') !== '1234' && (
        <button type="button" disabled={!can || !!busy} onClick={() => {
          if (!window.confirm('Set this box back to the factory password 1234? The box is told to change back, and the app uses 1234 from now on.')) return
          run('factory')
        }} className={`${btn} border border-gray-200 text-gray-700 mr-2`}>
          {busy === 'factory' ? 'Sending…' : 'Set the box back to 1234'}
        </button>
      )}
      {step === 0 && link.canSend && (
        <details className="text-xs">
          <summary className="cursor-pointer text-gray-600">The box answers &quot;Password Error&quot;? Set it back to 1234</summary>
          <div className="mt-2 flex flex-wrap items-center gap-2">
            <input inputMode="numeric" value={oldPwd} onChange={(e) => setOldPwd(e.target.value.replace(/\D/g, '').slice(0, 8))}
              placeholder="The box's old password, e.g. 8022" className="border border-gray-200 rounded-md px-2 py-2 text-xs w-56" />
            <button type="button" disabled={!can || !!busy || oldPwd.length < 4} onClick={() => {
              if (!window.confirm(`Send ${oldPwd}#PWD1234#PWD1234# to the box? It changes the box's password from ${oldPwd} back to 1234.`)) return
              run('factory', undefined, oldPwd).then(() => setOldPwd(''))
            }} className={`${btn} border border-gray-300 text-empire-navy`}>
              {busy === 'factory' ? 'Sending…' : 'Send it back to 1234'}
            </button>
          </div>
        </details>
      )}
      <button type="button" disabled={!can || !!busy || !row.sim_iccid} onClick={() => run('replies')} className={`${btn} border border-gray-200 text-gray-700`}>
        <RefreshCw size={14} /> {busy === 'replies' ? 'Checking…' : 'Check the box\'s replies'}
      </button>
    </section>
  )
}
