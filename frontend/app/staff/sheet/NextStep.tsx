'use client'
// After saving a new entry: the usual next steps in the workflow, with the new entry's details filled in.
// e.g. a new customer -> a site assessment or a quotation for them.
import { useRouter } from 'next/navigation'
import { ArrowRight, X } from 'lucide-react'

type Saved = { sheet: string; key: string; values: Record<string, any> }
type Step = { label: string; note?: string; href: string }

const v = (x: any) => (x === null || x === undefined ? '' : String(x))
const clean = (o: Record<string, any>) => Object.fromEntries(Object.entries(o).filter(([, x]) => v(x) !== ''))
const newRow = (base: string, sheet: string, pf: Record<string, any>) => `${base}/sheet/?s=${sheet}&new=1&pf=${encodeURIComponent(JSON.stringify(clean(pf)))}`

/** The next steps after saving a new row in a tab, or none. */
export function nextSteps(base: string, s: Saved): Step[] {
  const x = s.values
  switch (s.sheet) {
    case 'Leads':
      return [
        { label: 'Add them as a customer', href: newRow(base, 'Customers', { full_name: x.lead_name, phone: x.phone, email: x.email, address_with_landmark: x.location_address, referred_by_marketer: x.marketer, lead_id_if_from_a_lead: s.key }) },
        { label: 'Book a site assessment', href: newRow(base, 'Site_Assessments', { lead_id: s.key, phone: x.phone, site_address: x.location_address }) },
        { label: 'Make a quotation', href: newRow(base, 'Quotations', { lead_id: s.key }) },
      ]
    case 'Customers':
      return [
        { label: 'Book a site assessment', note: 'First visit the site, then quote', href: newRow(base, 'Site_Assessments', { customer_name: x.full_name, lead_id: x.lead_id_if_from_a_lead, phone: x.phone, site_address: x.address_with_landmark }) },
        { label: 'Make a quotation (package)', href: newRow(base, 'Quotations', { customer: x.full_name, lead_id: x.lead_id_if_from_a_lead }) },
        { label: 'Custom quote builder', note: 'Choose the items yourself', href: `${base}/quote-builder/` },
      ]
    case 'Site_Assessments':
      return [
        { label: 'Make a quotation from this assessment', href: newRow(base, 'Quotations', { customer: x.customer_name, lead_id: x.lead_id, assessment_id: s.key }) },
        { label: 'Custom quote builder', href: `${base}/quote-builder/` },
      ]
    case 'Quotations':
      return [
        { label: 'Print or send the quotation', href: `${base}/print/?doc=quote&id=${encodeURIComponent(s.key)}` },
        { label: 'Customer accepted: record the sale', href: newRow(base, 'Sales', { customer: x.customer }) },
      ]
    case 'Sales':
      return [
        { label: 'Make the invoice', href: newRow(base, 'Invoices', { sale_id: s.key }) },
        { label: 'Record a payment', href: newRow(base, 'Payments', { sale_id: s.key }) },
        { label: 'Create the installation work order', href: newRow(base, 'Work_Orders', { sale_id: s.key }) },
      ]
    case 'Invoices':
      return [
        { label: 'Print or send the invoice', href: `${base}/print/?doc=invoice&id=${encodeURIComponent(s.key)}` },
        { label: 'Record a payment on it', href: newRow(base, 'Payments', { invoice_no: s.key, sale_id: x.sale_id }) },
      ]
    case 'Work_Orders':
      return [{ label: 'QA/QC checklist', note: 'When the installation is done', href: `${base}/qaqc/` }]
    default:
      return []
  }
}

export default function NextStep({ base, saved, onClose }: { base: string; saved: Saved; onClose: () => void }) {
  const router = useRouter()
  const steps = nextSteps(base, saved)
  if (!steps.length) return null
  return (
    <div className="fixed inset-0 z-40 bg-black/40 flex items-end sm:items-center justify-center" role="dialog" aria-modal="true" onClick={onClose}>
      <div className="bg-white w-full sm:max-w-md rounded-t-2xl sm:rounded-2xl p-4 space-y-3 max-h-[85dvh] overflow-y-auto pb-[max(1rem,env(safe-area-inset-bottom))]" onClick={(e) => e.stopPropagation()}>
        <div className="flex items-start justify-between gap-2">
          <div>
            <div className="font-heading font-semibold text-empire-navy">Saved {saved.key}. What next?</div>
            <div className="text-xs text-gray-500">Their details are filled in for you.</div>
          </div>
          <button onClick={onClose} aria-label="Close" className="p-1 text-gray-400"><X size={18} /></button>
        </div>
        <div className="space-y-2">
          {steps.map((st) => (
            <button key={st.label} onClick={() => { onClose(); router.push(st.href) }}
              className="w-full flex items-center justify-between gap-2 rounded-lg border border-empire-gold/50 bg-empire-cream px-3 py-3 text-left">
              <span className="min-w-0">
                <span className="block text-sm font-medium text-empire-navy">{st.label}</span>
                {st.note && <span className="block text-xs text-gray-500">{st.note}</span>}
              </span>
              <ArrowRight size={18} className="shrink-0 text-empire-gold-dark" />
            </button>
          ))}
        </div>
        <button onClick={onClose} className="w-full rounded-lg border border-gray-300 py-2.5 text-sm text-gray-700">Not now: stay here</button>
      </div>
    </div>
  )
}
