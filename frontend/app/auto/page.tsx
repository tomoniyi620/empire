'use client'
import TrainingVideos from '@/components/TrainingVideos'
import Link from 'next/link'
import { useQuery } from '@tanstack/react-query'
import { CalendarClock, ChevronRight, Download, FileBarChart } from 'lucide-react'
import { getMeta, getReport, getRows, fmtDate, fmtMoney, type OpsSheet, type ReportBlock } from '@/lib/ops'

/** Figures from the Automobile dashboard (worked out on the server), by the label they carry there. */
type Kpi = { label: string; from: string; money?: boolean; alert?: boolean; sheet: string }

const SECTIONS: { title: string; kpis: Kpi[] }[] = [
  {
    title: 'Car trading', kpis: [
      { label: 'Cars in showroom', from: 'Cars in showroom', sheet: 'Auto_Vehicles' },
      { label: 'Cars in transit', from: 'Cars in transit', sheet: 'Auto_Vehicles' },
      { label: 'Money tied up in unsold cars', from: 'Money tied up in unsold cars', money: true, sheet: 'Auto_Vehicles' },
      { label: 'Average days in stock', from: 'Average days in stock', sheet: 'Auto_Vehicles' },
      { label: 'Cars sold', from: 'Cars sold', sheet: 'Auto_Sales' },
      { label: 'Unpaid balances from buyers', from: 'Unpaid balances from buyers', money: true, alert: true, sheet: 'Auto_Sales' },
    ],
  },
  {
    title: 'Profit (all time)', kpis: [
      { label: 'Gross profit on car sales', from: 'Gross profit on car sales', money: true, sheet: 'Auto_Sales' },
      { label: "Fleet management fees (owners' cars)", from: "Fleet management fees (owners' cars)", money: true, sheet: 'Auto_Vendor_Payments' },
      { label: 'Hire income from company fleet cars', from: 'Hire income from company fleet cars', money: true, sheet: 'Auto_Vendor_Payments' },
      { label: 'General overheads excl. VAT', from: 'General overheads excl. VAT', money: true, sheet: 'Auto_Expenses' },
      { label: 'Net profit', from: 'Net profit', money: true, sheet: 'Auto_Sales' },
    ],
  },
  {
    title: 'Fleet management', kpis: [
      { label: 'Active fleet cars', from: 'Active fleet cars', sheet: 'Auto_Fleet_Cars' },
      { label: 'Vendor arrears', from: 'Vendor arrears', money: true, alert: true, sheet: 'Auto_Fleet_Cars' },
      { label: 'Fleet payments overdue', from: 'Fleet payments overdue', alert: true, sheet: 'Auto_Fleet_Cars' },
      { label: 'Payments due to clients', from: 'Payments due to clients', money: true, alert: true, sheet: 'Auto_Client_Payments' },
      { label: 'Management fees earned', from: 'Management fees earned', money: true, sheet: 'Auto_Fleet_Cars' },
    ],
  },
  {
    title: 'Loans', kpis: [
      { label: 'Outstanding loan balance', from: 'Outstanding loan balance', money: true, sheet: 'Auto_Loans' },
      { label: 'Monthly repayment commitment', from: 'Monthly repayment commitment', money: true, sheet: 'Auto_Loans' },
      { label: 'Loans overdue', from: 'Loans overdue', alert: true, sheet: 'Auto_Loans' },
      { label: 'Total repaid', from: 'Total repaid', money: true, sheet: 'Auto_Repayments' },
    ],
  },
]

const QUICK = ['Auto_Customers', 'Auto_Vehicles', 'Auto_Sales', 'Auto_Buyer_Payments', 'Auto_Expenses', 'Auto_Quotations', 'Auto_Invoices',
  'Auto_Vendor_Payments', 'Auto_Repayments']

export default function AutoHome() {
  const { data: meta } = useQuery({ queryKey: ['ops-meta'], queryFn: getMeta })
  const { data: dash, isLoading, isError } = useQuery({ queryKey: ['ops-report', 'auto_dashboard', '{}'], queryFn: () => getReport('auto_dashboard') })

  const values = new Map<string, any>()
  for (const b of (dash?.blocks || []) as ReportBlock[]) {
    if (b.type === 'kv') for (const it of b.items) if (!values.has(it.label)) values.set(it.label, it.value)
  }
  const sheetsByName = new Map<string, OpsSheet>((meta?.sheets || []).map((s): [string, OpsSheet] => [s.name, s]))
  // payments due to clients (car owners), by car and month: each opens a new payment to them, filled in
  const dueBlock = ((dash?.blocks || []) as ReportBlock[]).find((b) => b.type === 'table' && b.title === 'Payments due to clients')
  const clientsDue = dueBlock && dueBlock.type === 'table' ? dueBlock.rows : []
  const clientsDueTotal = clientsDue.reduce((t, r) => t + Number(r.owed || 0), 0)
  const canPayClients = !!sheetsByName.get('Auto_Client_Payments')?.canEdit
  const today = new Intl.DateTimeFormat('en-CA', { timeZone: 'Africa/Lagos' }).format(new Date())
  // one payment line recovers one payment made on their behalf: the first is filled in, any others are named in the notes
  const payLink = (r: Record<string, any>) => {
    const rec: { loan_no: string; amount: number }[] = Array.isArray(r.recover) ? r.recover : []
    const more = rec.slice(1).map((x) => `${x.loan_no} (${fmtMoney(x.amount)})`).join(', ')
    return `/auto/sheet/?s=Auto_Client_Payments&new=1&pf=${encodeURIComponent(JSON.stringify({
      date_paid: today, fleet_car_id: r.fleet_car_id, for_month: r.for_month, amount_paid_to_client: r.owed,
      ...(rec[0] ? { loan_no: rec[0].loan_no, loan_repayment: rec[0].amount } : {}),
      ...(more ? { notes: `Also recover ${more}: record each on its own payment line (amount paid 0).` } : {}),
    }))}`
  }
  const canFleet = sheetsByName.has('Auto_Fleet_Cars')
  const { data: fleet = [] } = useQuery({ queryKey: ['ops-rows', 'Auto_Fleet_Cars'], queryFn: () => getRows('Auto_Fleet_Cars'), enabled: canFleet })
  const late = fleet.filter((f) => Number(f.overdue_amount) > 0 && (!f.status || f.status === 'Active'))
    .sort((a, b) => String(a.overdue_since).localeCompare(String(b.overdue_since)))

  return (
    <div className="space-y-5">
      {isLoading && <p className="text-sm text-gray-500">Loading figures…</p>}
      {isError && <p className="text-sm text-red-600">Could not load the figures. Check your connection and try again.</p>}

      {late.length > 0 && (
        <section className="bg-white rounded-lg border border-red-200 p-3">
          <h2 className="text-sm font-semibold text-red-700 mb-1">Fleet payments overdue</h2>
          <p className="text-[11px] text-gray-500 mb-2">Operators with a portal login get a message at 6 pm on the due day. Call the others.</p>
          <ul className="divide-y divide-gray-100">
            {late.map((f) => (
              <li key={f._key} className="py-2 flex items-start justify-between gap-2 text-sm">
                <span className="min-w-0">
                  <span className="block text-empire-navy">{f.vendor_fleet_operator}</span>
                  <span className="block text-[11px] text-gray-500">{f.fleet_car_id} · {f.vehicle_year_make_model}{f.plate_number ? ` (${f.plate_number})` : ''} · since {fmtDate(f.overdue_since)}</span>
                </span>
                <b className="text-red-600 shrink-0">{fmtMoney(f.overdue_amount)}</b>
              </li>
            ))}
          </ul>
        </section>
      )}

      {clientsDue.length > 0 && (
        <section className="bg-white rounded-lg border border-amber-200 p-3">
          <div className="flex items-baseline justify-between gap-2 mb-1">
            <h2 className="text-sm font-semibold text-empire-navy">Payments due to clients</h2>
            <b className="text-amber-700 text-sm">{fmtMoney(clientsDueTotal)}</b>
          </div>
          <p className="text-[11px] text-gray-500 mb-2">
            Each month's share is due on the client's payment due day the month after, whether or not the vendor has paid:
            the monthly rate less our fee, less this month's instalments for payments made on their behalf.
            {canPayClients ? ' Tap Pay to record the payment: the car, month and amount are filled in.' : ''}
          </p>
          <ul className="divide-y divide-gray-100">
            {clientsDue.map((r) => (
              <li key={`${r.fleet_car_id}|${r.for_month}`} className="py-2 flex items-center justify-between gap-2 text-sm">
                <span className="min-w-0">
                  <span className="block text-empire-navy">{r.client || 'Client not named'}</span>
                  <span className="block text-[11px] text-gray-500">{r.fleet_car_id}{r.vehicle ? ` · ${r.vehicle}` : ''} · {r.for_month} · due {fmtDate(r.due_date)}</span>
                  {Number(r.instalments) > 0 && (
                    <span className="block text-[11px] text-gray-500">Share {fmtMoney(r.share)} less instalments {fmtMoney(r.instalments)}
                      {Array.isArray(r.recover) && r.recover.length ? ` (${r.recover.map((x: any) => x.loan_no).join(', ')})` : ''}</span>
                  )}
                </span>
                <span className="flex items-center gap-2 shrink-0">
                  <b className="text-empire-navy">{fmtMoney(r.owed)}</b>
                  {canPayClients && <Link href={payLink(r)} className="btn-navy px-3 py-1.5 text-xs">Pay</Link>}
                </span>
              </li>
            ))}
          </ul>
          <Link href="/auto/sheet/?s=Auto_Client_Payments" className="block text-center text-xs text-empire-navy underline mt-2">Open Payments to clients</Link>
        </section>
      )}

      {dash && SECTIONS.map((sec) => ({ ...sec, kpis: sec.kpis.filter((k) => values.has(k.from)) }))
        // staff do not get the profit and bank-loan figures: those tiles drop out
        .filter((sec) => sec.kpis.length > 0).map((sec) => (
        <section key={sec.title}>
          <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy mb-2">{sec.title}</h2>
          <div className="grid grid-cols-2 gap-2">
            {sec.kpis.map((k) => {
              const v = Number(values.get(k.from) ?? 0)
              const hot = k.alert && v > 0
              const neg = k.money && v < 0
              return (
                <Link key={k.label} href={`/auto/sheet/?s=${k.sheet}`}>
                  <div className={`rounded-lg border p-3 h-full bg-white ${hot ? 'border-red-200' : 'border-gray-100'}`}>
                    <div className="text-[11px] text-gray-500 leading-tight">{k.label}</div>
                    <div className={`mt-1 text-lg font-semibold ${hot || neg ? 'text-red-600' : 'text-empire-navy'}`}>
                      {k.money ? fmtMoney(v) : v.toLocaleString('en-NG')}
                    </div>
                  </div>
                </Link>
              )
            })}
          </div>
        </section>
      ))}

      <div className="grid grid-cols-2 gap-2">
        {sheetsByName.has('Auto_Loans') && <Link href="/auto/loans/" className="flex items-center justify-between bg-empire-navy text-white rounded-lg px-4 py-3">
          <span className="flex items-center gap-2 text-sm"><CalendarClock size={18} className="text-empire-gold" /> Loan schedule</span>
          <ChevronRight size={16} className="text-gray-300" />
        </Link>}
        <Link href="/auto/report/?r=auto_dashboard" className="flex items-center justify-between bg-empire-navy text-white rounded-lg px-4 py-3">
          <span className="flex items-center gap-2 text-sm"><FileBarChart size={18} className="text-empire-gold" /> Full dashboard</span>
          <ChevronRight size={16} className="text-gray-300" />
        </Link>
      </div>

      <TrainingVideos />

      {meta && (
        <section>
          <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy mb-2">Quick entry</h2>
          <div className="bg-white rounded-lg border border-gray-100 divide-y divide-gray-100">
            {QUICK.filter((n) => sheetsByName.has(n)).map((n) => (
              <Link key={n} href={`/auto/sheet/?s=${n}`} className="flex items-center justify-between px-4 py-3">
                <span className="text-sm text-empire-navy">{sheetsByName.get(n)!.title}</span>
                <ChevronRight size={16} className="text-gray-400" />
              </Link>
            ))}
          </div>
          <p className="text-xs text-gray-500 mt-2 flex items-center gap-1">
            <Download size={12} /> Each tab can be downloaded for Excel from its page.
          </p>
        </section>
      )}
    </div>
  )
}
