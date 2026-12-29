'use client'
import Link from 'next/link'
import { useEffect, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import toast from 'react-hot-toast'
import { Camera, ChevronRight, Download, MapPin, Phone, Play, Plus, Share2 } from 'lucide-react'
import { errorMessage, fmtDate, fmtMoney } from '@/lib/ops'
import { smsUrl, whatsappUrl, appInviteText } from '@/lib/share'
import ShareButtons from '@/components/share/ShareButtons'
import { AutoClient, AutoCustomer, AutoMarketer, AutoVendor } from './auto'
import { getOverview, saveWoParts, PAYING_ROLES, FORM_TITLES, STATUS_LABEL, STATUS_TONE, type FormType, type Overview, type Submission } from '@/lib/portal'
import { shareOrigin } from '@/lib/site'
import { referralLink } from '@/lib/referral'
import FieldBoxes from './FieldBoxes'
import PaidProofButton from './PaidProof'
import MarketingMaterials from './Materials'
import Greetings from '@/components/Greetings'
import { TAGLINE } from '@/components/Tagline'
import TabLauncher, { type App, type Group } from '@/components/ops/TabLauncher'

function subFor(o: Overview, type: FormType, ref?: string | null): Submission | undefined {
  return o.submissions.find((s) => s.type === type && (ref == null || s.refKey === ref))
}

function formHref(type: FormType, ref?: string | null, id?: number) {
  const q = new URLSearchParams({ t: type })
  if (ref) q.set('ref', ref)
  if (id) q.set('id', String(id))
  return `/portal/form/?${q.toString()}`
}

function Task({ type, refKey, title, sub, note }: { type: FormType; refKey?: string | null; title?: string; sub?: Submission; note?: string }) {
  return (
    <Link href={formHref(type, refKey, sub?.id)} className="flex items-center justify-between gap-2 px-3 py-3">
      <span className="min-w-0">
        <span className="block text-sm text-empire-navy">{title || FORM_TITLES[type]}{refKey ? ` · ${refKey}` : ''}</span>
        {note && <span className="block text-[11px] text-gray-500">{note}</span>}
      </span>
      <span className="flex items-center gap-1 shrink-0">
        <span className={`text-[11px] border rounded-full px-2 py-0.5 ${sub ? STATUS_TONE[sub.status] : 'bg-empire-gold/10 text-empire-gold-dark border-empire-gold/30'}`}>
          {sub ? STATUS_LABEL[sub.status].split(':')[0] : 'To do'}
        </span>
        <ChevronRight size={16} className="text-gray-400" />
      </span>
    </Link>
  )
}

/** Each section's anchor, so the launcher at the top can jump to it. */
const cardId = (title: string) => 'p-' + title.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '')

/** Their own referral link: anyone who enquires on the website after opening it is credited to them. */
function ReferralLink({ code, who }: { code?: string; who: 'marketer' | 'customer' }) {
  if (!code) return null
  const link = referralLink(code)
  const text = (who === 'customer' ? 'We went solar with Empire International. Have a look at their packages: ' : 'Solar power for your home or business, supplied and installed by Empire International: ')
    + link
  return (
    <Card title="Your referral link">
      <div className="px-3 py-3 space-y-2 text-sm">
        <p className="text-gray-600">Share this link. When someone opens it and sends an enquiry on the website, the lead is {who === 'customer' ? 'recorded as your referral' : 'credited to you'}.</p>
        <div className="flex items-center gap-2">
          <code className="flex-1 truncate rounded bg-gray-50 border px-2 py-1 text-xs">{link}</code>
          <button type="button" onClick={() => navigator.clipboard?.writeText(link).then(() => toast.success('Link copied'), () => toast.error('Could not copy'))}
            className="shrink-0 rounded border px-2 py-1 text-xs">Copy</button>
        </div>
        <a href={whatsappUrl(text)} target="_blank" rel="noopener noreferrer" className="inline-flex items-center gap-1 text-xs text-green-700"><Share2 size={14} /> Share on WhatsApp</a>
      </div>
    </Card>
  )
}

function Card({ title, children, right }: { title: string; children: React.ReactNode; right?: React.ReactNode }) {
  return (
    <section id={cardId(title)} data-portal-card={title} className="scroll-mt-20">
      <div className="flex items-center justify-between mb-2">
        <h2 className="text-sm font-semibold uppercase tracking-wide text-empire-navy">{title}</h2>
        {right}
      </div>
      <div className="bg-white rounded-lg border border-gray-100">{children}</div>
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

function docText(d: { title: string; url: string }) {
  return `Empire International Limited: ${d.title}\n${shareOrigin()}${d.url}\nCall or chat 09066059936`
}

function Docs({ docs }: { docs?: { title: string; url: string }[] }) {
  if (!docs?.length) return null

  return (
    <Card title="Documents">
      <ul className="divide-y divide-gray-100">
        {docs.map((d) => (
          <li key={d.url} className="flex items-center justify-between gap-2 px-3 py-2.5 text-sm">
            <span className="text-empire-navy">{d.title}</span>
            <span className="flex gap-1 shrink-0">
              <a href={d.url} target="_blank" rel="noreferrer" className="p-2 border border-gray-200 rounded" aria-label="Open"><Download size={15} /></a>
              <a href={whatsappUrl(docText(d))} target="_blank" rel="noreferrer" className="p-2 border border-gray-200 rounded" aria-label="Share on WhatsApp"><Share2 size={15} /></a>
              <a href={smsUrl(docText(d))} className="p-2 border border-gray-200 rounded text-[11px] leading-none flex items-center" aria-label="Send by SMS">SMS</a>
            </span>
          </li>
        ))}
      </ul>
    </Card>
  )
}

export default function PortalHome() {
  const { data: o, isLoading, isError } = useQuery({ queryKey: ['portal-me'], queryFn: getOverview })
  if (isLoading) return <p className="text-sm text-gray-500">Loading…</p>
  if (isError || !o) return <p className="text-sm text-red-600">Could not load your portal. Check your connection and try again.</p>

  return (
    <div className="space-y-5">
      <div className="flex items-center gap-3">
        <img src="/images/empire-logo.png" alt="Empire International Limited" className="w-20 h-auto shrink-0" />
        <div className="min-w-0">
          <h1 className="font-heading text-xl font-semibold text-empire-navy">Good day, {String(o.partyName).split(' ')[0]}</h1>
          <p className="text-xs text-gray-500">{o.business === 'AUTOMOBILE' ? 'Empire Automobile · car sales and fleet management' : TAGLINE}</p>
        </div>
      </div>
      <Greetings />
      <PortalLauncher o={o} />
      {o.role === 'CUSTOMER' && <Customer o={o} />}
      {o.role === 'TECHNICIAN' && <Technician o={o} />}
      {o.role === 'SUPPLIER' && <Supplier o={o} />}
      {o.role === 'MARKETER' && <Marketer o={o} />}
      {o.role === 'AUTO_CUSTOMER' && <AutoCustomer o={o} />}
      {o.role === 'AUTO_CLIENT' && <AutoClient o={o} />}
      {o.role === 'AUTO_VENDOR' && <AutoVendor o={o} />}
      {o.role === 'AUTO_MARKETER' && <AutoMarketer o={o} />}
      {o.role === 'GUARANTOR' && <Guarantor o={o} />}
      <GuideVideo role={o.role} />
      <Docs docs={o.documents} />
    </div>
  )
}

/* ---------------------------------------------------------------- short "how to use your portal" video, per role */

const GUIDE_VIDEOS: Record<string, string> = { CUSTOMER: 'customer', MARKETER: 'marketer', TECHNICIAN: 'technician' }

function GuideVideo({ role }: { role: string }) {
  const [open, setOpen] = useState(false)
  const name = GUIDE_VIDEOS[role]
  if (!name) return null
  return (
    <Card title="How to use your portal">
      <div className="p-3">
      {open ? (
        <video src={`/videos/portal-guide-${name}.mp4`} poster={`/videos/portal-guide-${name}.jpg`} controls autoPlay playsInline preload="metadata"
          className="w-full max-w-xs mx-auto rounded-lg bg-empire-navy" />
      ) : (
        <button type="button" onClick={() => setOpen(true)} className="w-full flex items-center gap-3 text-left">
          <span className="relative shrink-0">
            <img src={`/videos/portal-guide-${name}.jpg`} alt="" className="w-16 h-28 object-cover rounded-md" />
            <span className="absolute inset-0 flex items-center justify-center">
              <span className="w-8 h-8 rounded-full bg-white/90 flex items-center justify-center"><Play className="w-4 h-4 text-empire-navy" /></span>
            </span>
          </span>
          <span>
            <span className="block text-sm font-medium text-empire-navy">Watch the 1-minute guide</span>
            <span className="block text-xs text-gray-500">Voice and captions, step by step.</span>
          </span>
        </button>
      )}
      </div>
    </Card>
  )
}

/* ---------------------------------------------------------------- launcher: quick actions and the sections below */

/** The icon for a section, from words in its title. */
function sectionKey(title: string) {
  const t = title.toLowerCase()
  const rules: [RegExp, string][] = [
    [/simulator/, 'portal-simulator'], [/marketing material/, 'portal-marketing'], [/to do/, 'portal-todo'], [/service|problem|claim/, 'portal-service'], [/installation/, 'portal-install'], [/how to pay/, 'portal-pay'],
    [/invoice/, 'Invoices'], [/quote/, 'Quotations'], [/statement/, 'portal-statements'], [/payment|paid|fees/, 'Payments'],
    [/document/, 'portal-docs'], [/agreement/, 'portal-agreement'], [/assessment/, 'Site_Assessments'], [/work order/, 'Work_Orders'],
    [/purchase order/, 'Purchase_Orders'], [/commission/, 'portal-commission'], [/lead|referral/, 'Leads'], [/sales/, 'Sales'],
    [/invite/, 'portal-invite'], [/car/, 'portal-cars'], [/account|details/, 'portal-account'],
  ]
  return rules.find(([r]) => r.test(t))?.[1] || 'portal-docs'
}

/** The portal's top: quick actions and a tile for each section of this page, in the look each person picks. */
function PortalLauncher({ o }: { o: Overview }) {
  const [sections, setSections] = useState<string[]>([])
  useEffect(() => {
    const read = () => setSections(Array.from(document.querySelectorAll<HTMLElement>('[data-portal-card]')).map((e) => e.dataset.portalCard || '').filter(Boolean))
    read()
    const t = setTimeout(read, 600)
    return () => clearTimeout(t)
  }, [o])
  const unread = Number(o.unreadMessages || 0)
  const quick: App[] = []
  if (PAYING_ROLES.includes(o.role)) quick.push({ key: 'portal-proof', href: '/portal/payments/', title: 'Send proof of payment' })
  // quotes, invoices, receipts, purchase orders and work orders from Empire, to download and print
  if (['CUSTOMER', 'SUPPLIER', 'TECHNICIAN', 'AUTO_CUSTOMER', 'AUTO_CLIENT', 'AUTO_VENDOR'].includes(o.role))
    quick.push({ key: 'portal-empire-docs', href: '/portal/documents/', title: 'Your documents' })
  quick.push({ key: 'portal-messages', href: '/portal/messages/', title: 'Message Empire', badge: unread || undefined, note: unread ? `${unread} unread` : undefined })
  if (o.role === 'CUSTOMER') quick.push({ key: 'portal-quotes', href: '/portal/quotes/', title: 'Your quotations' })
  if (o.role === 'CUSTOMER') quick.push({ key: 'portal-problem', href: formHref('ISSUE_REPORT'), title: 'Report a problem' })
  if (o.role === 'MARKETER') quick.push({ key: 'portal-simulator', href: '/portal/solar-needs/', title: 'Solar energy audit' })
  quick.push({ key: 'portal-feedback', href: formHref('FEEDBACK'), title: 'Give feedback' })
  const groups: Group[] = [{ label: 'Quick actions', apps: quick }]
  const seen = new Set<string>()
  const here = sections.filter((s) => !seen.has(s) && seen.add(s)).map((s): App => ({ key: sectionKey(s), href: `#${cardId(s)}`, title: s }))
  if (here.length) groups.push({ label: 'On this page', apps: here })
  return <TabLauncher groups={groups} name={String(o.partyName || '').split(' ')[0]} compact />
}

const CLAIM_TONE: Record<string, string> = {
  Open: 'bg-amber-50 text-amber-700 border-amber-200',
  'With supplier': 'bg-blue-50 text-blue-700 border-blue-200',
  Resolved: 'bg-green-50 text-green-700 border-green-200',
  Rejected: 'bg-gray-50 text-gray-600 border-gray-200',
}

/* ---------------------------------------------------------------- customer */

/** Customers: refer family and friends. The payment is tiered (rates from Settings), paid as the new customer pays. */
function ReferFriend({ tiers }: { tiers?: { from: number; pct: number }[] }) {
  const t = tiers?.length ? tiers : [{ from: 0, pct: 0.01 }]
  const pc = (x: number) => `${+(x * 100).toFixed(2)}%`
  const mil = (x: number) => `₦${+(x / 1e6).toFixed(1)}m`
  const rate = t.length > 1
    ? t.map((x, i) => i === 0 ? `${pc(x.pct)} up to ${mil(t[1].from)}` : i === t.length - 1 ? `${pc(x.pct)} above ${mil(x.from)}` : `${pc(x.pct)} from ${mil(x.from)} to ${mil(t[i + 1].from)}`).join(', ')
    : pc(t[0].pct)
  const site = `${shareOrigin()}/`
  const text = `I use Empire International Limited for solar power. Have a look: ${site}\nCall or chat 09066059936`
  return (
    <Card title="Refer a friend">
      <div className="px-3 py-3 space-y-2">
        <p className="text-sm text-empire-navy font-medium">Tell family and friends about Empire, and earn.</p>
        <p className="text-xs text-gray-600">
          When someone you refer buys a package, you earn a tiered referral payment: the rate steps up as the sales you refer add up
          ({rate} of the package price, excl. VAT). You are paid as they pay Empire.
        </p>
        <p className="text-xs text-gray-600">To be paid, ask Empire to register you as a referrer: call or chat 09066059936.</p>
        <p className="text-xs font-medium text-empire-navy pt-1">Share our website</p>
        <ShareButtons text={text} url={site} compact />
      </div>
    </Card>
  )
}

/** A guarantor: the finance they are guaranteeing, and their own Schedule D to fill in and send back. */
function Guarantor({ o }: { o: Overview }) {
  const g = (o.guarantee || {}) as Record<string, any>
  const form = subFor(o, 'GUARANTOR_FORM')
  return (
    <div className="space-y-3">
      <div className="rounded-lg border border-gray-200 bg-white p-3 text-sm text-gray-800">
        {g.customer ? <>You are guarantor {g.guarantor_no} for <b>{g.customer}</b>{g.package ? `, for a ${g.package} solar system on finance` : ''}.</> : 'Empire is setting up your guarantor details.'}
        {g.financed ? <p className="mt-1 text-xs text-gray-600">Amount financed {fmtMoney(g.financed)} · {fmtMoney(g.instalment)} a month for {g.term} months</p> : null}
      </div>
      <div className="rounded-lg border border-gray-200 bg-white divide-y divide-gray-100">
        <div className="px-3 py-2 text-xs font-semibold text-empire-navy">To do</div>
        <Task type="GUARANTOR_FORM" sub={form} note="Your details, documents (ID and NIN slip; proof of address; bank statement; employment proof) and consent" />
      </div>
    </div>
  )
}

function Customer({ o }: { o: Overview }) {
  const sales: any[] = o.sales || []
  const wos: any[] = o.workOrders || []
  // the finance application only while Site Settings → Customer financing is on
  // a customer marked Finance on their record is sent it; one marked Cash with no financed sale is not
  const plan = String((o as any).profile?.cash_or_finance || '')
  const financed = o.financing === true && (sales.some((s) => s.sale_type === 'Financed') || plan === 'Finance' || (sales.length === 0 && plan !== 'Cash'))
  const fin = subFor(o, 'FINANCE_APPLICATION')
  const signable = wos.filter((w) => w.installedEquipment)
  const rateable = wos.filter((w) => w.actual_completion && !subFor(o, 'FEEDBACK', w.wo_no))
  const claims: any[] = o.claims || []
  const st = o.settings

  return (
    <>
      <Card title="To do">
        <div className="divide-y divide-gray-100">
          {financed && <Task type="FINANCE_APPLICATION" sub={fin} note="Your details, 2 guarantors and documents (ID, proof of address, 6 months' statements, HR letter)" />}
          {signable.map((w) => (
            <Task key={w.wo_no} type="SCHEDULE_C_CUSTOMER" refKey={w.wo_no} sub={subFor(o, 'SCHEDULE_C_CUSTOMER', w.wo_no)}
              title="Sign Schedule C" note="Confirm your system was delivered and installed" />
          ))}
          {rateable.map((w) => (
            <Task key={`fb-${w.wo_no}`} type="FEEDBACK" refKey={w.wo_no} title="Rate your installation" note="2 minutes: how did we do?" />
          ))}
          {!financed && signable.length === 0 && rateable.length === 0 && <p className="px-3 py-3 text-sm text-gray-500">Nothing to do right now.</p>}
        </div>
      </Card>

      {sales.length > 0 && <ReferralLink code={(o.profile || {}).customer_id} who="customer" />}

      {claims.length > 0 && (
        <Card title="My service requests">
          <ul className="divide-y divide-gray-100">
            {claims.map((c) => (
              <li key={c.claim_id} className="px-3 py-2.5 text-sm">
                <div className="flex items-center justify-between gap-2">
                  <span className="text-empire-navy">{c.claim_id}{c.item ? ` · ${c.item}` : ''}</span>
                  <span className={`text-[11px] border rounded-full px-2 py-0.5 shrink-0 ${CLAIM_TONE[c.status] || CLAIM_TONE.Open}`}>{c.status || 'Open'}</span>
                </div>
                <div className="text-[11px] text-gray-600 line-clamp-2">{String(c.fault_description || '').split(' | ')[0]}</div>
                <div className="text-[11px] text-gray-400">
                  Reported {fmtDate(c.date_reported)}
                  {c.technician ? ` · technician ${c.technician}` : ''}
                  {c.action ? ` · ${c.action}` : ''}
                  {c.date_resolved ? ` · resolved ${fmtDate(c.date_resolved)}` : ''}
                </div>
              </li>
            ))}
          </ul>
        </Card>
      )}

      {sales.map((s) => (
        <Card key={s.sale_id} title={`${s.package} · ${s.sale_id}`}>
          <div className="divide-y divide-gray-100">
            <Row label="Purchase" value={s.sale_type} />
            <Row label="Total to pay (incl. VAT)" value={fmtMoney(s.total_payable_by_customer_incl_vat)} />
            {(s.sale_type === 'Financed' || Number(s.solarcare_with_deposit_incl_vat || 0) > 0) && Number(s.upfront_due_incl_vat || 0) > 0 && (
              <Row label={s.sale_type === 'Financed'
                ? (Number(s.solarcare_with_deposit_incl_vat || 0) > 0 ? 'Before installation (deposit, VAT and SolarCare)' : 'Before installation (deposit and VAT)')
                : 'Before installation (price, VAT and SolarCare)'}
                value={fmtMoney(s.upfront_due_incl_vat)} />
            )}
            {s.sale_type === 'Financed' && <Row label="Monthly instalment" value={`${fmtMoney(s.monthly_instalment)} × ${s.term_used_months}`} />}
            <Row label="Paid so far" value={fmtMoney(s.paid_to_date)} />
            <Row label="Balance" value={<b>{fmtMoney(s.balance_outstanding)}</b>} />
          </div>
        </Card>
      ))}

      {wos.length > 0 && (
        <Card title="Installation">
          <ul className="divide-y divide-gray-100">
            {wos.map((w) => (
              <li key={w.wo_no} className="px-3 py-2.5 text-sm">
                <div className="flex justify-between"><span className="text-empire-navy">{w.wo_no}</span><span className="text-gray-600">{w.status}</span></div>
                <div className="text-[11px] text-gray-500">
                  {w.actual_completion ? `Installed ${fmtDate(w.actual_completion)}` : w.scheduled_start ? `Planned for ${fmtDate(w.scheduled_start)}` : 'Date to be confirmed'}
                </div>
              </li>
            ))}
          </ul>
        </Card>
      )}

      {(o.payments || []).length > 0 && (
        <Card title="Payments received">
          <ul className="divide-y divide-gray-100">
            {(o.payments as any[]).slice().reverse().map((p) => (
              <li key={p.payment_id} className="flex justify-between px-3 py-2 text-sm">
                <span>{fmtDate(p.date)} <span className="text-[11px] text-gray-500">· {p.payment_type}</span>
                  {/^(Rejected|Reversed)$/i.test(p.payment_status || '')
                    ? <span className="ml-1 text-[11px] text-red-700">· not accepted, not counted (see Proof of payment)</span>
                    : p.payment_status && p.payment_status !== 'Confirmed' && <span className="ml-1 text-[11px] text-amber-700">· being confirmed</span>}</span>
                <span className={/^(Rejected|Reversed)$/i.test(p.payment_status || '') ? 'text-gray-400 line-through' : 'text-empire-navy'}>{fmtMoney(p.amount)}</span>
              </li>
            ))}
          </ul>
        </Card>
      )}

      {(o.invoices || []).length > 0 && (
        <Card title="Invoices">
          <ul className="divide-y divide-gray-100">
            {(o.invoices as any[]).map((i) => (
              <li key={i.invoice_no} className="flex justify-between px-3 py-2 text-sm">
                <span>{i.invoice_no} <span className="text-[11px] text-gray-500">· {i.status}</span></span>
                <span className="text-empire-navy">{fmtMoney(i.balance)} due</span>
              </li>
            ))}
          </ul>
        </Card>
      )}

      <Card title="How to pay">
        <div className="px-3 py-3 text-sm text-gray-700 space-y-1">
          <div>{st.bankName} · Account no. <b>{st.accountNumber}</b></div>
          <div>Account name: {st.accountName}</div>
          <div className="text-[11px] text-gray-500">Quote your sale or agreement number. Payments to any other account are not payments to Empire.</div>
        </div>
      </Card>

      <ReferFriend tiers={o.referralTiers} />
    </>
  )
}

/* ---------------------------------------------------------------- technician */

const PARTS_LOCKED = ['completed', 'qc passed', 'closed', 'cancelled']

/** The parts list of a work order: the technician can change quantities and add notes; what is short goes to Operations to order. */
function WoParts({ w }: { w: any }) {
  const qc = useQueryClient()
  const lines: any[] = w.lines || []
  const locked = PARTS_LOCKED.includes(String(w.status || '').toLowerCase())
  const [edit, setEdit] = useState(false)
  const [busy, setBusy] = useState(false)
  const [vals, setVals] = useState<Record<string, { qty: string; note: string }>>({})
  const val = (l: any) => vals[l._key] || { qty: String(l.qty_required ?? ''), note: String(l.notes ?? '') }
  const set = (l: any, k: 'qty' | 'note', v: string) => setVals((m) => ({ ...m, [l._key]: { ...val(l), [k]: v } }))

  async function save() {
    const changes = lines.filter((l) => vals[l._key]).map((l) => ({ key: l._key, qty: Number(val(l).qty), note: val(l).note.trim() }))
    if (!changes.length) { setEdit(false); return }
    if (changes.some((c) => !Number.isFinite(c.qty) || c.qty < 0)) { toast.error('Quantities must be 0 or more'); return }
    setBusy(true)
    try {
      const out = await saveWoParts(w.wo_no, changes)
      const short = Object.entries(out.toOrder || {})
      toast.success(short.length ? `Saved. ${short.length} item${short.length > 1 ? 's are' : ' is'} not in stock: Operations will order ${short.length > 1 ? 'them' : 'it'}` : 'Parts list saved: everything is in stock')
      setVals({}); setEdit(false)
      qc.invalidateQueries({ queryKey: ['portal-me'] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not save the parts list'))
    } finally {
      setBusy(false)
    }
  }

  return (
    <details className="text-xs" open={edit || undefined}>
      <summary className="cursor-pointer text-empire-navy">Equipment list ({lines.length})</summary>
      {!edit ? (
        <>
          <ul className="mt-1 space-y-0.5">
            {lines.map((l, i) => (
              <li key={l._key || i}>
                <div className="flex justify-between gap-2"><span>{l.description || l.item_code}</span><span>× {l.qty_required}</span></div>
                {l.notes && <div className="text-[11px] text-gray-500">{l.notes}</div>}
              </li>
            ))}
          </ul>
          {!locked && (
            <button onClick={() => setEdit(true)} className="mt-2 border border-gray-200 rounded px-2 py-1 text-empire-navy">Change quantities or add notes</button>
          )}
        </>
      ) : (
        <div className="mt-1 space-y-2">
          <p className="text-[11px] text-gray-500">Change what the job really needs. Anything not in stock goes to Operations to order.</p>
          {lines.map((l, i) => (
            <div key={l._key || i} className="border border-gray-100 rounded p-2 space-y-1">
              <div className="flex items-center justify-between gap-2">
                <span className="min-w-0">{l.description || l.item_code}{Number(l.qty_issued) > 0 && <span className="text-gray-500"> ({l.qty_issued} issued)</span>}</span>
                <input type="number" min={Number(l.qty_issued) || 0} step="any" inputMode="decimal" value={val(l).qty}
                  onChange={(e) => set(l, 'qty', e.target.value)} aria-label={`Quantity of ${l.item_code}`}
                  className="w-20 border border-gray-200 rounded px-2 py-1 text-right" />
              </div>
              <input value={val(l).note} onChange={(e) => set(l, 'note', e.target.value)} placeholder="Note (optional)"
                aria-label={`Note for ${l.item_code}`} className="w-full border border-gray-200 rounded px-2 py-1" />
            </div>
          ))}
          <div className="flex gap-2">
            <button onClick={save} disabled={busy} className="btn-navy px-3 py-1.5 text-xs">{busy ? 'Saving…' : 'Save parts list'}</button>
            <button onClick={() => { setVals({}); setEdit(false) }} disabled={busy} className="border border-gray-200 rounded px-3 py-1.5">Cancel</button>
          </div>
        </div>
      )}
    </details>
  )
}

function Technician({ o }: { o: Overview }) {
  const mou = subFor(o, 'MOU_ACCEPTANCE')
  const wos: any[] = o.workOrders || []
  const p = o.profile || {}
  return (
    <>
      <Card title="Agreement">
        <Task type="MOU_ACCEPTANCE" sub={mou} note="Read and accept the MOU before your first job" />
      </Card>

      {(o.assessments || []).length > 0 && (
        <Card title="Site assessments">
          <ul className="divide-y divide-gray-100">
            {(o.assessments as any[]).map((a) => (
              <li key={a.assessment_id} className="px-3 py-3 space-y-1.5">
                <div className="flex items-start justify-between gap-2">
                  <div className="min-w-0">
                    <div className="text-sm font-medium text-empire-navy">{a.assessment_id} · {a.customer_name}</div>
                    <div className="text-[11px] text-gray-500">{a.booked_for ? fmtDate(a.booked_for) : 'Date to be agreed'}{a.booked_time ? ` at ${a.booked_time}` : ''}</div>
                  </div>
                  <span className="text-[11px] border rounded-full px-2 py-0.5 bg-gray-50 border-gray-200 text-gray-600 shrink-0">{a.status}</span>
                </div>
                {a.site_address && <div className="text-xs text-gray-600">{a.site_address}</div>}
                {(a.site_contact_name || a.site_contact_phone) && <div className="text-xs text-gray-600">On site: {[a.site_contact_name, a.site_contact_phone].filter(Boolean).join(', ')}</div>}
                <div className="flex flex-wrap gap-2 text-xs">
                  {a.phone && <a href={`tel:${a.phone}`} className="flex items-center gap-1 border border-gray-200 rounded px-2 py-1"><Phone size={12} /> Call customer</a>}
                  {a.site_contact_phone && <a href={`tel:${a.site_contact_phone}`} className="flex items-center gap-1 border border-gray-200 rounded px-2 py-1"><Phone size={12} /> Call {a.site_contact_name || 'site contact'}</a>}
                  {a.site_address && (
                    <a href={`https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(a.site_address + ', Abuja')}`} target="_blank" rel="noreferrer"
                      className="flex items-center gap-1 border border-gray-200 rounded px-2 py-1"><MapPin size={12} /> Map</a>
                  )}
                </div>
                <div className="border border-gray-100 rounded">
                  <Task type="SITE_ASSESSMENT" refKey={a.assessment_id} title="Fill in the assessment" sub={subFor(o, 'SITE_ASSESSMENT', a.assessment_id)} />
                </div>
              </li>
            ))}
          </ul>
        </Card>
      )}

      {(o.claims || []).length > 0 && (
        <Card title="Service requests">
          <ul className="divide-y divide-gray-100">
            {(o.claims as any[]).map((c) => (
              <li key={c.claim_id} className="px-3 py-3 space-y-1.5">
                <div className="flex items-start justify-between gap-2">
                  <div className="min-w-0">
                    <div className="text-sm font-medium text-empire-navy">{c.claim_id}{c.customer ? ` · ${c.customer}` : ''}</div>
                    <div className="text-[11px] text-gray-500">
                      Reported {fmtDate(c.date_reported)}{c.item ? ` · ${c.item}` : ''}{c.serial_number ? ` · serial ${c.serial_number}` : ''}
                    </div>
                  </div>
                  <span className={`text-[11px] border rounded-full px-2 py-0.5 shrink-0 ${CLAIM_TONE[c.status] || CLAIM_TONE.Open}`}>{c.status || 'Open'}</span>
                </div>
                {c.fault_description && <div className="text-xs text-gray-700 whitespace-pre-line">{String(c.fault_description).split(' | ').join('\n')}</div>}
                {c.site_address && <div className="text-xs text-gray-600">{c.site_address}</div>}
                {(c.action || c.date_resolved) && (
                  <div className="text-[11px] text-gray-500">{[c.action, c.date_resolved ? `resolved ${fmtDate(c.date_resolved)}` : ''].filter(Boolean).join(' · ')}</div>
                )}
                <div className="flex flex-wrap gap-2 text-xs">
                  {c.customer_phone && <a href={`tel:${c.customer_phone}`} className="flex items-center gap-1 border border-gray-200 rounded px-2 py-1"><Phone size={12} /> Call customer</a>}
                  {c.site_address && (
                    <a href={`https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(c.site_address + ', Abuja')}`} target="_blank" rel="noreferrer"
                      className="flex items-center gap-1 border border-gray-200 rounded px-2 py-1"><MapPin size={12} /> Map</a>
                  )}
                </div>
              </li>
            ))}
          </ul>
        </Card>
      )}

      <FieldBoxes boxes={o.boxes} />

      <Card title="My work orders">
        {wos.length === 0 && <p className="px-3 py-3 text-sm text-gray-500">No work orders yet.</p>}
        <ul className="divide-y divide-gray-100">
          {wos.map((w) => (
            <li key={w.wo_no} className="px-3 py-3 space-y-2">
              <div className="flex items-start justify-between gap-2">
                <div className="min-w-0">
                  <div className="text-sm font-medium text-empire-navy">{w.wo_no} · {w.package}</div>
                  <div className="text-xs text-gray-600">{w.customer}</div>
                </div>
                <span className="text-[11px] border rounded-full px-2 py-0.5 bg-gray-50 border-gray-200 text-gray-600 shrink-0">{w.status}</span>
              </div>
              <div className="text-[11px] text-gray-500">
                Start {fmtDate(w.scheduled_start)} · Target {fmtDate(w.target_completion)}
              </div>
              <div className="flex flex-wrap gap-2 text-xs">
                {w.customer_phone && <a href={`tel:${w.customer_phone}`} className="flex items-center gap-1 border border-gray-200 rounded px-2 py-1"><Phone size={12} /> Call customer</a>}
                {w.site_address && (
                  <a href={`https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(w.site_address + ', Abuja')}`} target="_blank" rel="noreferrer"
                    className="flex items-center gap-1 border border-gray-200 rounded px-2 py-1"><MapPin size={12} /> Map</a>
                )}
              </div>
              {w.site_address && <div className="text-xs text-gray-600">{w.site_address}</div>}
              {(w.lines || []).length > 0 && <WoParts w={w} />}
              {w.status !== 'Cancelled' && (
                <Link href={`/portal/site-photos/?wo=${encodeURIComponent(w.wo_no)}`}
                  className="flex items-center justify-between rounded-lg bg-empire-navy px-3 py-2.5 text-sm text-white">
                  <span className="flex items-center gap-2"><Camera size={16} className="text-empire-gold" /> Before and after photos</span>
                  <ChevronRight size={16} className="text-gray-300" />
                </Link>
              )}
              <div className="border border-gray-100 rounded divide-y divide-gray-100">
                <Task type="SCHEDULE_C_INSTALLER" refKey={w.wo_no} title="Installed equipment record" sub={subFor(o, 'SCHEDULE_C_INSTALLER', w.wo_no)} />
                <Task type="QAQC" refKey={w.wo_no} title="QA/QC checklist" sub={subFor(o, 'QAQC', w.wo_no)} />
              </div>
            </li>
          ))}
        </ul>
      </Card>

      <Card title="My fees">
        <div className="divide-y divide-gray-100">
          <Row label="Jobs completed" value={`${p.jobs_completed ?? 0} of ${p.jobs_assigned ?? 0}`} />
          <Row label="Customer rating" value={Number(p.ratings_received) > 0 ? `${p.average_rating} ★ from ${p.ratings_received} customer${Number(p.ratings_received) > 1 ? 's' : ''}` : 'No ratings yet'} />
          <Row label="Fees earned" value={fmtMoney(p.fees_earned)} />
          <Row label="Still owed to you" value={<b>{fmtMoney(p.fees_still_owed)}</b>} />
          {Number(p.bonuses_awarded) > 0 && <Row label="Performance bonuses" value={fmtMoney(p.bonuses_awarded)} />}
          {Number(p.bonuses_still_owed) > 0 && <Row label="Bonuses still to be paid to you" value={<b>{fmtMoney(p.bonuses_still_owed)}</b>} />}
        </div>
      </Card>

      {(o.bonuses || []).length > 0 && (
        <Card title="Performance bonuses">
          <ul className="divide-y divide-gray-100">
            {(o.bonuses as any[]).map((b) => (
              <li key={b.bonus_no} className="py-2 text-sm">
                <div className="flex justify-between gap-2">
                  <span className="font-medium text-empire-navy">{b.reason}{b.wo_no_optional ? ` (${b.wo_no_optional})` : ''}</span>
                  <span className="font-semibold">{fmtMoney(b.amount_awarded)}</span>
                </div>
                {b.details && <p className="text-xs text-gray-600">{b.details}</p>}
                <p className="text-xs text-gray-500">
                  Awarded {fmtDate(b.date_awarded)} · {b.status === 'Paid' ? `Paid ${fmtDate(b.date_paid)}` : Number(b.amount_paid) > 0 ? `${fmtMoney(b.amount_paid)} paid, ${fmtMoney(b.still_owed)} to come` : `To be paid by ${fmtDate(b.date_due)}`}
                </p>
              </li>
            ))}
          </ul>
        </Card>
      )}
    </>
  )
}

/* ---------------------------------------------------------------- supplier */

function Supplier({ o }: { o: Overview }) {
  const pos: any[] = o.purchaseOrders || []
  const p = o.profile || {}
  return (
    <>
      <Card title="Purchase orders">
        {pos.length === 0 && <p className="px-3 py-3 text-sm text-gray-500">No purchase orders yet.</p>}
        <ul className="divide-y divide-gray-100">
          {pos.map((po) => (
            <li key={po.po_no} className="px-3 py-3 space-y-2">
              <div className="flex items-start justify-between gap-2">
                <div>
                  <div className="text-sm font-medium text-empire-navy">{po.po_no}</div>
                  <div className="text-[11px] text-gray-500">Ordered {fmtDate(po.po_date)} · Delivery {fmtDate(po.expected_delivery)}</div>
                </div>
                <span className="text-[11px] border rounded-full px-2 py-0.5 bg-gray-50 border-gray-200 text-gray-600">{po.order_state === 'Cancelled' ? 'Cancelled' : po.receipt_status}</span>
              </div>
              <ul className="text-xs space-y-0.5">
                {(po.lines || []).map((l: any, i: number) => (
                  <li key={i} className="flex justify-between gap-2">
                    <span className="min-w-0">{l.description || l.item_code} × {l.qty_ordered}</span>
                    <span className="shrink-0">{fmtMoney(l.line_total_incl_vat)}</span>
                  </li>
                ))}
              </ul>
              <div className="grid grid-cols-2 gap-x-3 text-xs">
                <span className="text-gray-500">Total incl. VAT</span><span className="text-right font-medium">{fmtMoney(po.total_incl_vat)}</span>
                <span className="text-gray-500">Deposit due on release</span><span className="text-right">{fmtMoney(po.deposit_due)}</span>
                <span className="text-gray-500">Paid</span><span className="text-right">{fmtMoney((po.deposit_paid || 0) + (po.balance_paid || 0))}</span>
                <span className="text-gray-500">Outstanding</span><span className="text-right">{fmtMoney(po.amount_outstanding)}</span>
                <span className="text-gray-500">Balance due by</span><span className="text-right">{fmtDate(po.balance_due_date)}</span>
              </div>
              {po.order_state !== 'Cancelled' && (
                <div className="border border-gray-100 rounded">
                  <Task type="PO_CONFIRMATION" refKey={po.po_no} title="Confirm this order" sub={subFor(o, 'PO_CONFIRMATION', po.po_no)} />
                </div>
              )}
            </li>
          ))}
        </ul>
      </Card>
      <Card title="Account">
        <div className="divide-y divide-gray-100">
          <Row label="Total ordered" value={fmtMoney(p.total_purchases_incl_vat)} />
          <Row label="Owed to you" value={<b>{fmtMoney(p.owed_to_supplier)}</b>} />
        </div>
      </Card>
    </>
  )
}

/* ---------------------------------------------------------------- marketer */

function Marketer({ o }: { o: Overview }) {
  const p = o.profile || {}
  const profileSub = subFor(o, 'MARKETER_PROFILE')
  const leadSubs = o.submissions.filter((s) => s.type === 'LEAD')
  const recruitSubs = o.submissions.filter((s) => s.type === 'MARKETER_REFERRAL' && s.status !== 'APPROVED')
  const recruits: any[] = o.recruits || []
  const overridePct = Number(o.overridePct ?? 0.0025)
  const leads: any[] = o.leads || []
  const sales: any[] = o.referredSales || []
  const paid: any[] = o.referralPayments || []
  // still to be paid (commission, override or a bonus) and already paid, newest first
  const owedRows = paid.filter((r) => Number(r.amount_due || 0) - Number(r.amount_paid || 0) >= 1).reverse()
  const paidRows = paid.filter((r) => Number(r.amount_paid || 0) > 0).reverse()
  const tiers: { from: number; pct: number }[] = o.referralTiers || [{ from: 0, pct: Number(o.referralPct ?? 0.01) }]
  const pc = (x: number) => `${+(x * 100).toFixed(2)}%`
  const mil = (x: number) => `₦${+(x / 1e6).toFixed(1)}m`
  const rate = tiers.map((t, i) => i === 0 ? `${pc(t.pct)} up to ${mil(tiers[1]?.from ?? 0)}`
    : i === tiers.length - 1 ? `${pc(t.pct)} above ${mil(t.from)}` : `${pc(t.pct)} from ${mil(t.from)} to ${mil(tiers[i + 1].from)}`).join(', ')

  return (
    <>
      <Link href={formHref('LEAD')} className="flex items-center justify-center gap-2 btn-gold py-3">
        <Plus size={18} /> Submit a new lead
      </Link>

      <MarketingMaterials business="SOLAR" />

      <ReferralLink code={p.marketer_id} who="marketer" />

      <Card title="Solar energy audit">
        <Link href="/portal/solar-needs/" className="flex items-center justify-between px-3 py-3 text-sm">
          <span className="text-gray-700">List a prospect&apos;s appliances to find the package or custom system they need, then share it with them.</span>
          <span className="shrink-0 pl-2 text-empire-gold-dark">Open ›</span>
        </Link>
      </Card>

      <Card title="Commission">
        <div className="divide-y divide-gray-100">
          <p className="px-3 py-2.5 text-xs text-gray-600">
            Rates step up as your referred sales add up (excl. VAT): {tiers.length > 1 ? rate : pc(tiers[0].pct)}.
            You earn your commission as the customer pays Empire: deposit, VAT and each monthly payment, until they finish paying.
          </p>
          <Row label="Sales from your referrals" value={p.sales_referred ?? 0} />
          {o.referredTotal != null && <Row label="Total of those sales" value={fmtMoney(o.referredTotal)} />}
          <Row label="Earned so far" value={fmtMoney(p.commission_earned)} />
          {p.commission_when_all_paid != null && <Row label="When customers finish paying" value={fmtMoney(p.commission_when_all_paid)} />}
          {(recruits.length > 0 || Number(p.override_earned) > 0) && <Row label="Override earned on marketers you brought in" value={fmtMoney(p.override_earned ?? 0)} />}
          {Number(p.bonuses_awarded) > 0 && <Row label="Bonuses from Empire" value={fmtMoney(p.bonuses_awarded)} />}
          <Row label="Paid to you" value={fmtMoney(p.paid_per_register)} />
          <Row label="Owed to you" value={<b>{fmtMoney(p.balance_owed)}</b>} />
        </div>
      </Card>

      <Card title="Marketers you brought in">
        <div className="divide-y divide-gray-100">
          <p className="px-3 py-2.5 text-xs text-gray-600">
            Bring in other marketers. Once Empire approves them, you earn {pc(overridePct)} of the price (excl. VAT) of every sale they refer,
            as the customer pays. It is paid on top of their own commission.
          </p>
          {recruits.map((r, i) => (
            <div key={i} className="flex justify-between px-3 py-2.5 text-sm">
              <span className="min-w-0">
                <span className="block text-empire-navy">{r.name}</span>
                <span className="block text-[11px] text-gray-500">{r.sales} sale{r.sales === 1 ? '' : 's'} · {r.status || 'Active'}</span>
              </span>
              <span className="text-empire-navy shrink-0 text-right">{fmtMoney(r.override_earned ?? 0)}
                <span className="block text-[10px] text-gray-500">of {fmtMoney(r.override_when_all_paid ?? 0)} when paid</span></span>
            </div>
          ))}
          {recruitSubs.map((s) => (
            <Link key={s.id} href={formHref('MARKETER_REFERRAL', null, s.id)} className="flex justify-between items-center px-3 py-2.5 text-sm">
              <span>{s.data?.name || 'Marketer'}</span>
              <span className={`text-[11px] border rounded-full px-2 py-0.5 ${STATUS_TONE[s.status]}`}>{STATUS_LABEL[s.status].split(':')[0]}</span>
            </Link>
          ))}
          <Link href={formHref('MARKETER_REFERRAL')} className="flex items-center gap-2 px-3 py-3 text-sm text-empire-gold-dark">
            <Plus size={16} /> Refer a marketer
          </Link>
        </div>
      </Card>

      <Card title="My details">
        <Task type="MARKETER_PROFILE" sub={profileSub}
          note={p.account_no ? `${p.bank_name || ''} · ${String(p.account_no).replace(/\d(?=\d{4})/g, '•')}` : 'Add your bank account so Empire can pay you'} />
      </Card>

      {leadSubs.some((s) => s.status !== 'APPROVED') && (
        <Card title="Leads sent to Empire">
          <ul className="divide-y divide-gray-100">
            {leadSubs.filter((s) => s.status !== 'APPROVED').map((s) => (
              <li key={s.id}>
                <Link href={formHref('LEAD', null, s.id)} className="flex justify-between items-center px-3 py-2.5 text-sm">
                  <span>{s.data?.lead_name || 'Lead'}</span>
                  <span className={`text-[11px] border rounded-full px-2 py-0.5 ${STATUS_TONE[s.status]}`}>{STATUS_LABEL[s.status].split(':')[0]}</span>
                </Link>
              </li>
            ))}
          </ul>
        </Card>
      )}

      <Card title="My leads">
        {leads.length === 0 && <p className="px-3 py-3 text-sm text-gray-500">Approved leads appear here.</p>}
        <ul className="divide-y divide-gray-100">
          {leads.slice().reverse().map((l) => (
            <li key={l.lead_id} className="flex justify-between px-3 py-2.5 text-sm">
              <span className="min-w-0">
                <span className="block text-empire-navy truncate">{l.lead_name}</span>
                <span className="block text-[11px] text-gray-500">{l.lead_id} · {fmtDate(l.date_received)} · {l.package_interest || 'Package not chosen'}</span>
              </span>
              <span className="text-xs text-gray-600 shrink-0">{l.status}</span>
            </li>
          ))}
        </ul>
      </Card>

      {sales.length > 0 && (
        <Card title="Sales from your referrals">
          <ul className="divide-y divide-gray-100">
            {sales.map((s) => (
              <li key={s.sale_id} className="flex justify-between px-3 py-2.5 text-sm">
                <span className="min-w-0">
                  <span className="block">{s.customer} · {s.package}</span>
                  <span className="block text-[11px] text-gray-500">{fmtDate(s.sale_date)} · {s.referral_paid === 'Yes' ? 'Commission paid' : `Earned so far ${fmtMoney(s.referral_earned_so_far ?? 0)}`}</span>
                </span>
                <span className="text-empire-navy shrink-0 text-right">{fmtMoney(s.referral_commission)}<span className="block text-[10px] text-gray-500">when fully paid</span></span>
              </li>
            ))}
          </ul>
        </Card>
      )}

      {owedRows.length > 0 && (
        <Card title="Owed to you">
          <ul className="divide-y divide-gray-100">
            {owedRows.map((r, i) => (
              <li key={i} className="flex items-center justify-between gap-2 px-3 py-2.5 text-sm">
                <span className="min-w-0">
                  <span className="block text-empire-navy">{r.payment_for === 'Bonus' ? 'Bonus' : r.payment_for === 'Override' ? 'Override' : 'Commission'}{r.reason ? `: ${r.reason}` : ''}</span>
                  <span className="block text-[11px] text-gray-500">{r.date_due ? `Due ${fmtDate(r.date_due)}` : ''}{r.payment_no ? ` · ${r.payment_no}` : ''}{r.sale_id_optional ? ` · ${r.sale_id_optional}` : ''} · {r.payout_status || 'Due'}</span>
                </span>
                <span className="text-empire-navy font-medium shrink-0">{fmtMoney(Math.max(0, Number(r.amount_due || 0) - Number(r.amount_paid || 0)))}</span>
              </li>
            ))}
          </ul>
          <p className="px-3 pb-3 text-[11px] text-gray-500">Empire pays this to the bank account in your details. You will be told when it is paid, with the transfer receipt.</p>
        </Card>
      )}

      {paidRows.length > 0 && (
        <Card title="Payments to you (tap Proof to see the transfer receipt)">
          <ul className="divide-y divide-gray-100">
            {paidRows.map((r, i) => (
              <li key={i} className="flex items-center justify-between gap-2 px-3 py-2.5 text-sm">
                <span className="min-w-0">{fmtDate(r.date_paid)} <span className="text-[11px] text-gray-500">{r.payment_no ? `· ${r.payment_no}` : ''}{r.sale_id_optional ? ` · ${r.sale_id_optional}` : ''}{r.payment_for === 'Override' ? ' · override' : r.payment_for === 'Bonus' ? ' · bonus' : ''}{r.reference ? ` · ref ${r.reference}` : ''}</span></span>
                <span className="flex items-center gap-2 shrink-0">
                  <span className="text-empire-navy">{fmtMoney(r.amount_paid)}</span>
                  {r.proof && <PaidProofButton no={r.payment_no} />}
                </span>
              </li>
            ))}
          </ul>
        </Card>
      )}

      <Card title="Invite people to the app">
        <div className="p-3 space-y-2">
          <p className="text-xs text-gray-600">Send people the Get the app page. Leads you submit here still earn your commission.</p>
          <ShareButtons text={appInviteText()} subject="Get the Empire International Limited app" compact />
        </div>
      </Card>
    </>
  )
}

