'use client'
import { useEffect } from 'react'
import { Plus, Trash2 } from 'lucide-react'
import { fmtDate, fmtMoney } from '@/lib/ops'
import type { Overview, PortalDoc, Submission } from '@/lib/portal'
import checklist from '@/lib/qaqc-checklist.json'
import { Check, DocUpload, Field, Section, inputCls } from '../ui'
import { APPLIANCES } from '@/lib/appliances'
import { LabelPhoto, MyAiUse, type LabelFields } from '@/components/LabelPhoto'

export interface FormProps {
  values: Record<string, any>
  set: (k: string, v: any) => void
  setAll: (v: Record<string, any>) => void
  locked: boolean
  o: Overview
  refKey: string | null
  docs: PortalDoc[]
  reloadDocs: () => void
  sub: Submission | null
}

const ID_TYPES = ['NIN slip', 'International passport', "Driver's licence", "Voter's card"]
const INCOME = ['Below ₦150,000', '₦150,000 to ₦300,000', '₦300,000 to ₦500,000', '₦500,000 to ₦1,000,000', 'Above ₦1,000,000']
const YES_NO = ['Yes', 'No']

function SignBlock({ values, set, locked, who = 'your' }: { values: Record<string, any>; set: (k: string, v: any) => void; locked: boolean; who?: string }) {
  return (
    <div className="grid grid-cols-2 gap-3">
      <Field label={`Type ${who} full name to sign`} name="signature_name" values={values} set={set} disabled={locked} required />
      <Field label="Date" name="signed_date" type="date" values={{ signed_date: values.signed_date || new Date().toISOString().slice(0, 10) }} set={set} disabled={locked} />
    </div>
  )
}

function NeedsDraft({ sub }: { sub: Submission | null }) {
  if (sub) return null
  return <p className="text-[11px] text-gray-500">Tap <b>Save draft</b> first, then you can attach photos.</p>
}

/* ================================================================ customer: finance application */

/** A guarantor's own Schedule D: their details and documents, filled in by the guarantor in their portal. */
export function GuarantorForm({ values, set, locked, docs, reloadDocs, o }: FormProps) {
  const F = (label: string, k: string, extra: Partial<Parameters<typeof Field>[0]> = {}) =>
    <Field label={label} name={k} values={values} set={set} disabled={locked} {...extra} />
  const g = (o.guarantee || {}) as Record<string, any>
  return (
    <>
      <Section title="What you are guaranteeing" hint="Agreement clause 5.7 and Schedule D. Empire may contact you to verify, and if the customer defaults, to collect.">
        <p className="text-sm text-gray-800">You are guarantor {g.guarantor_no || ''} for <b>{g.customer || 'the customer'}</b>{g.package ? `: ${g.package} solar system on finance` : ''}.</p>
        {g.financed ? (
          <ul className="text-sm text-gray-700 space-y-0.5">
            <li>Deposit (paid by the customer): {fmtMoney(g.deposit)}</li>
            <li>Amount financed: {fmtMoney(g.financed)}</li>
            <li>Monthly instalment: {fmtMoney(g.instalment)} for {g.term} months</li>
          </ul>
        ) : <p className="text-xs text-gray-500">The amounts show here once Empire has prepared the customer&apos;s quotation.</p>}
      </Section>
      <Section title="About you">
        {F('Full name', 'full_name', { required: true })}
        <div className="grid grid-cols-2 gap-3">
          {F('NIN', 'nin', { required: true, type: 'number' })}
          {F('BVN', 'bvn', { required: true, type: 'number' })}
          {F('ID type', 'id_type', { required: true, options: ID_TYPES })}
          {F('ID number', 'id_number', { required: true })}
          {F('Phone', 'phone', { required: true, type: 'tel' })}
          {F('Alternative phone', 'alt_phone', { type: 'tel' })}
          {F('WhatsApp', 'whatsapp', { type: 'tel' })}
          {F('Email', 'email', { type: 'email' })}
        </div>
        {F('Home address (with landmark)', 'address', { required: true, type: 'textarea' })}
      </Section>
      <Section title="Employment or business">
        <div className="grid grid-cols-2 gap-3">
          {F('Occupation / job title', 'occupation', { required: true })}
          {F('Employer or business', 'employer')}
          {F('Length of employment', 'employment_length')}
          {F('Monthly net income', 'income', { options: INCOME })}
          {F('Salary bank', 'salary_bank')}
          {F('Business reg. no. (if self-employed)', 'business_reg')}
        </div>
        {F('Work address', 'work_address', { type: 'textarea' })}
      </Section>
      <Section title="You and the customer">
        <div className="grid grid-cols-2 gap-3">
          {F('Relationship to the customer', 'relationship', { required: true })}
          {F('Years you have known them', 'years_known', { type: 'number' })}
          {F('Related by blood, marriage, work or friendship?', 'related', { options: YES_NO })}
          {F('Can you confirm their workplace?', 'confirm_workplace', { options: YES_NO })}
          {F('Have they lived at their address 2+ years?', 'lived_2yrs', { options: ['Yes', 'No', 'Not sure'] })}
          {F('Do you own your residence?', 'owns_residence', { options: YES_NO })}
        </div>
      </Section>
      <Section title="Next of kin">
        <div className="grid grid-cols-2 gap-3">
          {F('Name', 'nok_name')}
          {F('Relationship', 'nok_relationship')}
          {F('Phone', 'nok_phone', { type: 'tel' })}
          {F('Address', 'nok_address')}
        </div>
      </Section>
      <Section title="Your documents (Schedule D, D6)" hint="PDF or clear photos, up to 10 MB each. Kept private: seen only by Empire's Finance team.">
        <DocUpload docType="ID" label="Government ID and NIN slip" docs={docs} onChange={reloadDocs} disabled={locked} required />
        <DocUpload docType="PROOF_OF_ADDRESS" label="Recent utility bill or proof of address" docs={docs} onChange={reloadDocs} disabled={locked} />
        <DocUpload docType="BANK_STATEMENT" label="3 months' bank statement" docs={docs} onChange={reloadDocs} disabled={locked} />
        <DocUpload docType="EMPLOYMENT_LETTER" label="Employment letter or business proof" docs={docs} onChange={reloadDocs} disabled={locked} />
        <p className="text-[11px] text-gray-500">You will also give Empire post-dated cheques covering the full balance of the finance. Empire verifies with your bank that your account balance covers them.</p>
      </Section>
      <Section title="Your consent (Schedule D, D7)">
        <Check name="consent" values={values} set={set} disabled={locked}
          label="I know the customer personally and agree to act as guarantor for this finance. I authorise Empire International Limited to contact me for verification and, if the customer defaults, for collection. The information above is true and complete, and I consent to Empire verifying my NIN, BVN, identity and employment and processing my data under the Nigeria Data Protection Act 2023." />
        <SignBlock values={values} set={set} locked={locked} />
      </Section>
    </>
  )
}

/** The customer names their 2 guarantors; each then fills in their own Schedule D in their own portal. */
function GuarantorNames({ values, set, locked }: Pick<FormProps, 'values' | 'set' | 'locked'>) {
  return (
    <Section title="Your 2 guarantors" hint="Each guarantor must agree to be named. Empire gives each one a login to fill in their own details and documents (Schedule D).">
      {[1, 2].map((n) => (
        <div key={n} className="grid grid-cols-2 gap-3">
          <Field label={`Guarantor ${n}: full name`} name={`g${n}_full_name`} values={values} set={set} disabled={locked} required />
          <Field label="Phone / WhatsApp" name={`g${n}_phone`} type="tel" values={values} set={set} disabled={locked} required />
          <Field label="Email" name={`g${n}_email`} type="email" values={values} set={set} disabled={locked} />
          <Field label="How they know you" name={`g${n}_relationship`} values={values} set={set} disabled={locked} required />
        </div>
      ))}
    </Section>
  )
}

export function FinanceApplication(p: FormProps) {
  const { values, set, locked, o, docs, reloadDocs } = p
  const F = (label: string, k: string, extra: Partial<Parameters<typeof Field>[0]> = {}) =>
    <Field label={label} name={k} values={values} set={set} disabled={locked} {...extra} />
  const prof = o.profile || {}
  const prefill = () => p.setAll({ full_name: prof.full_name, phone: prof.phone, whatsapp: prof.whatsapp, email: prof.email, address: prof.address_with_landmark, ...values })
  return (
    <>
      <p className="text-xs text-gray-600">
        Empire needs these details and documents before it can approve finance (Agreement clause 5.3 and 5.7). Your documents are kept private and seen only by Empire&apos;s Finance team.
      </p>
      {!locked && !values.full_name && prof.full_name && (
        <button type="button" onClick={prefill} className="text-xs underline text-empire-navy">Fill in my details from Empire&apos;s records</button>
      )}
      <Section title="About you">
        {F('Full name / company', 'full_name', { required: true })}
        <div className="grid grid-cols-2 gap-3">
          {F('Phone', 'phone', { required: true, type: 'tel' })}
          {F('WhatsApp', 'whatsapp', { type: 'tel' })}
          {F('Email', 'email', { type: 'email' })}
          {F('Date of birth', 'dob', { type: 'date' })}
          {F('ID type', 'id_type', { required: true, options: ID_TYPES })}
          {F('ID number', 'id_number', { required: true })}
          {F('NIN', 'nin', { type: 'number' })}
          {F('BVN', 'bvn', { required: true, type: 'number' })}
        </div>
        {F('Address where the system will be installed (with landmark)', 'address', { required: true, type: 'textarea' })}
        <div className="grid grid-cols-2 gap-3">
          {F('Do you own or rent it?', 'tenure', { options: ['Own', 'Rent'] })}
          {F('Landlord name and consent (if rented)', 'landlord_consent')}
        </div>
      </Section>
      <Section title="Employment">
        <div className="grid grid-cols-2 gap-3">
          {F('Occupation / job title', 'occupation')}
          {F('Employer', 'employer', { required: true })}
          {F('Length of employment', 'employment_length')}
          {F('Monthly net income', 'monthly_income', { required: true, options: INCOME })}
          {F('Salary bank', 'salary_bank')}
          {F('HR contact name', 'hr_name')}
          {F('HR contact phone', 'hr_phone', { type: 'tel' })}
          {F('HR email', 'hr_email', { type: 'email' })}
        </div>
        {F('Employer address', 'employer_address', { type: 'textarea' })}
      </Section>
      <Section title="Your order (Schedule B)">
        <div className="grid grid-cols-2 gap-3">
          {F('Package', 'package', { options: ['Starter (1 bed)', 'Standard (2 bed)', 'Premium (3 bed)', 'Heavy (4 bed)', 'Heavy (5 bed)', 'Basic Lite', 'Basic Plus', 'Basic Max', 'Custom'] })}
          {F('Payment method', 'payment_method', { options: ['Financed purchase', 'Cash purchase'] })}
          {F('Preferred instalment day (1-28)', 'due_day', { type: 'number' })}
          {F('Monitoring connection', 'monitoring', { options: ['WiFi', 'SIM'] })}
        </div>
      </Section>
      <Section title="Your documents" hint="PDF or clear photos, up to 10 MB each.">
        <DocUpload docType="ID" label="Valid ID (NIN slip, passport or driver's licence)" docs={docs} onChange={reloadDocs} disabled={locked} required />
        <DocUpload docType="BVN_SLIP" label="BVN printout (optional)" docs={docs} onChange={reloadDocs} disabled={locked} />
        <DocUpload docType="PROOF_OF_ADDRESS" label="Proof of address (lease, certified statement or utility bill under 3 months)" docs={docs} onChange={reloadDocs} disabled={locked} required />
        <DocUpload docType="BANK_STATEMENT" label="Certified bank statements, last 6 months, showing salary" docs={docs} onChange={reloadDocs} disabled={locked} required />
        <DocUpload docType="HR_LETTER" label="Letter from your employer's HR confirming employment and salary account" docs={docs} onChange={reloadDocs} disabled={locked} required />
        <DocUpload docType="STANDING_ORDER" label="Standing order: your bank's confirmation of the monthly standing order to Empire (you can add it later)" docs={docs} onChange={reloadDocs} disabled={locked} />
        <p className="text-[11px] text-gray-500">To buy on finance you also set up a monthly standing order with your bank for the instalments, pay at least 60% deposit plus VAT, and each guarantor gives post-dated cheques for the balance. Empire verifies each of these before approving.</p>
      </Section>
      <GuarantorNames values={values} set={set} locked={locked} />
      <Section title="Consent">
        <Check name="consent" values={values} set={set} disabled={locked}
          label="The information above is true. I consent to Empire verifying my identity, BVN and employment, contacting my employer and bank for this purpose, and processing my data under the Nigeria Data Protection Act 2023. I understand finance is subject to approval." />
        <SignBlock values={values} set={set} locked={locked} />
      </Section>
    </>
  )
}

/* ================================================================ customer: Schedule C */

function EquipmentTable({ rows }: { rows: any[] }) {
  return (
    <table className="w-full text-xs">
      <thead className="text-gray-500"><tr><th className="text-left py-1">Item</th><th className="text-left">Make / model</th><th className="text-left">Serial</th></tr></thead>
      <tbody>
        {rows.map((r, i) => (
          <tr key={i} className="border-t border-gray-100">
            <td className="py-1 pr-2">{r.category || r.item_code}</td>
            <td className="pr-2">{[r.make, r.model].filter(Boolean).join(' ')}</td>
            <td className="font-mono break-all">{r.serial}</td>
          </tr>
        ))}
      </tbody>
    </table>
  )
}

/** Equipment type from an item's category or description. */
const equipType = (txt: string) => (/panel|pv|module/i.test(txt) ? 'Solar panel' : /inverter/i.test(txt) ? 'Inverter'
  : /batter/i.test(txt) ? 'Battery' : 'Shut-off device')

/** The serialised units issued to this work order from Inventory, as Schedule C equipment lines. */
function issuedRows(wo: any): any[] {
  return (wo.issuedEquipment || []).map((i: any) => ({
    item_code: i.item_code || '', category: equipType(`${i.category} ${i.description}`),
    make: i.make_actual || '', model: i.model_actual || '', serial: i.serial_number || '',
  }))
}

/** Technician and customer details of a work order, shown at the top of the field forms. */
function JobParties({ wo, refKey }: { wo: any; refKey: string | null }) {
  return (
    <div className="grid gap-2 text-xs text-gray-700 sm:grid-cols-2">
      <div className="rounded bg-gray-50 p-2">
        <div className="text-[10px] uppercase tracking-wide text-gray-500">Customer</div>
        <div className="font-medium text-empire-navy">{wo.customer || '—'}</div>
        <div>{[wo.customer_phone, wo.customer_email].filter(Boolean).join(' · ')}</div>
        <div>{wo.site_address}</div>
      </div>
      <div className="rounded bg-gray-50 p-2">
        <div className="text-[10px] uppercase tracking-wide text-gray-500">Technician</div>
        <div className="font-medium text-empire-navy">{wo.technician || '—'}{wo.technician_id ? ` (${wo.technician_id})` : ''}</div>
        <div>{[wo.technician_company, wo.technician_phone].filter(Boolean).join(' · ')}</div>
        <div>{wo.package} · {refKey}{wo.equipment_issued_on ? ` · equipment issued ${fmtDate(wo.equipment_issued_on)}` : ''}</div>
      </div>
    </div>
  )
}

export function CustomerScheduleC({ values, set, locked, o, refKey }: FormProps) {
  const wo = (o.workOrders || []).find((w: any) => w.wo_no === refKey)
  if (!wo) return <p className="text-sm text-gray-600">Work order not found.</p>
  return (
    <>
      <Section title="Installed equipment" hint={`Recorded by the technician on ${fmtDate(wo.installationDate)}`}>
        {wo.installedEquipment ? <EquipmentTable rows={wo.installedEquipment} /> : <p className="text-sm text-gray-500">The technician has not sent the record yet.</p>}
      </Section>
      <Section title="Your confirmation">
        <Check name="agree_installed" values={values} set={set} disabled={locked}
          label={`The package was delivered, installed and tested at my premises on ${fmtDate(wo.installationDate)} and is working, and the equipment above is what was installed.`} />
        <Check name="agree_access" values={values} set={set} disabled={locked}
          label="I have read and agree to the Access Rights in clause 9 (including remote monitoring, the remote shut-off device and suspension) and the suspension and repossession terms in clauses 12 and 13." />
        <Field label="Anything not working or missing? (optional)" name="comments" type="textarea" values={values} set={set} disabled={locked} />
        <SignBlock values={values} set={set} locked={locked} />
      </Section>
    </>
  )
}

/* ================================================================ technician: MOU */

export function MouAcceptance({ values, set, locked }: FormProps) {
  return (
    <>
      <Section title="Read the MOU" hint="Technical installation services and staff training">
        <a href="/portal-docs/Empire_Technician_MOU.pdf" target="_blank" rel="noreferrer" className="block text-center border border-gray-300 rounded-md py-2.5 text-sm text-empire-navy">
          Open the Memorandum of Understanding (PDF)
        </a>
      </Section>
      <Section title="Your details (clause 1.2)">
        <Field label="Name" name="full_name" values={values} set={set} disabled={locked} required />
        <div className="grid grid-cols-2 gap-3">
          <Field label="Individual or company" name="entity_type" options={['Individual', 'Company']} values={values} set={set} disabled={locked} />
          <Field label="Company name (if any)" name="company" values={values} set={set} disabled={locked} />
          <Field label="RC or business reg. no." name="rc_number" values={values} set={set} disabled={locked} />
          <Field label="Phone" name="phone" type="tel" values={values} set={set} disabled={locked} required />
          <Field label="Email" name="email" type="email" values={values} set={set} disabled={locked} />
        </div>
        <Field label="Address" name="address" type="textarea" values={values} set={set} disabled={locked} />
        <Field label="Key personnel (Schedule A): names, roles, phone" name="personnel" type="textarea" values={values} set={set} disabled={locked} />
      </Section>
      <Section title="Acceptance">
        <Check name="agree" values={values} set={set} disabled={locked}
          label="I have read the MOU and agree to its terms, including confidentiality, non-solicitation, liability and the Work Order process. This electronic signature has the same effect as a signed copy (clause 23.8)." />
        <SignBlock values={values} set={set} locked={locked} />
      </Section>
    </>
  )
}

/* ================================================================ technician: QA/QC */

type Mark = { r?: 'PASS' | 'FAIL' | 'NA'; c?: string; m?: string; e?: string }

export function QaqcChecklist({ values, set, locked, o, refKey, docs, reloadDocs, sub }: FormProps) {
  const wo = (o.workOrders || []).find((w: any) => w.wo_no === refKey) || {}
  const checks: Record<string, Mark> = values.checks || {}
  const punch: any[] = values.punch || []
  const setMark = (id: string, patch: Mark) => set('checks', { ...checks, [id]: { ...checks[id], ...patch } })
  const basic = String(wo.package || '').startsWith('Basic')
  const sections = checklist as { no: number; title: string; measured: boolean; items: { id: string; text: string }[] }[]
  const total = sections.reduce((n, s) => n + s.items.length, 0)
  const done = Object.values(checks).filter((c) => c?.r).length

  // prefill from the work order: the technician as the team lead and the trainees already recorded
  useEffect(() => {
    if (locked) return
    const pre: Record<string, any> = {}
    if (!values.team && wo.technician) pre.team = wo.technician
    if (!values.trainees && wo.empire_trainees_on_site) pre.trainees = wo.empire_trainees_on_site
    if (!values.installation_date && wo.actual_completion) pre.installation_date = String(wo.actual_completion).slice(0, 10)
    if (!values.equipment && wo.issuedEquipment?.length) pre.equipment = issuedRows(wo)
    Object.entries(pre).forEach(([k, v]) => set(k, v))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [wo.wo_no])

  function markSectionNA(no: number) {
    const next = { ...checks }
    sections.find((s) => s.no === no)?.items.forEach((i) => { next[i.id] = { ...next[i.id], r: 'NA' } })
    set('checks', next)
  }

  return (
    <>
      <Section title="1. Job details">
        <JobParties wo={wo} refKey={refKey} />
        <div className="grid grid-cols-2 gap-3">
          <Field label="Installation date" name="installation_date" type="date" values={values} set={set} disabled={locked} required />
          <Field label="Weather on the day" name="weather" values={values} set={set} disabled={locked} />
        </div>
        <Field label="Lead technician and team" name="team" values={values} set={set} disabled={locked} />
        <Field label="Empire QA inspector" name="inspector" values={values} set={set} disabled={locked} />
        <Field label="Empire trainees on site (names)" name="trainees" values={values} set={set} disabled={locked} />
      </Section>

      <Section title="Serialised equipment on this job" hint="From the units issued to this work order. Check each nameplate matches.">
        {(values.equipment || []).length ? <EquipmentTable rows={values.equipment} />
          : <p className="text-xs text-gray-500">No serialised units have been issued to this work order yet.</p>}
      </Section>

      <p className="text-xs text-gray-600">{done} of {total} checks marked. Critical defects: stop and fix before energising.</p>

      {sections.map((s) => (
        <Section key={s.no} title={`${s.no}. ${s.title}`}>
          {s.no === 3 && basic && !locked && (
            <button type="button" onClick={() => markSectionNA(3)} className="text-xs underline text-empire-navy">Basic Series: mark all as N/A</button>
          )}
          <ul className="space-y-3">
            {s.items.map((it) => {
              const m = checks[it.id] || {}
              return (
                <li key={it.id} className="border-b border-gray-100 pb-2">
                  <div className="text-xs text-gray-800"><b>{it.id}</b> {it.text}</div>
                  <div className="flex gap-1.5 mt-1.5">
                    {(['PASS', 'FAIL', 'NA'] as const).map((r) => (
                      <button key={r} type="button" disabled={locked} onClick={() => setMark(it.id, { r })}
                        className={`flex-1 text-xs rounded border py-1.5 ${m.r === r
                          ? r === 'PASS' ? 'bg-green-600 text-white border-green-600' : r === 'FAIL' ? 'bg-red-600 text-white border-red-600' : 'bg-gray-600 text-white border-gray-600'
                          : 'bg-white border-gray-200 text-gray-600'}`}>
                        {r === 'PASS' ? '✓ Pass' : r === 'FAIL' ? '✗ Fail' : 'N/A'}
                      </button>
                    ))}
                  </div>
                  {s.measured && (
                    <div className="grid grid-cols-2 gap-2 mt-1.5">
                      <input placeholder="Expected" value={m.e || ''} disabled={locked} onChange={(e) => setMark(it.id, { e: e.target.value })} className={inputCls} />
                      <input placeholder="Measured" value={m.m || ''} disabled={locked} onChange={(e) => setMark(it.id, { m: e.target.value })} className={inputCls} />
                    </div>
                  )}
                  {(m.r === 'FAIL' || m.c) && (
                    <input placeholder="Comment" value={m.c || ''} disabled={locked} onChange={(e) => setMark(it.id, { c: e.target.value })} className={`${inputCls} mt-1.5`} />
                  )}
                </li>
              )
            })}
          </ul>
          {s.no === 2 && <Check name="hp1" values={values} set={set} disabled={locked} label="HP1: Site and equipment accepted before work starts" />}
          {s.no === 5 && <Check name="hp2" values={values} set={set} disabled={locked} label="HP2: Inspection complete before the system is energised" />}
          {s.no === 8 && <Check name="hp3" values={values} set={set} disabled={locked} label="HP3: Commissioning passed. System accepted for handover" />}
        </Section>
      ))}

      <Section title="11. Punch list (defects and follow-up)">
        {punch.map((r, i) => (
          <div key={i} className="border border-gray-100 rounded p-2 space-y-2">
            <input placeholder="Defect or issue" value={r.issue || ''} disabled={locked} className={inputCls}
              onChange={(e) => set('punch', punch.map((x, j) => j === i ? { ...x, issue: e.target.value } : x))} />
            <div className="grid grid-cols-2 gap-2">
              <select value={r.rating || ''} disabled={locked} className={inputCls}
                onChange={(e) => set('punch', punch.map((x, j) => j === i ? { ...x, rating: e.target.value } : x))}>
                <option value="">Rating</option><option>Critical</option><option>Major</option><option>Minor</option>
              </select>
              <input type="date" value={r.due || ''} disabled={locked} className={inputCls}
                onChange={(e) => set('punch', punch.map((x, j) => j === i ? { ...x, due: e.target.value } : x))} />
            </div>
            <input placeholder="Action needed / owner" value={r.action || ''} disabled={locked} className={inputCls}
              onChange={(e) => set('punch', punch.map((x, j) => j === i ? { ...x, action: e.target.value } : x))} />
            {!locked && <button type="button" onClick={() => set('punch', punch.filter((_, j) => j !== i))} className="text-xs text-red-600">Remove</button>}
          </div>
        ))}
        {!locked && (
          <button type="button" onClick={() => set('punch', [...punch, {}])} className="flex items-center gap-1 text-xs border border-gray-300 rounded px-2 py-1 bg-white">
            <Plus size={13} /> Add defect
          </button>
        )}
      </Section>

      <Section title="Photos" hint="Name photos with the work order number. Include the array, inverter, batteries, nameplates and distribution board.">
        <NeedsDraft sub={sub} />
        {sub && <DocUpload docType="SITE_PHOTO" label="Site and nameplate photos" docs={docs.filter((d) => d.submissionId === sub.id)} submissionId={sub.id}
          onChange={reloadDocs} disabled={locked} accept="image/*,application/pdf" />}
      </Section>

      <Section title="12. Final result and sign-off">
        <Field label="Result" name="result" options={['Accepted', 'Accepted with punch list', 'Rejected']} values={values} set={set} disabled={locked} required
          hint="Accepted with punch list: all open items are Minor. Rejected: rework and re-inspect." />
        {values.result === 'Rejected' && <Field label="Re-inspection needed on" name="reinspect_date" type="date" values={values} set={set} disabled={locked} />}
        <Field label="Customer name (present at handover)" name="customer_name" values={values} set={set} disabled={locked} />
        <SignBlock values={values} set={set} locked={locked} who="the lead technician's" />
      </Section>
    </>
  )
}

/* ================================================================ technician: Schedule C installed equipment */

const HANDOVER = [
  ['c1', 'Panels, inverter and batteries installed and earthed to the manufacturers\' instructions'],
  ['c2', 'DC and AC breakers, surge protectors, lightning arrester and earthing fitted and labelled'],
  ['c3', 'Shut-off device installed, connected and tested with Empire'],
  ['c4', 'Polarity, voltage, insulation and earth checks done'],
  ['c5', 'Battery charge and discharge, inverter load, solar charging and changeover tests passed'],
  ['c6', 'Customer shown how to use and switch off the system safely, and given the load guide'],
  ['c7', 'Nameplate and installation photographs taken; site cleaned; unused materials returned'],
]
const CATEGORIES = ['Solar panel', 'Inverter', 'Battery', 'Shut-off device']

export function InstallerScheduleC({ values, set, locked, o, refKey, docs, reloadDocs, sub }: FormProps) {
  const wo = (o.workOrders || []).find((w: any) => w.wo_no === refKey) || {}
  const rows: any[] = values.equipment || []
  const lineItems: any[] = (wo.lines || []).filter((l: any) => /panel|inverter|batter|shut|pv|module/i.test(`${l.category} ${l.description}`))
  const items = lineItems.length ? lineItems : (wo.lines || [])
  const setRow = (i: number, patch: any) => set('equipment', rows.map((r, j) => (j === i ? { ...r, ...patch } : r)))

  // equipment issued to the technician for this job (from Inventory) fills the list with make, model and serial
  useEffect(() => {
    if (!locked && rows.length === 0 && wo.issuedEquipment?.length) set('equipment', issuedRows(wo))
    if (!locked && !values.installation_date && wo.actual_completion) set('installation_date', String(wo.actual_completion).slice(0, 10))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [wo.wo_no])

  function addFromLines() {
    if (wo.issuedEquipment?.length) { set('equipment', issuedRows(wo)); return }
    const next: any[] = []
    for (const l of lineItems) {
      const qty = Math.min(Number(l.qty_required) || 1, 40)
      const cat = /panel|pv|module/i.test(`${l.category} ${l.description}`) ? 'Solar panel' : /inverter/i.test(`${l.category} ${l.description}`) ? 'Inverter'
        : /batter/i.test(`${l.category} ${l.description}`) ? 'Battery' : 'Shut-off device'
      for (let k = 0; k < qty; k++) next.push({ item_code: l.item_code, category: cat, make: '', model: '', serial: '' })
    }
    set('equipment', next)
  }

  return (
    <>
      <Section title="Job details">
        <JobParties wo={wo} refKey={refKey} />
        <Field label="Installation date" name="installation_date" type="date" values={values} set={set} disabled={locked} required />
      </Section>

      <Section title="Installed equipment" hint="One line per unit, with its serial number from the nameplate.">
        {!locked && rows.length === 0 && (lineItems.length > 0 || wo.issuedEquipment?.length > 0) && (
          <button type="button" onClick={addFromLines} className="w-full text-sm border border-gray-300 rounded-md py-2 bg-white text-empire-navy">
            Start from this work order&apos;s equipment list
          </button>
        )}
        {!locked && rows.length > 0 && wo.issuedEquipment?.length > 0 && (
          <button type="button" onClick={() => set('equipment', issuedRows(wo))} className="text-xs underline text-empire-navy">
            Reload the {wo.issuedEquipment.length} units issued to this job
          </button>
        )}
        {rows.map((r, i) => (
          <div key={i} className="border border-gray-100 rounded p-2 space-y-2">
            <div className="grid grid-cols-2 gap-2">
              <select value={r.category || ''} disabled={locked} onChange={(e) => setRow(i, { category: e.target.value })} className={inputCls}>
                <option value="">Type</option>
                {CATEGORIES.map((c) => <option key={c}>{c}</option>)}
              </select>
              <select value={r.item_code || ''} disabled={locked} onChange={(e) => setRow(i, { item_code: e.target.value })} className={inputCls}>
                <option value="">Item code</option>
                {items.map((l: any) => <option key={l.item_code} value={l.item_code}>{l.item_code} · {String(l.description || '').slice(0, 24)}</option>)}
              </select>
              <input placeholder="Make" value={r.make || ''} disabled={locked} onChange={(e) => setRow(i, { make: e.target.value })} className={inputCls} />
              <input placeholder="Model" value={r.model || ''} disabled={locked} onChange={(e) => setRow(i, { model: e.target.value })} className={inputCls} />
            </div>
            <div className="flex gap-2">
              <input placeholder="Serial number *" value={r.serial || ''} disabled={locked} onChange={(e) => setRow(i, { serial: e.target.value.trim() })}
                className={`${inputCls} font-mono`} autoCapitalize="characters" />
              {!locked && (
                <button type="button" onClick={() => set('equipment', rows.filter((_, j) => j !== i))} className="px-2 text-gray-400" aria-label="Remove"><Trash2 size={16} /></button>
              )}
            </div>
          </div>
        ))}
        {!locked && (
          <button type="button" onClick={() => set('equipment', [...rows, { category: '', item_code: '', make: '', model: '', serial: '' }])}
            className="flex items-center gap-1 text-xs border border-gray-300 rounded px-2 py-1 bg-white">
            <Plus size={13} /> Add unit
          </button>
        )}
      </Section>

      <Section title="Commissioning and handover">
        {HANDOVER.map(([k, label]) => <Check key={k} name={k} values={values} set={set} disabled={locked} label={label} />)}
      </Section>

      <Section title="Nameplate photos">
        <NeedsDraft sub={sub} />
        {sub && <DocUpload docType="NAMEPLATE_PHOTO" label="Photos of each nameplate / serial label" docs={docs.filter((d) => d.submissionId === sub.id)}
          submissionId={sub.id} onChange={reloadDocs} disabled={locked} accept="image/*,application/pdf" />}
      </Section>

      <Section title="Sign-off" hint="After Empire receives this, the customer signs their part of Schedule C in their portal.">
        <SignBlock values={values} set={set} locked={locked} who="the technician's" />
      </Section>
    </>
  )
}

/* ================================================================ supplier: PO confirmation */

export function PoConfirmation({ values, set, locked, o, refKey, docs, reloadDocs, sub }: FormProps) {
  const po = (o.purchaseOrders || []).find((x: any) => x.po_no === refKey) || {}
  return (
    <>
      <Section title={`Order ${refKey}`} hint={`Ordered ${fmtDate(po.po_date)} · requested delivery ${fmtDate(po.expected_delivery)}`}>
        <ul className="text-xs space-y-1">
          {(po.lines || []).map((l: any, i: number) => (
            <li key={i} className="flex justify-between gap-2">
              <span>{l.description || l.item_code} × {l.qty_ordered} @ {fmtMoney(l.unit_cost_used)}</span>
              <span className="shrink-0">{fmtMoney(l.line_total_incl_vat)}</span>
            </li>
          ))}
        </ul>
        <div className="flex justify-between text-sm font-medium border-t border-gray-100 pt-2">
          <span>Total incl. VAT</span><span>{fmtMoney(po.total_incl_vat)}</span>
        </div>
        <p className="text-[11px] text-gray-500">
          Terms: {Math.round(Number(o.settings?.supplierDepositPct ?? 0.7) * 100) || 70}% deposit on release; balance on credit as agreed.
        </p>
      </Section>
      <Section title="Your confirmation">
        <Field label="Do you accept this order?" name="accepted" options={['Yes', 'No']} values={values} set={set} disabled={locked} required />
        {values.accepted === 'Yes' && <Field label="Delivery date you can meet" name="expected_delivery" type="date" values={values} set={set} disabled={locked} required />}
        <Field label="Note (stock, substitutes, delivery details)" name="note" type="textarea" values={values} set={set} disabled={locked} />
        <NeedsDraft sub={sub} />
        {sub && <DocUpload docType="SUPPLIER_INVOICE" label="Pro-forma invoice or delivery note (optional)" docs={docs.filter((d) => d.submissionId === sub.id)}
          submissionId={sub.id} onChange={reloadDocs} disabled={locked} />}
        <SignBlock values={values} set={set} locked={locked} />
      </Section>
    </>
  )
}

/* ================================================================ marketer */

export function MarketerProfile({ values, set, locked, o, setAll }: FormProps) {
  const p = o.profile || {}
  return (
    <>
      {!locked && !values.phone && p.phone && (
        <button type="button" onClick={() => setAll({ phone: p.phone, email: p.email, bank_name: p.bank_name, account_name: p.account_name, account_no: p.account_no ?? p.account_number, address: p.address, ...values })}
          className="text-xs underline text-empire-navy">Start from Empire&apos;s records</button>
      )}
      <Section title="Contact">
        <div className="grid grid-cols-2 gap-3">
          <Field label="Phone / WhatsApp" name="phone" type="tel" values={values} set={set} disabled={locked} required />
          <Field label="Email" name="email" type="email" values={values} set={set} disabled={locked} />
        </div>
        <Field label="Address" name="address" type="textarea" values={values} set={set} disabled={locked} />
      </Section>
      <Section title="Bank account for commission" hint="Commission is paid only to an account in your own name.">
        <Field label="Bank" name="bank_name" values={values} set={set} disabled={locked} required />
        <div className="grid grid-cols-2 gap-3">
          <Field label="Account name" name="account_name" values={values} set={set} disabled={locked} required />
          <Field label="Account number (10 digits)" name="account_no" type="number" values={values} set={set} disabled={locked} required />
        </div>
      </Section>
    </>
  )
}

/** What an Automobile marketer's referral is looking for (Automobile Marketer referrals tab). */
const AUTO_INTEREST = ['Buy a car', 'Fleet management (car owner)', 'Operate fleet cars (vendor)', 'Other']

function AutoLeadForm({ values, set, locked }: FormProps) {
  return (
    <>
      <Section title="Who did you refer?">
        <Field label="Name" name="lead_name" values={values} set={set} disabled={locked} required />
        <div className="grid grid-cols-2 gap-3">
          <Field label="Phone / WhatsApp" name="phone" type="tel" values={values} set={set} disabled={locked} required />
          <Field label="Email" name="email" type="email" values={values} set={set} disabled={locked} />
        </div>
        <Field label="Looking for" name="interest" values={values} set={set} disabled={locked} options={AUTO_INTEREST} required />
        <Field label="Details (car wanted, budget, best time to call)" name="notes" type="textarea" values={values} set={set} disabled={locked} />
        <Check name="consent" values={values} set={set} disabled={locked} label="This person agreed that Empire may contact them." />
      </Section>
      <p className="text-[11px] text-gray-500">Empire checks each referral. Your commission is agreed with you for each deal that closes and shows under My referrals.</p>
    </>
  )
}

export function LeadForm(props: FormProps) {
  if (props.o.role === 'AUTO_MARKETER') return <AutoLeadForm {...props} />
  return <SolarLeadForm {...props} />
}

function SolarLeadForm(props: FormProps) {
  const { values, set, locked, o } = props
  const prices: Record<string, number> = o.packages || {}
  // a simulation from the solar needs simulator ("Attach to a new lead")
  useEffect(() => {
    if (locked || values.simulation) return
    try {
      const raw = sessionStorage.getItem('empire_lead_sim')
      if (raw) { set('simulation', JSON.parse(raw)); sessionStorage.removeItem('empire_lead_sim') }
    } catch { /* nothing attached */ }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [locked])
  const sim = values.simulation && typeof values.simulation === 'object' ? values.simulation : null
  return (
    <>
      {sim && (
        <div className="rounded-lg border border-emerald-200 bg-emerald-50 p-3 text-xs text-emerald-900 space-y-1.5">
          <p className="font-semibold">Solar energy audit attached</p>
          <p className="whitespace-pre-line">{String(sim.summary || '').split('\n').slice(1).join('\n')}</p>
          {!locked && <button type="button" onClick={() => set('simulation', null)} className="underline text-emerald-800">Remove it</button>}
        </div>
      )}
      <Section title="Who is interested?">
        <Field label="Name" name="lead_name" values={values} set={set} disabled={locked} required />
        <div className="grid grid-cols-2 gap-3">
          <Field label="Phone / WhatsApp" name="phone" type="tel" values={values} set={set} disabled={locked} required />
          <Field label="Email" name="email" type="email" values={values} set={set} disabled={locked} />
        </div>
        <Field label="Area or address (with landmark)" name="location_address" type="textarea" values={values} set={set} disabled={locked} />
        <Field label="Package of interest" name="package_interest" values={values} set={set} disabled={locked}
          options={[...Object.keys(prices), 'Custom']}
          hint={values.package_interest && prices[values.package_interest] ? `Cash price ${fmtMoney(prices[values.package_interest])} ${o.vatSuspended ? 'no VAT on solar equipment' : 'excl. VAT'}` : undefined} />
        <Field label="Notes (best time to call, building type, current power source)" name="notes" type="textarea" values={values} set={set} disabled={locked} />
        <Check name="consent" values={values} set={set} disabled={locked} label="This person agreed that Empire may contact them." />
      </Section>
      <p className="text-[11px] text-gray-500">Empire&apos;s Sales team checks each lead. Once approved it appears under My leads, and you earn commission when it becomes a sale.</p>
    </>
  )
}

/* ---------- Refer a marketer (solar marketers) ---------- */

export function MarketerReferralForm({ values, set, locked, o }: FormProps) {
  const pct = Number(o.overridePct ?? 0.0025)
  return (
    <>
      <Section title="Who would you like to bring in as a marketer?">
        <Field label="Full name" name="name" values={values} set={set} disabled={locked} required />
        <div className="grid grid-cols-2 gap-3">
          <Field label="Phone / WhatsApp" name="phone" type="tel" values={values} set={set} disabled={locked} required />
          <Field label="Email" name="email" type="email" values={values} set={set} disabled={locked} />
        </div>
        <Field label="Area they will cover" name="area" values={values} set={set} disabled={locked} />
        <Field label="Notes (how you know them, their experience)" name="notes" type="textarea" values={values} set={set} disabled={locked} />
        <Check name="consent" values={values} set={set} disabled={locked} label="This person wants to join Empire as a marketer and agreed that Empire may contact them." />
      </Section>
      <p className="text-[11px] text-gray-500">
        Empire&apos;s Sales team checks each one. Once approved they get their own marketer login. You then earn {`${+(pct * 100).toFixed(2)}%`} of
        the price (excl. VAT) of every sale they refer, as the customer pays. It is paid on top of their own commission, not taken from it.
      </p>
    </>
  )
}

/* ---------- Report a problem (customers) ---------- */

export function IssueReport({ values, set, locked, o, docs, reloadDocs, sub }: FormProps) {
  const equipment: any[] = o.equipment || []
  const problems: string[] = o.problems || []
  const photos = sub && locked ? docs.filter((d) => d.submissionId === sub.id) : docs.filter((d) => d.submissionId === null)
  return (
    <>
      {values.problem === 'Burning smell, sparks or overheating' && (
        <div className="rounded-md border border-red-200 bg-red-50 text-red-800 text-sm p-3">
          <b>Safety first:</b> switch off the inverter and the breaker, keep people away, and call 09066059936 now. Do not touch burnt cables.
        </div>
      )}
      <Section title="What is wrong?">
        <Field label="Problem" name="problem" values={values} set={set} disabled={locked} required options={problems} />
        <Field label="Describe it" name="details" type="textarea" values={values} set={set} disabled={locked} required
          placeholder="What happens, any error code on the inverter screen, what you have tried" />
        <Field label="When did it start?" name="started" type="date" values={values} set={set} disabled={locked} />
        {equipment.length > 0 && (
          <Field label="Which equipment? (if you know)" name="serial" values={values} set={set} disabled={locked}
            options={equipment.map((e) => e.serial_number)}
            hint={values.serial ? equipment.find((e) => e.serial_number === values.serial)?.description
              + (equipment.find((e) => e.serial_number === values.serial)?.warranty_status ? ` · warranty ${equipment.find((e) => e.serial_number === values.serial)?.warranty_status}` : '') : 'Leave blank if you are not sure. Serial numbers are on the label of each unit.'} />
        )}
        <Field label="Best time for a technician to visit" name="best_time" values={values} set={set} disabled={locked} placeholder="e.g. weekdays after 4pm" />
      </Section>
      <Section title="Photos (optional)" hint="A photo of the inverter screen, the error or the damage helps the technician come prepared.">
        <DocUpload docType="ISSUE_PHOTO" label="Photos" accept="image/*" docs={photos} onChange={reloadDocs} disabled={locked} />
      </Section>
      <p className="text-[11px] text-gray-500">Empire&apos;s Operations team gets this straight away and opens a warranty claim. You can follow it under My service requests, and message Empire any time.</p>
    </>
  )
}

/* ---------- Feedback (everyone) ---------- */

export function Stars({ name, values, set, disabled, label, required }: { name: string; values: Record<string, any>; set: (k: string, v: any) => void; disabled?: boolean; label: string; required?: boolean }) {
  const v = Number(values[name] || 0)
  const words = ['', 'Very poor', 'Poor', 'Okay', 'Good', 'Excellent']
  return (
    <div>
      <span className="block text-xs font-medium text-gray-700 mb-1">{label}{required && <span className="text-red-500"> *</span>}</span>
      <div className="flex items-center gap-1">
        {[1, 2, 3, 4, 5].map((n) => (
          <button key={n} type="button" disabled={disabled} onClick={() => set(name, String(n))} aria-label={`${n} star${n > 1 ? 's' : ''}`}
            className={`text-3xl leading-none px-0.5 ${n <= v ? 'text-empire-gold' : 'text-gray-300'}`}>★</button>
        ))}
        {v > 0 && <span className="ml-2 text-xs text-gray-600">{words[v]}</span>}
      </div>
    </div>
  )
}

export function FeedbackForm({ values, set, locked, o, refKey }: FormProps) {
  const wo = refKey ? (o.workOrders || []).find((w: any) => w.wo_no === refKey) : null
  // everyone outside the company (not employees) may be quoted on the website, with consent: the same rules as customers
  const isCustomer = !['STAFF', 'ADMIN', 'SUPER_ADMIN'].includes(String(o.role))
  const overall = wo ? 'Overall, how happy are you with your system?'
    : o.role === 'AUTO_CUSTOMER' ? 'Overall, how happy are you with your car and our service?'
    : o.role === 'AUTO_CLIENT' ? 'Overall, how happy are you with how we manage your car?'
    : 'Overall, how happy are you working with Empire?'
  return (
    <>
      <Section title={wo ? `Your installation (${wo.package || wo.wo_no})` : 'How are we doing?'}
        hint={wo ? `Completed ${fmtDate(wo.actual_completion)}${wo.technician ? ` · installed by ${wo.technician}` : ''}` : 'Tell Empire what is working and what we should do better.'}>
        <Stars label={overall} name="overall_rating" values={values} set={set} disabled={locked} required />
        {wo?.technician && <Stars label={`How did ${wo.technician} and the team do?`} name="technician_rating" values={values} set={set} disabled={locked} />}
        {isCustomer && <Field label="Would you recommend Empire to a friend?" name="would_recommend" values={values} set={set} disabled={locked} options={YES_NO} />}
        <Field label="Comments" name="comments" type="textarea" values={values} set={set} disabled={locked}
          placeholder={wo ? 'Neatness, timekeeping, explanation of the system, anything else' : 'Anything you want Empire to know'} />
        {isCustomer && (
          <Check name="website_consent" values={values} set={set} disabled={locked}
            label="Empire may show my rating and comments on its website, with my first name and the initial of my last name only (for example, Chinedu O.). I can ask for it to be removed at any time." />
        )}
      </Section>
      <p className="text-[11px] text-gray-500">Thank you. For anything that needs an answer, use Messages instead.</p>
    </>
  )
}

/* ================================================================ site assessment (technician or Sales / Operations staff) */

const SA = {
  property: ['Home', 'Business', 'School / church', 'Other'],
  roof: ['Concrete / flat', 'Long-span aluminium', 'Stone-coated', 'Asbestos', 'Ground mount', 'Other'],
  faces: ['South', 'East', 'West', 'North', 'Flat'],
  shading: ['None', 'Some', 'Heavy'],
  earthing: ['Good', 'Needs work', 'None', 'Not checked'],
  condition: ['Good', 'Fair', 'Faulty', 'No equipment'],
  visit: ['New installation', 'Audit only (existing system)'],
  verdict: ['Keep as is', 'Repair', 'Upgrade (add to it)', 'Replace'],
  invType: ['Hybrid', 'Off-grid', 'Grid-tie', 'UPS / inverter only'],
  invStatus: ['Working', 'Faulty', 'Not working', 'Alarm / error showing'],
  batType: ['Lithium / LiFePO4', 'Tubular', 'Gel / AGM', 'Lead-acid'],
  health: ['Good', 'Weak', 'Dead', 'Not checked'],
  panelCond: ['Good', 'Dirty', 'Cracked / damaged', 'Shaded'],
  safety: ['OK', 'Fault', 'None'],
}

type Audit = Record<string, any>
const n = (v: any) => Number(String(v ?? '').replace(/[^0-9.]/g, '')) || 0
const isLithium = (t: string) => /lithium|lifepo|li-ion/i.test(t || '')
/** Battery bank kWh: count × volts × Ah. */
export const auditBatteryKwh = (a: Audit) => {
  const b = a?.batteries || {}
  return n(b.volts) > 0 && n(b.ah) > 0 ? Math.round(Math.max(1, n(b.count)) * n(b.volts) * n(b.ah) / 10) / 100 : 0
}

function AuditSection({ values, set, locked, peak, daily, refKey }: { refKey?: string | null; values: Record<string, any>; set: (k: string, v: any) => void; locked?: boolean; peak: number; daily: number }) {
  const a: Audit = values.audit || {}
  const put = (group: string | null, k: string, v: any) => {
    const next: Audit = { ...a }
    if (group) next[group] = { ...(a[group] || {}), [k]: v }
    else next[k] = v
    set('audit', next)
    // the sizes it gives are what the customer already has
    const kva = n(next.inverter?.kva), kwh = auditBatteryKwh(next), pn = n(next.panels?.count)
    if (kva > 0) set('existing_inverter_kva', String(kva))
    if (kwh > 0) set('existing_battery_kwh', String(kwh))
    if (pn > 0) set('existing_panels', String(pn))
  }
  const fill = (group: string, map: Record<string, string>) => (f: LabelFields) => {
    let next: Audit = { ...a, [group]: { ...(a[group] || {}) } }
    for (const [from, to] of Object.entries(map)) if (f[from] !== undefined && f[from] !== '') next[group][to] = String(f[from])
    set('audit', next)
    const kva = n(next.inverter?.kva), kwh = auditBatteryKwh(next)
    if (kva > 0) set('existing_inverter_kva', String(kva))
    if (kwh > 0) set('existing_battery_kwh', String(kwh))
  }
  const txt = (group: string | null, k: string, label: string, numeric = false) => {
    const v = group ? a[group]?.[k] ?? '' : a[k] ?? ''
    return (
      <label className="block text-[11px] text-gray-500">{label}
        <input value={v} disabled={locked} inputMode={numeric ? 'decimal' : undefined}
          onChange={(e) => put(group, k, numeric ? e.target.value.replace(/[^0-9.]/g, '') : e.target.value)} className={inputCls} />
      </label>
    )
  }
  const sel = (group: string | null, k: string, label: string, opts: string[]) => (
    <label className="block text-[11px] text-gray-500">{label}
      <select value={group ? a[group]?.[k] ?? '' : a[k] ?? ''} disabled={locked} onChange={(e) => put(group, k, e.target.value)} className={inputCls}>
        <option value="">—</option>
        {opts.map((o) => <option key={o} value={o}>{o}</option>)}
      </select>
    </label>
  )
  const head = (t: string, photo?: React.ReactNode) => (
    <div className="flex items-center justify-between pt-2"><span className="text-xs font-semibold text-empire-navy">{t}</span>{photo}</div>
  )

  // the same sums the office sees (SolarAudit on the server)
  const kva = n(a.inverter?.kva), carries = kva * 800, kwh = auditBatteryKwh(a)
  let usable = kwh * (isLithium(a.batteries?.type) ? 0.9 : 0.5)
  if (a.batteries?.health === 'Weak') usable *= 0.6
  if (a.batteries?.health === 'Dead') usable = 0
  const pv = n(a.panels?.count) * n(a.panels?.watts) / 1000
  const unsafe = Object.entries({ dc_isolator: 'DC isolator', ac_breaker: 'AC breaker', surge: 'Surge protection', earth: 'Earthing', cables: 'Cables' })
    .filter(([k]) => a.safety?.[k] === 'Fault' || a.safety?.[k] === 'None').map(([, l]) => l)

  return (
    <Section title="3b. Audit of their existing system" hint="What they have, how it is working and what is unsafe. Use Photo of label to fill the details from the nameplate.">
      <div className="space-y-2">
        <div className="grid grid-cols-2 gap-2">
          {txt(null, 'installed_by', 'Installed by (company)')}
          {txt(null, 'installed_year', 'Year installed', true)}
        </div>

        {head('Inverter', <LabelPhoto assessment={refKey} kind="inverter" disabled={locked} onRead={(f) => {
          const kva = n(f.kva) || n(f.kva_from_kw) || (n(f.watts) > 0 ? Math.round(n(f.watts) / 100) / 10 : 0)
          fill('inverter', { make: 'make', model: 'model', serial: 'serial', inverter_type: 'type', kva: 'kva' })(kva > 0 ? { ...f, kva } : f)
        }} />)}
        <div className="grid grid-cols-2 gap-2">
          {txt('inverter', 'make', 'Make')}
          {txt('inverter', 'model', 'Model')}
          {txt('inverter', 'kva', 'Size (kVA)', true)}
          {sel('inverter', 'type', 'Type', SA.invType)}
          {txt('inverter', 'serial', 'Serial number')}
          {sel('inverter', 'status', 'Working?', SA.invStatus)}
        </div>

        {head('Batteries', <LabelPhoto assessment={refKey} kind="battery" disabled={locked} onRead={fill('batteries', { make: 'make', model: 'model', volts: 'volts', ah: 'ah', battery_type: 'type' })} />)}
        <div className="grid grid-cols-2 gap-2">
          {sel('batteries', 'type', 'Type', SA.batType)}
          {txt('batteries', 'make', 'Make')}
          {txt('batteries', 'count', 'How many', true)}
          {txt('batteries', 'volts', 'Volts each', true)}
          {txt('batteries', 'ah', 'Amp-hours (Ah) each', true)}
          {txt('batteries', 'bank_volts', 'Bank voltage (e.g. 24, 48)', true)}
          {txt('batteries', 'age_years', 'Age (years)', true)}
          {sel('batteries', 'health', 'Health', SA.health)}
        </div>

        {head('Panels', <LabelPhoto assessment={refKey} kind="panel" disabled={locked} onRead={fill('panels', { make: 'make', model: 'model', watts: 'watts' })} />)}
        <div className="grid grid-cols-2 gap-2">
          {txt('panels', 'make', 'Make')}
          {txt('panels', 'watts', 'Watts each', true)}
          {txt('panels', 'count', 'How many', true)}
          {sel('panels', 'condition', 'Condition', SA.panelCond)}
        </div>

        {head('Readings now (from the inverter screen)')}
        <div className="grid grid-cols-2 gap-2">
          {txt('readings', 'battery_pct', 'Battery %', true)}
          {txt('readings', 'battery_v', 'Battery volts', true)}
          {txt('readings', 'load_w', 'Load (W)', true)}
          {txt('readings', 'pv_w', 'Solar coming in (W)', true)}
          {txt('readings', 'daily_kwh', 'Solar made today (kWh)', true)}
        </div>

        {head('Safety')}
        <div className="grid grid-cols-2 gap-2">
          {sel('safety', 'dc_isolator', 'DC isolator', SA.safety)}
          {sel('safety', 'ac_breaker', 'AC breaker', SA.safety)}
          {sel('safety', 'surge', 'Surge protection', SA.safety)}
          {sel('safety', 'earth', 'Earthing', SA.safety)}
          {sel('safety', 'cables', 'Cables and lugs', SA.safety)}
        </div>

        <label className="block text-[11px] text-gray-500">What the customer says is wrong
          <textarea rows={2} value={a.problems || ''} disabled={locked} onChange={(e) => put(null, 'problems', e.target.value)} className={inputCls} />
        </label>

        {(kva > 0 || kwh > 0 || pv > 0 || unsafe.length > 0) && (
          <div className="rounded-md bg-empire-cream px-3 py-2 text-xs space-y-0.5">
            {kva > 0 && <div>Inverter carries about <b>{Math.round(carries).toLocaleString('en-NG')} W</b>
              {peak > 0 && (peak > carries ? <span className="text-red-600"> · too small for the {Math.round(peak).toLocaleString('en-NG')} W load</span> : <span className="text-green-700"> · OK for the load</span>)}</div>}
            {kwh > 0 && <div>Battery bank <b>{kwh} kWh</b>, about {usable.toFixed(1)} kWh usable{daily > 0 && usable > 0 ? `, ${(usable / daily * 24).toFixed(1)} hours of the day's use` : ''}</div>}
            {pv > 0 && <div>Panels <b>{+pv.toFixed(2)} kWp</b>, about {(pv * 4.5).toFixed(1)} kWh on a sunny day{daily > 0 && pv * 4.5 < daily * 0.8 ? <span className="text-red-600"> · not enough for the day</span> : ''}</div>}
            {unsafe.length > 0 && <div className="text-red-600">Unsafe: {unsafe.join(', ')}</div>}
          </div>
        )}

        <Field label="What to do with their system" name="audit_verdict" options={SA.verdict} values={values} set={set} disabled={locked}
          required={String(values.visit_type || '').startsWith('Audit')} />
        <label className="block text-[11px] text-gray-500">Recommendation for the customer
          <textarea rows={2} value={a.recommendation || ''} disabled={locked} onChange={(e) => put(null, 'recommendation', e.target.value)} className={inputCls}
            placeholder="e.g. replace the 4 tubular batteries with a 5 kWh lithium, add a surge protector" />
        </label>
      </div>
    </Section>
  )
}

type Load = { item: string; watts: string; qty: string; hours: string }

export function SiteAssessmentForm({ values, set, locked, o, refKey, docs, reloadDocs, sub }: FormProps) {
  const a = (o.assessments || []).find((x: any) => x.assessment_id === refKey) || {}
  const loads: Load[] = values.loads || []
  const setLoad = (i: number, patch: Partial<Load>) => set('loads', loads.map((l, j) => (j === i ? { ...l, ...patch } : l)))
  const peak = loads.reduce((n, l) => n + (Number(l.watts) || 0) * (Number(l.qty) || 1), 0)
  const daily = loads.reduce((n, l) => n + (Number(l.watts) || 0) * (Number(l.qty) || 1) * (Number(l.hours) || 0), 0) / 1000
  const auditOnly = String(values.visit_type || '').startsWith('Audit')
  const showAudit = auditOnly || !!values.audit || n(values.existing_inverter_kva) > 0 || n(values.existing_battery_kwh) > 0 || n(values.existing_panels) > 0
  const num = (k: string, label: string, hint?: string) => (
    <Field label={label} name={k} values={values} set={(kk, v) => set(kk, String(v).replace(/[^0-9.]/g, ''))} disabled={locked} hint={hint} />
  )

  // prefill from the booking (what the office already knows)
  useEffect(() => {
    if (locked) return
    const pre: Record<string, any> = {}
    for (const k of ['property_type', 'roof_type', 'roof_direction', 'shading', 'usable_roof_m2', 'cable_run_m', 'earthing', 'grid_hours_day',
      'generator_kva', 'existing_inverter_kva', 'existing_battery_kwh', 'existing_panels', 'existing_condition', 'visit_type', 'audit_verdict'])
      if ((values[k] ?? '') === '' && a[k] !== undefined && a[k] !== null && a[k] !== '') pre[k] = String(a[k])
    if (!values.audit && a.audit_json) { try { pre.audit = JSON.parse(a.audit_json) } catch { /* ignore */ } }
    if (!values.visit_type && !a.visit_type) pre.visit_type = SA.visit[0]
    if (!values.loads && a.load_list) { try { pre.loads = JSON.parse(a.load_list) } catch { /* ignore */ } }
    if (!values.loads && !pre.loads) pre.loads = [{ item: '', watts: '', qty: '1', hours: '' }]
    if (!values.date_done) pre.date_done = new Date().toISOString().slice(0, 10)
    Object.entries(pre).forEach(([k, v]) => set(k, v))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [a.assessment_id])

  return (
    <>
      <Section title="1. The customer">
        <div className="text-sm space-y-0.5">
          <div className="font-medium text-empire-navy">{a.customer_name || '—'}</div>
          {a.phone && <div className="text-xs text-gray-600">{a.phone}</div>}
          {(a.site_contact_name || a.site_contact_phone) && <div className="text-xs text-gray-600">Contact on site: {[a.site_contact_name, a.site_contact_phone].filter(Boolean).join(', ')}</div>}
          {a.site_address && <div className="text-xs text-gray-600">{a.site_address}</div>}
          {a.booked_for && <div className="text-[11px] text-gray-500">Booked for {fmtDate(a.booked_for)}{a.booked_time ? ` at ${a.booked_time}` : ''}</div>}
        </div>
        <Field label="Date of the assessment" name="date_done" type="date" values={values} set={set} disabled={locked} required />
        <Field label="Visit type" name="visit_type" options={SA.visit} values={values} set={set} disabled={locked} required
          hint={auditOnly ? 'A check of the system they already have (maintenance). The appliance list is optional.' : undefined} />
        {!locked && refKey && <MyAiUse />}
      </Section>

      <Section title="2. The site">
        <div className="grid grid-cols-2 gap-2">
          <Field label="Property" name="property_type" options={SA.property} values={values} set={set} disabled={locked} required />
          <Field label="Roof type" name="roof_type" options={SA.roof} values={values} set={set} disabled={locked} required />
          <Field label="Roof faces" name="roof_direction" options={SA.faces} values={values} set={set} disabled={locked} />
          <Field label="Shading on the roof" name="shading" options={SA.shading} values={values} set={set} disabled={locked} required />
          {num('usable_roof_m2', 'Usable roof space (m²)')}
          {num('cable_run_m', 'Cable run, roof to inverter (m)')}
          <Field label="Earthing" name="earthing" options={SA.earthing} values={values} set={set} disabled={locked} />
          {num('grid_hours_day', 'Grid power (hours a day)')}
          {num('generator_kva', 'Generator (kVA, 0 if none)')}
        </div>
        <div className="flex flex-wrap gap-2 pt-1">
          <LabelPhoto assessment={refKey} kind="generator" label="Photo of generator label" disabled={locked} onRead={(f) => {
            const kva = n(f.kva) || n(f.kva_from_kw)
            if (kva > 0) set('generator_kva', String(kva))
          }} />
          <LabelPhoto assessment={refKey} kind="meter" label="Photo of meter" disabled={locked} onRead={(f) => {
            const line = ['Meter', f.make, f.serial ? `no. ${f.serial}` : '', f.prepaid === 'Yes' ? '(prepaid)' : f.prepaid === 'No' ? '(postpaid)' : '', f.phase].filter(Boolean).join(' ')
            if (line !== 'Meter') set('notes', [values.notes, line].filter(Boolean).join('\n'))
          }} />
        </div>
      </Section>

      <Section title="3. What the customer already has" hint="Leave blank if nothing. Their equipment is used to size the system and is not sold to them again.">
        <div className="grid grid-cols-2 gap-2">
          {num('existing_inverter_kva', 'Inverter (kVA)', Number(values.existing_inverter_kva) > 100
            ? `That looks like watts. Type kVA: ${Number(values.existing_inverter_kva).toLocaleString()} W is about ${+(Number(values.existing_inverter_kva) / 1000).toFixed(2)} kVA.` : undefined)}
          {num('existing_battery_kwh', 'Battery (kWh)', Number(values.existing_battery_kwh) > 200
            ? `That looks like watt-hours. Type kWh: ${Number(values.existing_battery_kwh).toLocaleString()} Wh is ${+(Number(values.existing_battery_kwh) / 1000).toFixed(2)} kWh.` : undefined)}
          {num('existing_panels', 'Panels (how many)')}
          <Field label="Condition" name="existing_condition" options={SA.condition} values={values} set={set} disabled={locked} />
        </div>
        {!showAudit && !locked && (
          <button type="button" onClick={() => set('audit', { ...(values.audit || {}) , open: true })} className="text-xs text-empire-gold-dark underline">
            They have solar or an inverter: audit it
          </button>
        )}
      </Section>

      {showAudit && <AuditSection values={values} set={set} locked={locked} peak={peak} daily={daily} refKey={refKey} />}

      <Section title="4. Power needs" hint={`The appliances the customer wants to run on solar${auditOnly ? ' (optional on an audit: it shows whether their system carries the load)' : ''}. Pick one to fill in typical watts, or take a photo of its label, then adjust.`}>
        <div className="space-y-2">
          {loads.map((l, i) => (
            <div key={i} className="rounded-md border border-gray-100 p-2 space-y-1.5">
              <div className="flex gap-2">
                <input list="sa-appliances" value={l.item} disabled={locked} placeholder="Appliance"
                  onChange={(e) => {
                    const hit = APPLIANCES.find(([n]) => n === e.target.value)
                    setLoad(i, hit && !l.watts ? { item: e.target.value, watts: String(hit[1]), hours: String(hit[2]) } : { item: e.target.value })
                  }} className={`${inputCls} flex-1`} />
                <LabelPhoto assessment={refKey} kind="appliance" label="Label" disabled={locked} onRead={(f) => setLoad(i, {
                  ...(l.item ? {} : { item: String(f.item || [f.make, f.model].filter(Boolean).join(' ')) }),
                  ...(n(f.watts) > 0 ? { watts: String(Math.round(n(f.watts))) } : {}),
                  ...(!l.hours && f.item ? (() => { const hit = APPLIANCES.find(([nm]) => String(f.item).toLowerCase().includes(String(nm).toLowerCase())); return hit ? { hours: String(hit[2]) } : {} })() : {}),
                })} />
                {!locked && (
                  <button type="button" onClick={() => set('loads', loads.filter((_, j) => j !== i))} className="p-2 text-gray-400" aria-label="Remove">
                    <Trash2 size={16} />
                  </button>
                )}
              </div>
              <div className="grid grid-cols-3 gap-2">
                <label className="text-[11px] text-gray-500">Watts each
                  <input inputMode="decimal" value={l.watts} disabled={locked} onChange={(e) => setLoad(i, { watts: e.target.value.replace(/[^0-9.]/g, '') })} className={inputCls} />
                </label>
                <label className="text-[11px] text-gray-500">How many
                  <input inputMode="numeric" value={l.qty} disabled={locked} onChange={(e) => setLoad(i, { qty: e.target.value.replace(/[^0-9]/g, '') })} className={inputCls} />
                </label>
                <label className="text-[11px] text-gray-500">Hours a day
                  <input inputMode="decimal" value={l.hours} disabled={locked} onChange={(e) => setLoad(i, { hours: e.target.value.replace(/[^0-9.]/g, '') })} className={inputCls} />
                </label>
              </div>
            </div>
          ))}
          <datalist id="sa-appliances">{APPLIANCES.map(([n]) => <option key={n} value={n} />)}</datalist>
          {!locked && (
            <button type="button" onClick={() => set('loads', [...loads, { item: '', watts: '', qty: '1', hours: '' }])}
              className="flex items-center gap-1 text-xs text-empire-gold-dark"><Plus size={14} /> Add an appliance</button>
          )}
          <div className="grid grid-cols-2 gap-2 text-xs">
            <div className="rounded-md bg-empire-cream px-3 py-2"><div className="text-[10px] text-gray-500">Peak load (all on at once)</div><b>{Math.round(peak).toLocaleString('en-NG')} W</b></div>
            <div className="rounded-md bg-empire-cream px-3 py-2"><div className="text-[10px] text-gray-500">Energy used a day</div><b>{daily.toFixed(1)} kWh</b></div>
          </div>
        </div>
      </Section>

      <Section title="5. Photos and notes" hint="Roof, distribution board, meter and any existing equipment (nameplates).">
        <NeedsDraft sub={sub} />
        {sub && <DocUpload docType="SITE_PHOTO" label="Site photos" accept="image/*" camera docs={docs.filter((d) => d.submissionId === sub.id)} submissionId={sub.id}
          onChange={reloadDocs} disabled={locked} />}
        <label className="block">
          <span className="block text-xs font-medium text-gray-700 mb-1">Notes for the office and the installer</span>
          <textarea value={values.notes || ''} disabled={locked} onChange={(e) => set('notes', e.target.value)} rows={3} className={inputCls}
            placeholder="Access, ladder needed, where the inverter will go, customer's wishes…" />
        </label>
      </Section>
    </>
  )
}
