'use client'
import { Printer } from 'lucide-react'
import { HOW_TO_GIVE_A_TALK, TOOLBOX_TALKS } from '@/lib/toolboxTalks'
import { ALWAYS_CHECK, PRE_TASKS } from '@/lib/preTask'

/** Every toolbox talk and pre-task checklist on one page, to read on a phone or print for the site file. */
export default function SafetyMaterialPage() {
  return (
    <div className="mx-auto max-w-3xl space-y-6 pb-10 text-sm text-gray-800 print:max-w-none print:text-[11px]">
      <div className="flex items-start justify-between gap-3">
        <div>
          <h1 className="text-xl font-bold text-empire-navy">Toolbox talks and pre-task checks</h1>
          <p className="text-gray-600">Read the talk at the start of the work, then do the pre-task check right before each task. Record both in HSE (Toolbox talks, Pre-task checks).</p>
        </div>
        <button type="button" onClick={() => window.print()} className="inline-flex shrink-0 items-center gap-1 rounded-md border px-3 py-1.5 text-sm print:hidden"><Printer size={15} /> Print</button>
      </div>

      <nav className="rounded-lg border bg-gray-50 p-3 print:hidden">
        <p className="font-semibold">Toolbox talks</p>
        <ul className="mt-1 grid gap-x-4 sm:grid-cols-2">
          {TOOLBOX_TALKS.map((t, i) => <li key={t.topic}><a className="text-empire-navy underline" href={`#tbt-${i}`}>{t.topic}</a></li>)}
        </ul>
        <p className="mt-2"><a className="font-semibold text-empire-navy underline" href="#pre-task">Pre-task checklists</a></p>
      </nav>

      <section>
        <h2 className="text-lg font-semibold">How to give a toolbox talk</h2>
        <ol className="ml-5 list-decimal">{HOW_TO_GIVE_A_TALK.map((x) => <li key={x}>{x}</li>)}</ol>
      </section>

      {TOOLBOX_TALKS.map((t, i) => (
        <section key={t.topic} id={`tbt-${i}`} className="break-inside-avoid rounded-lg border p-4">
          <h2 className="text-lg font-semibold text-emerald-900">Toolbox talk: {t.topic}</h2>
          <p className="mt-1 italic">{t.why}</p>
          <h3 className="mt-2 font-semibold">Key points</h3>
          <ol className="ml-5 list-decimal">{t.points.map((x) => <li key={x}>{x}</li>)}</ol>
          <div className="mt-2 grid gap-3 sm:grid-cols-2">
            <div><h3 className="font-semibold">Do</h3><ul className="ml-5 list-disc">{t.dos.map((x) => <li key={x}>{x}</li>)}</ul></div>
            <div><h3 className="font-semibold">Don&apos;t</h3><ul className="ml-5 list-disc">{t.donts.map((x) => <li key={x}>{x}</li>)}</ul></div>
          </div>
          <h3 className="mt-2 font-semibold">Ask the team</h3>
          <ul className="ml-5 list-disc">{t.ask.map((x) => <li key={x}>{x}</li>)}</ul>
          <p className="mt-3 text-xs text-gray-500">Date ______ Site ______ Led by ______ Attended (names and signatures) ____________________</p>
        </section>
      ))}

      <section id="pre-task" className="space-y-3">
        <h2 className="text-lg font-semibold">Pre-task checklists</h2>
        <p>Right before each task, at the spot. Tick every box; if one cannot be ticked, the task does not start until it is fixed.</p>
        <div className="break-inside-avoid rounded-lg border p-4">
          <h3 className="font-semibold text-sky-900">Every task</h3>
          <ul className="ml-1">{ALWAYS_CHECK.map((x) => <li key={x}>☐ {x}</li>)}</ul>
        </div>
        {PRE_TASKS.map((p) => (
          <div key={p.task} className="break-inside-avoid rounded-lg border p-4">
            <h3 className="font-semibold text-sky-900">{p.task}</h3>
            {p.permit && <p className="text-xs text-amber-800">Needs a permit to work: {p.permit}</p>}
            <ul className="ml-1">{p.checks.map((x) => <li key={x}>☐ {x}</li>)}</ul>
            <p className="mt-2 text-xs text-gray-500">Safe to start?  Yes ☐  No ☐   If No, what must be fixed ______________   Checked by ______ Date ______</p>
          </div>
        ))}
      </section>
    </div>
  )
}
