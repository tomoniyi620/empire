'use client'
import { Suspense, useState } from 'react'
import Link from 'next/link'
import { useRouter, useSearchParams } from 'next/navigation'
import { useAppBase } from '@/lib/appBase'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, FileText, Lock, MessageCircle } from 'lucide-react'
import toast from 'react-hot-toast'
import { errorMessage, fmtDate, getRows } from '@/lib/ops'
import NextStep, { type Saved } from '../../sheet/NextStep'
import { getAuthUser } from '@/lib/auth'
import { approveForm, deleteForm, getReview, openDoc, rejectForm, FORM_TITLES, ROLE_LABEL, STATUS_LABEL, STATUS_TONE, type NewLogin } from '@/lib/portal'
import checklist from '@/lib/qaqc-checklist.json'
import { confirmDelete } from '@/lib/confirm'

export default function ReviewPage() {
  return (
    <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}>
      <Review />
    </Suspense>
  )
}

const LABELS: Record<string, string> = {
  full_name: 'Full name', phone: 'Phone', whatsapp: 'WhatsApp', email: 'Email', dob: 'Date of birth', id_type: 'ID type', id_number: 'ID number',
  nin: 'NIN', bvn: 'BVN', address: 'Address', tenure: 'Own or rent', landlord_consent: 'Landlord consent', occupation: 'Occupation',
  employer: 'Employer', employment_length: 'Length of employment', monthly_income: 'Monthly net income', salary_bank: 'Salary bank',
  hr_name: 'HR contact', hr_phone: 'HR phone', hr_email: 'HR email', employer_address: 'Employer address', package: 'Package',
  payment_method: 'Payment method', due_day: 'Instalment day', monitoring: 'Monitoring', consent: 'Consent given', signature_name: 'Signed by',
  signed_date: 'Signed on', alt_phone: 'Alternative phone', work_address: 'Work address', income: 'Monthly net income',
  business_reg: 'Business reg. no.', relationship: 'Relationship', years_known: 'Years known', related: 'Related', confirm_workplace: 'Confirms workplace',
  lived_2yrs: 'Applicant at address 2+ years', owns_residence: 'Owns residence', nok_name: 'Next of kin', nok_relationship: 'NOK relationship',
  nok_phone: 'NOK phone', nok_address: 'NOK address', agree_installed: 'Confirms installation', agree_access: 'Agrees to access terms',
  comments: 'Comments', problem: 'Problem', details: 'Details', started: 'Started', best_time: 'Best time to visit', _claim_id: 'Warranty claim',
  overall_rating: 'Overall rating (out of 5)', technician_rating: 'Technician rating (out of 5)', would_recommend: 'Would recommend Empire', entity_type: 'Individual or company', company: 'Company', rc_number: 'RC / reg. no.', personnel: 'Key personnel',
  agree: 'Agrees to MOU', installation_date: 'Installation date', weather: 'Weather', team: 'Team', inspector: 'Empire QA inspector',
  trainees: 'Trainees', result: 'Result', reinspect_date: 'Re-inspect on', customer_name: 'Customer at handover', hp1: 'HP1 signed',
  hp2: 'HP2 signed', hp3: 'HP3 signed', accepted: 'Accepts order', expected_delivery: 'Delivery date', note: 'Note', bank_name: 'Bank',
  account_name: 'Account name', account_no: 'Account number', lead_name: 'Name', location_address: 'Area / address',
  package_interest: 'Package of interest', notes: 'Notes',
  c1: 'Installed and earthed', c2: 'Protection fitted and labelled', c3: 'Shut-off device tested', c4: 'Electrical checks done',
  c5: 'Load and charging tests passed', c6: 'Customer shown how to use', c7: 'Photos taken, site cleaned',
}

function show(v: any): string {
  if (v === true || v === 'true') return 'Yes'
  if (v === false || v === 'false') return 'No'
  if (v === null || v === undefined || v === '') return '—'
  if (/^\d{4}-\d{2}-\d{2}$/.test(String(v))) return fmtDate(v)
  return String(v)
}

function KV({ data, prefix = '', skip = [] as string[] }: { data: Record<string, any>; prefix?: string; skip?: string[] }) {
  const keys = Object.keys(data).filter((k) => k.startsWith(prefix) && !skip.includes(k) && typeof data[k] !== 'object'
    && !(prefix === '' && /^g[12]_/.test(k)))
  if (!keys.length) return null
  return (
    <dl className="divide-y divide-gray-100">
      {keys.map((k) => (
        <div key={k} className="flex justify-between gap-3 px-3 py-1.5 text-sm">
          <dt className="text-gray-500">{LABELS[k.slice(prefix.length)] || k.slice(prefix.length).replace(/_/g, ' ')}</dt>
          <dd className="text-right text-empire-navy break-words min-w-0">{show(data[k])}</dd>
        </div>
      ))}
    </dl>
  )
}

function Box({ title, children }: { title: string; children: React.ReactNode }) {
  return (
    <section>
      <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy mb-2">{title}</h2>
      <div className="bg-white rounded-lg border border-gray-100">{children}</div>
    </section>
  )
}

function Equipment({ rows }: { rows: any[] }) {
  return (
    <table className="w-full text-xs">
      <thead className="text-gray-500 bg-gray-50"><tr><th className="text-left px-3 py-1.5">Type / item</th><th className="text-left">Make / model</th><th className="text-left pr-3">Serial</th></tr></thead>
      <tbody>
        {rows.map((r, i) => (
          <tr key={i} className="border-t border-gray-100">
            <td className="px-3 py-1.5">{r.category}<div className="text-gray-400">{r.item_code || 'no item code'}</div></td>
            <td>{[r.make, r.model].filter(Boolean).join(' ') || '—'}</td>
            <td className="pr-3 font-mono break-all">{r.serial}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function Qaqc({ data }: { data: Record<string, any> }) {
  const checks: Record<string, any> = data.checks || {}
  const items = (checklist as any[]).flatMap((s) => s.items.map((i: any) => ({ ...i, section: s.title })))
  const fails = items.filter((i) => checks[i.id]?.r === 'FAIL')
  const missing = items.filter((i) => !checks[i.id]?.r)
  const pass = items.filter((i) => checks[i.id]?.r === 'PASS').length
  const na = items.filter((i) => checks[i.id]?.r === 'NA').length
  const measured = items.filter((i) => checks[i.id]?.m)
  return (
    <>
      <Box title="Checklist">
        <div className="px-3 py-2 text-sm">{pass} pass · <span className="text-red-600">{fails.length} fail</span> · {na} N/A{missing.length ? ` · ${missing.length} not marked` : ''}</div>
        {fails.length > 0 && (
          <ul className="border-t border-gray-100 divide-y divide-gray-100">
            {fails.map((i) => (
              <li key={i.id} className="px-3 py-2 text-xs"><b className="text-red-600">{i.id}</b> {i.text}{checks[i.id]?.c && <div className="text-gray-600 mt-0.5">Comment: {checks[i.id].c}</div>}</li>
            ))}
          </ul>
        )}
      </Box>
      {measured.length > 0 && (
        <Box title="Test readings (section 8)">
          <ul className="divide-y divide-gray-100">
            {measured.map((i) => (
              <li key={i.id} className="px-3 py-1.5 text-xs flex justify-between gap-2">
                <span>{i.id} {i.text.slice(0, 50)}</span>
                <span className="shrink-0">{checks[i.id].m}{checks[i.id].e ? ` (exp. ${checks[i.id].e})` : ''} · {checks[i.id].r}</span>
              </li>
            ))}
          </ul>
        </Box>
      )}
      {(data.punch || []).length > 0 && (
        <Box title="Punch list">
          <ul className="divide-y divide-gray-100">
            {data.punch.map((p: any, i: number) => (
              <li key={i} className="px-3 py-1.5 text-xs">{p.rating && <b>{p.rating}: </b>}{p.issue} {p.action && `→ ${p.action}`} {p.due && `(due ${fmtDate(p.due)})`}</li>
            ))}
          </ul>
        </Box>
      )}
    </>
  )
}

const EFFECT: Record<string, string> = {
  LEAD: 'Approving adds this person to Leads (source: Marketer referral, credited to the marketer).',
  MARKETER_REFERRAL: "Approving adds this person to Marketers with \"Brought in by\" set to the marketer who sent it, and creates their portal login. The recruiter then earns the override (Settings) on every sale the new marketer refers. You will see the temporary password once: give it to the new marketer.",
  MARKETER_PROFILE: "Approving copies the phone and bank details into the marketer's row in Marketers.",
  FINANCE_APPLICATION: "Approving verifies the customer's part: contact details and the 2 guarantors' names go into Customers, and the guarantors are on the Guarantors tab (make each a Guarantor login and send them the code). Check the documents and verify employment with the HR contact first (clause 5.4). A manager gives the final approval once both guarantors are verified too.",
  GUARANTOR_FORM: "Approving verifies this guarantor (Schedule D): check their ID, NIN, BVN and documents, and call them to confirm they agreed to be named. Once the customer and both guarantors are verified, a manager who did not verify them gives the final approval on the customer's row.",
  SCHEDULE_C_CUSTOMER: 'Approving sets Schedule C signed = Yes on the work order.',
  MOU_ACCEPTANCE: "Approving records the MOU acceptance on the technician's row.",
  QAQC: 'Approving sets the QC result on the work order, and status QC passed unless the result is Rejected.',
  SCHEDULE_C_INSTALLER: 'Approving marks each serial number as Installed in Inventory (adding units not yet in Inventory) and completes the work order. The customer can then sign their part.',
  PO_CONFIRMATION: 'Approving sets the delivery date on the purchase order and adds the supplier note.',
  ISSUE_REPORT: 'This problem is already logged in Warranty Claims. Acknowledge it once someone is handling it, then follow it up on the claim (technician, action, status).',
  FEEDBACK: 'Feedback is recorded in the Feedback tab automatically.',
}

/** What approving does for an Automobile marketer's forms. */
const AUTO_MARKETER_EFFECT: Record<string, string> = {
  LEAD: 'Approving adds this person to Marketer referrals (Automobile), with status New.',
  MARKETER_PROFILE: "Approving copies the phone, address and bank details into the marketer's row in Automobile Marketers.",
}

function Review() {
  const params = useSearchParams()
  const router = useRouter()
  const base = useAppBase()
  const qc = useQueryClient()
  const id = Number(params.get('id'))
  const { data: s, isLoading, isError, error, refetch } = useQuery({ queryKey: ['portal-review', id], queryFn: () => getReview(id), enabled: !!id })
  const [note, setNote] = useState('')
  const [busy, setBusy] = useState(false)
  const [newLogin, setNewLogin] = useState<NewLogin | null>(null)
  // QA/QC approved: the job's next steps (warranty register, first maintenance, feedback)
  const [next, setNext] = useState<Saved | null>(null)

  if (isLoading) return <p className="text-sm text-gray-500">Loading…</p>
  if (isError || !s) return <p className="text-sm text-red-600">{errorMessage(error, 'Could not open this form')}</p>
  const d = s.data || {}

  async function act(kind: 'approve' | 'reject') {
    if (kind === 'reject' && !note.trim()) { toast.error('Say what needs fixing, so they can correct it'); return }
    if (kind === 'approve' && !window.confirm(s!.type === 'ISSUE_REPORT' ? 'Mark this problem as acknowledged?' : `Approve this ${FORM_TITLES[s!.type].toLowerCase()}?`)) return
    setBusy(true)
    try {
      const res = kind === 'approve' ? await approveForm(s!.id, note) : await rejectForm(s!.id, note)
      toast.success(kind === 'approve' ? (res.resultNote || 'Approved') : 'Sent back')
      const nl = (res as { newLogin?: NewLogin }).newLogin
      if (kind === 'approve' && nl) setNewLogin(nl)
      await qc.invalidateQueries({ queryKey: ['portal-inbox'] })
      await qc.invalidateQueries({ queryKey: ['ops-rows'] })
      await qc.invalidateQueries({ queryKey: ['ops-dashboard'] })
      refetch()
      if (kind === 'approve' && s!.type === 'QAQC' && s!.refKey && String(s!.data?.result || '') !== 'Rejected') {
        try {
          const ref = s!.refKey.toLowerCase()
          const wo = (await getRows('Work_Orders')).find((r) => String(r.wo_no || r._key).toLowerCase() === ref)
          if (wo) setNext({ sheet: 'Work_Orders', key: wo._key, values: { ...wo, status: 'QC passed' }, isNew: false, before: { status: 'Completed' } })
        } catch { /* the approval is saved; the steps are only a shortcut */ }
      }
      if (kind === 'reject') router.push(`${base}/portal/`)
    } catch (err) {
      toast.error(errorMessage(err, 'Could not save'))
    } finally {
      setBusy(false)
    }
  }

  const superAdmin = getAuthUser()?.role === 'SUPER_ADMIN'
  async function remove() {
    if (!(await confirmDelete(`Delete this ${FORM_TITLES[s!.type].toLowerCase()} from ${s!.partyName} for good, with its documents?\n\nThis cannot be undone. It is recorded in the audit log.`, {}))) return
    setBusy(true)
    try {
      await deleteForm(s!.id)
      toast.success('Form deleted')
      await qc.invalidateQueries({ queryKey: ['portal-inbox'] })
      router.push(`${base}/portal/`)
    } catch (err) {
      toast.error(errorMessage(err, 'Could not delete'))
      setBusy(false)
    }
  }

  return (
    <div className="space-y-4 pb-4">
      <div className="flex items-center gap-2">
        <Link href={`${base}/portal/`} aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={20} /></Link>
        <div className="min-w-0">
          <h1 className="font-heading text-lg font-semibold text-empire-navy">{FORM_TITLES[s.type]}{s.refKey ? ` · ${s.refKey}` : ''}</h1>
          <p className="text-[11px] text-gray-500">{ROLE_LABEL[s.ownerRole]}: {s.partyName} · sent {fmtDate(s.submittedAt)}</p>
        </div>
      </div>

      <Link href={`${base}/messages/?u=${encodeURIComponent(s.ownerUsername)}`}
        className="flex items-center justify-center gap-2 border border-gray-200 bg-white rounded-md py-2 text-sm text-empire-navy">
        <MessageCircle size={15} /> Message {s.partyName}
      </Link>

      <div className={`rounded-md border p-3 text-sm ${STATUS_TONE[s.status]}`}>
        <div className="font-medium">{STATUS_LABEL[s.status]}</div>
        {s.reviewNote && <div className="text-xs mt-1">Note: {s.reviewNote}</div>}
        {s.resultNote && <div className="text-xs mt-1">Done: {s.resultNote}</div>}
        {s.reviewedBy && <div className="text-xs mt-1">By {s.reviewedBy} on {fmtDate(s.reviewedAt)}</div>}
      </div>

      {newLogin && (
        <div className="rounded-md border border-amber-300 bg-amber-50 p-3 text-sm text-amber-900 space-y-1">
          <div className="font-medium">New marketer login: give these to {newLogin.partyName || 'the new marketer'} (shown only now)</div>
          <div>Username: <b className="font-mono">{newLogin.username}</b></div>
          <div>Temporary password: <b className="font-mono">{newLogin.tempPassword}</b></div>
          {newLogin.signInCode && <div>Sign-in code: <b className="font-mono">{newLogin.signInCode}</b></div>}
          <div className="text-xs">They choose their own password the first time they log in.</div>
        </div>
      )}

      {s.type === 'FINANCE_APPLICATION' ? (
        <>
          <Box title="Applicant"><KV data={d} /></Box>
          <Box title="Guarantor 1"><KV data={d} prefix="g1_" /></Box>
          <Box title="Guarantor 2"><KV data={d} prefix="g2_" /></Box>
        </>
      ) : (
        <Box title="Details"><KV data={d} /></Box>
      )}
      {s.type === 'QAQC' && <Qaqc data={d} />}
      {s.type === 'SITE_ASSESSMENT' && Array.isArray(d.loads) && (
        <Box title="Power needs">
          <ul className="divide-y divide-gray-100">
            {d.loads.filter((l: any) => l && l.watts).map((l: any, i: number) => (
              <li key={i} className="flex justify-between gap-3 px-3 py-1.5 text-sm">
                <span className="text-gray-700">{l.item || 'Appliance'}</span>
                <span className="text-empire-navy">{l.qty || 1} × {l.watts} W · {l.hours || 0} h/day</span>
              </li>
            ))}
          </ul>
        </Box>
      )}
      {Array.isArray(d.equipment) && <Box title="Installed equipment"><Equipment rows={d.equipment} /></Box>}
      {s.type === 'SCHEDULE_C_CUSTOMER' && s.installerRecord?.equipment && (
        <Box title="Equipment the customer is confirming"><Equipment rows={s.installerRecord.equipment} /></Box>
      )}

      <Box title="Documents">
        {s.documentsHidden ? (
          <p className="px-3 py-3 text-sm text-gray-500 flex items-center gap-2"><Lock size={14} /> Only the responsible department can open these documents.</p>
        ) : (s.documents || []).length === 0 ? (
          <p className="px-3 py-3 text-sm text-gray-500">No documents attached.</p>
        ) : (
          <ul className="divide-y divide-gray-100">
            {(s.documents || []).map((doc) => (
              <li key={doc.id}>
                <button onClick={() => openDoc(doc.id).catch(() => toast.error('Could not open'))} className="w-full flex items-center justify-between gap-2 px-3 py-2.5 text-sm text-left">
                  <span className="flex items-center gap-2 min-w-0"><FileText size={15} className="shrink-0" /><span className="truncate">{doc.fileName}</span></span>
                  <span className="text-[11px] text-gray-500 shrink-0">{doc.docType.replace(/_/g, ' ').toLowerCase()}</span>
                </button>
              </li>
            ))}
          </ul>
        )}
      </Box>

      {s.status === 'SUBMITTED' && (
        <section className="bg-white rounded-lg border border-gray-100 p-3 space-y-3">
          <p className="text-xs text-gray-600">{(s.ownerRole === 'AUTO_MARKETER' && AUTO_MARKETER_EFFECT[s.type]) || EFFECT[s.type]}</p>
          <textarea rows={2} value={note} onChange={(e) => setNote(e.target.value)} placeholder="Note (required to send back)"
            className="w-full border border-gray-200 rounded-md px-3 py-2 text-sm" />
          <div className="flex gap-2">
            {s.type !== 'ISSUE_REPORT' && (
              <button onClick={() => act('reject')} disabled={busy} className="flex-1 border border-red-200 text-red-700 rounded-md py-2.5 text-sm">Send back</button>
            )}
            <button onClick={() => act('approve')} disabled={busy} className="flex-1 btn-gold py-2.5 text-sm">
              {busy ? 'Saving…' : s.type === 'ISSUE_REPORT' ? 'Acknowledge' : 'Approve'}
            </button>
          </div>
        </section>
      )}

      {next && <NextStep base={base} saved={next} onClose={() => setNext(null)} />}

      {superAdmin && (
        <button onClick={remove} disabled={busy} className="w-full border border-red-200 text-red-700 bg-white rounded-md py-2 text-sm">
          Delete this form (super admin)
        </button>
      )}
    </div>
  )
}
