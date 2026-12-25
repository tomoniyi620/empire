'use client'
import { useState } from 'react'
import Link from 'next/link'
import { BookOpen, ChevronDown, ChevronRight, ClipboardCheck, Printer } from 'lucide-react'
import { HOW_TO_GIVE_A_TALK, talkFor } from '@/lib/toolboxTalks'
import { checksFor, preTaskFor, tickedIn, TICK } from '@/lib/preTask'

/** The toolbox talk to read out for the chosen topic (Toolbox talks form). */
export function ToolboxTalkMaterial({ topic, base }: { topic: unknown; base: string }) {
  const [open, setOpen] = useState(true)
  const t = talkFor(topic)
  return (
    <div className="rounded-lg border border-emerald-200 bg-emerald-50/60 p-3 text-sm">
      <button type="button" onClick={() => setOpen(!open)} className="flex w-full items-center gap-1.5 text-left font-semibold text-emerald-900">
        {open ? <ChevronDown size={16} /> : <ChevronRight size={16} />}<BookOpen size={16} />
        {t ? `Talk to read out: ${t.topic}` : 'How to give a toolbox talk'}
      </button>
      {open && (
        <div className="mt-2 space-y-2 text-gray-800">
          {t ? (
            <>
              <p className="italic">{t.why}</p>
              <Section title="Key points" items={t.points} numbered />
              <div className="grid gap-2 sm:grid-cols-2">
                <Section title="Do" items={t.dos} />
                <Section title="Don't" items={t.donts} />
              </div>
              <Section title="Ask the team (each person answers one)" items={t.ask} />
              <p className="text-[11px] text-gray-500">Then write who attended and their questions in Notes.</p>
            </>
          ) : (
            <>
              <p className="text-gray-600">{String(topic ?? '').trim() ? 'No written talk for this topic: use these steps.' : 'Choose a topic to see its talk.'}</p>
              <Section items={HOW_TO_GIVE_A_TALK} numbered />
            </>
          )}
          <Link href={`${base}/toolbox-talks/`} className="inline-flex items-center gap-1 text-xs text-empire-navy underline"><Printer size={13} /> All talks and pre-task checklists (print)</Link>
        </div>
      )}
    </div>
  )
}

/** The pre-task checklist for the chosen task: ticking a check writes it into "Checks done". */
export function PreTaskChecklist({ task, checksDone, editable, onChange, base }: {
  task: unknown; checksDone: unknown; editable: boolean; onChange: (text: string) => void; base: string
}) {
  const checks = checksFor(task)
  const ticked = tickedIn(checksDone)
  const pt = preTaskFor(task)
  const extra = String(checksDone ?? '').split('\n').filter((l) => l.trim() && !l.trim().startsWith(TICK.trim()))
  function toggle(c: string) {
    const now = new Set(ticked)
    if (now.has(c)) now.delete(c); else now.add(c)
    // keep the checklist's order, then any other lines typed by hand
    onChange([...checks.filter((x) => now.has(x)).map((x) => TICK + x), ...extra].join('\n'))
  }
  const all = checks.length > 0 && checks.every((c) => ticked.has(c))
  return (
    <div className="rounded-lg border border-sky-200 bg-sky-50/60 p-3 text-sm">
      <p className="flex items-center gap-1.5 font-semibold text-sky-900"><ClipboardCheck size={16} /> Pre-task checklist{pt ? `: ${pt.task}` : ''}</p>
      {pt?.permit && <p className="mt-1 text-xs text-amber-800">This task needs a permit to work ({pt.permit}): pick it in "Permit to work".</p>}
      {!pt && <p className="mt-1 text-xs text-gray-600">{String(task ?? '').trim() ? 'The checks for every task. Write any others in "Other hazards".' : 'Choose the task to see its checks.'}</p>}
      <ul className="mt-2 space-y-1">
        {checks.map((c) => (
          <li key={c}>
            <label className={`flex items-start gap-2 ${editable ? 'cursor-pointer' : ''}`}>
              <input type="checkbox" className="mt-0.5" checked={ticked.has(c)} disabled={!editable} onChange={() => toggle(c)} />
              <span className={ticked.has(c) ? 'text-gray-500 line-through decoration-emerald-500' : ''}>{c}</span>
            </label>
          </li>
        ))}
      </ul>
      <p className={`mt-2 text-xs font-medium ${all ? 'text-emerald-700' : 'text-gray-600'}`}>
        {all ? 'All checks done: answer "Safe to start? Yes".' : `${ticked.size} of ${checks.length} checks done. If any cannot be done, answer "Safe to start? No" and say what must be fixed.`}
      </p>
      <Link href={`${base}/toolbox-talks/#pre-task`} className="mt-1 inline-flex items-center gap-1 text-xs text-empire-navy underline"><Printer size={13} /> Print the checklists</Link>
    </div>
  )
}

function Section({ title, items, numbered }: { title?: string; items: string[]; numbered?: boolean }) {
  const List = numbered ? 'ol' : 'ul'
  return (
    <div>
      {title && <p className="text-xs font-semibold uppercase tracking-wide text-gray-600">{title}</p>}
      <List className={`${numbered ? 'list-decimal' : 'list-disc'} ml-5 space-y-0.5`}>
        {items.map((x) => <li key={x}>{x}</li>)}
      </List>
    </div>
  )
}
