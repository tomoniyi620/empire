/* Loan simulator maths. Matches the Sales tab (and the workbook):
   deposit = price x deposit %, year-1 maintenance can be added to the loan,
   level monthly instalment on a reducing balance (Excel PMT), rounded to the naira,
   VAT on the full price is paid upfront with the deposit. */

export interface LoanInput {
  price: number          // cash price excl. VAT, after any discount
  depositPct: number     // 0.6 = 60%
  apr: number            // 0.25 = 25% a year, reducing balance
  months: number
  vatRate: number        // 0.075
  maintenanceFee: number // yearly maintenance fee (year 1)
  addMaintenance: boolean
  startDate?: string     // yyyy-mm-dd of the first instalment
}

export interface ScheduleLine {
  no: number
  date: string
  payment: number
  interest: number
  principal: number
  balance: number
}

export interface LoanResult {
  vat: number
  deposit: number
  upfront: number          // deposit + VAT, due before installation
  maintenanceAdded: number
  financed: number
  instalment: number
  totalInstalments: number
  totalInterest: number
  totalPayable: number     // deposit + instalments + VAT
  cashTotal: number        // price + VAT if paid in full
  extraOverCash: number
  schedule: ScheduleLine[]
}

export function pmt(rate: number, n: number, pv: number): number {
  if (n <= 0) return 0
  if (rate === 0) return pv / n
  const f = Math.pow(1 + rate, n)
  return (pv * rate * f) / (f - 1)
}

function addMonths(iso: string, m: number): string {
  const [y, mo, d] = iso.split('-').map(Number)
  const dt = new Date(Date.UTC(y, mo - 1 + m, 1))
  const last = new Date(Date.UTC(dt.getUTCFullYear(), dt.getUTCMonth() + 1, 0)).getUTCDate()
  dt.setUTCDate(Math.min(d, last))
  return dt.toISOString().slice(0, 10)
}

export function simulate(i: LoanInput): LoanResult {
  const price = Math.max(0, i.price || 0)
  const months = Math.max(1, Math.round(i.months || 1))
  const vat = Math.round(price * i.vatRate)
  const deposit = price * i.depositPct
  const maintenanceAdded = i.addMaintenance ? i.maintenanceFee : 0
  const financed = Math.max(0, price - deposit + maintenanceAdded)
  const r = i.apr / 12
  const instalment = financed === 0 ? 0 : Math.round(pmt(r, months, financed))
  const totalInstalments = instalment * months
  const totalPayable = deposit + totalInstalments + vat

  const schedule: ScheduleLine[] = []
  let bal = financed
  const start = i.startDate || new Date().toISOString().slice(0, 10)
  for (let n = 1; n <= months && financed > 0; n++) {
    let interest = Math.round(bal * r)
    let principal = instalment - interest
    if (n === months) {
      // last line clears the balance; rounding over the term is absorbed in its interest
      principal = Math.round(bal)
      interest = instalment - principal
    }
    bal = Math.max(0, bal - principal)
    schedule.push({ no: n, date: addMonths(start, n - 1), payment: instalment, interest, principal, balance: Math.round(bal) })
  }

  return {
    vat,
    deposit,
    upfront: deposit + vat,
    maintenanceAdded,
    financed,
    instalment,
    totalInstalments,
    totalInterest: totalInstalments - financed,
    totalPayable,
    cashTotal: price + vat,
    extraOverCash: totalPayable - (price + vat) - maintenanceAdded,
    schedule,
  }
}
