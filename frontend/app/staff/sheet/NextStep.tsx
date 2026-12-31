'use client'
// After saving an entry: the usual next steps in the workflow, with the entry's details filled in. It follows the
// whole job: lead -> customer -> site assessment -> quotation -> sale -> invoice, payments and receipts -> purchase
// order and stock -> work order (with its permit to work, toolbox talk and safety inspection) -> photos and QA/QC ->
// warranty register, maintenance and feedback -> claims and repairs; and the HSE and Legal steps that come off it
// (incidents, contracts, debt recovery, disputes). It shows after a new entry, and after an edit that moves the job
// on (a quotation accepted, a work order completed or QC passed, a visit done, a claim resolved, a cheque bounced).
import { useRouter } from 'next/navigation'
import { ArrowRight, X } from 'lucide-react'
import { customerTypeFromLead } from '@/lib/ops'

/** values: the entry as saved; before: the entry before this edit (none for a new entry). */
export type Saved = { sheet: string; key: string; values: Record<string, any>; isNew?: boolean; before?: Record<string, any> | null }
type Step = { label: string; note?: string; href: string }
/** After the new entry is saved, write its number back into the entry it came from (e.g. the quotation's sale). */
export type LinkBack = { s: string; k: string; set: Record<string, string> }

const v = (x: any) => (x === null || x === undefined ? '' : String(x))
const clean = (o: Record<string, any>) => Object.fromEntries(Object.entries(o).filter(([, x]) => v(x) !== ''))
const newRow = (base: string, sheet: string, pf: Record<string, any>, link?: LinkBack) =>
  `${base}/sheet/?s=${sheet}&new=1&pf=${encodeURIComponent(JSON.stringify(clean(pf)))}${link ? `&link=${encodeURIComponent(JSON.stringify(link))}` : ''}`
const print = (base: string, doc: string, id: string) => `${base}/print/?doc=${doc}&id=${encodeURIComponent(id)}`
const tab = (base: string, sheet: string) => `${base}/sheet/?s=${sheet}`
const today = () => new Date().toLocaleDateString('en-CA', { timeZone: 'Africa/Lagos' })
const open = (base: string, sheet: string, key: string) => `${base}/sheet/?s=${sheet}&k=${encodeURIComponent(key)}`

/** The site assessment step: open the one already booked for this lead or customer (found by lead ID or name), else book one. */
function booked(base: string, x: Record<string, any>, pf: Record<string, any>): Step[] {
  if (x._assessment) return [{ label: `Open site assessment ${x._assessment}`, note: `Already booked${x._assessmentStatus ? ` (${x._assessmentStatus})` : ''}. No need to book another`, href: open(base, 'Site_Assessments', x._assessment) }]
  return [{ label: 'Book a site assessment', note: 'First visit the site, then quote', href: newRow(base, 'Site_Assessments', pf) }]
}

/** After a sale: payment, stock, and for a financed sale the agreement, cheques and shutdown box; then warranty and maintenance.
 *  The work order opens by itself once the deposit is paid (with the parts list), so it is not offered here. */
function afterSale(base: string, sale: string, x: Record<string, any>): Step[] {
  const financed = v(x.sale_type) === 'Financed'
  const steps: Step[] = [
    { label: 'Record a payment', note: financed ? 'The deposit. Once it is confirmed the super admin authorises the installation, then Operations is told'
      : 'Once the full payment is confirmed, Operations is told to raise the PO and the work order opens by itself',
      href: newRow(base, 'Payments', { sale_id: sale, date: today(), payment_type: financed ? 'Deposit + VAT' : '' }) },
    { label: 'Order the equipment (purchase order)', note: 'If it is not in stock', href: newRow(base, 'Purchase_Orders', { po_date: today(), order_state: 'Draft', notes: `For sale ${sale}` }) },
  ]
  if (financed) {
    steps.push({ label: 'Record the sale agreement (Legal)', note: 'Signed by both, with the 2 guarantors', href: newRow(base, 'Legal_Contracts', { title: `Solar sale agreement ${sale}`, party: x.customer, contract_type: 'Supply, Installation, Finance and Access Agreement', business: 'Green Energy', start_date: today(), value: x.total_payable_by_customer_incl_vat }) })
    steps.push({ label: 'Record the post-dated cheques', href: newRow(base, 'PDC_Register', { sale_id: sale, instalment_no: 1 }) })
    steps.push({ label: 'Assign a shutdown box', href: newRow(base, 'Shutdown_Boxes', { sale_id: sale, customer: x.customer }) })
  }
  steps.push({ label: 'Add an extended warranty (Solarcare)', note: 'If the customer took one', href: newRow(base, 'Extended_Warranty', { sale_id: sale, date_sold_quoted: today() }) })
  if (v(x.yearly_maintenance) === 'Yes') steps.push({ label: 'Set up yearly maintenance (year 1)', href: newRow(base, 'Maintenance', { sale_id: sale, maintenance_year_1_2_3: 1 }) })
  return steps
}

/** True when this save moved the field to one of these values (a new entry counts as moved). */
function reached(s: Saved, field: string, ...to: string[]) {
  const now = v(s.values[field])
  if (!to.includes(now)) return false
  return s.isNew !== false ? true : v(s.before?.[field]) !== now
}

/** Safety for a job on site: the permit to work, the toolbox talk, the pre-task check and the site inspection, tied to the work order. */
const safetyForJob = (base: string, wo: string, site: string, team: string): Step[] => [
  { label: 'Permit to work (HSE)', note: 'Roof, electrical isolation or battery work', href: newRow(base, 'Permits_To_Work', { date: today(), business: 'Solar', work_order: wo, location: site, team, work_type: 'Roof work / working at height' }) },
  { label: 'Toolbox talk before starting (HSE)', href: newRow(base, 'Toolbox_Talks', { date: today(), business: 'Solar', work_order: wo, location: site, led_by: team, topic: 'Working at height and ladders' }) },
  { label: 'Pre-task check before each task (HSE)', note: 'A short checklist: safe to start?', href: newRow(base, 'Pre_Task_Assessments', { date: today(), business: 'Solar', work_order: wo, location: site, done_by: team, task: 'Panel mounting on a roof' }) },
  { label: 'Site safety inspection (HSE)', href: newRow(base, 'Safety_Inspections', { date: today(), business: 'Solar', work_order: wo, location: site, inspection_type: 'Roof / site before installation' }) },
]

/** The next steps after saving an entry in a tab, or none. */
/**
 * The next steps after any save, so the box always appears: the steps for what changed; for an edit that moved
 * nothing on, the steps for where the record now stands; otherwise add another or go back to the list.
 */
export function nextSteps(base: string, s: Saved): Step[] {
  const now = stepsFor(base, s)
  if (now.length) return now
  if (s.isNew === false) {
    const stage = stepsFor(base, { ...s, isNew: true })
    if (stage.length) return stage
  }
  const name = s.sheet.replace(/_/g, ' ')
  return [
    { label: `Add another (${name})`, href: newRow(base, s.sheet, {}) },
    { label: `Back to ${name}`, href: tab(base, s.sheet) },
  ]
}

function stepsFor(base: string, s: Saved): Step[] {
  const x = { ...(s.before || {}), ...s.values }
  const fresh = s.isNew !== false
  switch (s.sheet) {
    // ------------------------------------------------------------------ selling
    case 'Leads':
      if (!fresh) return []
      return [
        { label: 'Add them as a customer', href: newRow(base, 'Customers', { full_name: x.lead_name, phone: x.phone, email: x.email, address_with_landmark: x.location_address, referred_by_marketer: x.marketer, referred_by_employee: x.referring_employee, type: customerTypeFromLead(x) || undefined, lead_id_if_from_a_lead: s.key }) },
        ...booked(base, x, { lead_id: s.key, phone: x.phone, site_address: x.location_address }),
        { label: 'Make a quotation', href: newRow(base, 'Quotations', { lead_id: s.key, assessment_id: x._assessment }) },
      ]
    case 'Customers':
      if (!fresh) return []
      return [
        ...booked(base, x, { customer_name: x.full_name, lead_id: x.lead_id_if_from_a_lead, phone: x.phone, site_address: x.address_with_landmark }),
        { label: 'Make a quotation (package)', note: x._assessment ? `From site assessment ${x._assessment}` : undefined, href: newRow(base, 'Quotations', { customer: x.full_name, lead_id: x.lead_id_if_from_a_lead, assessment_id: x._assessment }) },
        { label: 'Custom quote builder', note: 'Choose the items yourself', href: `${base}/quote-builder/` },
      ]
    case 'Site_Assessments':
      if (!fresh && !reached(s, 'status', 'Done')) return []
      return [
        { label: 'Make a quotation from this assessment', href: newRow(base, 'Quotations', { customer: x.customer_name, lead_id: x.lead_id, assessment_id: s.key }) },
        { label: 'Custom quote builder', href: `${base}/quote-builder/` },
      ]
    case 'Quotations': {
      const sold = v(x.sale_id_when_accepted)
      if (reached(s, 'status', 'Accepted')) {
        // accepting a quote makes the sale and its invoice by itself
        if (sold) return [
          { label: `Open the sale ${sold}`, note: 'Made for you, with its invoice', href: open(base, 'Sales', sold) },
          { label: 'Print or send the invoice', note: 'Find it by the sale number', href: tab(base, 'Invoices') },
          ...afterSale(base, sold, x),
        ]
        return [{ label: 'Record the sale', note: 'It could not be made by itself (no customer on the quote). It is linked to the quote when you save it',
          href: newRow(base, 'Sales', { customer: x.customer, package: x.package, sale_type: x.sale_type, yearly_maintenance: x.yearly_maintenance, sale_date: today() },
            { s: 'Quotations', k: s.key, set: { sale_id_when_accepted: '$key' } }) }]
      }
      if (sold) return fresh ? [{ label: 'Print or send the quotation', href: print(base, 'quote', s.key) }] : []
      if (!fresh && !reached(s, 'status', 'Sent')) return []
      return [
        { label: 'Print or send the quotation', href: print(base, 'quote', s.key) },
        { label: 'Customer accepted: mark it Accepted', note: 'Open the quotation and set the status. The sale and invoice are made for you', href: open(base, 'Quotations', s.key) },
      ]
    }
    case 'Sales': {
      if (!fresh) return reached(s, 'status', 'Installed')
        ? [{ label: 'Ask the customer for feedback', href: newRow(base, 'Feedback', { date: today(), from_type: 'Customer', from_name: x.customer }) }]
        : []
      // a sale typed in by hand (not from an accepted quote) has no invoice yet
      return [{ label: 'Make the invoice', href: newRow(base, 'Invoices', { sale_id: s.key, invoice_date: today(), invoice_type: 'Sale invoice' }) }, ...afterSale(base, s.key, x)]
    }
    // ------------------------------------------------------------------ money
    case 'Invoices':
      if (!fresh) return []
      return [
        { label: 'Print or send the invoice', href: print(base, 'invoice', s.key) },
        { label: 'Record a payment on it', href: newRow(base, 'Payments', { invoice_no: s.key, sale_id: x.sale_id, date: today(), payment_type: v(x.invoice_type) === 'Maintenance fee' ? 'Maintenance fee' : '' }) },
      ]
    case 'Payments': {
      if (!fresh && !reached(s, 'payment_status', 'Confirmed')) return []
      const steps: Step[] = [
        { label: 'Print or send the receipt', href: print(base, 'receipt', s.key) },
        { label: 'Record another payment for this sale', href: newRow(base, 'Payments', { sale_id: x.sale_id, date: today() }) },
      ]
      if (v(x.sale_id))
        steps.push({ label: 'See the work order', note: 'It opens by itself, and Operations is told, once a cash sale is paid in full or a financed sale\'s deposit is in and the super admin has authorised it', href: tab(base, 'Work_Orders') })
      if (v(x.sale_id) && /deposit/i.test(v(x.payment_type)))
        steps.push({ label: 'Financed sale: authorise the installation (super admin)', note: 'Set Installation authorised to Yes on the sale', href: open(base, 'Sales', v(x.sale_id)) })
      return steps
    }
    case 'PDC_Register':
      if (reached(s, 'status', 'Bounced')) return [
        { label: 'Get a replacement cheque', href: newRow(base, 'PDC_Register', { sale_id: x.sale_id, instalment_no: x.instalment_no, bank: x.bank, notes: `Replaces bounced cheque ${v(x.cheque_no)}` }) },
        { label: 'Start debt recovery (Legal)', note: 'If the customer does not replace it', href: newRow(base, 'Legal_Matters', { opened_date: today(), title: `Bounced cheque on sale ${v(x.sale_id)}`, matter_type: 'Debt recovery', other_party: x.customer, business: 'Green Energy', amount_claimed: x.amount, matter_status: 'Open' }) },
      ]
      if (!fresh) return []
      return [{ label: 'Add the next cheque', href: newRow(base, 'PDC_Register', { sale_id: x.sale_id, bank: x.bank, instalment_no: Number(x.instalment_no || 0) + 1 }) }]
    // ------------------------------------------------------------------ buying and stock
    case 'Purchase_Orders':
      if (!fresh && !reached(s, 'order_state', 'Received', 'Confirmed')) return []
      if (!fresh) return [
        // Confirmed books everything still to come into stock by itself
        v(x.order_state) === 'Confirmed'
          ? { label: 'Check the stock it added', note: 'Add serial numbers there', href: tab(base, 'Inventory') }
          : { label: 'Book the stock in (serial numbers)', href: newRow(base, 'Inventory', { po_no: s.key, date_received: today(), status: 'In stock' }) },
        { label: 'Add freight, customs or other costs', href: newRow(base, 'Misc_Costs', { po_no: s.key, date: today() }) }]
      return [
        { label: 'Print or send the purchase order', href: print(base, 'po', s.key) },
        { label: 'Book the delivery', note: v(x.deliver_to) ? `To ${v(x.deliver_to).toLowerCase()}: the actual cost replaces the logistics estimate` : 'Choose "Deliver to" on the PO first (office or site)', href: newRow(base, 'Deliveries', { po_no: s.key }) },
        { label: 'Add freight, customs or other costs', href: newRow(base, 'Misc_Costs', { po_no: s.key, date: today() }) },
        { label: 'Goods arrived: book the stock in', href: newRow(base, 'Inventory', { po_no: s.key, date_received: today(), status: 'In stock' }) },
      ]
    case 'Deliveries': {
      const po = v(x.po_no)
      if (!po) return []
      if (v(x.date_arrived)) return [
        { label: 'Receive the goods on the purchase order', note: 'Check every item against the PO', href: open(base, 'Purchase_Orders', po) },
        ...(v(x.damage) === 'Yes' ? [{ label: 'Tell the supplier what was damaged or missing', href: `${base}/sheet/?s=Suppliers` }] : []),
      ]
      return [{ label: 'When it arrives: enter the date, actual cost and any damage here', href: tab(base, 'Deliveries') }]
    }
    // ------------------------------------------------------------------ installing
    case 'Work_Orders': {
      const wo = v(x.wo_no) || s.key
      const photos = `${base}/site-photos/?wo=${encodeURIComponent(wo)}`
      if (fresh) return [
        { label: 'Print the work order', href: print(base, 'wo', s.key) },
        ...safetyForJob(base, wo, v(x.site_address), v(x.technician)),
        { label: 'Before photos at the site', note: 'Needed before the job can be completed', href: photos },
        { label: 'Add a job cost (transport, extra materials)', href: newRow(base, 'Misc_Costs', { wo_no: wo, date: today() }) },
      ]
      if (reached(s, 'status', 'In progress', 'Equipment issued'))
        return [...safetyForJob(base, wo, v(x.site_address), v(x.technician)), { label: 'Before photos at the site', href: photos }]
      if (reached(s, 'status', 'Completed')) return [
        { label: 'After photos', note: 'Needed before QC', href: photos },
        { label: 'QA/QC checklist', href: `${base}/qaqc/?wo=${encodeURIComponent(wo)}` },
        { label: 'Close the permit to work (HSE)', note: 'Open it and set Work closed to Yes', href: tab(base, 'Permits_To_Work') },
      ]
      if (reached(s, 'status', 'QC passed', 'Closed')) return [
        { label: 'Check the warranty register', note: 'The installed items are added for you. Fill in any missing serial numbers', href: tab(base, 'Warranty_Register') },
        { label: 'Schedule the first maintenance visit', href: newRow(base, 'Maintenance', { sale_id: x.sale_id, maintenance_year_1_2_3: 1, technician: x.technician }) },
        { label: 'Ask the customer for feedback', href: newRow(base, 'Feedback', { date: today(), from_type: 'Customer', from_name: x.customer, about_work_order: wo, technician: x.technician }) },
        { label: 'Mark the sale installed', href: tab(base, 'Sales') },
      ]
      return []
    }
    // ------------------------------------------------------------------ after the installation
    case 'Warranty_Register':
      if (!fresh) return []
      return [
        { label: 'Register another item on this job', href: newRow(base, 'Warranty_Register', { wo_no: x.wo_no, sale_id: x.sale_id, customer: x.customer, site_address: x.site_address, installed_on: x.installed_on, cover: x.cover }) },
        { label: 'Report a fault on this item (claim)', href: newRow(base, 'Warranty_Claims', { serial_number: x.serial_number, date_reported: today(), status: 'Open' }) },
      ]
    case 'Warranty_Claims':
      if (fresh || reached(s, 'action', 'Repair', 'Replace'))
        return [{ label: 'Create a repair work order', note: 'For the technician who goes out', href: newRow(base, 'Work_Orders', { sale_id: x.sale_id, date_issued: today(), status: 'Planned', technician: x.technician, notes: `Warranty claim ${s.key}: ${v(x.fault_description).slice(0, 120)}` }) }]
      if (reached(s, 'status', 'Resolved'))
        return [{ label: 'Ask the customer for feedback', href: newRow(base, 'Feedback', { date: today(), from_type: 'Customer', from_name: x.customer, technician: x.technician }) }]
      if (reached(s, 'status', 'Rejected') || reached(s, 'action', 'Rejected'))
        return [{ label: 'Customer disputes it: open a legal matter', note: 'Only if they do not accept the decision', href: newRow(base, 'Legal_Matters', { opened_date: today(), title: `Warranty claim ${s.key} disputed`, matter_type: 'Customer dispute', other_party: x.customer, business: 'Green Energy', matter_status: 'Open' }) }]
      return []
    case 'Extended_Warranty':
      if (!fresh) return []
      return [
        { label: 'Invoice the extended warranty', href: newRow(base, 'Invoices', { sale_id: x.sale_id, invoice_date: today(), invoice_type: 'Other', notes: `Extended warranty ${s.key}` }) },
        { label: 'Record the payment', href: newRow(base, 'Payments', { sale_id: x.sale_id, date: today() }) },
      ]
    case 'Maintenance': {
      const year = Number(x.maintenance_year_1_2_3 || 1)
      const bill = [
        { label: 'Invoice the maintenance fee', href: newRow(base, 'Invoices', { sale_id: x.sale_id, invoice_date: today(), invoice_type: 'Maintenance fee' }) },
        { label: 'Record the maintenance payment', href: newRow(base, 'Payments', { sale_id: x.sale_id, date: today(), payment_type: 'Maintenance fee', instalment_no_maintenance_year: year }) },
      ]
      if (fresh) return bill
      if (reached(s, 'visit_status', 'Completed')) return [
        ...bill,
        { label: 'Ask the customer for feedback', href: newRow(base, 'Feedback', { date: today(), from_type: 'Customer', from_name: x.customer, technician: x.technician }) },
        { label: `Schedule year ${year + 1}`, href: newRow(base, 'Maintenance', { sale_id: x.sale_id, maintenance_year_1_2_3: year + 1, technician: x.technician }) },
      ]
      if (reached(s, 'visit_status', 'Missed')) return [{ label: 'Reschedule the visit', note: 'Open this entry and set a new date', href: tab(base, 'Maintenance') }]
      return []
    }
    // ------------------------------------------------------------------ HSE
    case 'Permits_To_Work':
      if (!fresh) return []
      return [
        { label: 'Toolbox talk for this work', href: newRow(base, 'Toolbox_Talks', { date: today(), business: x.business, work_order: x.work_order, location: x.location, led_by: x.issued_by, attendees: x.team, topic: /roof|height/i.test(v(x.work_type)) ? 'Working at height and ladders' : /electric/i.test(v(x.work_type)) ? 'Electrical isolation and lock-out' : /battery/i.test(v(x.work_type)) ? 'Battery handling and storage' : '' }) },
        { label: 'Site safety inspection', href: newRow(base, 'Safety_Inspections', { date: today(), business: x.business, work_order: x.work_order, location: x.location, inspection_type: 'Roof / site before installation' }) },
      ]
    case 'Safety_Inspections':
      if (reached(s, 'result', 'Fail: stop work')) return [
        { label: 'Record what happened (incident or near miss)', href: newRow(base, 'HSE_Incidents', { date: today(), location: x.location, work_order: x.work_order, business: x.business === 'Solar' ? 'Green Energy' : x.business, incident_type: 'Near miss', description: v(x.findings).slice(0, 300), incident_status: 'Open' }) },
        { label: 'Toolbox talk on the findings', href: newRow(base, 'Toolbox_Talks', { date: today(), business: x.business, work_order: x.work_order, location: x.location, topic: 'Other', notes: v(x.findings).slice(0, 300) }) },
      ]
      if (reached(s, 'result', 'Pass with actions'))
        return [{ label: 'Toolbox talk on the actions', href: newRow(base, 'Toolbox_Talks', { date: today(), business: x.business, work_order: x.work_order, location: x.location, topic: 'Other', notes: v(x.actions_required).slice(0, 300) }) }]
      return []
    case 'HSE_Incidents': {
      if (!fresh && !reached(s, 'incident_status', 'Action taken')) return []
      const steps: Step[] = [
        { label: 'Follow-up safety inspection', href: newRow(base, 'Safety_Inspections', { date: today(), business: x.business === 'Green Energy' ? 'Solar' : x.business, work_order: x.work_order, location: x.location, inspection_type: 'Other' }) },
        { label: 'Toolbox talk: what we learnt', href: newRow(base, 'Toolbox_Talks', { date: today(), business: x.business === 'Green Energy' ? 'Solar' : x.business, work_order: x.work_order, location: x.location, topic: 'Other', notes: `Lessons from ${s.key}: ${v(x.description).slice(0, 200)}` }) },
      ]
      if (fresh && v(x.injury) === 'Yes') steps.push({ label: 'Injury: open a legal matter', note: 'For a claim or the NSITF report', href: newRow(base, 'Legal_Matters', { opened_date: today(), title: `Injury in incident ${s.key}`, matter_type: 'Regulatory / tax', other_party: x.person_involved, business: x.business, matter_status: 'Open' }) })
      if (fresh && v(x.person_involved)) steps.push({ label: 'A rule was broken: open an HR case', note: 'Only if it was a safety breach', href: newRow(base, 'HR_Discipline', { employee: x.person_involved, date_reported: today(), case_type: 'Disciplinary', issue: 'Safety breach', details: v(x.description).slice(0, 300) }) })
      return steps
    }
    case 'PPE_Register':
      if (!reached(s, 'condition', 'Damaged: replace', 'Lost')) return []
      return [{ label: 'Issue a replacement', href: newRow(base, 'PPE_Register', { employee: x.employee, business: x.business, item: x.item, size: x.size, date_issued: today(), condition: 'Good' }) }]
    case 'Safety_Equipment':
      if (!reached(s, 'condition', 'Needs service', 'Out of service')) return []
      return [{ label: 'Record the service cost', href: newRow(base, 'Expenses', { date: today(), category: 'Repairs and maintenance', description: `Service ${v(x.equipment)} (${v(x.tag)})` }) }]
    // ------------------------------------------------------------------ Legal
    case 'Legal_Contracts':
      if (!fresh) return []
      return [{ label: 'Add its stamp duty and renewal to the compliance register', href: newRow(base, 'Compliance_Register', { obligation: `Stamp duty and renewal: ${v(x.title)}`, area: 'Tax', applies_to: x.business, applicable_now: 'Applies', frequency: 'Once', next_due: x.end_date, responsible: x.responsible }) }]
    case 'Legal_Matters': {
      if (fresh) return [{ label: 'Record the lawyer\'s fee (expense)', note: 'When it is paid', href: newRow(base, 'Expenses', { date: today(), category: 'Professional fees', description: `Legal: ${v(x.title)} (${s.key})`, payee_vendor: x.lawyer }) }]
      if (reached(s, 'matter_status', 'Settled', 'Won')) return [
        { label: 'Record the money received', href: newRow(base, 'Payments', { date: today(), notes: `From legal matter ${s.key}` }) },
        { label: 'Record the legal costs (expense)', href: newRow(base, 'Expenses', { date: today(), category: 'Professional fees', description: `Legal: ${v(x.title)} (${s.key})`, payee_vendor: x.lawyer }) },
      ]
      return []
    }
    case 'HR_Discipline':
      if (!reached(s, 'outcome', 'Termination', 'Dismissal')) return []
      return [{ label: 'Termination: open a legal matter', note: 'In case it is disputed', href: newRow(base, 'Legal_Matters', { opened_date: today(), title: `Exit of ${v(x.employee)} (${s.key})`, matter_type: 'Employment dispute', other_party: x.employee, business: 'Whole company', matter_status: 'Open' }) }]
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
