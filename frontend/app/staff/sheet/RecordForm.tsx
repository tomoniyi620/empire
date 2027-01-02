'use client'
import { useEffect, useMemo, useState } from 'react'
import MoneyInput from '@/components/MoneyInput'
import Link from 'next/link'
import { useRouter } from 'next/navigation'
import { useQueries, useQuery, useQueryClient } from '@tanstack/react-query'
import { CalendarClock, ChevronDown, ChevronRight, Copy, ListTree, Printer, Trash2, Wallet, X } from 'lucide-react'
import toast from 'react-hot-toast'
import {
  copyQuoteToInvoice, getPoFromQuote, getPoRestock, sizePoLines, getWoParts, myDepts, createRow, deleteRow, errorMessage, fmtValue, getRows, idKey, updateRow, paymentConfirmed, PRINTABLE, vatSuspendedOn, customerTypeFromLead,
  type OpsColumn, type OpsMeta, type OpsRow, type OpsSheet,
} from '@/lib/ops'
import { ItemInfo, PoLinesPicker } from './PoHelpers'
import WoStock from './WoStock'
import ProofOfPayment, { PROOF_SHEETS, attachProof } from './ProofOfPayment'
import RecordDocuments, { uploadPendingDocs } from './RecordDocuments'
import { DOC_SHEETS } from '@/lib/recordDocs'
import CheckInMessage from './CheckInMessage'
import AssessmentMessage from './AssessmentMessage'
import PoReceive from './PoReceive'
import RfqFiles from './RfqFiles'
import FinanceChecklist from './FinanceChecklist'
import api from '@/lib/api'
import BoxLink from './BoxLink'
import { PreTaskChecklist, ToolboxTalkMaterial } from '@/components/hse/SafetyMaterial'
import { whereAmI } from '@/components/LabelPhoto'
import ClearDate from '@/components/ClearDate'
import { getAuthUser } from '@/lib/auth'
import LinesEditor, { PackageSummary, quoteLineExcl, warrantyPrice, LINE_CFG, INLINE_LINE_SHEETS, blankLine, checkLines, sizesFor, draftsFrom, saveLines, type LineDraft } from './LinesEditor'
import SearchSelect, { rowSub, type PickOption } from './SearchSelect'
import { useAppBase } from '@/lib/appBase'
import { confirmDelete } from '@/lib/confirm'

interface Props {
  meta: OpsMeta
  sheet: OpsSheet
  row: OpsRow | null
  defaults?: Record<string, any>
  onClose: () => void
  /** After saving; for a new entry, its key and values (to offer the next step in the workflow). */
  onSaved: (saved?: { key: string; values: Record<string, any>; isNew: boolean }) => void
}

/** Value as shown in an input box. Percent values are stored as fractions (0.6) and typed as 60. */
function toInput(col: OpsColumn, v: any): string {
  if (v === null || v === undefined) return ''
  if (col.type === 'percent' && v !== '') {
    const n = Number(v)
    return Number.isNaN(n) ? String(v) : String(+(n * 100).toFixed(4))
  }
  if (col.type === 'date') return String(v).slice(0, 10)
  return String(v)
}

const INSTALL_CODE = 'SVC-INST'
const todayIso = () => { const d = new Date(); return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10) }
const plusDays = (iso: string, n: number) => { const d = new Date(`${iso.slice(0, 10)}T12:00:00`); d.setDate(d.getDate() + n); return d.toISOString().slice(0, 10) }

function fromInput(col: OpsColumn, s: string): any {
  if (s.trim() === '') return ''
  if (col.type === 'percent') {
    const n = Number(s.replace('%', ''))
    return Number.isNaN(n) ? s : n / 100
  }
  return s
}

/** Customers fields that are only for finance: not asked of a cash customer. */
const CASH_HIDDEN = ['guarantor_1_name', 'guarantor_1_phone', 'guarantor_2_name', 'guarantor_2_phone', 'kyc_and_both_guarantors_documents_complete', 'finance_approval']

export default function RecordForm({ meta, sheet, row, defaults = {}, onClose, onSaved }: Props) {
  const base = useAppBase()
  const isNew = !row
  const editable = sheet.canEdit
  const inputs = sheet.columns.filter((c) => c.input && !c.hidden)
  const calculated = sheet.columns.filter((c) => !c.input && !c.hidden && !c.id)
  const idk = idKey(sheet)

  const validDays = Number(meta.settings?.quoteValidDays ?? 21) || 21
  const [values, setValues] = useState<Record<string, string>>(() => {
    const v: Record<string, string> = {}
    for (const c of inputs) v[c.key] = toInput(c, row ? row[c.key] : defaults[c.key])
    // a new quote: dated today and valid for 3 weeks (can be changed)
    if (!row && sheet.name === 'Quotations') {
      if ('quote_date' in v && !v.quote_date) v.quote_date = todayIso()
      if ('valid_until' in v && !v.valid_until) v.valid_until = plusDays(v.quote_date || todayIso(), validDays)
    }
    // a payment starts as Pending; payments recorded before the status existed are confirmed
    if (sheet.name === 'Payments' && 'payment_status' in v && !v.payment_status) v.payment_status = row ? 'Confirmed' : 'Pending'
    return v
  })
  // the sale's VAT as the app worked it out when the form opened: sent only if changed by hand, so a sale opened and saved
  // does not keep a fixed VAT figure (it follows Settings → VAT suspended on solar equipment, either way)
  const [openedVat] = useState(() => values.vat ?? '')
  const [saving, setSaving] = useState(false)
  const [proofFile, setProofFile] = useState<File | null>(null)
  const hasProof = PROOF_SHEETS.includes(sheet.name)
  const hasDocs = DOC_SHEETS.includes(sheet.name)
  const [docFiles, setDocFiles] = useState<File[]>([])
  const [showCalc, setShowCalc] = useState(!isNew)

  // Drop-down choices for columns that pick from another tab (customer, sale ID, item code ...)
  const refCols = inputs.filter((c) => c.type === 'ref' && c.ref)
  const refSheets = Array.from(new Set(refCols.map((c) => c.ref!.sheet))).filter((n) => meta.sheets.some((s) => s.name === n))
  const refQueries = useQueries({
    queries: refSheets.map((n) => ({ queryKey: ['ops-rows', n], queryFn: () => getRows(n), staleTime: 60_000 })),
  })
  // a list still on its way (not one this login may not read, or one that failed: those show the typed value, no spinner)
  const refPending = (n: string) => { const i = refSheets.indexOf(n); return i >= 0 && !!refQueries[i]?.isPending && !refQueries[i]?.isError }
  const refOptions = useMemo(() => {
    const out: Record<string, PickOption[]> = {}
    refCols.forEach((c) => {
      const i = refSheets.indexOf(c.ref!.sheet)
      const target = meta.sheets.find((s) => s.name === c.ref!.sheet)
      const targetCol = target?.columns.find((tc) => tc.col === c.ref!.col)
      const data = i >= 0 ? refQueries[i]?.data : undefined
      if (!targetCol || !data) return
      const seen = new Map<string, string>()
      for (const r of data) {
        const v = r[targetCol.key]
        if (v === null || v === undefined || v === '' || seen.has(String(v))) continue
        seen.set(String(v), c.ref!.sheet === 'Items'
          ? [r.description, [r.make, r.model_spec].filter(Boolean).join(' ')].filter(Boolean).join(' · ')
          : rowSub(r, targetCol.key))
      }
      const opts = Array.from(seen, ([value, sub]) => ({ value, sub }))
      // IDs (lead, quote, sale ...): the newest first, so a recent one is at the top of the list
      out[c.key] = targetCol.id && target?.prefix ? opts.reverse() : opts
    })
    return out
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [refQueries.map((q) => q.dataUpdatedAt).join(','), sheet.name])

  const childSheets = meta.sheets.filter((s) => s.parent?.[0] === sheet.name && !INLINE_LINE_SHEETS.includes(s.name))

  // Quotations, invoices, purchase orders and work orders: their lines are added and changed right here
  const lineCfg = LINE_CFG[sheet.name]
  const lineSheet = lineCfg ? meta.sheets.find((s) => s.name === lineCfg.sheet) : undefined
  const linesEditable = editable && !!lineSheet?.canEdit
  const myLinesQ = useQuery({ queryKey: ['ops-rows', lineCfg?.sheet], queryFn: () => getRows(lineCfg!.sheet), staleTime: 0, enabled: !!lineSheet && !isNew })
  const [drafts, setDrafts] = useState<LineDraft[] | null>(null)
  const [sizing, setSizing] = useState(false)

  useEffect(() => {
    if (!lineCfg || !lineSheet || drafts !== null) return
    if (isNew) setDrafts(linesEditable ? [blankLine(lineCfg, lineSheet)] : [])
    else if (myLinesQ.data) setDrafts(draftsFrom(lineCfg, lineSheet, myLinesQ.data, String(row?.[idk || ''] ?? '')))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [myLinesQ.data, lineSheet])

  // Purchase orders are built from PO lines: lines are entered first (blank PO no.) with an item from Items,
  // then a purchase order picks them up.
  const qc = useQueryClient()
  const router = useRouter()
  const isPoLine = sheet.name === 'PO_Lines'
  const isPo = sheet.name === 'Purchase_Orders'
  const isQuoteLine = sheet.name === 'Quotation_Lines'
  const isQuote = sheet.name === 'Quotations'
  const markup = Number(meta.settings?.markup ?? 0.2)
  const itemsQ = useQuery({ queryKey: ['ops-rows', 'Items'], queryFn: () => getRows('Items'), staleTime: 60_000, enabled: isPoLine || isPo || isQuoteLine || isQuote })

  // a quote's package: shown with its price and contents as soon as it is chosen, and counted in the total
  const pkg = sheet.name === 'Quotations' ? meta.packages.find((p) => p.name === values.package) : undefined
  const bomQ = useQuery({ queryKey: ['ops-rows', 'Package_BOM'], queryFn: () => getRows('Package_BOM'), staleTime: 60_000, enabled: !!pkg })
  const vatRate = Number(meta.settings?.vatRate ?? 0.075)
  const equipRate = vatSuspendedOn(meta.settings, values.quote_date || values.invoice_date) ? 0 : vatRate
  const pkgVat = pkg && (values.vat_on_package_blank_yes || '').toLowerCase() !== 'no' ? Math.round(pkg.cashPrice * equipRate) : 0
  // yearly maintenance (year 1): in the loan when financed, optional for cash
  const financedQ = values.sale_type === 'Financed' && String(meta.settings?.maintInLoan ?? 'Yes').toLowerCase() === 'yes'
  const maintOverride = String(values.maintenance_fee_override ?? '').trim()
  const maintFeeQ = maintOverride !== '' ? Number(maintOverride) || 0 : pkg ? pkg.maintFee : 0
  const maintOn = (financedQ || values.yearly_maintenance === 'Yes' || (maintOverride !== '' && values.yearly_maintenance !== 'No'))
  const maintAmt = isQuote && maintOn ? maintFeeQ : 0
  // extended warranty: priced as soon as the plan (and a prepaid term) is chosen
  const wPlan = values.warranty_plan || ''
  const wYears = wPlan === 'Annual' ? 1 : Number(values.warranty_years || 0)
  const isCustom = !pkg
  const covered = pkg ? pkg.cashPrice : (drafts || []).reduce((s, d) => s + quoteLineExcl(d, itemsQ.data, markup), 0)
  const wPrice = sheet.name === 'Quotations' && wPlan ? warrantyPrice(meta.settings, pkg?.name || '', covered, isCustom, wPlan, wYears) : null
  const wVat = wPrice && (values.vat_on_package_blank_yes || '').toLowerCase() !== 'no' ? Math.round(wPrice * vatRate) : 0
  const extraAmt = (pkg ? pkg.cashPrice + pkgVat : 0) + maintAmt + Math.round(maintAmt * vatRate) + (wPrice ? wPrice + wVat : 0)
  const extraLabel = [pkg && `package ${pkg.name}`, maintAmt && 'year-1 maintenance', wPrice && 'extended warranty'].filter(Boolean).join(' + ')
  const linesQ = useQuery({ queryKey: ['ops-rows', 'PO_Lines'], queryFn: () => getRows('PO_Lines'), staleTime: 0, enabled: isPo && editable })
  const [attach, setAttach] = useState<string[] | null>(null)
  const thisPo = row ? String(row.po_no ?? '') : ''
  const onPo = useMemo(() => (linesQ.data || []).filter((l) => thisPo && String(l.po_no ?? '') === thisPo), [linesQ.data, thisPo])
  useEffect(() => {
    if (!isPo || attach !== null || !linesQ.data) return
    const open = linesQ.data.filter((l) => !String(l.po_no ?? '').trim())
    // a new PO starts with every waiting line ticked; an existing one with none
    const keys: string[] = []
    setAttach(keys)
    // fill the supplier when all ticked lines' items have the same preferred supplier
    if (isNew && keys.length && itemsQ.data && !values.supplier) {
      const sups = new Set(open.map((l) => itemsQ.data!.find((i) => i.item_code === l.item_code)?.preferred_supplier || ''))
      const only = Array.from(sups)[0]
      if (sups.size === 1 && only) setValues((p) => ({ ...p, supplier: only }))
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isPo, linesQ.data, itemsQ.data])

  // Payments: what the customer is expected to pay, from the invoice (or the sale when there is no invoice)
  const isPayment = sheet.name === 'Payments'
  const rowsOfRef = (n: string) => refQueries[refSheets.indexOf(n)]?.data
  const salesRows = isPayment ? rowsOfRef('Sales') : undefined
  const invRows = isPayment ? rowsOfRef('Invoices') : undefined
  const eqi = (a: any, b: any) => String(a ?? '').trim().toLowerCase() === String(b ?? '').trim().toLowerCase()
  const payInv = isPayment && values.invoice_no ? invRows?.find((i) => eqi(i.invoice_no, values.invoice_no)) : undefined
  const paySale = isPayment && values.sale_id ? salesRows?.find((r) => eqi(r.sale_id, values.sale_id)) : undefined
  const due = payInv
    ? { what: `Invoice ${payInv.invoice_no}`, expected: Number(payInv.total || 0), paid: Number(payInv.paid || 0), balance: Math.max(0, Number(payInv.balance || 0)) }
    : paySale
    ? { what: `Sale ${paySale.sale_id}`, expected: Number(paySale.total_payable_by_customer_incl_vat || 0), paid: Number(paySale.paid_to_date || 0), balance: Math.max(0, Number(paySale.balance_outstanding || 0)) }
    : null
  useEffect(() => {
    if (!isPayment || !isNew || !editable) return
    // a sale with exactly one unpaid invoice: pay against that invoice
    if (paySale && !values.invoice_no && invRows) {
      const open = invRows.filter((i) => eqi(i.sale_id, paySale.sale_id) && Number(i.balance || 0) > 0)
      if (open.length === 1) { setValues((p) => ({ ...p, invoice_no: String(open[0].invoice_no) })); return }
    }
    // the amount starts at what is still to pay
    if (due && due.balance > 0 && !values.amount) setValues((p) => ({ ...p, amount: String(Math.round(due.balance)) }))
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isPayment, values.sale_id, values.invoice_no, invRows, salesRows])

  // HSE forms at a job: choosing the work order fills Location with the job's address (the work order's site address,
  // else the customer's address) and the business; "Use where I am" puts in the phone's GPS position instead
  const isHse = ['Safety_Inspections', 'Permits_To_Work', 'Toolbox_Talks', 'Pre_Task_Assessments', 'HSE_Incidents'].includes(sheet.name)
  const hseWo = isHse && editable ? String(values.work_order || '') : ''
  const hseWoQ = useQuery({ queryKey: ['ops-rows', 'Work_Orders'], queryFn: () => getRows('Work_Orders'), staleTime: 60_000, enabled: !!hseWo })
  const hseCustQ = useQuery({ queryKey: ['ops-rows', 'Customers'], queryFn: () => getRows('Customers'), staleTime: 60_000, enabled: !!hseWo, retry: false })
  useEffect(() => {
    if (!hseWo || !hseWoQ.data) return
    const wo = hseWoQ.data.find((r) => eqi(r.wo_no || r._key, hseWo))
    if (!wo) return
    const cust = hseCustQ.data?.find((c) => eqi(c.full_name, wo.customer))
    const addr = String(wo.site_address || cust?.address_with_landmark || cust?.address || '').trim()
    setValues((p) => {
      const n = { ...p }
      if (addr && !String(p.location || '').trim()) n.location = addr
      if (!p.business) n.business = sheet.name === 'HSE_Incidents' ? 'Green Energy' : 'Solar'
      return n
    })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [hseWo, hseWoQ.data, hseCustQ.data])
  // a customer from a lead: choosing the lead fills in their details (only boxes still empty); the name box also offers
  // the leads' names, so a lead can be picked by name or a new name typed in
  const isCustomer = sheet.name === 'Customers'
  const custLeadsQ = useQuery({ queryKey: ['ops-rows', 'Leads'], queryFn: () => getRows('Leads'), staleTime: 60_000, enabled: isCustomer && editable, retry: false })
  const custLead = isCustomer && editable ? String(values.lead_id_if_from_a_lead || '') : ''
  useEffect(() => {
    if (!custLead || !custLeadsQ.data) return
    const l = custLeadsQ.data.find((r) => eqi(r.lead_id || r._key, custLead))
    if (!l) return
    setValues((p) => {
      const n = { ...p }
      const fill = (k: string, val: any) => { if (val != null && String(val).trim() && !String(p[k] || '').trim()) n[k] = String(val).trim() }
      fill('full_name', l.lead_name)
      fill('phone', l.phone)
      fill('email', l.email)
      fill('address_with_landmark', l.location_address)
      fill('referred_by_marketer', l.marketer)
      fill('referred_by_employee', l.referring_employee)
      fill('type', customerTypeFromLead(l))
      return n
    })
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [custLead, custLeadsQ.data])
  // a new site assessment for a lead or customer that already has one: say so, so it is not booked twice
  const isNewSa = sheet.name === 'Site_Assessments' && isNew
  const saQ = useQuery({ queryKey: ['ops-rows', 'Site_Assessments'], queryFn: () => getRows('Site_Assessments'), staleTime: 30_000, enabled: isNewSa })
  const saTwin = isNewSa ? (saQ.data || []).find((a) => !/cancel/i.test(String(a.status || ''))
    && ((String(values.lead_id || '').trim() && eqi(a.lead_id, values.lead_id)) || (String(values.customer_name || '').trim() && eqi(a.customer_name, values.customer_name)))) : undefined
  const [gpsBusy, setGpsBusy] = useState(false)
  async function useMyPlace() {
    setGpsBusy(true)
    try {
      const f = await whereAmI()
      if (f.lat == null || f.lng == null) { toast.error(`${f.noGps || 'No location'}. Type the place instead.`); return }
      const gps = `GPS ${f.lat.toFixed(5)}, ${f.lng.toFixed(5)}${f.accuracyM ? ` (±${Math.round(f.accuracyM)} m)` : ''}`
      setValues((p) => ({ ...p, location: String(p.location || '').trim() ? `${String(p.location).trim()} · ${gps}` : gps }))
    } finally { setGpsBusy(false) }
  }

  // a work order starts from its quotation's parts list (custom quote builder) or its package list; quantities can then change
  const isWo = sheet.name === 'Work_Orders'
  const woSale = isWo ? String(values.sale_id || row?.sale_id || '') : ''
  const woPartsQ = useQuery({
    queryKey: ['wo-parts', row?.wo_no || 'new', woSale],
    queryFn: () => getWoParts(String(row?.wo_no || 'new'), woSale),
    enabled: isWo && !!woSale && linesEditable,
    staleTime: 30_000,
  })
  const woSeed = woPartsQ.data && woPartsQ.data.lines.length
    ? { label: `Fill from the ${woPartsQ.data.source}`, lines: woPartsQ.data.lines.map((l) => ({ item: l.item_code, qty: l.qty, size: l.size, why: l.why })) }
    : undefined
  // a purchase order can be filled from a quotation's parts list (package list and the quote's own items)
  const poQuote = isPo ? String(values.quote_no || '').trim() : ''
  const poPartsQ = useQuery({ queryKey: ['po-from-quote', poQuote], queryFn: () => getPoFromQuote(poQuote), enabled: !!poQuote && linesEditable, staleTime: 30_000 })
  const poSeed = poPartsQ.data && poPartsQ.data.lines.length
    ? { label: `Fill from quotation ${poQuote} (${poPartsQ.data.source})`, lines: poPartsQ.data.lines.map((l) => ({ item: l.item_code, qty: l.qty, size: l.size, why: l.why })) }
    : undefined
  // a purchase order with no quotation: ordering for stock, filled with what is below its reorder level
  const poSupplier = isPo ? String(values.supplier || '').trim() : ''
  const restockQ = useQuery({ queryKey: ['po-restock', poSupplier], queryFn: () => getPoRestock(poSupplier), enabled: isPo && !poQuote && linesEditable, staleTime: 30_000 })
  const restockSeed = !poQuote && restockQ.data && restockQ.data.lines.length
    ? { label: `Fill for stock: ${restockQ.data.lines.length} item${restockQ.data.lines.length === 1 ? '' : 's'} below the reorder level`, lines: restockQ.data.lines.map((l) => ({ item: l.item_code, qty: l.qty, size: l.size, why: l.why })) }
    : undefined
  // a request for quotation starts from the RFQ template's items (quantities blank, for Empire to fill in)
  const rfqTplQ = useQuery({ queryKey: ['rfq-template-lines'], queryFn: () => api.get<{ description: string; unit: string }[]>('/rfq/template-lines').then((r) => r.data),
    enabled: sheet.name === 'RFQs' && linesEditable, staleTime: 3_600_000 })
  const rfqSeed = sheet.name === 'RFQs' && rfqTplQ.data?.length
    ? { label: `Fill from the RFQ template (${rfqTplQ.data.length} items)`, lines: rfqTplQ.data.map((l) => ({ qty: 0, desc: l.description, unit: l.unit })) }
    : undefined
  const linesDirty = !!drafts?.some((d) => d.dirty || d.deleted)

  // Installation (SVC-INST) goes on every quote made of lines: a package already includes it. Added once to a new
  // or draft quote with no package; removed again if a package is then chosen and the line was not touched.
  const draftQuote = isQuote && (isNew || ['', 'Draft'].includes(String(row?.status ?? '')))
  const [autoInstall, setAutoInstall] = useState<string | null>(null)
  useEffect(() => {
    if (!isQuote || !linesEditable || !lineCfg || !lineSheet || drafts === null || !draftQuote) return
    const isInst = (d: LineDraft) => String(d.values.item_code_optional || '').trim().toUpperCase() === INSTALL_CODE
    if (pkg) {
      if (autoInstall) {
        setDrafts((ds) => (ds || []).filter((d) => !(d.id === autoInstall && !d.key && d.values.qty === '1' && !d.values.unit_price_excl_vat)))
        setAutoInstall(null)
      }
      return
    }
    if (autoInstall || drafts.some((d) => isInst(d) && !d.deleted)) return
    if (!itemsQ.data?.some((i) => String(i.item_code ?? '').toUpperCase() === INSTALL_CODE)) return
    const b = blankLine(lineCfg, lineSheet)
    b.values.item_code_optional = itemsQ.data.find((i) => String(i.item_code ?? '').toUpperCase() === INSTALL_CODE)!.item_code
    b.values.qty = '1'
    b.dirty = true
    setAutoInstall(b.id)
    setDrafts((ds) => [...(ds || []), b])
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isQuote, linesEditable, drafts === null, pkg?.name, itemsQ.data, draftQuote])

  // admins: what the quote costs Empire and the profit on it, worked out as it is typed
  const quoteProfit = useMemo(() => {
    if (!isQuote || !meta.user.admin || !itemsQ.data) return null
    const cost = (code: string) => Number(itemsQ.data!.find((i) => String(i.item_code ?? '').toLowerCase() === code.trim().toLowerCase())?.standard_unit_cost || 0)
    let price = 0, spend = 0, unknown = 0, lines = 0
    for (const d of drafts || []) {
      if (d.deleted) continue
      if (d.values.item_code_optional?.trim() || d.values.description_overrides_item_name?.trim()) lines++
      const excl = quoteLineExcl(d, itemsQ.data, markup)
      if (!excl) continue
      price += excl
      const code = String(d.values.item_code_optional || '').trim()
      if (code) spend += cost(code) * Number(d.values.qty || 0)
      else unknown += excl
    }
    if (pkg) {
      price += pkg.cashPrice
      const bom = bomQ.data || []
      spend += bom.reduce((s, r) => s + cost(String(r.item_code || '')) * Number(r[pkg.bomKey] || 0), 0) + Number(pkg.installCost || 0)
    }
    if (maintAmt) price += maintAmt
    if (wPrice) price += wPrice
    if (!lines && !pkg) return null
    return { price, cost: spend, unknown, margin: price > 0 ? (price - spend) / price : 0 }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [isQuote, meta.user.admin, itemsQ.data, drafts, pkg?.name, bomQ.data, markup, maintAmt, wPrice])

  async function save(e: React.FormEvent) {
    e.preventDefault()
    if (!editable) return
    const body: Record<string, any> = {}
    for (const c of inputs) {
      if (sheet.name === 'Sales' && c.key === 'vat' && !isNew && (values.vat ?? '') === openedVat) continue
      body[c.key] = fromInput(c, values[c.key] ?? '')
    }
    if (isPo && attach?.length) body._attachLines = attach
    const linesWrong = lineCfg && drafts && linesEditable ? checkLines(lineCfg, drafts, itemsQ.data) : null
    if (linesWrong) { toast.error(linesWrong); return }
    setSaving(true)
    try {
      const res: { key: string; linesAttached?: number } = isNew
        ? await createRow(sheet.name, body)
        : await updateRow(sheet.name, row!._key, body)
      let lines = res.linesAttached ? ` with ${res.linesAttached} line${res.linesAttached === 1 ? '' : 's'}` : ''
      if (lineCfg && lineSheet && drafts && linesEditable) {
        const parentNo = isNew ? res.key : String(row![idk || ''] ?? '')
        const out = await saveLines(lineCfg, lineSheet, drafts, parentNo)
        if (out.summary) lines += `${lines ? '; ' : ': '}${out.summary}`
        qc.invalidateQueries({ queryKey: ['ops-rows'] })
        if (out.failed.length) {
          toast.error(`${isNew ? `Saved as ${res.key}, but` : 'Saved, but'} some lines were not: ${out.failed.join('; ')}`, { duration: 8000 })
          onSaved()
          return
        }
      }
      toast.success(isNew ? (sheet.prefix ? `Saved as ${res.key}${lines}` : 'Saved') : `Changes saved${lines}`)
      if (isNew && hasProof && proofFile && res.key) {
        try {
          toast.success(await attachProof(proofFile, sheet.name, res.key))
          qc.invalidateQueries({ queryKey: ['ops-rows', sheet.name] })
        } catch (err) {
          toast.error(`Saved as ${res.key}, but the proof of payment was not attached: ${errorMessage(err, 'upload failed')}. Open the entry and upload it again.`, { duration: 9000 })
        }
      }
      if (isNew && hasDocs && docFiles.length && res.key) {
        const up = await uploadPendingDocs(docFiles, sheet.name, res.key)
        if (up.sent) toast.success(up.sent === 1 ? 'Document attached' : `${up.sent} documents attached`)
        if (up.failed.length) toast.error(`Saved, but not attached: ${up.failed.join('; ')}. Open the entry and add them again.`, { duration: 9000 })
      }
      if (isPo || isPoLine) qc.invalidateQueries({ queryKey: ['ops-rows'] })
      const docAfter = PRINTABLE[sheet.name]?.doc || ''
      const noReceiptYet = sheet.name === 'Payments' && values.payment_status !== 'Confirmed'
      if (isNew && noReceiptYet) toast('No receipt yet: set the payment status to Confirmed once the money is in.', { icon: '⏳', duration: 6000 })
      if (isNew && !noReceiptYet && (docAfter.endsWith('receipt') || docAfter.endsWith('voucher')) && res.key) {
        // a payment is followed by its receipt (money in) or payment voucher (money out)
        qc.invalidateQueries({ queryKey: ['ops-rows', sheet.name] })
        toast.success(`Here is the ${docAfter.endsWith('voucher') ? 'payment voucher' : 'receipt'} to print or send`)
        router.push(`${base}/print/?doc=${PRINTABLE[sheet.name].doc}&id=${encodeURIComponent(res.key)}`)
        return
      }
      onSaved({ key: res.key, values: { ...values }, isNew })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not save'))
    } finally {
      setSaving(false)
    }
  }

  // Quote to invoice: an invoice whose sale came from an accepted quote, and that has no lines yet
  const canCopyQuote = !isNew && sheet.name === 'Invoices' && editable && !!row?.quote_no && String(row?.status ?? '') === 'No lines'
  const [copying, setCopying] = useState(false)
  async function copyQuote() {
    if (!row) return
    setCopying(true)
    try {
      const res = await copyQuoteToInvoice(String(row.invoice_no))
      const ew = res.warranties.length ? ` and added ${res.warranties.join(', ')} to Extended Warranty` : ''
      toast.success(`Copied ${res.lines} line${res.lines === 1 ? '' : 's'} from ${res.quote_no}${ew}`)
      qc.invalidateQueries({ queryKey: ['ops-rows'] })
      onSaved()
    } catch (err) {
      toast.error(errorMessage(err, 'Could not copy the quote'))
    } finally {
      setCopying(false)
    }
  }

  async function remove() {
    if (!row) return
    const owner = ['Customers', 'Auto_Customers', 'Auto_Clients'].includes(sheet.name)
    const withLines = owner && String(row.test_account || '').toLowerCase() === 'yes'
      ? ' This is a test account: everything linked to it goes too (its lead, quotes, sales, invoices, payments, work orders ...). Real customers are never touched.'
      : owner && getAuthUser()?.role === 'SUPER_ADMIN' ? ' Everything linked to them goes too: their quotes, sales, invoices, payments, work orders and the rest. It is all written in the audit log.'
      : owner ? ' A customer who still has sales, quotes, invoices or work orders cannot be deleted (only the super admin can, with everything linked).'
      : sheet.name === 'Payments' ? ' The payment leaves the books, receipts and reports. For a real payment entered wrongly, setting it to Reversed keeps the record instead.' : !lineCfg ? '' : isPo ? ' Its lines go back to waiting for a PO, and anything received on it is taken out of stock.' : ' Its lines are deleted too.'
    if (!(await confirmDelete(`Delete ${row[idk || ''] || 'this row'} from ${sheet.title}?${withLines} This cannot be undone.`, {}))) return
    try {
      await deleteRow(sheet.name, row._key)
      if (isPo || owner) qc.invalidateQueries({ queryKey: ['ops-rows'] })
      else if (lineCfg) qc.invalidateQueries({ queryKey: ['ops-rows', lineCfg.sheet] })
      toast.success('Deleted')
      onSaved()
    } catch (err) {
      toast.error(errorMessage(err, 'Could not delete'))
    }
  }

  const field = 'w-full border border-gray-200 rounded-md px-3 py-2.5 text-sm bg-white focus:outline-none focus:border-empire-gold disabled:bg-gray-50 disabled:text-gray-600'

  return (
    <div className="fixed inset-0 z-40 bg-black/40 flex items-end sm:items-center justify-center" role="dialog" aria-modal="true">
      <form onSubmit={save} className={`bg-empire-cream w-full ${lineCfg ? 'sm:max-w-2xl' : 'sm:max-w-lg'} max-h-[92vh] max-h-[92dvh] sm:rounded-xl rounded-t-xl flex flex-col`}>
        <div className="flex items-center justify-between px-4 py-3 border-b border-gray-200 bg-white rounded-t-xl">
          <div className="min-w-0">
            <div className="text-[11px] text-gray-500">{sheet.title}</div>
            <div className="font-semibold text-empire-navy truncate">
              {isNew ? 'New entry' : row![idk || ''] || 'Edit entry'}
            </div>
          </div>
          <button type="button" onClick={onClose} aria-label="Close" className="p-2 text-gray-500"><X size={20} /></button>
        </div>

        <div className="overflow-y-auto overscroll-contain px-4 py-3 space-y-3 flex-1 min-h-0">
          {!editable && (
            <p className="text-xs bg-white border border-gray-200 rounded p-2 text-gray-600">
              View only. This tab is kept by another department.
            </p>
          )}
          {saTwin && (
            <p className="text-xs rounded-md border border-amber-300 bg-amber-50 p-2 text-amber-900">
              {String(saTwin.customer_name || saTwin.lead_id)} already has site assessment{' '}
              <Link href={`?s=Site_Assessments&k=${encodeURIComponent(String(saTwin.assessment_id || saTwin._key))}`} className="font-semibold underline">{String(saTwin.assessment_id || saTwin._key)}</Link>
              {saTwin.status ? ` (${saTwin.status}${saTwin.booked_for ? `, ${saTwin.booked_for}` : ''})` : ''}. Open that one instead of booking a second, unless a second visit is really needed.
            </p>
          )}
          {isNew && sheet.trigger && (
            <p className="text-[11px] text-gray-500">
              {sheet.prefix ? `The ID (${sheet.prefix}…) is given automatically when you save. ` : ''}
              Required: {sheet.columns.find((c) => c.key === sheet.trigger)?.label}{sheet.name === 'Quotations' ? ' (or choose the Lead ID: the customer is added from the lead)' : ''}.
            </p>
          )}

          {inputs.map((c) => {
            // quotation: the warranty term is asked only for the prepaid plan
            if (isQuote && c.key === 'warranty_years' && values.warranty_plan !== 'Prepaid') {
              return values.warranty_plan === 'Annual'
                ? <p key={c.key} className="text-xs text-gray-700"><span className="font-medium">Warranty term:</span> 1 year (Annual plan, renewed each year)</p>
                : null
            }
            // a lead: the referring employee is asked only for an employee referral
            if (sheet.name === 'Leads' && c.key === 'referring_employee' && values.source !== 'Employee referral' && !values.referring_employee) return null
            // a cash customer: no guarantors or finance KYC to fill in (anything saved before is kept)
            if (sheet.name === 'Customers' && values.cash_or_finance === 'Cash' && CASH_HIDDEN.includes(c.key)) return null
            // the manager's finance approval: set by a manager or an admin (the app checks everything is verified, and
            // that they did not verify it themselves); others see it read-only
            if (sheet.name === 'Customers' && c.key === 'finance_approval') {
              const can = meta.user.admin || !!meta.user.manager
              if (!can) return <p key={c.key} className="text-xs text-gray-700"><span className="font-medium">{c.label}:</span> {values[c.key] || 'Not yet'}</p>
            }
            // the standing order: Finance records and verifies it (in the finance checklist below); others see it
            if (sheet.name === 'Customers' && (c.key === 'standing_order' || c.key === 'standing_order_verified')) {
              if (values.cash_or_finance === 'Cash') return null
              const can = meta.user.admin || !!meta.user.manager || myDepts(meta).includes('FINANCE')
              if (!can) return <p key={c.key} className="text-xs text-gray-700"><span className="font-medium">{c.label}:</span> {values[c.key] || 'Not yet'}</p>
            }
            const v = values[c.key] ?? ''
            // set or changed by a super admin only (e.g. Test account): others see it, locked
            if (c.superAdminOnly && getAuthUser()?.role !== 'SUPER_ADMIN') {
              return (
                <div key={c.key} className="block">
                  <span className="block text-xs font-medium text-gray-700 mb-1">{c.label}</span>
                  <p className="text-sm text-gray-800 rounded-md bg-gray-50 border border-gray-200 px-3 py-2">
                    {v || 'No'} <span className="text-gray-500">(only a super admin can change this)</span>
                  </p>
                </div>
              )
            }
            // a financed sale's installation authorisation: set by a super admin only; who and when is the app's stamp
            if (sheet.name === 'Sales' && (c.key === 'install_authorised' || c.key === 'install_authorised_by')) {
              if (values.sale_type !== 'Financed') return null
              const sa = getAuthUser()?.role === 'SUPER_ADMIN'
              if (c.key === 'install_authorised' && sa) {
                return (
                  <label key={c.key} className="block">
                    <span className="block text-xs font-medium text-gray-700 mb-1">{c.label}</span>
                    <select value={v} onChange={(e) => setValues((p) => ({ ...p, [c.key]: e.target.value }))} className={field}>
                      <option value="">Not yet</option><option value="Yes">Yes: send to Operations</option><option value="No">No</option>
                    </select>
                    <span className="block text-[11px] text-gray-500 mt-1">Yes, with the deposit in: Operations is told to raise the PO and the work order opens.</span>
                  </label>
                )
              }
              return (
                <div key={c.key} className="block">
                  <span className="block text-xs font-medium text-gray-700 mb-1">{c.label}</span>
                  <p className="text-sm text-gray-800 rounded-md bg-gray-50 border border-gray-200 px-3 py-2">{v || <span className="text-gray-500">Not yet{c.key === 'install_authorised' ? ' (the super admin authorises it)' : ''}</span>}</p>
                </div>
              )
            }
            // a payment's stamps (when it was reported, who set its status and when) are the app's, not typed
            if (sheet.name === 'Payments' && ['reported_at', 'confirmed_by', 'confirmed_at'].includes(c.key)) {
              return (
                <div key={c.key} className="block">
                  <span className="block text-xs font-medium text-gray-700 mb-1">{c.label}</span>
                  <p className="text-sm text-gray-800 rounded-md bg-gray-50 border border-gray-200 px-3 py-2">
                    {v || <span className="text-gray-500">{c.key === 'reported_at' ? 'Filled in by the app when the payment is saved' : 'Filled in by the app when the status is set'}</span>}
                  </p>
                  {c.key === 'reported_at' && <span className="block text-[11px] text-gray-500 mt-1">The day the money was paid goes in Date above.</span>}
                </div>
              )
            }
            const set = (nv: string) => setValues((p) => {
              const n = { ...p, [c.key]: nv }
              // a customer's name picked from the leads: link that lead (its details then fill in)
              if (isCustomer && c.key === 'full_name' && !p.lead_id_if_from_a_lead && nv.trim()) {
                const same = (custLeadsQ.data || []).filter((l) => eqi(l.lead_name, nv))
                if (same.length === 1) n.lead_id_if_from_a_lead = String(same[0].lead_id || same[0]._key)
              }
              // a new quote: valid for 3 weeks (Settings: quoteValidDays) from its date, until changed by hand
              if (isQuote && isNew && c.key === 'quote_date' && nv && (!p.valid_until || p.valid_until === plusDays(p.quote_date || todayIso(), validDays))) n.valid_until = plusDays(nv, validDays)
              return n
            })
            // a solar quote can be started from a lead: the customer is then added from the lead
            const required = isNew && c.key === sheet.trigger && !(sheet.name === 'Quotations' && c.key === 'customer' && values.lead_id)
            return (
              <label key={c.key} className="block">
                <span className="block text-xs font-medium text-gray-700 mb-1">
                  {c.label}{required && <span className="text-red-500"> *</span>}
                </span>
                {c.type === 'select' || c.type === 'yesno' ? (
                  <>
                  <select value={v} onChange={(e) => set(e.target.value)} disabled={!editable} className={field} required={required}>
                    <option value="">—</option>
                    {(c.options || []).map((o) => <option key={o} value={o}>{o}</option>)}
                    {v && !(c.options || []).includes(v) && <option value={v}>{v}</option>}
                  </select>
                  {isQuote && c.key === 'warranty_plan' && (
                    <span className="block text-[11px] text-gray-500 mt-1">
                      {v && wPrice != null
                        ? <strong className="text-empire-navy">Price: ₦{wPrice.toLocaleString('en-NG')} excl. VAT{wVat ? ` (+ VAT ₦${wVat.toLocaleString('en-NG')})` : ''}, added to the quote total. </strong>
                        : v === 'Prepaid' ? 'Choose the term (1-10 years) below to see the price. ' : v ? '' : 'Optional. '}
                      Saved as its own line on the quote, and added to Extended Warranty when the quote becomes an invoice.
                    </span>
                  )}
                  {(isQuote || sheet.name === 'Sales') && c.key === 'yearly_maintenance' && (
                    <span className="block text-[11px] text-gray-500 mt-1">
                      {values.sale_type === 'Financed'
                        ? 'Financed: year-1 maintenance is always included and added to the loan.'
                        : 'Cash: optional. Choose Yes only if the customer wants it; year 1 is then paid with the sale.'}
                      {pkg ? ` ${pkg.name}: ₦${pkg.maintFee.toLocaleString('en-NG')} a year excl. VAT.` : ''}
                    </span>
                  )}
                  {sheet.name === 'Payments' && c.key === 'payment_type' && isNew && !v && (
                    <span className="block text-[11px] text-gray-500 mt-1">
                      Leave blank and the app picks it from the amount: the whole balance is a full payment, the deposit with VAT is Deposit + VAT,
                      the VAT alone is VAT, less is a deposit (an instalment once a financed sale&apos;s deposit is paid).
                    </span>
                  )}
                  {isQuoteLine && c.key === 'warranty_plan' && v && (
                    <span className="block text-[11px] text-gray-500 mt-1">
                      Priced from the warranty rates in Settings on this quote&apos;s package (Custom: on its other lines). Leave description and price blank.
                      When the quote becomes an invoice it is added to Extended Warranty for the sale.
                    </span>
                  )}
                  </>
                ) : c.type === 'date' ? (
                  <span className="flex items-stretch gap-1">
                    <input type="date" value={v} onChange={(e) => set(e.target.value)} disabled={!editable} className={field} required={required} />
                    {!required && <ClearDate value={v} onClear={() => set('')} disabled={!editable} />}
                  </span>
                ) : c.type === 'money' || c.type === 'number' || c.type === 'percent' ? (
                  <div className="relative">
                    {c.type === 'money' && <span className="absolute left-3 top-1/2 -translate-y-1/2 text-gray-400 text-sm">₦</span>}
                    {c.type === 'money' ? (
                      <MoneyInput value={v} onChange={set} disabled={!editable} required={required}
                        placeholder={isQuoteLine && c.key === 'unit_price_excl_vat' ? `Blank = Items cost + ${Math.round(markup * 100)}%` : undefined}
                        className={`${field} pl-7`} />
                    ) : (
                    <input inputMode="decimal" value={v} onChange={(e) => set(e.target.value.replace(/[^0-9.\-]/g, ''))}
                      disabled={!editable} required={required}
                      className={`${field} ${c.type === 'percent' ? 'pr-8' : ''}`} />
                    )}
                    {c.type === 'percent' && <span className="absolute right-3 top-1/2 -translate-y-1/2 text-gray-400 text-sm">%</span>}
                  </div>
                ) : c.type === 'ref' ? (
                  <>
                    <SearchSelect options={refOptions[c.key] || []} value={v} disabled={!editable} required={required}
                      loading={!refOptions[c.key] && refPending(c.ref!.sheet)}
                      allowTyped={c.ref!.col !== 'A'}
                      placeholder={isPoLine && c.key === 'po_no' ? 'Leave blank: filled when you create the PO' : 'Choose or search…'}
                      onChange={(nv) => {
                        set(nv)
                        if (c.fill) {
                          // picked a customer / client / supplier: fill their phone, address ... where still blank
                          const i = refSheets.indexOf(c.ref!.sheet)
                          const target = meta.sheets.find((s) => s.name === c.ref!.sheet)
                          const tcol = target?.columns.find((tc) => tc.col === c.ref!.col)
                          const picked = tcol && i >= 0 ? refQueries[i]?.data?.find((r) => String(r[tcol.key] ?? '').trim().toLowerCase() === nv.trim().toLowerCase()) : undefined
                          if (picked) {
                            // a site assessment takes the chosen customer's phone and address (still editable);
                            // elsewhere only blanks are filled
                            const replace = sheet.name === 'Site_Assessments'
                            setValues((p) => {
                              const n = { ...p }
                              for (const [mine, theirs] of Object.entries(c.fill!)) {
                                const val = picked[theirs]
                                if ((replace || !n[mine]) && val !== undefined && val !== null && val !== '') n[mine] = String(val)
                              }
                              return n
                            })
                          }
                        }
                        if (isPoLine && c.key === 'item_code') {
                          const it = itemsQ.data?.find((i) => String(i.item_code ?? '').toLowerCase() === nv.trim().toLowerCase())
                          const make = it ? [it.make, it.model_spec].filter(Boolean).join(' ') : ''
                          if (make) setValues((p) => (p.brand_model_ordered ? p : { ...p, brand_model_ordered: make }))
                        }
                      }} />
                    {isPoLine && c.key === 'item_code' && <ItemInfo items={itemsQ.data} code={v} />}
                    {isQuoteLine && c.key === 'item_code_optional' && <ItemInfo items={itemsQ.data} code={v} markup={markup} />}
                  </>
                ) : (c.key.includes('notes') || c.key.includes('description') || c.key.includes('address')) ? (
                  <textarea rows={2} value={v} onChange={(e) => set(e.target.value)} disabled={!editable} className={field} required={required} />
                ) : (
                  <>
                  <input value={v} onChange={(e) => set(e.target.value)} disabled={!editable} className={field} required={required}
                    list={isCustomer && c.key === 'full_name' && isNew ? 'lead-names' : undefined}
                    inputMode={c.key.includes('phone') || c.key.includes('whatsapp') ? 'tel' : c.key.includes('email') ? 'email' : undefined} />
                  {isCustomer && c.key === 'full_name' && isNew && editable && (
                    <>
                      <datalist id="lead-names">
                        {(custLeadsQ.data || []).filter((l) => l.lead_name && !/lost/i.test(String(l.status || ''))).map((l) => (
                          <option key={l._key} value={String(l.lead_name)}>{[l.lead_id, l.phone, l.location_address].filter(Boolean).join(' · ')}</option>
                        ))}
                      </datalist>
                      <span className="mt-1 block text-[11px] text-gray-500">Type a new name, or pick a lead: their phone, email and address fill in.</span>
                    </>
                  )}
                  </>
                )}
                {isHse && c.key === 'location' && editable && (
                  <span className="mt-1 flex flex-wrap items-center gap-x-3 gap-y-1 text-[11px] text-gray-500">
                    <button type="button" onClick={useMyPlace} disabled={gpsBusy} className="tap text-empire-navy underline disabled:opacity-60">
                      {gpsBusy ? 'Finding you…' : 'Use where I am (GPS)'}
                    </button>
                    {!values.work_order && <span>Or choose the work order: the job's address fills in.</span>}
                  </span>
                )}
              </label>
            )
          })}

          {pkg && (
            <PackageSummary name={pkg.name} price={pkg.cashPrice} vat={pkgVat} bom={bomQ.data} bomKey={pkg.bomKey} />
          )}

          {due && (
            <div className="rounded-md border border-empire-gold/50 bg-empire-gold/10 px-3 py-2.5">
              <p className="text-xs font-medium text-empire-navy mb-1.5">Expected from the customer · {due.what}</p>
              <dl className="grid grid-cols-3 gap-2 text-xs">
                <div><dt className="text-[10px] text-gray-500">Amount expected</dt><dd className="font-semibold text-empire-navy">₦{due.expected.toLocaleString('en-NG')}</dd></div>
                <div><dt className="text-[10px] text-gray-500">Paid so far</dt><dd className="text-gray-800">₦{due.paid.toLocaleString('en-NG')}</dd></div>
                <div><dt className="text-[10px] text-gray-500">Still to pay</dt><dd className={`font-semibold ${due.balance > 0 ? 'text-red-700' : 'text-green-700'}`}>₦{due.balance.toLocaleString('en-NG')}</dd></div>
              </dl>
              {isNew && values.amount && Number(values.amount) > due.balance && due.balance > 0 && (
                <p className="mt-1.5 text-[11px] text-red-700">This amount is more than what is still to pay.</p>
              )}
              {!isNew && <p className="mt-1.5 text-[11px] text-gray-500">Paid so far includes this payment.</p>}
            </div>
          )}

          {/* a PO made before sizes: its breakers and boxes get their size from the work order or quotation */}
          {isPo && row && linesEditable && (drafts || []).some((d) => d.key && !d.deleted && sizesFor(d.values.item_code).length > 0 && !String(d.values.size || '').trim()) && (
            <div className="rounded-md border border-amber-300 bg-amber-50 px-3 py-2.5 space-y-1.5">
              <p className="text-xs text-amber-900">Some breakers or boxes on this order have no size yet, so the supplier can't tell 63A from 125A or a 9-way from a 12-way box.</p>
              <button type="button" disabled={sizing || linesDirty}
                onClick={async () => {
                  setSizing(true)
                  try {
                    const r = await sizePoLines(String(row.po_no))
                    if (r.sized.length) toast.success(`Sized: ${r.sized.join(', ')}`)
                    if (r.skipped.length) toast.error(`Not sized: ${r.skipped.join('; ')}`)
                    if (!r.sized.length && !r.skipped.length) toast(r.message || 'Nothing to size')
                    qc.invalidateQueries({ queryKey: ['ops-rows'] })
                  } catch (e) { toast.error(errorMessage(e)) } finally { setSizing(false) }
                }}
                className="w-full rounded-md border border-empire-navy/30 bg-white py-2 text-sm font-medium text-empire-navy disabled:opacity-50">
                {sizing ? 'Working out sizes…' : 'Work out sizes from the work order / quotation'}
              </button>
              {linesDirty && <p className="text-[11px] text-amber-800">Save your changes to the lines first.</p>}
            </div>
          )}
          {lineCfg && lineSheet && (
            <LinesEditor seed={woSeed || poSeed || restockSeed || rfqSeed} docDate={values.quote_date || values.invoice_date} extra={extraAmt ? { label: `${extraLabel.charAt(0).toUpperCase()}${extraLabel.slice(1)} incl. VAT`, amount: extraAmt } : undefined} meta={meta} cfg={lineCfg} sheet={lineSheet} drafts={drafts || []} loading={drafts === null}
              setDrafts={(f) => setDrafts((d) => f(d || []))} editable={linesEditable} />
          )}

          {quoteProfit && (
            <div className="rounded-md border border-emerald-200 bg-emerald-50/60 px-3 py-2.5">
              <p className="text-xs font-medium text-emerald-900 mb-1.5">Potential profit (admins only, excl. VAT)</p>
              <dl className="grid grid-cols-3 gap-2 text-xs">
                <div><dt className="text-[10px] text-gray-500">Quote price</dt><dd className="font-semibold text-empire-navy">₦{Math.round(quoteProfit.price).toLocaleString('en-NG')}</dd></div>
                <div><dt className="text-[10px] text-gray-500">Cost to Empire</dt><dd className="text-gray-800">₦{Math.round(quoteProfit.cost).toLocaleString('en-NG')}</dd></div>
                <div><dt className="text-[10px] text-gray-500">Profit · margin</dt>
                  <dd className={`font-semibold ${quoteProfit.price - quoteProfit.cost < 0 ? 'text-red-700' : 'text-emerald-800'}`}>
                    ₦{Math.round(quoteProfit.price - quoteProfit.cost).toLocaleString('en-NG')} · {(quoteProfit.margin * 100).toFixed(1)}%
                  </dd></div>
              </dl>
              {quoteProfit.unknown > 0 && (
                <p className="mt-1.5 text-[11px] text-amber-800">₦{Math.round(quoteProfit.unknown).toLocaleString('en-NG')} is on lines with no item, so its cost is not known: the profit shown counts those lines as all profit.</p>
              )}
              {(maintAmt > 0 || !!wPrice) && <p className="mt-1 text-[11px] text-gray-500">Maintenance and extended warranty are counted at their price (their costs come later).</p>}
            </div>
          )}

          {sheet.name === 'Toolbox_Talks' && <ToolboxTalkMaterial topic={values.topic} base={base} />}
          {sheet.name === 'Pre_Task_Assessments' && (
            <PreTaskChecklist task={values.task} checksDone={values.checks_done} editable={editable} base={base}
              onChange={(t) => setValues((p) => ({ ...p, checks_done: t }))} />
          )}
          {isWo && !isNew && row?.wo_no && <WoStock woNo={String(row.wo_no)} dirty={linesDirty} />}
          {isWo && !isNew && row?.customer && <CheckInMessage meta={meta} customer={String(row.customer)} completedOn={row.actual_completion ? String(row.actual_completion) : undefined} woNo={row.wo_no ? String(row.wo_no) : undefined} />}
          {isPo && !isNew && row?.po_no && <PoReceive poNo={String(row.po_no)} dirty={linesDirty} />}
          {sheet.name === 'Shutdown_Boxes' && !isNew && row && <BoxLink row={row} />}

          {isPo && editable && (linesQ.data || []).some((l) => !String(l.po_no ?? '').trim()) && (
            <PoLinesPicker lines={linesQ.data} items={itemsQ.data} onPo={onPo}
              selected={attach || []} setSelected={setAttach} />
          )}

          {!isNew && childSheets.map((cs) => (
            <Link key={cs.name} href={`${base}/sheet/?s=${cs.name}&parent=${encodeURIComponent(row![idk || ''] || '')}`}
              className="flex items-center justify-between bg-white border border-gray-200 rounded-md px-3 py-2.5 text-sm text-empire-navy">
              <span className="flex items-center gap-2"><ListTree size={16} /> {cs.title}</span>
              <ChevronRight size={16} className="text-gray-400" />
            </Link>
          ))}

          {!isNew && sheet.name === 'Invoices' && Number(row?.balance || 0) > 0 && meta.sheets.some((x) => x.name === 'Payments' && x.canEdit) && (
            <Link href={`${base}/sheet/?s=Payments&new=1&pf=${encodeURIComponent(JSON.stringify({ sale_id: row!.sale_id, invoice_no: row!.invoice_no, amount: Math.round(Number(row!.balance)), date: new Date().toISOString().slice(0, 10) }))}`}
              className="flex items-center justify-between bg-empire-gold/15 border border-empire-gold/50 rounded-md px-3 py-2.5 text-sm text-empire-navy">
              <span className="flex items-center gap-2"><Wallet size={16} /> Record a payment (₦{Number(row!.balance).toLocaleString('en-NG')} still to pay)</span>
              <ChevronRight size={16} className="text-gray-400" />
            </Link>
          )}

          {hasProof && (
            <ProofOfPayment sheet={sheet.name} rowKey={isNew ? null : String(row!._key)} editable={editable}
              pending={proofFile} onPending={setProofFile} />
          )}

          {hasDocs && (
            <RecordDocuments sheet={sheet.name} rowKey={isNew ? null : String(row!._key)} editable={editable}
              pending={docFiles} onPending={setDocFiles} />
          )}

          {!isNew && sheet.name === 'Leads' && row?.lead_id && meta.sheets.some((x) => x.name === 'Site_Assessments' && x.canEdit) && (
            <Link href={`${base}/sheet/?s=Site_Assessments&new=1&pf=${encodeURIComponent(JSON.stringify({ lead_id: row.lead_id, customer_name: row.lead_name || '', phone: row.phone || '', site_address: row.location_address || '' }))}`}
              className="flex items-center justify-between bg-empire-gold/15 border border-empire-gold/50 rounded-md px-3 py-2.5 text-sm text-empire-navy">
              <span className="flex items-center gap-2"><ListTree size={16} /> Book a site assessment (free)</span>
              <ChevronRight size={16} className="text-gray-400" />
            </Link>
          )}

          {!isNew && sheet.name === 'Leads' && row?.sim_quote && meta.sheets.some((x) => x.name === 'Quotations' && x.canEdit) && (
            <Link href={`${base}/quote-builder/?cq=${encodeURIComponent(String(row.sim_quote))}&lead=${encodeURIComponent(String(row.lead_id || ''))}`}
              className="flex items-center justify-between bg-emerald-50 border border-emerald-200 rounded-md px-3 py-2.5 text-sm text-empire-navy">
              <span className="flex items-center gap-2"><ListTree size={16} /> Open the marketer&apos;s simulated system in the Custom quote builder</span>
              <ChevronRight size={16} className="text-gray-400" />
            </Link>
          )}

          {!isNew && sheet.name === 'Site_Assessments' && row && <AssessmentMessage row={row} />}

          {!isNew && sheet.name === 'Site_Assessments' && row?.assessment_id && (
            <Link href={`${base}/assessment/?id=${encodeURIComponent(row.assessment_id)}`}
              className="flex items-center justify-between bg-empire-gold/15 border border-empire-gold/50 rounded-md px-3 py-2.5 text-sm text-empire-navy">
              <span className="flex items-center gap-2"><ListTree size={16} /> {row.status === 'Done' ? 'Open the assessment and make the quote' : 'Open the assessment (fill it in on site)'}</span>
              <ChevronRight size={16} className="text-gray-400" />
            </Link>
          )}

          {canCopyQuote && (
            <button type="button" onClick={copyQuote} disabled={copying}
              className="w-full flex items-center justify-between bg-empire-gold/15 border border-empire-gold/50 rounded-md px-3 py-2.5 text-sm text-empire-navy">
              <span className="flex items-center gap-2"><Copy size={16} /> {copying ? 'Copying…' : `Copy lines from quote ${row!.quote_no}`}</span>
              <ChevronRight size={16} className="text-gray-400" />
            </button>
          )}

          {!isNew && PRINTABLE[sheet.name] && row![idk || ''] && (sheet.name !== 'Payments' || paymentConfirmed(row)) && (
            <Link href={`${base}/print/?doc=${PRINTABLE[sheet.name].doc}&id=${encodeURIComponent(row![idk || ''])}`}
              className="flex items-center justify-between bg-white border border-gray-200 rounded-md px-3 py-2.5 text-sm text-empire-navy">
              <span className="flex items-center gap-2"><Printer size={16} /> Print {PRINTABLE[sheet.name].label.toLowerCase()} / save as PDF</span>
              <ChevronRight size={16} className="text-gray-400" />
            </Link>
          )}

          {!isNew && sheet.name === 'RFQs' && row?.rfq_no && <RfqFiles no={String(row.rfq_no)} dirty={linesDirty} />}
          {!isNew && sheet.name === 'Customers' && values.cash_or_finance === 'Finance' && row?.full_name && <FinanceChecklist customer={String(row.full_name)} />}

          {!isNew && sheet.name === 'Sales' && row?.sale_type === 'Financed' && (meta.user.admin || myDepts(meta).includes('FINANCE')) && (
            <Link href={`${base}/report/?r=repayment_schedule&sale=${encodeURIComponent(row.sale_id || '')}`}
              className="flex items-center justify-between bg-white border border-gray-200 rounded-md px-3 py-2.5 text-sm text-empire-navy">
              <span className="flex items-center gap-2"><CalendarClock size={16} /> Repayment schedule</span>
              <ChevronRight size={16} className="text-gray-400" />
            </Link>
          )}

          {!isNew && sheet.name === 'Auto_Loans' && row?.loan_id && (
            <Link href={`/auto/loans/?loan=${encodeURIComponent(row.loan_id)}`}
              className="flex items-center justify-between bg-white border border-gray-200 rounded-md px-3 py-2.5 text-sm text-empire-navy">
              <span className="flex items-center gap-2"><CalendarClock size={16} /> Loan schedule</span>
              <ChevronRight size={16} className="text-gray-400" />
            </Link>
          )}

          {!isNew && calculated.length > 0 && (
            <div className="bg-white border border-gray-200 rounded-md">
              <button type="button" onClick={() => setShowCalc(!showCalc)}
                className="w-full flex items-center justify-between px-3 py-2.5 text-sm font-medium text-empire-navy">
                Calculated by the app
                <ChevronDown size={16} className={`transition-transform ${showCalc ? 'rotate-180' : ''}`} />
              </button>
              {showCalc && (
                <dl className="px-3 pb-3 grid grid-cols-2 gap-x-3 gap-y-2">
                  {calculated.map((c) => (
                    <div key={c.key} className="min-w-0">
                      <dt className="text-[10px] text-gray-400">{c.label}</dt>
                      <dd className="text-xs text-gray-800 break-words">{fmtValue(c, row![c.key])}</dd>
                    </div>
                  ))}
                </dl>
              )}
            </div>
          )}

          {!isNew && row?._updatedBy && (
            <p className="text-[11px] text-gray-400">Last changed by {row._updatedBy}{row._updatedAt ? ` · ${String(row._updatedAt).slice(0, 16).replace('T', ' ')}` : ''}</p>
          )}
        </div>

        <div className="flex items-center gap-2 px-4 py-3 border-t border-gray-200 bg-white" style={{ paddingBottom: 'calc(0.75rem + env(safe-area-inset-bottom))' }}>
          {!isNew && sheet.canDelete && (
            <button type="button" onClick={remove} className="p-2.5 text-red-600 border border-red-200 rounded-md" aria-label="Delete">
              <Trash2 size={18} />
            </button>
          )}
          <button type="button" onClick={onClose} className="flex-1 border border-gray-300 rounded-md py-2.5 text-sm">
            {editable ? 'Cancel' : 'Close'}
          </button>
          {editable && (
            <button type="submit" disabled={saving} className="flex-1 btn-gold py-2.5 text-sm">
              {saving ? 'Saving…' : 'Save'}
            </button>
          )}
        </div>
      </form>
    </div>
  )
}
