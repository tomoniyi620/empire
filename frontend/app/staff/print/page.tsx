'use client'
import { Suspense, useRef, useState, type ReactNode } from 'react'
import Link from 'next/link'
import { useSearchParams } from 'next/navigation'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft, Download, Loader2, Mail, MessageCircle, Printer, Send, Share2, X } from 'lucide-react'
import toast from 'react-hot-toast'
import { canShareFile, downloadFile, makePdf, shareFile, waNumber } from '@/lib/docPdf'
import { emailUrl } from '@/lib/share'
import RunningCostsBox from '@/components/ops/RunningCostsBox'
import { ALWAYS_VAT, vatSuspendedOn, errorMessage, fmtDate, fmtMoney, fmtReport, getMeta, getReport, getRows, getRunningCosts, paymentConfirmed, type OpsMeta, type OpsRow, type ReportBlock } from '@/lib/ops'
import { useSiteImages } from '@/lib/siteImages'
import api from '@/lib/api'
import { shareOrigin } from '@/lib/site'
import { auditLines } from '@/lib/solarAudit'
import Tagline, { TAGLINE } from '@/components/Tagline'

/**
 * Printable documents, laid out like the workbook's Quotation_Print, Invoice_Print, Receipt_Print,
 * PO_Print and WO_Print tabs: /staff/print/?doc=quote|invoice|receipt|po|wo&id=...
 * Built from rows the signed-in user can already see. Print, save as a PDF file, or send the PDF
 * to the customer / supplier / technician (WhatsApp, email or the phone's share sheet).
 */
export default function PrintPage() {
  return (
    <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}>
      <PrintView />
    </Suspense>
  )
}

const NEEDS: Record<string, string[]> = {
  quote: ['Quotations', 'Quotation_Lines', 'Customers', 'Package_BOM', 'Items'],
  invoice: ['Invoices', 'Invoice_Lines', 'Customers', 'Items'],
  receipt: ['Payments', 'Invoices', 'Sales', 'Customers'],
  po: ['Purchase_Orders', 'PO_Lines', 'Suppliers'],
  wo: ['Work_Orders', 'WO_Lines', 'Customers', 'Technicians', 'Inventory', 'Stock_Movements', 'Package_BOM'],
  assessment: ['Site_Assessments', 'Customers'],
  // Automobile app (/auto/), from the Empire Auto workbook's print tabs
  auto_quote: ['Auto_Quotations', 'Auto_Customers'],
  auto_invoice: ['Auto_Invoices', 'Auto_Customers', 'Auto_Vendors'],
  auto_receipt: ['Auto_Buyer_Payments', 'Auto_Vendor_Payments', 'Auto_Client_Loan_Repayments', 'Auto_Client_Loans', 'Auto_Sales', 'Auto_Fleet_Cars',
    'Auto_Customers', 'Auto_Vendors', 'Auto_Clients'],
  auto_voucher: ['Auto_Supplier_Payments', 'Auto_Client_Payments', 'Auto_Client_Loans', 'Auto_Suppliers', 'Auto_Clients', 'Auto_Fleet_Cars'],
  auto_statement: ['Auto_Client_Statements', 'Auto_Clients'],
}
const DOC_NAME: Record<string, string> = { assessment: 'Site assessment', quote: 'Quotation', invoice: 'Invoice', receipt: 'Receipt', po: 'Purchase order', wo: 'Work order',
  auto_quote: 'Quotation', auto_invoice: 'Invoice', auto_receipt: 'Receipt', auto_voucher: 'Payment voucher', auto_statement: 'Statement' }
/** Documents sent with a "view online" link (opening it is reported back to staff). */
const LINKED_DOCS = ['quote', 'invoice', 'receipt', 'auto_quote', 'auto_invoice', 'auto_receipt']
/** Documents filed in the person's portal (to download and print) whenever staff print, save or send them. */
const FILED_DOCS = [...LINKED_DOCS, 'po', 'wo']
const BACK: Record<string, string> = { assessment: 'Site_Assessments', quote: 'Quotations', invoice: 'Invoices', receipt: 'Payments', po: 'Purchase_Orders', wo: 'Work_Orders',
  auto_quote: 'Auto_Quotations', auto_invoice: 'Auto_Invoices', auto_receipt: 'Auto_Buyer_Payments' }

/** Letterhead and bank details for the Automobile business (Settings I5:I12 of the Auto workbook). */
function autoLetter(st: Record<string, any>): Record<string, any> {
  return { ...st, companyName: st.autoCompanyName, address: st.autoAddress, phone: st.autoPhone, email: st.autoEmail,
    rcNumber: st.autoRcNumber, bankName: st.autoBankName, accountName: st.autoAccountName, accountNumber: st.autoAccountNumber }
}
const isVendorReceipt = (id: string) => id.toUpperCase().startsWith('RF-')
const isClientVoucher = (id: string) => id.toUpperCase().startsWith('PC-')
/** Payment made on a fleet client's behalf (PB-) and the client's repayment of it (PBR-). */
const isBehalf = (id: string) => id.toUpperCase().startsWith('PB-')
const isBehalfRepayment = (id: string) => id.toUpperCase().startsWith('PBR-')
const EMAIL_RE = new RegExp('[^\\s/,;]+@[^\\s/,;]+')

type Data = Record<string, OpsRow[]>

async function load(doc: string): Promise<{ meta: OpsMeta; data: Data }> {
  const meta = await getMeta()
  const names = NEEDS[doc] || []
  const res = await Promise.allSettled(names.map((n) => getRows(n)))
  const data: Data = {}
  names.forEach((n, i) => { data[n] = res[i].status === 'fulfilled' ? (res[i] as PromiseFulfilledResult<OpsRow[]>).value : [] })
  return { meta, data }
}

const eq = (a: any, b: any) => String(a ?? '').trim().toLowerCase() === String(b ?? '').trim().toLowerCase()
const find = (rows: OpsRow[] = [], key: string, v: any) => rows.find((r) => eq(r[key], v))

function PrintView() {
  const sp = useSearchParams()
  const doc = sp.get('doc') || ''
  const id = sp.get('id') || ''
  const { data, isLoading, isError } = useQuery({ queryKey: ['ops-print', doc, id], queryFn: () => load(doc), enabled: !!NEEDS[doc] })
  const paper = useRef<HTMLDivElement>(null)
  const qc = useQueryClient()
  const [busy, setBusy] = useState<'' | 'save' | 'send'>('')
  const [pdf, setPdf] = useState<File | null>(null)
  const [sendOpen, setSendOpen] = useState(false)
  const [viewLink, setViewLink] = useState('')

  if (!NEEDS[doc]) return <p className="text-sm text-red-600">Unknown document.</p>
  if (isLoading) return <p className="text-sm text-gray-500">Loading…</p>
  if (isError || !data) return <p className="text-sm text-red-600">Could not load the document. Check your connection and try again.</p>

  const auto = doc.startsWith('auto_')
  const props = { s: auto ? autoLetter(data.meta.settings) : data.meta.settings, d: data.data, id, meta: data.meta }
  const body = doc === 'quote' ? <Quote {...props} /> : doc === 'invoice' ? <Invoice {...props} />
    : doc === 'receipt' ? <Receipt {...props} /> : doc === 'po' ? <PurchaseOrder {...props} />
    : doc === 'auto_quote' ? <AutoQuote {...props} /> : doc === 'auto_invoice' ? <AutoInvoice {...props} />
    : doc === 'auto_receipt' ? <AutoReceipt {...props} /> : doc === 'auto_voucher' ? <AutoVoucher {...props} />
    : doc === 'auto_statement' ? <AutoStatement {...props} /> : doc === 'assessment' ? <Assessment {...props} /> : <WorkOrder {...props} />
  const back = auto
    ? doc === 'auto_receipt' ? '/auto/receipts/' : doc === 'auto_voucher' ? '/auto/vouchers/'
      : doc === 'auto_statement' ? '/auto/statements/' : `/auto/sheet/?s=${BACK[doc]}`
    : doc === 'receipt' ? '/staff/receipts/' : doc === 'assessment' ? `/staff/assessment/?id=${encodeURIComponent(id)}` : `/staff/sheet/?s=${BACK[doc]}`

  // no receipt (no print, PDF or send) until the payment is confirmed
  const pending = doc === 'receipt' ? find(data.data.Payments || [], 'payment_id', id) : undefined
  if (pending && !paymentConfirmed(pending)) return (
    <div className="space-y-3">
      <Link href={back} className="flex items-center gap-1 text-sm text-empire-navy"><ArrowLeft size={16} /> Back</Link>
      <div className="rounded-md border border-amber-200 bg-amber-50 p-4 text-sm text-amber-800">
        No receipt yet: payment {pending.payment_id} ({pending.customer}, {fmtMoney(pending.amount)}) is {String(pending.payment_status || 'Pending').toLowerCase()}.
        Once the money is in, set its payment status to Confirmed (Receipts or the Payments tab) and the receipt is issued.
      </div>
    </div>
  )

  const to = recipient(doc, data.data, id)
  const docName = DOC_NAME[doc]
  const fileName = `${docName.replace(/ /g, '-')}-${to.number || id}.pdf`

  async function getPdf(): Promise<File | null> {
    if (pdf) return pdf
    if (!paper.current) return null
    try {
      const f = await makePdf(paper.current, fileName)
      setPdf(f)
      return f
    } catch {
      toast.error('Could not make the PDF. Use Print and choose "Save as PDF" instead.')
      return null
    }
  }
  // a copy goes to the customer's (supplier's, technician's) portal, replacing the one filed before
  async function fileForPortal(f: File | null) {
    if (!f || !FILED_DOCS.includes(doc)) return
    try {
      const fd = new FormData()
      fd.append('file', f)
      fd.append('doc', doc)
      fd.append('id', id)
      fd.append('name', DOC_NAME[doc])
      fd.append('keep', '1')
      await api.post('/doc-links', fd, { headers: { 'Content-Type': 'multipart/form-data' } })
    } catch { /* printing or saving works either way */ }
  }
  async function savePdf() {
    setBusy('save')
    const f = await getPdf()
    if (f) { downloadFile(f); toast.success(`Saved ${f.name}`) }
    setBusy('')
    fileForPortal(f)
  }
  async function printIt() {
    window.print()
    if (FILED_DOCS.includes(doc)) fileForPortal(await getPdf())
  }
  async function openSend() {
    setBusy('send')
    const f = await getPdf()
    // quotes, invoices and receipts go with a "view online" link: staff are told when the customer opens it
    if (f && LINKED_DOCS.includes(doc) && !viewLink) {
      try {
        const fd = new FormData()
        fd.append('file', f)
        fd.append('doc', doc)
        fd.append('id', id)
        fd.append('name', DOC_NAME[doc])
        const r = await api.post<{ path: string }>('/doc-links', fd, { headers: { 'Content-Type': 'multipart/form-data' } })
        setViewLink(`${shareOrigin()}${r.data.path}`)
        // a quote sent becomes Sent (and the customer sees it in their portal): show that in the tabs
        qc.invalidateQueries({ queryKey: ['ops-rows'] })
      } catch {
        toast('Sent without the view link (it could not be made just now).', { icon: 'ℹ️' })
      }
    }
    setBusy('')
    if (f) setSendOpen(true)
    // sent as a link already for quotes, invoices and receipts; a PO or work order is filed for the portal here
    if (f && !LINKED_DOCS.includes(doc)) fileForPortal(f)
  }
  const message = [
    `Good day${to.name ? ` ${to.name}` : ''},`,
    `Please find attached ${docName.toLowerCase()} ${to.number || id} from ${props.s.companyName || 'Empire International Limited'}.`,
    viewLink ? `View it online: ${viewLink}` : '',
    to.amount ? `Amount: ${to.amount}.` : '',
    `Questions? Call ${props.s.phone || ''}.`,
    '',
    TAGLINE,
  ].filter(Boolean).join('\n')

  return (
    <div className="space-y-3">
      <div className="flex flex-wrap items-center justify-between gap-2 print:hidden">
        <Link href={back} className="flex items-center gap-1 text-sm text-empire-navy"><ArrowLeft size={16} /> Back</Link>
        <div className="flex flex-wrap gap-2">
          <button onClick={printIt} className="flex items-center gap-1.5 rounded-full border border-gray-300 bg-white px-4 py-2 text-sm text-empire-navy">
            <Printer size={16} /> Print
          </button>
          <button onClick={savePdf} disabled={!!busy} className="flex items-center gap-1.5 rounded-full border border-gray-300 bg-white px-4 py-2 text-sm text-empire-navy">
            {busy === 'save' ? <Loader2 size={16} className="animate-spin" /> : <Download size={16} />} Save PDF
          </button>
          <button onClick={openSend} disabled={!!busy} className="btn-gold text-sm px-4 py-2">
            {busy === 'send' ? <Loader2 size={16} className="animate-spin" /> : <Send size={16} />} Send
          </button>
        </div>
      </div>

      {sendOpen && pdf && (
        <SendPanel file={pdf} to={to} docName={docName} message={message} onClose={() => setSendOpen(false)}
          appEmail={doc === 'po' ? async () => {
            const fd = new FormData()
            fd.append('file', pdf)
            const r = await api.post<{ emailed: boolean; message: string }>(`/ops/purchase-orders/${encodeURIComponent(id)}/email`, fd,
              { headers: { 'Content-Type': 'multipart/form-data' } })
            qc.invalidateQueries({ queryKey: ['ops-rows'] })
            return r.data
          } : undefined} />
      )}

      <div ref={paper} className="bg-white shadow-sm print:shadow-none mx-auto max-w-[210mm] p-6 sm:p-10 print:p-0 text-[12px] leading-relaxed text-gray-900 doc-print">
        {body}
        <Tagline />
      </div>
    </div>
  )
}

type P = { s: Record<string, any>; d: Data; id: string; meta: OpsMeta }

/* ---------- sending ---------- */

type Recipient = { role: string; name: string; phone: string; email: string; number: string; amount: string }

/** Who the document goes to: the customer (quote, invoice, receipt), supplier (PO) or technician (WO). */
const NONE = {} as OpsRow

function recipient(doc: string, d: Data, id: string): Recipient {
  const person = (sheet: string, nameKey: string, name: any) => find(d[sheet], nameKey, name) || NONE
  const out = (role: string, p: OpsRow, nameKey: string, number: any, amount: any): Recipient => ({
    role, name: String(p[nameKey] ?? p.contact_person ?? ''), phone: String(p.whatsapp || p.phone || ''),
    email: String(p.email ?? ''), number: String(number ?? ''), amount: amount ? fmtMoney(amount) : '',
  })
  if (doc === 'assessment') {
    const a = find(d.Site_Assessments, 'assessment_id', id) || NONE
    const c = person('Customers', 'full_name', a.customer_name)
    return { role: 'customer', name: String(a.customer_name ?? ''), phone: String(c.whatsapp || c.phone || a.phone || ''), email: String(c.email ?? ''), number: String(a.assessment_id ?? ''), amount: '' }
  }
  if (doc === 'quote') { const q = find(d.Quotations, 'quote_no', id) || NONE; return out('customer', person('Customers', 'full_name', q.customer), 'full_name', q.quote_no, q.total_incl_vat) }
  if (doc === 'invoice') { const v = find(d.Invoices, 'invoice_no', id) || NONE; return out('customer', person('Customers', 'full_name', v.customer), 'full_name', v.invoice_no, v.total) }
  if (doc === 'receipt') {
    const p = find(d.Payments, 'payment_id', id) || NONE
    return out('customer', person('Customers', 'full_name', p.customer), 'full_name', receiptNumber(p), p.amount)
  }
  const emailIn = (...xs: any[]) => xs.map((x) => String(x ?? '').match(EMAIL_RE)?.[0]).find(Boolean) || ''
  // the person's own tab (Customers, Vendors, Clients, Suppliers) supplies a phone or email the document lacks
  const party = (name: any) => find(d.Auto_Customers, 'full_name', name) || find(d.Auto_Vendors, 'vendor_name', name)
    || find(d.Auto_Clients, 'client_name', name) || find(d.Auto_Suppliers, 'supplier_name', name) || NONE
  const plain = (role: string, name: any, phone: any, email: any, number: any, amount: any): Recipient => {
    const p = party(name)
    return { role, name: String(name ?? ''), phone: String(phone || p.phone || ''), email: emailIn(email, p.email),
      number: String(number ?? ''), amount: amount ? fmtMoney(amount) : '' }
  }
  if (doc === 'auto_quote') { const q = find(d.Auto_Quotations, 'quote_no', id) || NONE; return plain('customer', q.customer_name, q.phone, q.address_email, q.quote_no, q.total) }
  if (doc === 'auto_invoice') { const v = find(d.Auto_Invoices, 'invoice_no', id) || NONE; return plain('customer', v.bill_to, v.phone, v.address_email, v.invoice_no, v.amount) }
  if (doc === 'auto_receipt') {
    if (isBehalfRepayment(id)) {
      const p = find(d.Auto_Client_Loan_Repayments, 'repayment_no', id) || NONE
      const l = find(d.Auto_Client_Loans, 'loan_no', p.loan_no) || NONE
      const f = find(d.Auto_Fleet_Cars, 'fleet_car_id', l.fleet_car_id) || NONE
      return plain('client', p.client || l.client, f.client_phone, '', id, p.amount)
    }
    if (isVendorReceipt(id)) { const p = find(d.Auto_Vendor_Payments, 'receipt_no', id) || NONE; return plain('vendor', p.vendor_operator, '', '', id, p.amount_received) }
    const p = find(d.Auto_Buyer_Payments, 'receipt_no', id) || NONE
    const sale = find(d.Auto_Sales, 'car_id', p.car_id) || NONE
    return plain('customer', p.buyer_name, sale.buyer_phone, '', id, p.amount_received)
  }
  if (doc === 'auto_statement') {
    const st = find(d.Auto_Client_Statements, 'statement_no', id) || NONE
    return plain('client', st.client, '', '', id, st.owed_to_client)
  }
  if (doc === 'auto_voucher') {
    if (isBehalf(id)) {
      const l = find(d.Auto_Client_Loans, 'loan_no', id) || NONE
      const f = find(d.Auto_Fleet_Cars, 'fleet_car_id', l.fleet_car_id) || NONE
      return plain('client', l.client, f.client_phone, '', id, l.amount)
    }
    if (isClientVoucher(id)) {
      const p = find(d.Auto_Client_Payments, 'voucher_no', id) || NONE
      const f = find(d.Auto_Fleet_Cars, 'fleet_car_id', p.fleet_car_id) || NONE
      return plain('client', p.client_owner, f.client_phone, '', id, p.amount_paid_to_client)
    }
    const p = find(d.Auto_Supplier_Payments, 'voucher_no', id) || NONE
    return plain('supplier', p.supplier_name, '', '', id, p.amount)
  }
  if (doc === 'po') {
    const p = find(d.Purchase_Orders, 'po_no', id) || NONE
    const sup = person('Suppliers', 'supplier_name', p.supplier)
    return { ...out('supplier', sup, 'contact_person', p.po_no, p.total_incl_vat), name: String(sup.contact_person || p.supplier || '') }
  }
  const w = find(d.Work_Orders, 'wo_no', id) || NONE
  return out('technician', person('Technicians', 'name', w.technician), 'name', w.wo_no, '')
}

function receiptNumber(p: OpsRow): string {
  return p.reference_receipt_no ? String(p.reference_receipt_no) : p.payment_id ? `RCT-${String(p.payment_id).slice(4)}` : ''
}

function SendPanel({ file, to, docName, message, onClose, appEmail }: Readonly<{
  file: File; to: Recipient; docName: string; message: string; onClose: () => void
  /** A purchase order: the app emails it to the supplier itself, from support@ */
  appEmail?: () => Promise<{ emailed: boolean; message: string }>
}>) {
  const [emailing, setEmailing] = useState(false)
  const [emailed, setEmailed] = useState('')
  const wa = waNumber(to.phone)
  const phoneShare = canShareFile(file)
  const subject = `${docName} ${to.number}`
  const btn = 'flex items-center justify-center gap-2 rounded-md border px-3 py-2.5 text-sm'
  return (
    <div className="rounded-lg border border-gray-200 bg-white p-4 print:hidden">
      <div className="mb-3 flex items-start justify-between gap-3">
        <div>
          <p className="font-semibold text-empire-navy">Send {docName.toLowerCase()} {to.number}</p>
          <p className="text-xs text-gray-500">
            To the {to.role}: {to.name || 'no name on file'}{to.phone ? ` · ${to.phone}` : ''}{to.email ? ` · ${to.email}` : ''}
          </p>
        </div>
        <button onClick={onClose} aria-label="Close" className="p-1 text-gray-400"><X size={18} /></button>
      </div>
      {appEmail && (
        <div className="mb-3">
          <button className="btn-gold w-full justify-center text-sm py-2.5" disabled={emailing}
            onClick={async () => {
              setEmailing(true)
              try {
                const r = await appEmail()
                setEmailed(r.message)
                if (r.emailed) toast.success(r.message); else toast.error(r.message)
              } catch (e) { toast.error(errorMessage(e)) }
              setEmailing(false)
            }}>
            {emailing ? <Loader2 size={16} className="animate-spin" /> : <Mail size={16} />} Email it to the supplier now (from support@)
          </button>
          <p className="mt-1 text-[11px] text-gray-500">{emailed || 'Sends this PDF to the email on the supplier\'s record, files it in their portal and marks a draft order as Sent.'}</p>
        </div>
      )}
      <div className="grid gap-2 sm:grid-cols-3">
        {phoneShare && (
          <button className={`${btn} border-empire-gold bg-empire-gold/10 text-empire-navy`}
            onClick={async () => { await shareFile(file, subject, message) }}>
            <Share2 size={16} /> Share PDF (WhatsApp, email…)
          </button>
        )}
        <button className={`${btn} border-green-200 text-green-800`}
          onClick={() => { if (!phoneShare) downloadFile(file); window.open(`https://wa.me/${wa}?text=${encodeURIComponent(message)}`, '_blank') }}>
          <MessageCircle size={16} /> WhatsApp{wa ? '' : ' (pick contact)'}
        </button>
        <button className={`${btn} border-gray-200 text-empire-navy`}
          onClick={() => { downloadFile(file); window.location.href = emailUrl(subject, message, to.email) }}>
          <Mail size={16} /> Email{to.email ? '' : ' (type address)'}
        </button>
      </div>
      <p className="mt-3 text-[11px] text-gray-500">
        {phoneShare
          ? '"Share PDF" sends the file itself. WhatsApp and Email buttons open a message; attach the PDF from your Downloads.'
          : `The PDF (${file.name}) is saved to your Downloads when you press WhatsApp or Email. Attach it to the message that opens.`}
      </p>
    </div>
  )
}

/* ---------- shared pieces ---------- */

function Letterhead({ s, title }: { s: Record<string, any>; title: string }) {
  const img = useSiteImages()
  return (
    <div className="flex items-start justify-between gap-4 border-b-2 border-empire-navy pb-3 mb-4">
      <div className="flex items-start gap-3">
        <img src={img('logo')} alt="" className="w-14 h-14 object-contain" />
        <div>
          <div className="font-heading text-base font-bold text-empire-navy">{s.companyName}</div>
          <div className="text-gray-600">{s.address}</div>
          <div className="text-gray-600">Phone: {s.phone} | Email: {s.email}{s.rcNumber ? ` | ${s.rcNumber}` : ''}</div>
        </div>
      </div>
      <div className="font-heading text-xl font-extrabold tracking-wide text-empire-navy">{title}</div>
    </div>
  )
}

/** The customer's Tax ID (NIN or CAC RC number) for invoices and receipts, only when it is on their record. */
function taxIdField(cust: any): [string, any][] {
  const t = String(cust?.tax_id || '').trim()
  return t ? [['Customer Tax ID', t]] : []
}

function Fields({ items }: { items: [string, any][] }) {
  return (
    <dl className="grid grid-cols-[9rem_1fr] gap-x-3 gap-y-0.5 mb-4">
      {items.map(([k, v]) => (
        <div key={k} className="contents">
          <dt className="text-gray-500">{k}</dt>
          <dd className="font-medium">{v === '' || v === null || v === undefined ? '—' : v}</dd>
        </div>
      ))}
    </dl>
  )
}

function Lines({ head, rows, right }: { head: string[]; rows: ReactNode[][]; right: number[] }) {
  return (
    <table className="w-full border-collapse mb-3">
      <thead>
        <tr className="bg-empire-navy text-white">
          {head.map((h, i) => <th key={h} className={`px-2 py-1.5 font-semibold ${right.includes(i) ? 'text-right' : 'text-left'}`}>{h}</th>)}
        </tr>
      </thead>
      <tbody>
        {rows.length === 0 && <tr><td colSpan={head.length} className="px-2 py-3 text-gray-500">No lines yet.</td></tr>}
        {rows.map((r, ri) => (
          <tr key={ri} className="border-b border-gray-200 break-inside-avoid">
            {r.map((c, i) => <td key={i} className={`px-2 py-1.5 align-top ${right.includes(i) ? 'text-right tabular-nums' : ''}`}>{c}</td>)}
          </tr>
        ))}
      </tbody>
    </table>
  )
}

function Totals({ items }: { items: [string, any, boolean?][] }) {
  return (
    <div className="flex justify-end mb-4">
      <table className="min-w-[16rem]">
        <tbody>
          {items.map(([k, v, strong]) => (
            <tr key={k} className={strong ? 'font-bold text-empire-navy border-t border-gray-300' : ''}>
              <td className="pr-4 py-0.5">{k}</td>
              <td className="text-right tabular-nums py-0.5">{v}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}

function Bank({ s }: { s: Record<string, any> }) {
  return (
    <p className="mb-2"><span className="text-gray-500">Payment details: </span>
      Bank: {s.bankName} | Account name: {s.accountName} | Account no.: {s.accountNumber}</p>
  )
}

const SALE_TERMS = 'VAT is payable in full with the deposit and is not financed. A SolarCare extended warranty, if chosen, is paid in full before installation: with the deposit on a financed sale, or with the full price on a cash sale. For financed sales, the balance is paid in monthly instalments as set out in the Supply, Installation, Finance and Access Agreement.'
const WARRANTY = ['Hybrid Inverters: 1 Year', 'Lithium Batteries: 5 Years', 'Solar Panels: 10 Years']

/** With VAT on solar equipment suspended (Nigeria Tax Act 2025), only maintenance and the extended warranty carry VAT. */
const SALE_TERMS_VAT_SUSPENDED = 'There is no VAT on the solar equipment and its installation (Nigeria Tax Act 2025). VAT on yearly maintenance and on the SolarCare extended warranty is paid with them. ' + SALE_TERMS.slice(SALE_TERMS.indexOf('A SolarCare'))

function Terms({ suspended = false }: Readonly<{ suspended?: boolean }>) {
  return (
    <div className="mb-4">
      <p className="text-gray-500">Terms</p>
      <p>{suspended ? SALE_TERMS_VAT_SUSPENDED : SALE_TERMS}</p>
      <p className="mt-1 font-medium">Warranty</p>
      {WARRANTY.map((w) => <p key={w}>{w}</p>)}
      <p className="mt-1">We offer extended Warranties on our products</p>
    </div>
  )
}

const Missing = ({ what, id }: { what: string; id: string }) => <p className="text-sm text-red-600">{what} {id || '(none chosen)'} was not found, or you cannot see it.</p>
const yes = (v: any) => (eq(v, 'Yes') ? 'Yes' : eq(v, 'No') ? 'No' : v || '')

/* ---------- Quotation ---------- */

const SHOW_QUOTE_CONTENTS = false

function Quote({ s, d, id, meta }: P) {
  const q = find(d.Quotations, 'quote_no', id)
  // generator and grid costs against the solar price (left off when there is no fuel price, or for this quote)
  const { data: rc } = useQuery({ queryKey: ['running-costs', id], queryFn: () => getRunningCosts({ quote: id }), enabled: !!q, retry: false })
  if (!q) return <Missing what="Quotation" id={id} />
  const cust = find(d.Customers, 'full_name', q.customer)
  const pkg = String(q.package || '')
  const pkgDef = meta.packages.find((p) => eq(p.name, pkg))
  const rows: ReactNode[][] = []
  if (pkgDef && !eq(pkg, 'Custom')) {
    rows.push([1, `${pkg} solar package`, 1, fmtMoney(q.package_price_excl_vat),
      eq(q.vat_on_package_blank_yes, 'No') ? 'No' : 'Yes', fmtMoney(Number(q.package_price_excl_vat || 0) + Number(q.package_vat || 0))])
  }
  // the client sees a summary: panels, inverter and battery line by line; the other parts as lots (with what is in each);
  // then installation, delivery and setup, year-1 maintenance and the extended warranty when bought
  const g = groupQuoteLines((d.Quotation_Lines || []).filter((l) => eq(l.quote_no, id)), d.Items || [])
  const pr: PRow[] = rows.length ? [{ desc: rows[0][1], qty: 1, n: 1, excl: Number(q.package_price_excl_vat || 0),
    incl: Number(q.package_price_excl_vat || 0) + Number(q.package_vat || 0),
    vat: eq(q.vat_on_package_blank_yes, 'No') ? 'No' : Number(q.package_vat || 0) === 0 ? 'Nil' : 'Yes', spread: true }] : []
  rows.length = 0
  const one = (l: OpsRow, spread: boolean, cat?: SplitCat) => pr.push({ desc: l.description_used || '', qty: l.qty ?? '', n: Number(l.qty) || 1,
    excl: Number(l.line_total_excl_vat || 0), incl: Number(l.line_total_incl_vat || 0), vat: vatLabel([l]), spread, cat })
  const lot = (name: string, ls: OpsRow[], cat: SplitCat) => {
    if (!ls.length) return
    const parts = ls.filter((l) => !eq(l.description_used, 'Rounding adjustment'))
      .map((l) => `${l.description_used || l.item_code_optional}${Number(l.qty) > 1 ? ` ×${+Number(l.qty).toFixed(2)}` : ''}`)
    pr.push({ desc: <>{name}{parts.length > 0 && <span className="block text-[10px] text-gray-500">Includes: {parts.join(', ')}</span>}</>,
      qty: '1 lot', n: 1, excl: ls.reduce((t, l) => t + Number(l.line_total_excl_vat || 0), 0),
      incl: ls.reduce((t, l) => t + Number(l.line_total_incl_vat || 0), 0), vat: vatLabel(ls), spread: true, cat })
  }
  g.panels.forEach((l) => one(l, true, 'panels')); g.inverters.forEach((l) => one(l, true, 'inverter')); g.batteries.forEach((l) => one(l, true, 'battery'))
  lot('Inverter protective devices', g.protective, 'protective')
  lot('Cabling', g.cabling, 'cabling')
  lot('Other accessories', g.other, 'other')
  g.custom.forEach((l) => one(l, false))
  g.service.forEach((l) => one(l, false))
  // installation (SVC-INST / SVC-LO-e) shows as free: its price is spread over the equipment (and so is any rounding)
  const install = spreadInstall(pr, g.install, splitPcts(meta.settings))
  if (install) pr.push(install)
  if (Number(q.maintenance_price_excl_vat) > 0) {
    const m = Number(q.maintenance_price_excl_vat)
    pr.push({ desc: `Yearly maintenance and tech support (year 1)${eq(q.sale_type, 'Financed') ? ', included in the loan' : ''}`, qty: 1, n: 1, excl: m,
      incl: m + Math.round(m * Number(meta.settings?.vatRate ?? 0.075)), vat: 'Yes', spread: false })
  }
  if (Number(q.maintenance_extra_years_excl_vat) > 0) {
    const x = Number(q.maintenance_extra_years_excl_vat), yrs = Number(q.maintenance_years) || 1
    pr.push({ desc: `Yearly maintenance and tech support, years 2 to ${yrs} (prepaid${eq(q.sale_type, 'Financed') ? ' with the deposit' : ''})`, qty: yrs - 1, n: yrs - 1, excl: x,
      incl: x + Math.round(x * Number(meta.settings?.vatRate ?? 0.075)), vat: 'Yes', spread: false })
  }
  g.warranty.forEach((l) => one(l, false))
  pr.forEach((r) => rows.push(printRow(rows.length + 1, r)))
  const suspended = pr.some((r) => r.vat === 'Nil')
  // the terms follow Settings → VAT suspended on solar equipment for the quote's date, whatever VAT its lines carry
  const termsSuspended = vatSuspendedOn(meta.settings, q.quote_date)
  const bom = pkgDef ? (d.Package_BOM || []).filter((b) => Number(b[pkgDef.bomKey] || 0) > 0) : []
  return (
    <>
      <Letterhead s={s} title="QUOTATION" />
      <Fields items={[['Quotation no.', q.quote_no], ['Quotation date', fmtDate(q.quote_date)], ['Valid until', fmtDate(q.valid_until)],
        ['Prepared for', q.customer], ['Address', cust?.address_with_landmark], ['Phone', cust?.phone], ['Lead reference', q.lead_id],
        ['Package / sale type', `${pkg}${q.sale_type ? ` (${q.sale_type})` : ''}`]]} />
      <Lines head={['No.', 'Description', 'Qty', 'Unit price (₦)', 'VAT', 'Line total (₦)']} rows={rows} right={[2, 3, 5]} />
      <Totals items={[['Subtotal excl. VAT', fmtMoney(q.subtotal_excl_vat)], ['VAT', fmtMoney(q.vat)], ['TOTAL', fmtMoney(q.total_incl_vat), true], ['Status', q.status || '']]} />
      {suspended && <p className="mb-3 text-[11px] text-gray-600">{VAT_SUSPENDED_NOTE}</p>}
      <RunningCostsBox rc={rc} />
      {/* the package's contents are not printed on the quotation (kept for the work order) */}
      {SHOW_QUOTE_CONTENTS && bom.length > 0 && (
        <div className="mb-4 break-inside-avoid">
          <p className="font-semibold text-empire-navy mb-1">WHAT IS INCLUDED IN THE {pkg.toUpperCase()} PACKAGE</p>
          <Lines head={['No.', 'Item', 'Qty']} rows={bom.map((b, i) => [i + 1, b.description || b.item_code, b[pkgDef!.bomKey]])} right={[2]} />
        </div>
      )}
      <Bank s={s} />
      <Terms suspended={termsSuspended} />
      <Agreements no={q.quote_no} />
      <p className="font-medium">Thank you for your business.</p>
    </>
  )
}

type AgreementRef = { kind: string; number: string; title: string; accepted?: string }

/** The agreement(s) that go with the quotation: named on the print (accepting the quotation accepts them), and for staff
    the PDF (as the customer reads it) and the Word copy (as kept). */
function Agreements({ no }: { no: string }) {
  const { data = [] } = useQuery({ queryKey: ['quote-agreements', no], queryFn: () => api.get<AgreementRef[]>(`/agreements/quotes/${encodeURIComponent(no)}`).then((r) => r.data), retry: false })
  const [busy, setBusy] = useState('')
  if (!data.length) return null
  async function get(a: AgreementRef, ext: 'pdf' | 'docx') {
    setBusy(a.number + ext)
    try {
      const r = await api.get(`/agreements/quotes/${encodeURIComponent(no)}/${a.kind}.${ext}`, { responseType: 'blob', timeout: 0 })
      const url = URL.createObjectURL(r.data as Blob)
      const el = document.createElement('a'); el.href = url; el.download = `${a.number}-${a.title.replace(/[^A-Za-z0-9]+/g, '-')}.${ext}`
      document.body.appendChild(el); el.click(); el.remove()
      setTimeout(() => URL.revokeObjectURL(url), 60000)
    } catch { toast.error('Could not get the agreement') } finally { setBusy('') }
  }
  const names = data.map((a) => `${a.title} (${a.number})`).join(' and ')
  return (
    <div className="mb-3 break-inside-avoid">
      <p className="text-[11px] text-gray-700"><span className="font-semibold">Agreement{data.length > 1 ? 's' : ''}:</span> this quotation is issued with the {names}. Accepting this quotation accepts {data.length > 1 ? 'them' : 'it'}.</p>
      <div className="mt-1 flex flex-wrap gap-2 print:hidden">
        {data.map((a) => (['pdf', 'docx'] as const).map((ext) => (
          <button key={a.kind + ext} onClick={() => get(a, ext)} disabled={!!busy} className="flex items-center gap-1 rounded-full border border-gray-300 bg-white px-3 py-1 text-xs text-empire-navy">
            {busy === a.number + ext ? <Loader2 size={13} className="animate-spin" /> : <Download size={13} />} {a.number} {ext === 'pdf' ? 'PDF' : 'Word'}
          </button>
        )))}
      </div>
    </div>
  )
}

const PROTECTIVE = /^(ACC-(DCBRK|ACBRK|DCSPD|ACSPD|ATS|VREG|EARTH|LIGHT|DB))/i
const CABLING = /^(ACC-(PVCBL|BATCBL|MC4|PARALLEL|PNPCORD))/i

/** Sorts a quote's lines for the client's summary. Lines typed without an item code stay on their own. */
function groupQuoteLines(lines: OpsRow[], items: OpsRow[]) {
  const cat = new Map(items.map((i) => [String(i.item_code || '').toUpperCase(), String(i.category || '')]))
  const g = { panels: [] as OpsRow[], inverters: [] as OpsRow[], batteries: [] as OpsRow[], protective: [] as OpsRow[], cabling: [] as OpsRow[],
    other: [] as OpsRow[], service: [] as OpsRow[], install: [] as OpsRow[], warranty: [] as OpsRow[], custom: [] as OpsRow[] }
  for (const l of lines) {
    const code = String(l.item_code_optional || '').toUpperCase()
    const c = cat.get(code) || ''
    const desc = String(l.description_used || '')
    if (l.warranty_plan || l.extended_warranty_no_optional) g.warranty.push(l)
    else if (FREE_INSTALL.includes(code) || eq(desc, 'Rounding adjustment')) g.install.push(l)
    else if (eq(desc, 'Rounding adjustment') || code.startsWith('SVC-') || /service|labour|installation/i.test(c)) g.service.push(l)
    else if (!code) g.custom.push(l)
    else if (code.startsWith('PV-') || /panel/i.test(c)) g.panels.push(l)
    else if (code.startsWith('INV-') || /^inverter/i.test(c)) g.inverters.push(l)
    else if (code.startsWith('BAT-') || /^batter/i.test(c)) g.batteries.push(l)
    else if (PROTECTIVE.test(code) || /breaker|surge|protect|regulator|stabili|change.?over/i.test(desc)) g.protective.push(l)
    else if (CABLING.test(code) || /cable|connector|wire/i.test(desc)) g.cabling.push(l)
    else g.other.push(l)
  }
  return g
}

const FREE_INSTALL = ['SVC-INST', 'SVC-LO-E']
const VAT_SUSPENDED_NOTE = 'VAT on renewable energy equipment is suspended under the Nigeria Tax Act 2025. VAT applies to yearly maintenance and the extended warranty.'

/** A printed line: n is the number of units its price is for (to keep unit prices whole when installation is spread). */
type PRow = { desc: ReactNode; qty: ReactNode; n: number; excl: number; incl: number; vat: string; spread: boolean; free?: boolean; cat?: SplitCat }

/** The printout rows installation is spread over, and the share each takes (Settings, "Installation split"). */
type SplitCat = 'panels' | 'inverter' | 'battery' | 'protective' | 'cabling' | 'other'
const SPLIT_KEYS: Record<SplitCat, [string, number]> = {
  panels: ['installSplitPanels', 0.05], inverter: ['installSplitInverter', 0.05], battery: ['installSplitBattery', 0.15],
  protective: ['installSplitProtective', 0.25], cabling: ['installSplitCabling', 0.25], other: ['installSplitOther', 0.25],
}
function splitPcts(settings: Record<string, any> | undefined): Record<SplitCat, number> {
  const out = {} as Record<SplitCat, number>
  for (const [c, [k, dflt]] of Object.entries(SPLIT_KEYS) as [SplitCat, [string, number]][]) {
    const v = Number(settings?.[k]); out[c] = settings?.[k] === undefined || settings?.[k] === '' || Number.isNaN(v) ? dflt : Math.max(0, v)
  }
  return out
}

/** Sorts an invoice line (no item code: found by its description in Items) into a split category. */
function invoiceCat(l: OpsRow, items: OpsRow[]): SplitCat {
  const desc = String(l.description_used || ''), t = desc.toLowerCase()
  const it = items.find((i) => String(i.description || '').toLowerCase() === t)
  const code = String(it?.item_code || '').toUpperCase(), c = String(it?.category || '')
  if (code.startsWith('PV-') || /panel/i.test(c) || (!it && /solar panel/i.test(desc))) return 'panels'
  if (code.startsWith('INV-') || /^inverter/i.test(c) || (!it && /^inverter|\binverter \d/i.test(desc))) return 'inverter'
  if (code.startsWith('BAT-') || /^batter/i.test(c) || (!it && /^batter|lithium/i.test(desc))) return 'battery'
  if (PROTECTIVE.test(code) || /breaker|surge|protect|regulator|stabili|change.?over/i.test(desc)) return 'protective'
  if (CABLING.test(code) || /cable|connector|wire/i.test(desc)) return 'cabling'
  return 'other'
}

const printRow = (no: number, r: PRow): ReactNode[] => r.free
  ? [no, r.desc, r.qty, 'Free', '—', 'Free']
  : [no, r.desc, r.qty, fmtMoney(r.excl / (r.n || 1)), r.vat, fmtMoney(r.incl)]

/** "Yes", "No", or "Nil" when VAT would apply but is suspended (renewable energy equipment; explained under the totals). */
function vatLabel(ls: OpsRow[]): string {
  if (!ls.some((l) => eq(l.vat_applies, 'Yes'))) return 'No'
  const vat = ls.reduce((t, l) => t + Number(l.vat || 0), 0), excl = ls.reduce((t, l) => t + Number(l.line_total_excl_vat || 0), 0)
  return vat === 0 && excl !== 0 ? 'Nil' : 'Yes'
}

/** Spreads the installation lines' price over the equipment rows (in proportion to their value, whole naira a unit), so the
 *  customer sees installation as free and the total does not change. Returns the "free" row, or null when there is none. */
function spreadInstall(rows: PRow[], install: OpsRow[], pcts?: Record<SplitCat, number>): PRow | null {
  const addE = install.reduce((t, l) => t + Number(l.line_total_excl_vat || 0), 0)
  const addI = install.reduce((t, l) => t + Number(l.line_total_incl_vat || 0), 0)
  const shown = install.some((l) => !eq(l.description_used, 'Rounding adjustment'))
  let el = rows.filter((r) => r.spread && r.excl > 0)
  // each row's weight: its category's share (Settings), split inside the category by value; a category the quote does not
  // have gives its share to the others. With no categories (or no shares set), by value as before.
  const weight = new Map<PRow, number>()
  if (pcts) {
    const catTotal = new Map<SplitCat, number>()
    el.forEach((r) => { if (r.cat) catTotal.set(r.cat, (catTotal.get(r.cat) || 0) + r.excl) })
    const pctSum = Array.from(catTotal.keys()).reduce((t, c) => t + (pcts[c] || 0), 0)
    if (pctSum > 0) el.forEach((r) => weight.set(r, r.cat && catTotal.get(r.cat) ? (pcts[r.cat] || 0) / pctSum * r.excl / catTotal.get(r.cat)! : 0))
  }
  if (weight.size) el = el.filter((r) => weight.get(r)! > 0)
  else el.forEach((r) => weight.set(r, r.excl))
  const base = el.reduce((t, r) => t + weight.get(r)!, 0)
  if (!install.length || (addE === 0 && addI === 0)) return shown ? { desc: 'Installation, delivery and setup service', qty: 1, n: 1, excl: 0, incl: 0, vat: '—', spread: false, free: true } : null
  if (base <= 0) {  // nothing to spread over: print the lines as they are
    install.forEach((l) => rows.push({ desc: l.description_used || '', qty: l.qty ?? '', n: Number(l.qty) || 1, excl: Number(l.line_total_excl_vat || 0),
      incl: Number(l.line_total_incl_vat || 0), vat: vatLabel([l]), spread: false }))
    return null
  }
  const ratio = addE === 0 ? 1 : addI / addE
  let leftE = addE, leftI = addI
  for (const r of el) {
    const per = Math.trunc((addE * weight.get(r)!) / base / r.n)
    const e = per * r.n, i = Math.round(e * ratio)
    r.excl += e; r.incl += i; leftE -= e; leftI -= i
  }
  const tgt = el.find((r) => r.n === 1) || el.reduce((a, b) => (b.excl > a.excl ? b : a))
  tgt.excl += leftE; tgt.incl += leftI
  return shown ? { desc: 'Installation, delivery and setup service', qty: 1, n: 1, excl: 0, incl: 0, vat: '—', spread: false, free: true } : null
}

/* ---------- Invoice ---------- */

function Invoice({ s, d, id, meta }: P) {
  const inv = find(d.Invoices, 'invoice_no', id)
  if (!inv) return <Missing what="Invoice" id={id} />
  const cust = find(d.Customers, 'full_name', inv.customer)
  // installation (by its description: invoice lines have no item code) shows as free, spread over the equipment lines
  const lines = (d.Invoice_Lines || []).filter((l) => eq(l.invoice_no, id))
  const installDescs = (d.Items || []).filter((i) => FREE_INSTALL.includes(String(i.item_code || '').toUpperCase())).map((i) => String(i.description || '').toLowerCase())
  const isInstall = (l: OpsRow) => { const t = String(l.description_used || '').toLowerCase(); return t === 'rounding adjustment' || installDescs.includes(t) || (/installation|logistic/.test(t) && !ALWAYS_VAT.test(t)) }
  const pr: PRow[] = lines.filter((l) => !isInstall(l)).map((l) => ({ desc: l.description_used || '', qty: l.qty ?? '', n: Number(l.qty) || 1,
    excl: Number(l.line_total_excl_vat || 0), incl: Number(l.line_total_incl_vat || 0), vat: vatLabel([l]), spread: !ALWAYS_VAT.test(String(l.description_used || '')),
    cat: invoiceCat(l, d.Items || []) }))
  const install = spreadInstall(pr, lines.filter(isInstall), splitPcts(meta.settings))
  if (install) {  // the free row goes before maintenance and warranty
    const at = pr.findIndex((r) => !r.spread)
    pr.splice(at < 0 ? pr.length : at, 0, install)
  }
  const rows = pr.map((r, i) => printRow(i + 1, r))
  const suspended = pr.some((r) => r.vat === 'Nil')
  const termsSuspended = vatSuspendedOn(meta.settings, inv.invoice_date)
  return (
    <>
      <Letterhead s={s} title="INVOICE" />
      <Fields items={[['Invoice no.', inv.invoice_no], ['Invoice date', fmtDate(inv.invoice_date)], ['Due date', fmtDate(inv.due_date)],
        ['Bill to', inv.customer], ...taxIdField(cust), ['Address', cust?.address_with_landmark], ['Phone', cust?.phone], ['Sale reference', inv.sale_id],
        ['Invoice type', inv.invoice_type]]} />
      <Lines head={['No.', 'Description', 'Qty', 'Unit price (₦)', 'VAT', 'Line total (₦)']} rows={rows} right={[2, 3, 5]} />
      <Totals items={[['Subtotal excl. VAT', fmtMoney(inv.subtotal_excl_vat)], ['VAT', fmtMoney(inv.vat)], ['TOTAL', fmtMoney(inv.total), true],
        ['Paid to date', fmtMoney(inv.paid)], ['BALANCE DUE', fmtMoney(inv.balance), true]]} />
      {suspended && <p className="mb-3 text-[11px] text-gray-600">{VAT_SUSPENDED_NOTE}</p>}
      <Bank s={s} />
      <Terms suspended={termsSuspended} />
      <p className="font-medium">Thank you for your business.</p>
    </>
  )
}

/* ---------- Receipt ---------- */

const ONES = ['', 'one', 'two', 'three', 'four', 'five', 'six', 'seven', 'eight', 'nine', 'ten', 'eleven', 'twelve', 'thirteen',
  'fourteen', 'fifteen', 'sixteen', 'seventeen', 'eighteen', 'nineteen']
const TENS = ['', '', 'twenty', 'thirty', 'forty', 'fifty', 'sixty', 'seventy', 'eighty', 'ninety']

/** Words for 1–999, as the workbook's Receipt_Print helper: "two hundred and eighty-five". */
function hundreds(n: number): string {
  const h = Math.floor(n / 100), r = n % 100
  const rest = r === 0 ? '' : r < 20 ? ONES[r] : TENS[Math.floor(r / 10)] + (r % 10 ? '-' + ONES[r % 10] : '')
  return (h ? `${ONES[h]} hundred${r ? ' and ' : ''}` : '') + rest
}

/** "One million, two hundred and eighty-five thousand naira only" */
function amountInWords(amount: number): string {
  const naira = Math.floor(amount), kobo = Math.round((amount - naira) * 100)
  const parts: string[] = []
  const groups: [number, string][] = [[1e9, ' billion'], [1e6, ' million'], [1e3, ' thousand'], [1, '']]
  let rest = naira
  for (const [size, word] of groups) {
    const g = Math.floor(rest / size)
    rest %= size
    if (g) parts.push(hundreds(g) + word)
  }
  const words = parts.join(', ')
  const text = words ? words[0].toUpperCase() + words.slice(1) : 'Zero'
  return `${text} naira${kobo > 0 ? ` and ${hundreds(kobo)} kobo` : ''} only`
}

function Receipt({ s, d, id }: P) {
  const pays = d.Payments || []
  const p = find(pays, 'payment_id', id)
  if (!p) return <Missing what="Payment" id={id} />
  const cust = find(d.Customers, 'full_name', p.customer)
  const amount = Number(p.amount || 0)
  const no = Number(p.instalment_no_maintenance_year || 0)
  const forText = `${p.payment_type || ''}${no ? (eq(p.payment_type, 'Maintenance fee') ? ` (year ${no})` : eq(p.payment_type, 'Instalment') ? ` no. ${no}` : '') : ''}`
  const receiptNo = receiptNumber(p)
  const inv = p.invoice_no ? find(d.Invoices, 'invoice_no', p.invoice_no) : undefined
  const sale = find(d.Sales, 'sale_id', p.sale_id)
  const totalDue = p.invoice_no ? inv?.total : sale?.total_payable_by_customer_incl_vat
  // only money actually received counts: a rejected, reversed or still-pending payment is not paid
  const upTo = pays.filter((x) => (p.invoice_no ? eq(x.invoice_no, p.invoice_no) : eq(x.sale_id, p.sale_id)) && x._row <= p._row
    && (x === p || paymentConfirmed(x)))
  const paidSoFar = upTo.reduce((t, x) => t + Number(x.amount || 0), 0)
  return (
    <>
      <Letterhead s={s} title="RECEIPT" />
      <Fields items={[['Payment ID', p.payment_id], ['Receipt no.', receiptNo], ['Date', fmtDate(p.date)], ['Received from', p.customer],
        ...taxIdField(cust), ['Address', cust?.address_with_landmark], ['Phone', cust?.phone], ['Sale reference', p.sale_id], ['Payment for', forText],
        ['Invoice no.', p.invoice_no], ['Payment method', p.method], ['Received by', p.received_by]]} />
      <div className="border-y-2 border-empire-navy py-2 mb-3 flex items-baseline justify-between">
        <span className="font-semibold">AMOUNT RECEIVED (₦)</span>
        <span className="text-lg font-extrabold text-empire-navy tabular-nums">{fmtMoney(amount)}</span>
      </div>
      <Fields items={[['Amount in words', amountInWords(amount)], ['Applied to', p.invoice_no ? `Invoice ${p.invoice_no}` : `Sale ${p.sale_id}`]]} />
      {totalDue !== undefined && totalDue !== '' && (
        <Totals items={[['Total due', fmtMoney(totalDue)], ['Paid to date incl. this payment', fmtMoney(paidSoFar)],
          ['BALANCE REMAINING', fmtMoney(Number(totalDue) - paidSoFar), true]]} />
      )}
      <p className="mb-6"><span className="text-gray-500">Note: </span>This receipt confirms the payment shown above. It is not an invoice. Please keep it as proof of payment.</p>
      <div className="mb-4">
        <SignLine l={{ label: 'Signature', user: p.confirmed_by, when: p.confirmed_at || p.date, name: p.confirmed_by ? undefined : 'Omotoye Omoniyi' }} />
      </div>
      <p className="font-medium">Thank you for your payment.</p>
    </>
  )
}

/* ---------- Purchase order ---------- */

function PurchaseOrder({ s, d, id }: P) {
  const po = find(d.Purchase_Orders, 'po_no', id)
  if (!po) return <Missing what="Purchase order" id={id} />
  const sup = find(d.Suppliers, 'supplier_name', po.supplier)
  const rows = (d.PO_Lines || []).filter((l) => eq(l.po_no, id))
    .map((l, i) => [i + 1, l.item_code || '', l.description || '', l.brand_model_ordered || '', l.qty_ordered ?? '', fmtMoney(l.unit_cost_used), fmtMoney(l.line_total_excl_vat)])
  const dep = Math.round(Number(s.supplierDepositPct ?? 0.7) * 100)
  return (
    <>
      <Letterhead s={s} title="PURCHASE ORDER" />
      <Fields items={[['PO number', po.po_no], ['PO date', fmtDate(po.po_date)], ['Supplier', po.supplier], ['Supplier contact', sup?.contact_person],
        ['Supplier phone / email', [sup?.phone, sup?.email].filter(Boolean).join('  |  ')], ['Supplier address', sup?.address],
        ['Deliver to', s.address], ['Expected delivery', fmtDate(po.expected_delivery)]]} />
      <Lines head={['No.', 'Item code', 'Description', 'Brand / model', 'Qty', 'Unit cost (₦)', 'Line total (₦)']} rows={rows} right={[4, 5, 6]} />
      <Totals items={[['Subtotal excl. VAT', fmtMoney(po.subtotal_excl_vat)], ['VAT', fmtMoney(po.vat)], ['TOTAL', fmtMoney(po.total_incl_vat), true]]} />
      <Fields items={[['Payment terms', `${dep}% on release of the goods, balance within ${s.supplierCreditDays ?? 30} days of delivery`],
        ['Notes', 'Goods must be new, genuine and in original packaging, with the serial number of every panel, inverter and battery on the delivery note.']]} />
      <Signatures lines={[{ label: 'Authorised by (Empire)', user: /draft|cancel/i.test(String(po.order_state || '')) ? '' : po._createdBy, when: po.po_date },
        'Accepted by (Supplier)']} />
    </>
  )
}

/** Who signed a line, once they have done it: a login (e.g. who confirmed the payment) or a technician by name. */
type Signer = { label: string; user?: any; tech?: any; when?: any; name?: string }

/** A signed line: their saved signature (drawn once in My account), full name and date; with no signature saved,
 *  their full name and date. Not done yet: a blank line to sign on paper. */
function SignLine({ l }: { l: Signer | string }) {
  const x: Signer = typeof l === 'string' ? { label: l } : l
  const user = String(x.user || '').trim(), tech = String(x.tech || '').trim()
  const { data } = useQuery({
    queryKey: ['signature', user, tech],
    queryFn: () => api.get<Record<string, { name: string; image?: string }>>('/signatures', { params: { users: user || undefined, techs: tech || undefined } }).then((r) => r.data),
    enabled: !!(user || tech), staleTime: 300_000,
  })
  const sig = data?.[user] || data?.['tech:' + tech]
  const name = sig?.name || x.name
  const when = x.when ? fmtDate(String(x.when).slice(0, 10)) : ''
  if (!name) return <p>{x.label}: ____________________    Date: ____________</p>
  return (
    <div className="break-inside-avoid">
      <p className="mb-0.5">{x.label}:</p>
      {sig?.image
        ? <img src={sig.image} alt={`Signature of ${name}`} className="h-12 max-w-[60mm] object-contain object-left" />
        : <p className="italic text-gray-500 text-[11px]">Signed electronically</p>}
      <p className="border-t border-gray-400 inline-block min-w-[60mm] pt-0.5">{name}{when ? `    Date: ${when}` : ''}</p>
    </div>
  )
}

function Signatures({ lines }: { lines: (Signer | string)[] }) {
  return (
    <div className="mt-8 space-y-6">
      {lines.map((l) => <SignLine key={typeof l === 'string' ? l : l.label} l={l} />)}
    </div>
  )
}

/* ---------- Work order ---------- */

function WorkOrder({ s, d, id, meta }: P) {
  const wo = find(d.Work_Orders, 'wo_no', id)
  if (!wo) return <Missing what="Work order" id={id} />
  const cust = find(d.Customers, 'full_name', wo.customer)
  const tech = find(d.Technicians, 'name', wo.technician)
  const woLines = (d.WO_Lines || []).filter((l) => eq(l.wo_no, id))
  const pkgDef = meta.packages.find((p) => eq(p.name, wo.package))
  const fromWo = woLines.length > 0
  const equip = fromWo
    ? woLines.map((l, i) => [i + 1, l.item_code || '', l.description || '', l.category || '', l.qty_required ?? '', l.qty_issued ?? '', l.line_status || ''])
    : (pkgDef ? (d.Package_BOM || []).filter((b) => Number(b[pkgDef.bomKey] || 0) > 0) : [])
        .map((b, i) => [i + 1, b.item_code || '', b.description || '', b.category || '', b[pkgDef!.bomKey], '', ''])
  const serials = (d.Inventory || []).filter((r) => eq(r.work_order_no, id) || (!r.work_order_no && r.sale_id && eq(r.sale_id, wo.sale_id)))
  const moves = (d.Stock_Movements || []).filter((m) => eq(m.work_order_no, id))
  const techText = [wo.technician, wo.technician_id ? `(${wo.technician_id})` : '', tech?.phone ? ` |  ${tech.phone}` : ''].filter(Boolean).join(' ')
  return (
    <>
      <Letterhead s={s} title="WORK ORDER" />
      <Fields items={[['Work order no.', wo.wo_no], ['Date issued', fmtDate(wo.date_issued)], ['Sale ID', wo.sale_id], ['Customer', wo.customer],
        ['Customer phone', cust?.phone], ['Site address', wo.site_address], ['Package', wo.package], ['Technician', techText],
        ['Scheduled start', fmtDate(wo.scheduled_start)], ['Target completion', fmtDate(wo.target_completion)], ['Status', wo.status],
        ['Equipment issued on', fmtDate(wo.equipment_issued_on)], ['Empire trainees on site', wo.empire_trainees_on_site]]} />
      <p className="font-semibold text-empire-navy mb-1">
        {fromWo ? 'EQUIPMENT TO INSTALL (work order lines)' : 'EQUIPMENT TO INSTALL (standard package list)'}
      </p>
      <Lines head={['No.', 'Item code', 'Description', 'Category', 'Qty req.', 'Qty issued', 'Status / checked']} rows={equip} right={[4, 5]} />
      <p className="font-semibold text-empire-navy mb-1">SERIAL NUMBERS ISSUED</p>
      <Lines head={['No.', 'Item code', 'Description', 'Make / model', 'Checked', 'Serial number', 'Status']}
        rows={serials.map((r, i) => [i + 1, r.item_code || '', r.description || '', `${r.make_actual || ''} ${r.model_actual || ''}`.trim(), '☐', r.serial_number || '', r.status || ''])}
        right={[]} />
      <p className="mb-3 text-gray-600">Units issued to this work order: {serials.length}</p>
      <p className="font-semibold text-empire-navy mb-1">STOCK MOVEMENTS FOR THIS WORK ORDER</p>
      <Lines head={['Date', 'Description', 'Item code', 'Type', 'Qty out', 'Qty in']}
        rows={moves.map((m) => [fmtDate(m.date), m.description || '', m.item_code || '', m.type || '', m.qty_out ?? '', m.qty_in ?? ''])} right={[4, 5]} />
      <Fields items={[['Job notes', wo.notes], ['QC result', wo.qc_result_qc_01], ['Schedule C signed?', wo.schedule_c_signed]]} />
      <Signatures lines={[
        // the technician signs once the job is done (their signature from their portal)
        { label: 'Technician', tech: /complet|qc passed|closed/i.test(String(wo.status || '')) ? wo.technician : '', when: wo.actual_completion },
        'Customer (accepted the installation)',
        { label: 'Authorised by (Empire)', user: wo._createdBy, when: wo.date_issued }]} />
    </>
  )
}

function Assessment({ s, d, id }: P) {
  const a = find(d.Site_Assessments, 'assessment_id', id)
  if (!a) return <Missing what="Site assessment" id={id} />
  let loads: any[] = []
  try { loads = a.load_list ? JSON.parse(a.load_list) : [] } catch { loads = [] }
  loads = loads.filter((l) => l && Number(l.watts) > 0)
  const own = [Number(a.existing_inverter_kva) > 0 && `${a.existing_inverter_kva} kVA inverter`, Number(a.existing_battery_kwh) > 0 && `${a.existing_battery_kwh} kWh battery`,
    Number(a.existing_panels) > 0 && `${a.existing_panels} panels`].filter(Boolean).join(', ')
  return (
    <>
      <Letterhead s={s} title="SITE ASSESSMENT" />
      <Fields items={[['Assessment no.', a.assessment_id], ['Date', fmtDate(a.date_done || a.booked_for)], ['Customer', a.customer_name], ['Phone', a.phone],
        ...(a.site_contact_name || a.site_contact_phone ? [['Contact on site', [a.site_contact_name, a.site_contact_phone].filter(Boolean).join(', ')] as [string, any]] : []),
        ['Site address', a.site_address], ['Assessed by', a.assessor_staff || a.assessor_technician]]} />
      <p className="font-semibold text-empire-navy mb-1">THE SITE</p>
      <Fields items={[['Property', a.property_type], ['Roof', [a.roof_type, a.roof_direction && `facing ${a.roof_direction}`].filter(Boolean).join(', ')],
        ['Shading', a.shading], ['Usable roof space', a.usable_roof_m2 ? `${a.usable_roof_m2} m² (about ${a.panels_that_fit || 0} panels)` : ''],
        ['Cable run', a.cable_run_m ? `${a.cable_run_m} m` : ''], ['Earthing', a.earthing],
        ['Grid power', a.grid_hours_day !== '' && a.grid_hours_day != null ? `${a.grid_hours_day} hours a day` : ''],
        ['Generator', Number(a.generator_kva) > 0 ? `${a.generator_kva} kVA` : 'None'], ['Equipment you already have', own ? `${own}${a.existing_condition ? ` (${String(a.existing_condition).toLowerCase()})` : ''}` : 'None']]} />
      {(a.audit_json || a.audit_verdict) && (
        <>
          <p className="font-semibold text-empire-navy mb-1">YOUR EXISTING SYSTEM{String(a.visit_type || '').startsWith('Audit') ? ' (AUDIT)' : ''}</p>
          <Fields items={[...auditLines(a.audit_json), ...(a.audit_findings ? [['Findings', String(a.audit_findings).split('\n').join('; ')] as [string, any]] : []),
            ...(a.audit_verdict ? [['What we advise', a.audit_verdict] as [string, any]] : [])]} />
        </>
      )}
      {loads.length > 0 && <p className="font-semibold text-empire-navy mb-1">YOUR POWER NEEDS</p>}
      <Lines head={['No.', 'Appliance', 'Watts each', 'How many', 'Hours a day', 'kWh a day']}
        rows={loads.map((l, i) => [i + 1, l.item || 'Appliance', l.watts, l.qty || 1, l.hours || 0,
          ((Number(l.watts) * (Number(l.qty) || 1) * (Number(l.hours) || 0)) / 1000).toFixed(2)])} right={[2, 3, 4, 5]} />
      <Fields items={[['Peak load', a.peak_load_w !== '' ? `${Number(a.peak_load_w).toLocaleString('en-NG')} W` : ''], ['Energy used a day', a.daily_kwh !== '' ? `${a.daily_kwh} kWh` : '']]} />
      <p className="font-semibold text-empire-navy mb-1">OUR RECOMMENDATION</p>
      <Fields items={[['Inverter', a.suggested_inverter], ['Battery', a.suggested_battery], ['Solar panels', a.suggested_panels], ['Notes', a.notes]]} />
      <p className="text-gray-600 mb-4">This assessment is free and places you under no obligation. Your quotation{a.quote_no ? ` (${a.quote_no})` : ''} is priced from it.</p>
      <Signatures lines={[{ label: 'Assessed by (Empire)', user: /done/i.test(String(a.status || '')) ? a._createdBy : '', when: a.date_done }, 'Customer']} />
    </>
  )
}

/* ---------- Automobile documents (Empire Auto workbook: Quotation, Invoice and Receipt print tabs) ---------- */

const pct = (v: any) => `${+(Number(v ?? 0.075) * 100).toFixed(2)}%`

function AutoSign() {
  return <div className="mt-8"><p>Authorised signature: ____________________    Date: ____________</p></div>
}

function AutoQuote({ s, d, id }: P) {
  const q = find(d.Auto_Quotations, 'quote_no', id)
  if (!q) return <Missing what="Quotation" id={id} />
  const discount = Number(q.discount || 0)
  return (
    <>
      <Letterhead s={s} title="QUOTATION" />
      <Fields items={[['Quote no.', q.quote_no], ['Date', fmtDate(q.quote_date)], ['Valid until', fmtDate(q.valid_until)],
        ['Prepared for', q.customer_name], ['Phone', q.phone], ['Address / email', q.address_email]]} />
      <Lines head={['Description', 'Amount (₦)']} rows={[[q.description || '', fmtMoney(q.price)]]} right={[1]} />
      <Totals items={[
        ...(discount ? [['Less discount', fmtMoney(-discount)] as [string, any]] : []),
        ['TOTAL', fmtMoney(q.total), true],
        ...(Number(q.of_which_vat) ? [[`of which VAT${eq(q.vat_yes_no, 'Yes') && !q.vat_override ? ` (${pct(s.autoVatRate)})` : ''}`, fmtMoney(q.of_which_vat)] as [string, any],
          ['Total excl. VAT', fmtMoney(q.total_excl_vat)] as [string, any]] : [])]} />
      <Bank s={s} />
      <p className="mb-2">This quotation is valid until {fmtDate(q.valid_until)}. Prices may change after that date.</p>
      {q.notes && <p className="mb-2"><span className="text-gray-500">Notes: </span>{q.notes}</p>}
      <AutoSign />
    </>
  )
}

function AutoInvoice({ s, d, id }: P) {
  const v = find(d.Auto_Invoices, 'invoice_no', id)
  if (!v) return <Missing what="Invoice" id={id} />
  return (
    <>
      <Letterhead s={s} title="INVOICE" />
      <Fields items={[['Invoice no.', v.invoice_no], ['Date', fmtDate(v.invoice_date)], ['Due date', fmtDate(v.due_date)], ['Status', v.status],
        ['Bill to', v.bill_to], ...taxIdField(find(d.Auto_Customers, 'full_name', v.bill_to)), ['Phone', v.phone], ['Address / email', v.address_email]]} />
      <Lines head={['Description', 'Amount (₦)']} rows={[[v.description || '', fmtMoney(v.amount)]]} right={[1]} />
      <Totals items={[['TOTAL', fmtMoney(v.amount), true],
        ...(Number(v.of_which_vat) ? [[`of which VAT${eq(v.vat_yes_no, 'Yes') && !v.vat_override ? ` (${pct(s.autoVatRate)})` : ''}`, fmtMoney(v.of_which_vat)] as [string, any],
          ['Total excl. VAT', fmtMoney(v.amount_excl_vat)] as [string, any]] : []),
        ['Amount paid', fmtMoney(v.amount_paid)], ['BALANCE DUE', fmtMoney(v.balance_due), true]]} />
      <Bank s={s} />
      <p className="mb-2">Please use the invoice number {v.invoice_no} as the payment reference.</p>
      {v.notes && <p className="mb-2"><span className="text-gray-500">Notes: </span>{v.notes}</p>}
      <AutoSign />
    </>
  )
}

function AutoReceipt(props: P) {
  if (isBehalfRepayment(props.id)) return <BehalfRepaymentReceipt {...props} />
  return <BuyerVendorReceipt {...props} />
}

function BehalfRepaymentReceipt({ s, d, id }: P) {
  const p = find(d.Auto_Client_Loan_Repayments, 'repayment_no', id)
  if (!p) return <Missing what="Receipt" id={id} />
  const l = find(d.Auto_Client_Loans, 'loan_no', p.loan_no)
  const amount = Number(p.amount || 0)
  return (
    <>
      <Letterhead s={s} title="RECEIPT" />
      <Fields items={[['Receipt no.', p.repayment_no], ['Date', fmtDate(p.date_paid)], ['Received from', p.client || l?.client],
        ['Being payment for', `Repayment of payment made on your behalf ${p.loan_no}${l?.purpose ? ` (${l.purpose})` : ''}`],
        ['Payment method', p.payment_method], ['Reference', p.reference]]} />
      <div className="border-y-2 border-empire-navy py-2 mb-3 flex items-baseline justify-between">
        <span className="font-semibold">AMOUNT RECEIVED (₦)</span>
        <span className="text-lg font-extrabold text-empire-navy tabular-nums">{fmtMoney(amount)}</span>
      </div>
      <Fields items={[['Amount in words', amountInWords(amount)],
        ...(l ? [['Total due on ' + l.loan_no, fmtMoney(l.total_due)] as [string, any], ['Recovered so far', fmtMoney(l.repaid)] as [string, any],
          ['Still to recover', fmtMoney(l.balance)] as [string, any]] : [])]} />
      {p.notes && <p className="mb-2"><span className="text-gray-500">Notes: </span>{p.notes}</p>}
      <p className="mb-2">Thank you for your payment.</p>
      <AutoSign />
    </>
  )
}

function BuyerVendorReceipt({ s, d, id }: P) {
  const vendor = isVendorReceipt(id)
  const p = vendor ? find(d.Auto_Vendor_Payments, 'receipt_no', id) : find(d.Auto_Buyer_Payments, 'receipt_no', id)
  if (!p) return <Missing what="Receipt" id={id} />
  const fleet = vendor ? find(d.Auto_Fleet_Cars, 'fleet_car_id', p.fleet_car_id) : undefined
  const sale = vendor ? undefined : find(d.Auto_Sales, 'car_id', p.car_id)
  const amount = Number(p.amount_received || 0)
  const forText = vendor
    ? `Fleet car ${p.fleet_car_id}${fleet ? `: ${[fleet.vehicle_year_make_model, fleet.plate_number].filter(Boolean).join(', ')}` : ''}${p.for_month ? ` (${fmtDate(p.for_month)})` : ''}`
    : `Vehicle: ${sale?.vehicle || p.car_id}`
  return (
    <>
      <Letterhead s={s} title="RECEIPT" />
      <Fields items={[['Receipt no.', p.receipt_no], ['Date', fmtDate(vendor ? p.date_received : p.payment_date)],
        ['Received from', vendor ? p.vendor_operator : p.buyer_name],
        ...(vendor ? [] : taxIdField(find(d.Auto_Customers, 'full_name', p.buyer_name))), ['Being payment for', forText],
        ['Payment type', vendor ? 'Fleet monthly payment' : p.payment_type], ['Payment method', p.payment_method],
        ['Reference', vendor ? p.reference : p.reference_receipt]]} />
      <div className="border-y-2 border-empire-navy py-2 mb-3 flex items-baseline justify-between">
        <span className="font-semibold">AMOUNT RECEIVED (₦)</span>
        <span className="text-lg font-extrabold text-empire-navy tabular-nums">{fmtMoney(amount)}</span>
      </div>
      <Fields items={[['Amount in words', amountInWords(amount)],
        vendor ? ['Fleet account arrears today', fmtMoney(fleet?.vendor_arrears ?? 0)] : ['Balance on this car after this payment', fmtMoney(p.balance_after_this)]]} />
      <p className="mb-2">Thank you for your payment.</p>
      <AutoSign />
    </>
  )
}

function AutoVoucher(props: P) {
  if (isBehalf(props.id)) return <BehalfVoucher {...props} />
  return <SupplierClientVoucher {...props} />
}

/** Notice to a fleet client of a payment Empire made on their behalf, and how it will be recovered. */
function BehalfVoucher({ s, d, id }: P) {
  const l = find(d.Auto_Client_Loans, 'loan_no', id)
  if (!l) return <Missing what="Payment on your behalf" id={id} />
  const fleet = find(d.Auto_Fleet_Cars, 'fleet_car_id', l.fleet_car_id)
  const amount = Number(l.amount || 0)
  const charge = Number(l.charge_pct || 0)
  return (
    <>
      <Letterhead s={s} title="PAYMENT ON YOUR BEHALF" />
      <Fields items={[['Reference no.', l.loan_no], ['Date paid', fmtDate(l.date_given)], ['For', l.client],
        ['Fleet car', l.fleet_car_id ? `${l.fleet_car_id}${fleet ? ` (${[fleet.vehicle_year_make_model, fleet.plate_number].filter(Boolean).join(', ')})` : ''}` : ''],
        ['Paid to', l.paid_by_company_to], ['Purpose', l.purpose], ['Details', l.description]]} />
      <div className="border-y-2 border-empire-navy py-2 mb-3 flex items-baseline justify-between">
        <span className="font-semibold">AMOUNT PAID ON YOUR BEHALF (₦)</span>
        <span className="text-lg font-extrabold text-empire-navy tabular-nums">{fmtMoney(amount)}</span>
      </div>
      <Fields items={[['Amount in words', amountInWords(amount)]]} />
      <Totals items={[['Amount paid on your behalf', fmtMoney(amount)],
        ...(charge > 0 ? [[`Charge (${pct(charge)})`, fmtMoney(Number(l.total_due || 0) - amount)] as [string, any]] : []),
        ['TOTAL TO BE RECOVERED', fmtMoney(l.total_due), true], ['Recovered so far', fmtMoney(l.repaid)], ['STILL TO RECOVER', fmtMoney(l.balance), true]]} />
      <Fields items={[['How it is recovered', l.repayment_method],
        ...(Number(l.monthly_instalment) > 0 ? [['Monthly amount', fmtMoney(l.monthly_instalment)] as [string, any]] : []),
        ...(l.first_repayment_month ? [['Starting', fmtDate(l.first_repayment_month)] as [string, any]] : [])]} />
      <p className="mb-2">This amount will be recovered from your car&apos;s monthly earnings as shown above, or you may pay it back directly to the account below.</p>
      <Bank s={s} />
      {l.notes && <p className="mb-2"><span className="text-gray-500">Notes: </span>{l.notes}</p>}
      <Signatures lines={[{ label: 'Prepared by', user: l._createdBy, when: l.date_given }, 'Approved by', 'Acknowledged by (client)']} />
    </>
  )
}

function SupplierClientVoucher({ s, d, id }: P) {
  const client = isClientVoucher(id)
  const p = client ? find(d.Auto_Client_Payments, 'voucher_no', id) : find(d.Auto_Supplier_Payments, 'voucher_no', id)
  if (!p) return <Missing what="Payment voucher" id={id} />
  const fleet = client ? find(d.Auto_Fleet_Cars, 'fleet_car_id', p.fleet_car_id) : undefined
  const who = client ? find(d.Auto_Clients, 'client_name', p.client_owner) : find(d.Auto_Suppliers, 'supplier_name', p.supplier_name)
  const bank = [who?.bank_name, who?.account_name, who?.account_number].filter(Boolean).join(', ') || (client ? fleet?.client_bank_details : '') || ''
  const amount = Number((client ? p.amount_paid_to_client : p.amount) || 0)
  const forText = client
    ? `Owner's share for fleet car ${p.fleet_car_id}${fleet ? ` (${[fleet.vehicle_year_make_model, fleet.plate_number].filter(Boolean).join(', ')})` : ''}${p.for_month ? `, ${fmtDate(p.for_month)}` : ''}`
    : [p.what_for, p.car_id ? `Car ${p.car_id}` : ''].filter(Boolean).join(' · ')
  const usd = !client && String(p.currency || '').toUpperCase() === 'USD'
  return (
    <>
      <Letterhead s={s} title="PAYMENT VOUCHER" />
      <Fields items={[['Voucher no.', p.voucher_no], ['Date paid', fmtDate(client ? p.date_paid : p.payment_date)],
        ['Paid to', client ? p.client_owner : p.supplier_name], ...(client ? [] : [['Supplier type', p.supplier_type] as [string, any]]),
        ['Phone', who?.phone || (client ? fleet?.client_phone : '')], ['Bank details', bank], ['Being payment for', forText],
        ['Payment method', p.payment_method], ['Reference', client ? p.reference : p.reference_receipt]]} />
      <div className="border-y-2 border-empire-navy py-2 mb-3 flex items-baseline justify-between">
        <span className="font-semibold">AMOUNT PAID (₦)</span>
        <span className="text-lg font-extrabold text-empire-navy tabular-nums">{fmtMoney(amount)}</span>
      </div>
      <Fields items={[['Amount in words', amountInWords(amount)],
        ...(usd ? [['Paid in dollars', `$${Number(p.amount_in_currency || 0).toLocaleString('en-US')} at ₦${Number(p.rate_usd || s.autoFxRate || 0).toLocaleString('en-NG')} per $1`] as [string, any]] : [])]} />
      {client && (
        <Totals items={[["Owner's share collected for the month", fmtMoney(p.client_share_collected_for_month)],
          ['Less deductions', fmtMoney(-Number(p.deductions || 0))], ...(p.deduction_details ? [['Deductions for', p.deduction_details] as [string, any]] : []),
          ...(Number(p.loan_repayment) > 0 ? [[`Less recovered for payment made on your behalf (${p.loan_no})`, fmtMoney(-Number(p.loan_repayment))] as [string, any]] : []),
          ['PAID NOW', fmtMoney(amount), true], ['Still owed for the month', fmtMoney(p.still_owed_for_month)]]} />
      )}
      {p.notes && <p className="mb-2"><span className="text-gray-500">Notes: </span>{p.notes}</p>}
      <Signatures lines={[{ label: 'Prepared by', user: p._createdBy, when: p.date_paid || p.payment_date }, 'Approved by', 'Received by (payee)']} />
    </>
  )
}

/* ---------- Client statement (fleet car owners), worked out on the server ---------- */

function StatementBlock({ b }: { b: ReportBlock }) {
  if (b.type === 'kv') {
    return (
      <div className="mb-3 break-inside-avoid">
        {b.title && <p className="font-semibold text-empire-navy mb-1">{b.title.toUpperCase()}</p>}
        <table className="w-full"><tbody>
          {b.items.map((it, i) => (
            <tr key={it.label} className={i === b.items.length - 1 && it.type === 'money' ? 'font-bold text-empire-navy border-t border-gray-300' : ''}>
              <td className="py-0.5 pr-4">{it.label}</td>
              <td className={`py-0.5 ${it.type === 'money' ? 'text-right tabular-nums' : ''}`}>{fmtReport(it.type, it.value) || '—'}</td>
            </tr>
          ))}
        </tbody></table>
      </div>
    )
  }
  const right = (t: string) => t === 'money' || t === 'number' || t === 'percent'
  const rows = b.rows.map((r) => b.columns.map((c) => fmtReport(c.type, r[c.key])))
  if (b.total) rows.push(b.columns.map((c) => (b.total![c.key] === undefined ? '' : fmtReport(c.type, b.total![c.key]))))
  return (
    <div className="mb-3 break-inside-avoid">
      <p className="font-semibold text-empire-navy mb-1">{b.title.toUpperCase()}</p>
      {b.rows.length === 0 ? <p className="text-gray-500 mb-2">None this month.</p>
        : <Lines head={b.columns.map((c) => c.label)} rows={rows} right={b.columns.map((c, i) => (right(c.type) ? i : -1)).filter((i) => i >= 0)} />}
    </div>
  )
}

function AutoStatement({ s, d, id }: P) {
  const st = find(d.Auto_Client_Statements, 'statement_no', id)
  const month = st?.month ? String(st.month).slice(0, 7) : ''
  const { data: rep, isLoading, isError } = useQuery({
    queryKey: ['ops-report', 'auto_client_statement', st?.client, month],
    queryFn: () => getReport('auto_client_statement', { client: String(st!.client), month }),
    enabled: !!st,
  })
  if (!st) return <Missing what="Statement" id={id} />
  if (isLoading) return <p className="text-gray-500">Working out the statement…</p>
  if (isError || !rep) return <p className="text-red-600">Could not work out the statement.</p>
  const [first, ...rest] = rep.blocks
  return (
    <>
      <Letterhead s={s} title="STATEMENT" />
      <Fields items={[['Statement no.', st.statement_no], ['Date', fmtDate(st.month)],
        ...(first && first.type === 'kv' ? first.items.map((it) => [it.label, fmtReport(it.type, it.value)] as [string, any]) : [])]} />
      {rest.map((b, i) => <StatementBlock key={i} b={b} />)}
      <Bank s={s} />
      <p className="mb-2">Please check this statement and tell us within 14 days if anything is not right. Thank you for trusting us with your car.</p>
      <Signatures lines={[{ label: 'Prepared by', user: st?._createdBy }]} />
    </>
  )
}
