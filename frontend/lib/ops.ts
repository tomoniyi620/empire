import axios from 'axios'
import Cookies from 'js-cookie'

/* Staff app (solar operations) API and helpers */

const ops = axios.create({ baseURL: '/api/ops', headers: { 'Content-Type': 'application/json' } })

ops.interceptors.request.use((config) => {
  const token = Cookies.get('empire_token')
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

ops.interceptors.response.use(
  (r) => r,
  (error) => {
    if (error.response?.status === 401) {
      Cookies.remove('empire_token')
      Cookies.remove('empire_user')
      if (typeof window !== 'undefined') window.location.href = '/login'
    }
    return Promise.reject(error)
  }
)

export type ColType = 'text' | 'number' | 'money' | 'percent' | 'date' | 'select' | 'yesno' | 'ref'

export interface OpsColumn {
  key: string
  label: string
  col: string
  input: boolean
  type: ColType
  options?: string[]
  ref?: { sheet: string; col: string }
  /** When a row is picked in this column, fill these empty inputs from it: { thisKey: pickedRowKey } */
  fill?: Record<string, string>
  id?: boolean
  hidden?: boolean
  adminOnly?: boolean
  /** Only a super admin sets or changes it (e.g. Test account); others see it, locked */
  superAdminOnly?: boolean
}

export interface OpsSheet {
  name: string
  title: string
  prefix: string | null
  digits: number
  trigger: string | null
  keyCol?: string
  parent?: [string, string]
  /** 'auto' (Automobile) or 'company' (Company performance): admin-site tabs, not in the staff app */
  book?: string
  /** Columns shown on each card in the tab list, when the tab names them */
  cards?: string[]
  columns: OpsColumn[]
  canEdit: boolean
  canDelete: boolean
}

export interface OpsDepartment {
  label: string
  edit: string[]
  view: string[]
}

export interface OpsPackage {
  name: string
  bomKey: string
  installCost: number
  maintFee: number
  dailyUse: string
  cashPrice: number
}

export interface OpsMeta {
  user: { username: string; role: string; department: string | null; departments?: string[]; admin: boolean; manager?: boolean }
  departments: Record<string, OpsDepartment>
  sheets: OpsSheet[]
  settings: Record<string, any>
  packages: OpsPackage[]
}

export type OpsRow = Record<string, any> & { _key: string; _row: number }

/** A staff user's Solar departments (Automobile has its own app), main first. */
export function myDepts(meta: { user: { department: string | null; departments?: string[] } }): string[] {
  const all = meta.user.departments?.length ? meta.user.departments : meta.user.department ? [meta.user.department] : []
  return all.filter((d) => !['AUTOMOBILE', 'AUTO_SALES', 'AUTO_FINANCE', 'AUTO_OPERATIONS'].includes(d))
}

/** Tabs a staff user can change, or view, across all their departments. */
export function myTabs(meta: { user: { department: string | null; departments?: string[] }; departments: Record<string, { edit: string[]; view: string[] }> }, kind: 'edit' | 'view'): string[] {
  const out: string[] = []
  for (const d of myDepts(meta)) for (const n of meta.departments[d]?.[kind] || []) if (!out.includes(n)) out.push(n)
  return out
}

export const getMeta = () => ops.get<OpsMeta>('/meta').then((r) => r.data)
export const getDashboard = () => ops.get('/dashboard').then((r) => r.data as Record<string, any>)
/** The running-cost comparison on a quote: generator and grid against the solar price (estimates). */
export interface RunningCosts {
  available: boolean
  reason?: string
  generator?: { label: string; fuel_month: number; service_month: number; month: number; five_years: number }
  grid?: { label: string; month: number; five_years: number }
  solar?: { label: string; price: number; upkeep_month: number }
  payback_months?: number | null
  five_year_saving?: number | null
  basis?: string
}
export const getRunningCosts = (p: { quote?: string; price?: number; assessment?: string; maintenance?: number }) =>
  ops.get<RunningCosts>('/running-costs', { params: p }).then((r) => r.data)
/** A payment's receipt is issued only once the payment is confirmed. Payments recorded before the status existed (blank) count as confirmed. */
export const paymentConfirmed = (p?: OpsRow | null) => !!p && (!p.payment_status || String(p.payment_status) === 'Confirmed')
export const getRows = (sheet: string) => ops.get<OpsRow[]>(`/sheets/${encodeURIComponent(sheet)}`).then((r) => r.data)
export const createRow = (sheet: string, data: Record<string, any>) =>
  ops.post(`/sheets/${encodeURIComponent(sheet)}`, data).then((r) => r.data as { key: string })
export const updateRow = (sheet: string, key: string, data: Record<string, any>) =>
  ops.put(`/sheets/${encodeURIComponent(sheet)}/${encodeURIComponent(key)}`, data).then((r) => r.data as { key: string })
export const deleteRow = (sheet: string, key: string) =>
  ops.delete(`/sheets/${encodeURIComponent(sheet)}/${encodeURIComponent(key)}`)
export const saveSettings = (data: Record<string, any>) => ops.put('/settings', data).then((r) => r.data)

export async function downloadCsv(sheet: string) {
  const r = await ops.get(`/sheets/${encodeURIComponent(sheet)}/export`, { responseType: 'blob' })
  const url = URL.createObjectURL(r.data)
  const a = document.createElement('a')
  a.href = url
  a.download = `Empire_${sheet}.csv`
  document.body.appendChild(a)
  a.click()
  a.remove()
  URL.revokeObjectURL(url)
}

export function errorMessage(e: any, fallback = 'Something went wrong') {
  const d = e?.response?.data
  const m = typeof d === 'object' && d ? (d.message || d.error) : ''
  if (m) return m
  // no reason from the server: say what kind of failure it was
  const st = e?.response?.status
  if (!e?.response) return `${fallback}: no answer from the server. Check the connection and try again.`
  if (st === 401) return `${fallback}: your sign-in has run out. Sign in again.`
  if (st === 403) return `${fallback}: this login is not allowed to do that (or its sign-in has run out: sign out and in again).`
  if (st === 413) return `${fallback}: it is too big.`
  if ([502, 503, 504, 520, 522, 524].includes(st)) return `${fallback}: the server took too long to answer (error ${st}). Try again in a minute.`
  return `${fallback} (error ${st}).`
}

/* ---------- formatting ---------- */

const naira = new Intl.NumberFormat('en-NG', { maximumFractionDigits: 0 })

/** Renewable energy equipment is VAT-suspended (Nigeria Tax Act 2025) when Settings says so, for documents dated on or
 *  after the start date. Maintenance and the extended warranty keep VAT (see ALWAYS_VAT). Same rule as the server. */
/** A customer's Type (Home or Business) from their lead: a bedroom package is a home; otherwise what the lead's notes say. '' when unclear. */
export function customerTypeFromLead(l: Record<string, any> | undefined | null): '' | 'Home' | 'Business' {
  if (!l) return ''
  if (/\(\d+\s*bed\)/i.test(String(l.package_interest || ''))) return 'Home'
  const n = String(l.notes || '')
  if (/\b(business|commercial|shop|office)/i.test(n)) return 'Business'
  if (/\bhome\b/i.test(n)) return 'Home'
  return ''
}

export function vatSuspendedOn(settings: Record<string, any> | undefined, date?: string | null): boolean {
  if (String(settings?.vatSuspended ?? '').toLowerCase() !== 'yes') return false
  const from = String(settings?.vatSuspendedFrom ?? '').trim().slice(0, 10)
  const d = String(date ?? '').trim().slice(0, 10)
  return !from || !d || d >= from
}
export const ALWAYS_VAT = /maintenance|warranty|solarcare|tech support/i

export function fmtMoney(v: any): string {
  if (v === null || v === undefined || v === '') return '—'
  const n = Number(v)
  if (Number.isNaN(n)) return String(v)
  return `₦${naira.format(Math.round(n))}`
}

export function fmtDate(v: any): string {
  if (!v) return '—'
  const s = String(v).slice(0, 10)
  const [y, m, d] = s.split('-').map(Number)
  if (!y || !m || !d) return String(v)
  return new Date(y, m - 1, d).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' })
}

export function fmtValue(col: OpsColumn | undefined, v: any): string {
  if (v === null || v === undefined || v === '') return '—'
  if (!col) return String(v)
  switch (col.type) {
    case 'money':
      return fmtMoney(v)
    case 'percent': {
      const n = Number(v)
      return Number.isNaN(n) ? String(v) : `${+(n * 100).toFixed(2)}%`
    }
    case 'date':
      return fmtDate(v)
    case 'number': {
      const n = Number(v)
      return Number.isNaN(n) ? String(v) : naira.format(n)
    }
    default:
      if (typeof v === 'number') return naira.format(v)
      return String(v)
  }
}

/** The column that names a row (customer, supplier, item ...), used as the card title. */
export function titleKey(sheet: OpsSheet): string | null {
  if (sheet.trigger) return sheet.trigger
  const prefer = ['description', 'description_used', 'item_code', 'full_name', 'name']
  for (const p of prefer) if (sheet.columns.some((c) => c.key === p)) return p
  return null
}

export function idKey(sheet: OpsSheet): string | null {
  const id = sheet.columns.find((c) => c.id)
  return id ? id.key : sheet.keyCol || null
}

/** A few useful columns to show on each card in the list. */
export function summaryKeys(sheet: OpsSheet): string[] {
  const keys = sheet.columns.map((c) => c.key)
  if (sheet.cards?.length) return sheet.cards.filter((k) => keys.includes(k))
  const pick: string[] = []
  const want = [
    'status', 'validity', 'line_status', 'warranty_status', 'receipt_status', 'visit_status', 'alert',
    'package', 'package_interest', 'sale_type', 'payment_type', 'type', 'category',
    'standard_unit_cost',
    'total_incl_vat', 'total', 'balance', 'balance_outstanding', 'amount', 'amount_paid', 'net_price_excl_vat',
    'line_total_incl_vat', 'est_value_used', 'outstanding_balance', 'balance_owed', 'amount_outstanding',
    'date', 'sale_date', 'quote_date', 'invoice_date', 'date_received', 'po_date', 'date_issued', 'next_follow_up',
    'phone', 'qty', 'qty_ordered', 'qty_required',
  ]
  for (const w of want) if (keys.includes(w) && !pick.includes(w)) pick.push(w)
  return pick.slice(0, 4)
}

export function statusTone(v: string): string {
  const s = (v || '').toLowerCase()
  if (/(paid|ok|accepted|converted|completed|installed|received|active|closed|qc passed|issued|deposit received|matches|confirmed)/.test(s) && !/unpaid|unconfirmed|part|not /.test(s))
    return 'bg-green-50 text-green-700 border-green-200'
  if (/(overdue|lost|rejected|reversed|expired|cancel|duplicate|missing|default|present now|not found|differs|before deposit)/.test(s))
    return 'bg-red-50 text-red-700 border-red-200'
  if (/(part|pending|open|planned|progress|awaiting|draft|sent|new|contacted|qualified|expiring|schedule|invoice)/.test(s))
    return 'bg-amber-50 text-amber-700 border-amber-200'
  return 'bg-gray-50 text-gray-600 border-gray-200'
}

export const DEPT_ORDER = ['SALES', 'FINANCE', 'OPERATIONS', 'LEGAL_HR', 'SAFETY']

/* ---------- reports (workbook report tabs, worked out by the server) ---------- */

/** longtext: wraps (advice, explanations); note: a key-figure item shown as a small full-width line */
export type ReportColType = 'text' | 'number' | 'money' | 'percent' | 'date' | 'status' | 'longtext' | 'note'
export interface ReportColumn { key: string; label: string; type: ReportColType }
export type ReportBlock =
  | { type: 'kv'; title: string; items: { label: string; value: any; type: ReportColType }[] }
  | { type: 'table'; title: string; columns: ReportColumn[]; rows: Record<string, any>[]; total?: Record<string, any>; note?: string }
export interface Report {
  id: string
  title: string
  note?: string
  asOf: string
  params?: Record<string, { label: string; options: string[] }>
  /** Notices for admins (company income tax thresholds reached, tax overdue) */
  alerts?: string[]
  blocks: ReportBlock[]
}
export interface ReportInfo { id: string; title: string; group: string }

export const getAdminAlerts = () => ops.get<string[]>('/admin/alerts').then((r) => r.data)
export const getReports = () => ops.get<ReportInfo[]>('/reports').then((r) => r.data)

/* ---------- Accounts and Audit: closed months, dashboard, audit trail ---------- */

export type BooksStatus = {
  closedThrough: string; closedThroughName: string; closedBy: string; closedOn: string
  nextToClose: string; nextToCloseName: string; canClose?: boolean; canReopen?: boolean
}
export const getBooks = () => ops.get<BooksStatus>('/books').then((r) => r.data)
export const closeBooks = (month: string) => ops.post<BooksStatus>('/books/close', { month }).then((r) => r.data)
export interface MileageImportResult {
  month: string; monthName: string; applied: boolean; added: number; updated: number
  cars: { name: string; plate: string; km: number; fleet_car_id: string; vehicle?: string; action: string }[]
}
/** GPS tracker Monthly Mileage report (PDF): preview (apply false) or import into the Odometer tab. */
export const importMileage = (file: File, apply: boolean) => {
  const fd = new FormData()
  fd.append('file', file)
  return ops.post<MileageImportResult>(`/auto/mileage-import?apply=${apply}`, fd, { headers: { 'Content-Type': 'multipart/form-data' } }).then((r) => r.data)
}
export const getLegalChecks = () => ops.get('/legal/checks').then((r) => r.data as Record<string, any>)
/** Super admin: close an audit check item after review (with an optional note), or reopen it. */
export const reviewAuditCheck = (sig: string, label: string, action: 'close' | 'reopen', note = '') =>
  ops.post('/accounts/checks/review', { sig, label, action, note }).then((r) => r.data)
export const reopenBooks = (month: string) => ops.post<BooksStatus>('/books/reopen', { month }).then((r) => r.data)
export const getAccountsDashboard = () => ops.get('/accounts/dashboard').then((r) => r.data as Record<string, any>)
export const getAuditTrail = (p: Record<string, string | number>) =>
  ops.get('/accounts/audit-trail', { params: p }).then((r) => r.data as {
    entries: { id: number; at: string; username: string; role: string; department: string; action: string; target: string; details: string }[]
    page: number; pages: number; total: number; users: string[]
  })
/** Accounts and Audit staff (or an admin) */
export const isAccounts = (meta: { user: { admin?: boolean; department: string | null; departments?: string[] } }) =>
  !!meta.user.admin || (meta.user.departments?.length ? meta.user.departments : [meta.user.department]).includes('ACCOUNTS')
export const getReport = (id: string, params: Record<string, string> = {}) =>
  ops.get<Report>(`/reports/${encodeURIComponent(id)}`, { params }).then((r) => r.data)

export function fmtReport(type: ReportColType, v: any): string {
  if (v === null || v === undefined || v === '') return ''
  if (type === 'money') return fmtMoney(v)
  if (type === 'date') return fmtDate(v)
  if (type === 'percent') {
    const n = Number(v)
    return Number.isNaN(n) ? String(v) : `${+(n * 100).toFixed(1)}%`
  }
  if (type === 'number') {
    const n = Number(v)
    return Number.isNaN(n) ? String(v) : n.toLocaleString('en-NG')
  }
  return String(v)
}

/** Tabs whose rows have a printable document, as the workbook's *_Print tabs. */
export const PRINTABLE: Record<string, { doc: string; label: string }> = {
  Quotations: { doc: 'quote', label: 'Quotation' },
  Invoices: { doc: 'invoice', label: 'Invoice' },
  Payments: { doc: 'receipt', label: 'Receipt' },
  Purchase_Orders: { doc: 'po', label: 'Purchase order' },
  Work_Orders: { doc: 'wo', label: 'Work order' },
  Site_Assessments: { doc: 'assessment', label: 'Site assessment' },
  Auto_Quotations: { doc: 'auto_quote', label: 'Quotation' },
  Auto_Invoices: { doc: 'auto_invoice', label: 'Invoice' },
  Auto_Buyer_Payments: { doc: 'auto_receipt', label: 'Receipt' },
  Auto_Vendor_Payments: { doc: 'auto_receipt', label: 'Receipt' },
  Auto_Supplier_Payments: { doc: 'auto_voucher', label: 'Payment voucher' },
  Auto_Client_Payments: { doc: 'auto_voucher', label: 'Payment voucher' },
  Auto_Client_Loans: { doc: 'auto_voucher', label: 'Payment on behalf notice' },
  Auto_Client_Loan_Repayments: { doc: 'auto_receipt', label: 'Receipt' },
  Auto_Client_Statements: { doc: 'auto_statement', label: 'Statement' },
}

/* ---------- custom quote builder (prices worked out on the server; costs only for admins) ---------- */

export interface CqLine {
  code: string; description: string; category: string; scalesWith: string; inPackage?: number; matchedCount?: number
  qty: number; overridden: boolean; owned?: boolean; unitPrice: number; linePrice: number; unitCost?: number; lineCost?: number
}
export interface CqResult {
  system: { inverterKva: number; batteryKwh: number; panelWatts: number; suggestedPanels: number; panelsUsed: number
    arrayKwp: number; dailyYieldKwh: number; matchedPackage: string; scale: number; series: string; customerOwns?: string }
  lines: CqLine[]
  pricing: { cashPrice: number; vat: number; priceInclVat: number; minDeposit: number; maintFee: number; maintInLoan: boolean
    financed: number; monthly: number; term: number; roundingAdjustment: number
    maintChosen?: boolean; maintVat?: number; maintYears?: number; maintExtra?: number; maintExtraVat?: number; vatSuspended?: boolean
    warranty?: number; warrantyVat?: number; warrantyPlan?: string; warrantyYears?: number
    totalCost?: number; markup?: number; grossProfit?: number; margin?: number }
  quoteLines: Record<string, any>[]
  warnings: string[]
  summary: string
  showsCosts: boolean
}
/** Solar needs simulator: a system sized from an appliance list, a standard package and a custom system (prices only). */
export interface SizedPackage { name: string; price: number; maint_year: number; inverter_kva: number; battery_kwh: number; panels: number; panel_kwp: number; fits: boolean }
export interface SizeResult {
  ready: boolean; peak_w?: number; daily_kwh?: number; battery_share?: number; need_kva?: number; need_kwh?: number; need_panels?: number; panel_w?: number
  custom?: { price: number; price_incl_vat: number; system: { inverter?: string; battery?: string; panels?: string }; input: Record<string, any>; warnings: string[] } | null
  package?: SizedPackage | null
  recommend?: 'package' | 'custom' | ''; why?: string; notes?: string[]; basis?: string
  vatSuspended?: boolean  // VAT on solar equipment suspended today (Nigeria Tax Act 2025)
}
export const sizeSystem = (body: Record<string, any>) => ops.post('/size-system', body).then((r) => r.data as SizeResult)
export const buildCustomQuote = (body: Record<string, any>) => ops.post('/custom-quote', body).then((r) => r.data as CqResult)
export const saveCustomQuote = (body: Record<string, any>) =>
  ops.post('/custom-quote/save', body).then((r) => r.data as { quote_no: string; lines: number })
/** Quote to invoice: copy the accepted quote's lines (and any extended warranty) onto an invoice that has no lines. */
/* ---------- work orders and stock ---------- */

export interface WoUnit { key: string; stock_id: string; serial_number: string; make: string; location: string; status: string }
export interface WoStockLine {
  item_code: string; size?: string; description: string; serialised: boolean
  required: number; issued: number; to_issue: number; in_stock: number
  available_units: WoUnit[]; units_on_wo: WoUnit[]
  movements: { movement_id: string; date: string; type: string; qty_out: number; qty_in: number }[]
}
/** The parts a work order should carry: the quotation's parts list or the package list. */
export const getWoParts = (woNo: string, sale?: string) =>
  ops.get(`/work-orders/${encodeURIComponent(woNo || 'new')}/parts`, { params: sale ? { sale } : {} })
    .then((r) => r.data as { source: string; quote_no?: string; lines: { item_code: string; size?: string; qty: number; description: string; serialised: boolean; why?: string }[] })
export const getWoStock = (woNo: string) =>
  ops.get(`/work-orders/${encodeURIComponent(woNo)}/stock`).then((r) => r.data as { wo_no: string; lines: WoStockLine[]; canIssue: boolean })
export const issueToWo = (woNo: string, body: { date: string; units: string[]; lines: { item_code: string; size?: string; qty: number }[] }) =>
  ops.post(`/work-orders/${encodeURIComponent(woNo)}/issue`, body).then((r) => r.data as { units: number; movements: number })
export const unissueFromWo = (woNo: string, unit: string) =>
  ops.post(`/work-orders/${encodeURIComponent(woNo)}/unissue`, { unit }).then((r) => r.data as { returned: string })
/** What the work order still needs and is not in stock goes to PO lines (no PO yet), for Purchasing to order. */
export const woToOrder = (woNo: string) =>
  ops.post(`/work-orders/${encodeURIComponent(woNo)}/to-order`).then((r) => (r.data as { toOrder: Record<string, number> }).toOrder)

/** Purchase orders: the parts on a quotation (to fill the PO), and receiving goods into stock. */
export const getPoFromQuote = (quote: string) =>
  ops.get('/purchase-orders/from-quote', { params: { quote } })
    .then((r) => r.data as { source: string; quote_no?: string; lines: { item_code: string; size?: string; qty: number; description: string; serialised: boolean; why?: string }[] })
/** Sizes the breakers and boxes on a PO made before sizes (from its work order's or quotation's parts list). */
export const sizePoLines = (poNo: string) =>
  ops.post(`/purchase-orders/${encodeURIComponent(poNo)}/size-lines`).then((r) => r.data as { sized: string[]; skipped: string[]; message?: string })
/** Ordering for stock: the parts below their reorder level in Items (optionally only this supplier's). */
export const getPoRestock = (supplier?: string) =>
  ops.get('/purchase-orders/restock', { params: supplier ? { supplier } : {} })
    .then((r) => r.data as { source: string; itemsWithLevel: number; lines: { item_code: string; size?: string; qty: number; description: string; serialised: boolean; why?: string }[] })
export type PoReceiveLine = {
  line_key: string; item_code: string; description: string; brand_model_ordered: string
  serialised: boolean; ordered: number; received: number; outstanding: number
}
export const getPoReceive = (poNo: string) =>
  ops.get(`/purchase-orders/${encodeURIComponent(poNo)}/receive`).then((r) => r.data as { po_no: string; order_state: string; lines: PoReceiveLine[]; canReceive: boolean })
export const receivePo = (poNo: string, body: { date: string; location: string; lines: { line_key: string; qty: number; serials?: string[] }[] }) =>
  ops.post(`/purchase-orders/${encodeURIComponent(poNo)}/receive`, body)
    .then((r) => r.data as { units: number; movements: number; order_state: string; still_to_come: number })

export const copyQuoteToInvoice = (invoiceNo: string) =>
  ops.post(`/invoices/${encodeURIComponent(invoiceNo)}/copy-quote`).then((r) => r.data as { invoice_no: string; quote_no: string; lines: number; warranties: string[] })

/* ---------- admin: delete invoices ---------- */

export interface CleanupLine {
  key: string; description: string; qty: number; unitPrice: number; totalExclVat: number; vat: number; totalInclVat: number; warrantyNo: string
}
export interface CleanupList {
  strayLines: { invoiceNo: string; lines: number; total: number; sample: string; lineItems: CleanupLine[] }[]
}
export const getInvoicesForCleanup = () => ops.get<CleanupList>('/admin/invoices').then((r) => r.data)
export const deleteStrayLines = (invoiceNo: string) =>
  ops.delete('/admin/invoice-lines', { params: { invoiceNo } }).then((r) => r.data as { linesDeleted: number })

/** Admin "Delete test data": the test accounts, what goes with one, and deleting it with everything linked to it. */
export interface TestAccount { sheet: string; key: string; name: string; tab: string }
export interface TestAccountPreview { total: number; tabs: { sheet: string; tab: string; keys: string[] }[] }
export const getTestAccounts = () => ops.get<{ accounts: TestAccount[] }>('/admin/test-accounts').then((r) => r.data.accounts)
export const previewTestAccount = (sheet: string, key: string) =>
  ops.get<TestAccountPreview>(`/admin/test-accounts/${encodeURIComponent(sheet)}/${encodeURIComponent(key)}`).then((r) => r.data)
export const deleteTestAccount = (sheet: string, key: string) =>
  ops.delete(`/admin/test-accounts/${encodeURIComponent(sheet)}/${encodeURIComponent(key)}`).then((r) => r.data as { name: string; rowsDeleted: number })

/* ---------- price changes (Business insights → Pricing): admins only ---------- */
export interface PricePreviewRow { package: string; price: number; cost: number; markup: number; profit: number; new_price: number; new_markup: number; new_profit: number; price_change: number }
export interface PricePreview { rows: PricePreviewRow[]; factorNow: number; minMarkup: number; belowFloor: string[] }
export const previewPriceChange = (pct: number, from?: string) =>
  ops.get<PricePreview>('/price-changes/preview', { params: { pct, from: from || undefined } }).then((r) => r.data)
export const approvePriceChange = (b: { pct: number; reason: string; from?: string; ends?: string; notes?: string }) =>
  ops.post('/price-changes/approve', b).then((r) => r.data as { key: string; pricesAfter: string; warning?: string })
export const endPriceChange = (key: string) => ops.post(`/price-changes/${encodeURIComponent(key)}/end`).then((r) => r.data as { status: string })
