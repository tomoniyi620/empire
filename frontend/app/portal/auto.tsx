'use client'
// Portal views for the Automobile business: car buyers, fleet clients (car owners) and fleet operators (vendors).
import { useState } from 'react'
import Link from 'next/link'
import { useQueryClient } from '@tanstack/react-query'
import { ChevronRight, FileText, Gauge } from 'lucide-react'
import toast from 'react-hot-toast'
import { errorMessage, fmtDate, fmtMoney } from '@/lib/ops'
import { recordOdometer, type Overview } from '@/lib/portal'
import PaidProofButton from './PaidProof'
import MarketingMaterials from './Materials'

/** A fleet operator types the car's odometer reading; due once a month, with the monthly payment. */
function OdometerEntry({ car }: { car: any }) {
  const qc = useQueryClient()
  const [km, setKm] = useState('')
  const [saving, setSaving] = useState(false)
  const last = car.last_odometer_km !== null && car.last_odometer_km !== undefined && car.last_odometer_km !== ''
  async function send() {
    const n = Number(km.replace(/[, ]/g, ''))
    if (!n || n <= 0) { toast.error('Type the odometer reading in km, as shown on the dashboard'); return }
    setSaving(true)
    try {
      await recordOdometer(car.fleet_car_id, n)
      toast.success('Odometer reading sent. Thank you.')
      setKm('')
      qc.invalidateQueries({ queryKey: ['portal-me'] })
    } catch (e) {
      toast.error(errorMessage(e, 'Could not send the reading'))
    } finally {
      setSaving(false)
    }
  }
  return (
    <div className={`mt-2 rounded-md border px-2.5 py-2 ${car.odometer_due ? 'border-amber-300 bg-amber-50' : 'border-gray-100 bg-gray-50'}`}>
      <div className="flex items-center gap-1.5 text-[11px] text-gray-700">
        <Gauge size={13} className="text-empire-navy" />
        {last ? <>Last odometer reading <b>{Number(car.last_odometer_km).toLocaleString('en-NG')} km</b> on {fmtDate(car.last_odometer_date)}</> : 'No odometer reading yet'}
        {car.odometer_due && <b className="text-amber-800"> · this month&apos;s reading is due</b>}
      </div>
      <div className="mt-1.5 flex gap-2">
        <input value={km} onChange={(e) => setKm(e.target.value)} inputMode="numeric" placeholder="Odometer today (km)"
          className="min-w-0 flex-1 border border-gray-200 rounded-md px-2.5 py-1.5 text-sm bg-white focus:outline-none focus:border-empire-gold" />
        <button type="button" onClick={send} disabled={saving || !km.trim()}
          className="shrink-0 bg-empire-navy text-white text-xs font-semibold rounded-md px-3 py-1.5 disabled:opacity-50">
          {saving ? 'Sending…' : 'Send reading'}
        </button>
      </div>
    </div>
  )
}

function Card({ title, children, note }: { title: string; children: React.ReactNode; note?: string }) {
  return (
    <section id={'p-' + title.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '')} data-portal-card={title} className="scroll-mt-20">
      <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy mb-2">{title}</h2>
      <div className="bg-white rounded-lg border border-gray-100">{children}</div>
      {note && <p className="text-[11px] text-gray-500 mt-1">{note}</p>}
    </section>
  )
}

function Row({ label, value }: { label: string; value: React.ReactNode }) {
  return (
    <div className="flex items-center justify-between gap-3 px-3 py-2 text-sm">
      <span className="text-gray-500">{label}</span>
      <span className="text-right text-empire-navy">{value}</span>
    </div>
  )
}

function Empty({ text }: { text: string }) {
  return <p className="px-3 py-3 text-sm text-gray-500">{text}</p>
}

/** "2026-11-30" or "Nov" → "November 2026" / "Nov". */
function monthName(v: any) {
  const s = String(v || '')
  if (!/^\d{4}-\d{2}/.test(s)) return s
  return new Date(`${s.slice(0, 7)}-01T00:00:00`).toLocaleDateString('en-NG', { month: 'long', year: 'numeric' })
}

function Tiles({ items }: { items: { label: string; value: number | null; alert?: boolean }[] }) {
  return (
    <div className="grid grid-cols-2 gap-2">
      {items.map((t) => (
        <div key={t.label} className={`rounded-lg border p-3 bg-white ${t.alert && (t.value ?? 0) > 0 ? 'border-red-200' : 'border-gray-100'}`}>
          <div className="text-[11px] text-gray-500 leading-tight">{t.label}</div>
          <div className={`mt-1 text-lg font-semibold ${t.alert && (t.value ?? 0) > 0 ? 'text-red-600' : 'text-empire-navy'}`}>
            {t.value == null ? <span className="text-sm text-gray-500 font-normal">To be confirmed</span> : fmtMoney(t.value)}</div>
        </div>
      ))}
    </div>
  )
}

/** Where to pay Empire Automobile, from the Automobile settings. */
function PayTo({ o, reference }: { o: Overview; reference: string }) {
  const st = o.settings || {}
  if (!st.accountNumber) return null
  return (
    <Card title="How to pay" note={`Use ${reference} as the payment reference so we can match your payment quickly.`}>
      <div className="divide-y divide-gray-100">
        <Row label="Bank" value={st.bankName} />
        <Row label="Account name" value={st.accountName} />
        <Row label="Account number" value={<b className="tabular-nums">{st.accountNumber}</b>} />
      </div>
    </Card>
  )
}

/* ---------------------------------------------------------------- car buyer */

export function AutoCustomer({ o }: { o: Overview }) {
  const cars: any[] = o.purchases || []
  const invoices: any[] = o.invoices || []
  const quotes: any[] = o.quotes || []
  const pays: any[] = o.payments || []
  // worked out on the server (Automobile Customers tab); the cars' balances if the customer row is missing
  const owed = o.profile?.balance_owed != null ? Number(o.profile.balance_owed) : cars.reduce((t, c) => t + Number(c.balance_due || 0), 0)
  // a car whose price is not entered yet has no balance to show (it would read as overpaid)
  const priced = (c: any) => Number(c.sale_price) > 0
  const unpriced = cars.some((c) => !priced(c))

  return (
    <>
      <Tiles items={[
        { label: 'Paid so far', value: pays.reduce((t, p) => t + Number(p.amount_received || 0), 0) },
        { label: 'Balance to pay', value: unpriced ? null : Math.max(0, owed), alert: true },
      ]} />

      <Card title="My cars">
        {cars.length === 0 ? <Empty text="No car purchases yet." /> : (
          <ul className="divide-y divide-gray-100">
            {cars.map((c, i) => (
              <li key={`${c.car_id}-${i}`} className="px-3 py-2.5 text-sm">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-empire-navy font-medium">{c.vehicle || c.car_id}</span>
                  <span className="text-[11px] text-gray-500 shrink-0">{fmtDate(c.sale_date)}</span>
                </div>
                <div className="text-[11px] text-gray-600">
                  {priced(c) ? <>Price {fmtMoney(c.sale_price)} · paid {fmtMoney(c.amount_received)} · <b className={Number(c.balance_due) > 0 ? 'text-red-600' : 'text-green-700'}>
                    {Number(c.balance_due) > 0 ? `balance ${fmtMoney(c.balance_due)}` : 'fully paid'}</b></>
                    : <>Paid {fmtMoney(c.amount_received)} · <b className="text-gray-600">price to be confirmed by Empire</b></>}
                </div>
              </li>
            ))}
          </ul>
        )}
      </Card>

      {invoices.length > 0 && (
        <Card title="Invoices">
          <ul className="divide-y divide-gray-100">
            {invoices.map((v) => (
              <li key={v.invoice_no} className="px-3 py-2.5 text-sm">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-empire-navy">{v.invoice_no} · {v.description || v.type}</span>
                  <span className="text-[11px] border rounded-full px-2 py-0.5 shrink-0">{v.status}</span>
                </div>
                <div className="text-[11px] text-gray-600">
                  {fmtDate(v.invoice_date)} · {fmtMoney(v.amount)}{Number(v.balance_due) > 0 ? ` · balance ${fmtMoney(v.balance_due)} due ${fmtDate(v.due_date)}` : ''}
                </div>
              </li>
            ))}
          </ul>
        </Card>
      )}

      {quotes.length > 0 && (
        <Card title="Quotes">
          <ul className="divide-y divide-gray-100">
            {quotes.map((q) => (
              <li key={q.quote_no} className="px-3 py-2.5 text-sm">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-empire-navy">{q.quote_no} · {q.description || q.car_id}</span>
                  <span className="text-[11px] border rounded-full px-2 py-0.5 shrink-0">{q.status}</span>
                </div>
                <div className="text-[11px] text-gray-600">{fmtDate(q.quote_date)} · {fmtMoney(q.total)} · valid until {fmtDate(q.valid_until)}</div>
              </li>
            ))}
          </ul>
        </Card>
      )}

      <Card title="My payments">
        {pays.length === 0 ? <Empty text="No payments recorded yet." /> : (
          <ul className="divide-y divide-gray-100">
            {pays.map((p, i) => (
              <li key={p.receipt_no || i} className="flex items-center justify-between gap-2 px-3 py-2.5 text-sm">
                <span className="min-w-0">
                  <span className="block text-empire-navy">{fmtMoney(p.amount_received)} · {p.payment_type || 'Payment'}</span>
                  <span className="block text-[11px] text-gray-500">{fmtDate(p.payment_date)} · {p.car_id}{p.receipt_no ? ` · receipt ${p.receipt_no}` : ''}</span>
                </span>
                <span className="text-[11px] text-gray-500 shrink-0">{p.payment_method}</span>
              </li>
            ))}
          </ul>
        )}
      </Card>

      {owed > 0 && <PayTo o={o} reference={cars.find((c) => Number(c.balance_due) > 0)?.car_id || o.partyName} />}
    </>
  )
}

/* ---------------------------------------------------------------- fleet client (car owner) */

export function AutoClient({ o }: { o: Overview }) {
  const cars: any[] = o.fleetCars || []
  const loans: any[] = o.loans || []
  const pays: any[] = o.payments || []
  const statements: any[] = o.statements || []
  const owedToYou = cars.reduce((t, c) => t + Number(c.still_owed_to_client || 0), 0)
  const loanBalance = loans.reduce((t, l) => t + Math.max(0, Number(l.balance || 0)), 0)

  return (
    <>
      <Tiles items={[
        { label: 'We still owe you', value: owedToYou },
        { label: 'You owe us (paid on your behalf)', value: loanBalance, alert: true },
      ]} />

      <Card title="Monthly statements" note="A statement appears here once we have checked and sent it to you.">
        {statements.length === 0 ? <Empty text="No statements yet." /> : (
          <ul className="divide-y divide-gray-100">
            {statements.map((s) => (
              <li key={s.statement_no}>
                <Link href={`/portal/statement/?m=${String(s.month).slice(0, 7)}`} className="flex items-center justify-between gap-2 px-3 py-2.5 text-sm">
                  <span className="flex items-center gap-2 min-w-0">
                    <FileText size={16} className="text-empire-gold-dark shrink-0" />
                    <span className="min-w-0">
                      <span className="block text-empire-navy">{monthName(s.month)}</span>
                      <span className="block text-[11px] text-gray-500">{s.statement_no} · owed to you {fmtMoney(s.owed_to_client)} · you owe us {fmtMoney(s.loan_balance)}</span>
                    </span>
                  </span>
                  <ChevronRight size={16} className="text-gray-400 shrink-0" />
                </Link>
              </li>
            ))}
          </ul>
        )}
      </Card>

      <Card title="My cars with Empire">
        {cars.length === 0 ? <Empty text="No cars under our management yet." /> : (
          <ul className="divide-y divide-gray-100">
            {cars.map((c) => (
              <li key={c.fleet_car_id} className="px-3 py-2.5 text-sm">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-empire-navy font-medium">{c.vehicle_year_make_model}{c.plate_number ? ` (${c.plate_number})` : ''}</span>
                  <span className="text-[11px] border rounded-full px-2 py-0.5 shrink-0">{c.status}</span>
                </div>
                <div className="text-[11px] text-gray-600">
                  {c.fleet_car_id}{c.operator_id ? ` · operator ${c.operator_id}` : ''} · since {fmtDate(c.start_date)} · your share so far {fmtMoney(c.client_share_due)} · paid to you {fmtMoney(c.paid_to_client)}
                  {Number(c.still_owed_to_client) > 0 && <> · <b>still owed {fmtMoney(c.still_owed_to_client)}</b></>}
                </div>
              </li>
            ))}
          </ul>
        )}
      </Card>

      {loans.length > 0 && (
        <Card title="Payments we made on your behalf">
          <ul className="divide-y divide-gray-100">
            {loans.map((l) => (
              <li key={l.loan_no} className="px-3 py-2.5 text-sm">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-empire-navy">{l.loan_no} · {l.purpose}</span>
                  <span className={`text-[11px] border rounded-full px-2 py-0.5 shrink-0 ${l.status === 'Behind' ? 'bg-red-50 text-red-700 border-red-200'
                    : l.status === 'Recovered' ? 'bg-green-50 text-green-700 border-green-200' : ''}`}>{l.status}</span>
                </div>
                <div className="text-[11px] text-gray-600">
                  Paid {fmtDate(l.date_given)}{l.fleet_car_id ? ` for ${l.fleet_car_id}` : ''}{l.description ? ` · ${l.description}` : ''}
                </div>
                <div className="text-[11px] text-gray-600">
                  To recover {fmtMoney(l.total_due)}{Number(l.monthly_instalment) > 0 ? ` at ${fmtMoney(l.monthly_instalment)} a month` : ''} · recovered {fmtMoney(l.repaid)} · <b>balance {fmtMoney(l.balance)}</b>
                  {Number(l.arrears) > 0 && <span className="text-red-600"> · behind by {fmtMoney(l.arrears)}</span>}
                </div>
              </li>
            ))}
          </ul>
        </Card>
      )}

      <Card title="Payments to me">
        {pays.length === 0 ? <Empty text="No payments yet." /> : (
          <ul className="divide-y divide-gray-100">
            {pays.map((p, i) => (
              <li key={p.voucher_no || i} className="px-3 py-2.5 text-sm">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-empire-navy">{fmtMoney(p.amount_paid_to_client)} for {p.for_month} · {p.fleet_car_id}</span>
                  <span className="text-[11px] text-gray-500 shrink-0">{fmtDate(p.date_paid)}</span>
                </div>
                <div className="text-[11px] text-gray-600">
                  {p.voucher_no}{Number(p.deductions) > 0 ? ` · deducted ${fmtMoney(p.deductions)}${p.deduction_details ? ` (${p.deduction_details})` : ''}` : ''}
                  {Number(p.loan_repayment) > 0 ? ` · recovered ${fmtMoney(p.loan_repayment)} for payment on your behalf (${p.loan_no})` : ''}
                </div>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </>
  )
}

/* ---------------------------------------------------------------- fleet operator (vendor) */

export function AutoVendor({ o }: { o: Overview }) {
  const cars: any[] = o.fleetCars || []
  const pays: any[] = o.payments || []
  const arrears = cars.reduce((t, c) => t + Math.max(0, Number(c.vendor_arrears || 0)), 0)
  const overdue = cars.filter((c) => Number(c.overdue_amount) > 0)
  const nextDue = cars.map((c) => c.next_due_date).filter(Boolean).sort()[0]

  return (
    <>
      <Tiles items={[
        { label: 'Paid to Empire so far', value: pays.reduce((t, p) => t + Number(p.amount_received || 0), 0) },
        { label: 'Due now (arrears)', value: arrears, alert: true },
      ]} />

      {overdue.length > 0 ? (
        <div className="rounded-lg border border-red-200 bg-red-50 px-3 py-2.5 text-sm text-red-800">
          <b>Payment overdue.</b> {overdue.map((c) => `${c.fleet_car_id}: ${fmtMoney(c.overdue_amount)} since ${fmtDate(c.overdue_since)}`).join(' · ')}.{' '}
          Please pay and <Link href="/portal/payments/" className="underline font-medium">send your proof of payment</Link>.
        </div>
      ) : nextDue ? (
        <div className="rounded-lg border border-gray-100 bg-white px-3 py-2.5 text-sm text-empire-navy">
          Next payment due <b>{fmtDate(nextDue)}</b>.
        </div>
      ) : null}

      <Card title="Cars you operate">
        {cars.length === 0 ? <Empty text="No cars assigned to you yet." /> : (
          <ul className="divide-y divide-gray-100">
            {cars.map((c) => (
              <li key={c.fleet_car_id} className="px-3 py-2.5 text-sm">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-empire-navy font-medium">{c.vehicle_year_make_model}{c.plate_number ? ` (${c.plate_number})` : ''}</span>
                  <span className="text-[11px] border rounded-full px-2 py-0.5 shrink-0">{c.status}</span>
                </div>
                <div className="text-[11px] text-gray-600">
                  {c.fleet_car_id} · {fmtMoney(c.monthly_rate_from_vendor)} a month since {fmtDate(c.start_date)}
                </div>
                {c.next_due_date && (
                  <div className="text-[11px] text-gray-600">Pay by day {c.payment_due_day || Number(String(c.start_date).slice(8, 10))} of each month · next due <b>{fmtDate(c.next_due_date)}</b></div>
                )}
                {Number(c.overdue_amount) > 0 && (
                  <div className="text-[11px] text-red-600 font-medium">Overdue {fmtMoney(c.overdue_amount)} since {fmtDate(c.overdue_since)}</div>
                )}
                <div className="text-[11px] text-gray-600">
                  Due so far {fmtMoney(c.expected_from_vendor)} · paid {fmtMoney(c.collected_from_vendor)}
                  {Number(c.vendor_arrears) > 0 && <b className="text-red-600"> · behind by {fmtMoney(c.vendor_arrears)}</b>}
                </div>
                {c.status !== 'Ended' && <OdometerEntry car={c} />}
              </li>
            ))}
          </ul>
        )}
      </Card>

      <Card title="My payments to Empire">
        {pays.length === 0 ? <Empty text="No payments recorded yet." /> : (
          <ul className="divide-y divide-gray-100">
            {pays.map((p, i) => (
              <li key={p.receipt_no || i} className="flex items-center justify-between gap-2 px-3 py-2.5 text-sm">
                <span className="min-w-0">
                  <span className="block text-empire-navy">{fmtMoney(p.amount_received)} for {p.for_month} · {p.fleet_car_id}</span>
                  <span className="block text-[11px] text-gray-500">{fmtDate(p.date_received)}{p.receipt_no ? ` · receipt ${p.receipt_no}` : ''}{p.reference ? ` · ref ${p.reference}` : ''}</span>
                </span>
                <span className="text-[11px] text-gray-500 shrink-0">{p.payment_method}</span>
              </li>
            ))}
          </ul>
        )}
      </Card>

      {arrears > 0 && <PayTo o={o} reference={cars.find((c) => Number(c.vendor_arrears) > 0)?.fleet_car_id || o.partyName} />}
    </>
  )
}

/* ---------------------------------------------------------------- Automobile marketer */

export function AutoMarketer({ o }: { o: Overview }) {
  const p = o.profile || {}
  const refs: any[] = o.referrals || []
  const pays: any[] = o.payments || []
  const waiting = (o.submissions || []).filter((s) => s.type === 'LEAD' && s.status === 'SUBMITTED')
  const profile = (o.submissions || []).find((s) => s.type === 'MARKETER_PROFILE')
  const link = 'flex items-center justify-between gap-2 px-3 py-3 text-sm text-empire-navy'

  return (
    <>
      <Tiles items={[
        { label: 'Commission agreed on closed deals', value: Number(p.commission_agreed || 0) },
        { label: 'Still owed to you', value: Number(p.balance_owed || 0) },
      ]} />
      <MarketingMaterials business="AUTO" />

      <Card title="To do">
        <div className="divide-y divide-gray-100">
          <Link href="/portal/form/?t=LEAD" className={link}>
            <span>Refer someone (car buyer, car owner or fleet operator)</span><ChevronRight size={16} className="text-gray-400" />
          </Link>
          <Link href={`/portal/form/?t=MARKETER_PROFILE${profile ? `&id=${profile.id}` : ''}`} className={link}>
            <span>
              <span className="block">My details and bank account</span>
              {!p.account_number && <span className="block text-[11px] text-red-600">Add your bank account so we can pay you</span>}
            </span>
            <ChevronRight size={16} className="text-gray-400" />
          </Link>
        </div>
      </Card>

      <Card title="My referrals" note={waiting.length ? `${waiting.length} sent, waiting for Empire to check.` : undefined}>
        {refs.length === 0 ? <Empty text="No referrals yet." /> : (
          <ul className="divide-y divide-gray-100">
            {refs.map((r) => (
              <li key={r.referral_no} className="px-3 py-2.5 text-sm">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-empire-navy">{r.person_name} · {r.interest || 'Referral'}</span>
                  <span className={`text-[11px] border rounded-full px-2 py-0.5 shrink-0 ${String(r.status).startsWith('Closed') ? 'bg-green-50 text-green-700 border-green-200'
                    : r.status === 'Lost' ? 'bg-gray-50 text-gray-500 border-gray-200' : ''}`}>{r.status}</span>
                </div>
                <div className="text-[11px] text-gray-600">
                  {r.referral_no} · {fmtDate(r.date)}
                  {Number(r.commission_agreed) > 0 && <> · commission {fmtMoney(r.commission_agreed)} · paid {fmtMoney(r.paid)}</>}
                  {Number(r.balance) > 0 && <b> · {fmtMoney(r.balance)} to come</b>}
                </div>
              </li>
            ))}
          </ul>
        )}
      </Card>

      <Card title="Payments to me">
        {pays.length === 0 ? <Empty text="No payments yet." /> : (
          <ul className="divide-y divide-gray-100">
            {pays.map((x, i) => (
              <li key={x.payment_no || i} className="flex items-center justify-between gap-2 px-3 py-2.5 text-sm">
                <span className="min-w-0">
                  <span className="block text-empire-navy">{fmtMoney(x.amount)}{x.referral_no ? ` · for ${x.referral_no}` : ''}</span>
                  <span className="block text-[11px] text-gray-500">{fmtDate(x.date_paid)} · {x.payment_no}{x.reference ? ` · ref ${x.reference}` : ''}</span>
                </span>
                <span className="flex items-center gap-2 shrink-0">
                  <span className="text-[11px] text-gray-500">{x.payment_method}</span>
                  {x.proof && <PaidProofButton no={x.payment_no} />}
                </span>
              </li>
            ))}
          </ul>
        )}
      </Card>
    </>
  )
}
