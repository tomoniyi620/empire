import api from '@/lib/api'

/* Payment documents: receipts and transfer slips, filed by business and month and matched to payment records */

export type Business = 'SOLAR' | 'AUTOMOBILE' | 'COMPANY'
export const BUSINESS_LABEL: Record<string, string> = { SOLAR: 'Solar', AUTOMOBILE: 'Automobile', COMPANY: 'Company (tax and other)' }

export interface RecordView {
  sheet: string
  title: string
  kind: string
  key: string
  date: string
  amount: number
  party: string
  direction: 'IN' | 'OUT' | ''
  reference: string
  business?: string
  score?: number
  why?: string
  linkedToDoc?: number
}

export interface PayDoc {
  id: number
  business: Business
  direction: 'IN' | 'OUT' | null
  date: string | null
  month: string
  amount: number | null
  party: string | null
  transactionRef: string | null
  notes: string | null
  fileName: string
  contentType: string
  size: number
  readFrom: string
  uploadedBy: string
  uploadedAt: string
  linkedSheet: string | null
  linkedKey: string | null
  linkedBy: string | null
  filled: string | null
  /** null: filed by staff; PORTAL: proof of payment from a portal; CLAIM: an employee's expense claim */
  origin?: 'PORTAL' | 'CLAIM' | null
  submitterRole?: string | null
  claimStatus?: string | null
  linked?: RecordView | null
  // upload / update / link replies
  read?: boolean
  sender?: string | null
  beneficiary?: string | null
  warnings?: string[]
  suggestions?: RecordView[]
  filledNow?: string[]
  linkNotes?: string[]
}

export interface PayDocList {
  docs: PayDoc[]
  months: Record<string, number>
  businesses: Business[]
}

export const listDocs = (f: { business?: string; month?: string; direction?: string; status?: string; q?: string }) =>
  api.get<PayDocList>('/payment-docs', { params: f }).then((r) => r.data)

export const uploadPayDoc = (file: File, business: string) => {
  const fd = new FormData()
  fd.append('file', file)
  fd.append('business', business)
  return api.post<PayDoc>('/payment-docs', fd, { headers: { 'Content-Type': 'multipart/form-data' } }).then((r) => r.data)
}

export const updatePayDoc = (id: number, body: Partial<Record<'business' | 'direction' | 'date' | 'amount' | 'party' | 'transactionRef' | 'notes', string | number | null>>) =>
  api.put<PayDoc>(`/payment-docs/${id}`, body).then((r) => r.data)

export const getSuggestions = (id: number) => api.get<RecordView[]>(`/payment-docs/${id}/suggestions`).then((r) => r.data)

export const linkPayDoc = (id: number, sheet: string, key: string, fill: boolean) =>
  api.post<PayDoc>(`/payment-docs/${id}/link`, { sheet, key, fill }).then((r) => r.data)

/** The proof of payment on one record: where uploads are filed, whether it takes several receipts, and its documents. */
export interface RecordProof { business: Business; multi: boolean; canUpload: boolean; docs: PayDoc[] }
export const docsForRecord = (sheet: string, key: string) =>
  api.get<RecordProof>('/payment-docs/for', { params: { sheet, key } }).then((r) => r.data)

/** Links every unmatched document that has one sure payment record; the rest are counted. */
export const autoMatchDocs = (business?: string) =>
  api.post<{ linked: { doc: number; key: string; why: string }[]; unsure: number; noRecord: number }>('/payment-docs/auto-match', null, { params: { business } }).then((r) => r.data)

/** A customer payment to record from a document: its details, and the payer's open sale and payment type when known. */
export const newPaymentFor = (id: number) => api.get<Record<string, any>>(`/payment-docs/${id}/new-payment`).then((r) => r.data)

export const unlinkPayDoc = (id: number) => api.post<PayDoc>(`/payment-docs/${id}/unlink`).then((r) => r.data)
export const deletePayDoc = (id: number) => api.delete(`/payment-docs/${id}`)
export const getMissing = (month: string, business?: string) =>
  api.get<RecordView[]>('/payment-docs/missing', { params: { month, business } }).then((r) => r.data)

export async function blobTo(url: string, params: Record<string, any> | undefined, open: boolean, name: string) {
  const win = open ? window.open('', '_blank') : null
  try {
    const r = await api.get(url, { params, responseType: 'blob' })
    const href = URL.createObjectURL(r.data)
    if (open) {
      if (win) win.location.href = href
      else window.location.href = href
    } else {
      const a = document.createElement('a')
      a.href = href
      a.download = name
      document.body.appendChild(a)
      a.click()
      a.remove()
    }
    setTimeout(() => URL.revokeObjectURL(href), 60_000)
  } catch (e) {
    if (win) win.close()
    throw e
  }
}

/* ---------- expense claims (employees paid out of pocket) ---------- */

export interface Claim {
  id: number
  employee: string
  business: Business
  uploadedAt: string
  date: string | null
  amount: number | null
  vendor: string | null
  reference: string | null
  description: string | null
  fileName: string
  status: 'SUBMITTED' | 'APPROVED' | 'REJECTED' | 'PAID'
  decidedBy: string | null
  decidedAt: string | null
  decisionNote: string | null
  paidRef: string | null
  paidOn: string | null
  linkedSheet: string | null
  linkedKey: string | null
  canReview: boolean
}
export const CLAIM_STATUS: Record<string, string> = { SUBMITTED: 'Waiting for approval', APPROVED: 'Approved, to be paid', REJECTED: 'Not approved', PAID: 'Paid back' }
export const getClaims = () =>
  api.get<{ mine: Claim[]; review: Claim[]; waiting: number; businesses: Business[]; reviewer: boolean }>('/claims').then((r) => r.data)
export const submitClaim = (file: File, f: { business: string; amount: string; date: string; vendor: string; description: string; reference: string }) => {
  const fd = new FormData()
  fd.append('file', file)
  Object.entries(f).forEach(([k, v]) => v && fd.append(k, v))
  return api.post<Claim>('/claims', fd, { headers: { 'Content-Type': 'multipart/form-data' } }).then((r) => r.data)
}
export const decideClaim = (id: number, body: { action: 'approve' | 'reject' | 'paid'; note?: string; paidRef?: string; paidOn?: string }) =>
  api.post<Claim>(`/claims/${id}/decision`, body).then((r) => r.data)
export const withdrawClaim = (id: number) => api.delete(`/claims/${id}`)
export const openClaim = (c: Claim) => blobTo(`/claims/${c.id}/file`, undefined, true, c.fileName)

export const openPayDoc = (d: PayDoc) => blobTo(`/payment-docs/${d.id}/file`, undefined, true, d.fileName)
export const downloadMonthZip = (month: string, business?: string) =>
  blobTo('/payment-docs/zip', { month, business }, false, `payment-documents-${month}.zip`)
