import api from '@/lib/api'

/* Bank charges: the app's monthly estimate from outgoing transfers, the bank statement Accounts submits, and the difference */

export interface BankMonth {
  month: string
  transfers: number
  fee: number
  vat: number
  stamp: number
  levy: number
  estimate: number
  onMisc: number
  expenseKey: string | null
  statementIn: boolean
  statementDue: boolean
  statement?: {
    fees: number; vat: number; stamp: number; levy: number; total: number
    fileName: string | null; hasFile: boolean; notes: string | null; submittedBy: string; submittedAt: string
  }
  difference?: number
}

export interface BankRules {
  tier1Max: number; fee1: number; tier2Max: number; fee2: number; fee3: number
  vatRate: number; stamp: number; stampFrom: number; levyOn: boolean; levyPct: number
}

export interface BankTransfer {
  date: string | null; sheet: string; key: string; label: string; amount: number
  fee: number; vat: number; stamp: number; levy: number; total: number; chargedTo: string | null
}

export const getBankMonths = () => api.get<{ months: BankMonth[]; from: string; rules: BankRules }>('/bank-charges').then((r) => r.data)
export const refreshBankCharges = () => api.post<{ added: number }>('/bank-charges/refresh').then((r) => r.data)
export const getBankTransfers = (month: string) => api.get<BankTransfer[]>(`/bank-charges/${month}/transfers`).then((r) => r.data)
export const submitStatement = (month: string, f: { file: File | null; fees: string; vat: string; stamp: string; levy: string; notes: string }) => {
  const fd = new FormData()
  if (f.file) fd.append('file', f.file)
  for (const k of ['fees', 'vat', 'stamp', 'levy', 'notes'] as const) if (f[k] !== '') fd.append(k, f[k])
  return api.post<BankMonth>(`/bank-charges/${month}/statement`, fd, { headers: { 'Content-Type': 'multipart/form-data' } }).then((r) => r.data)
}
export async function openStatement(month: string) {
  const win = window.open('', '_blank')
  try {
    const r = await api.get(`/bank-charges/${month}/statement/file`, { responseType: 'blob' })
    const href = URL.createObjectURL(r.data)
    if (win) win.location.href = href
    else window.location.href = href
    setTimeout(() => URL.revokeObjectURL(href), 60_000)
  } catch (e) {
    if (win) win.close()
    throw e
  }
}
