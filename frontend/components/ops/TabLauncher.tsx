'use client'
import { useEffect, useRef, useState } from 'react'
import Link from 'next/link'
import {
  AlertTriangle, ArrowLeftRight, Banknote, MessageCircle, Star, Boxes, Briefcase, Calculator, CalendarClock, Car, ChevronRight, Clapperboard, ClipboardCheck, ClipboardList, GripVertical, Percent, PieChart, Lightbulb, Clock, BarChart3, LineChart, Coins, CreditCard, Eye, Factory,
  FileBarChart, FileOutput, FileSpreadsheet, FileText, FolderOpen, Gauge, HandCoins, HardHat, History, Landmark, Layers, LayoutGrid, List, Megaphone,
  MessageSquare, Package, Radio, PiggyBank, Receipt, Rocket, Search, ShieldAlert, ShieldCheck, ShoppingCart, TrendingUp, Truck, Undo2, UserPlus, Users, Wallet, Wrench, Zap,
  Camera, type LucideIcon,
} from 'lucide-react'

/**
 * The launcher for a list of tabs (staff, Automobile staff and portal home screens), in the look each person picks:
 * Tiles (colour tiles), Cards (a list with search) or Launcher (a dark home screen, one group at a time).
 */

/** Each tab's icon and colour on the launcher; tabs not listed get a document icon in a colour of their own. */
export const LOOK: Record<string, [LucideIcon, string]> = {
  Leads: [UserPlus, '#f59e0b'], Customers: [Users, '#14b8a6'], Quotations: [FileText, '#6366f1'], 'quote-builder': [Calculator, '#8b5cf6'],
  Site_Assessments: [ClipboardCheck, '#0ea5e9'], assessments: [ClipboardList, '#0284c7'], Sales: [ShoppingCart, '#22c55e'],
  Marketers: [Megaphone, '#ec4899'], Extended_Warranty: [ShieldCheck, '#10b981'], Invoices: [FileSpreadsheet, '#ef4444'],
  Payments: [Wallet, '#2563eb'], receipts: [Receipt, '#f97316'], 'payment-documents': [FolderOpen, '#a16207'], 'bank-charges': [Landmark, '#0f766e'], PDC_Register: [Landmark, '#64748b'],
  Referral_Payments: [HandCoins, '#d946ef'], Expenses: [CreditCard, '#dc2626'], Misc_Costs: [Coins, '#ca8a04'], Purchase_Orders: [Truck, '#0891b2'],
  Work_Orders: [Wrench, '#ea580c'], qaqc: [ClipboardCheck, '#16a34a'], Inventory: [Boxes, '#7c3aed'], Stock_Movements: [ArrowLeftRight, '#4f46e5'],
  Maintenance: [Wrench, '#0d9488'], Warranty_Register: [ShieldCheck, '#059669'], Warranty_Claims: [ShieldAlert, '#e11d48'], Shutdown_Boxes: [Zap, '#ca8a04'], Suppliers: [Factory, '#475569'],
  Technicians: [HardHat, '#d97706'], Feedback: [MessageSquare, '#06b6d4'], Items: [Package, '#9333ea'], Package_BOM: [Layers, '#6d28d9'],
  Employees: [Users, '#0f766e'], Auto_Employees: [Users, '#0f766e'], Payroll: [Banknote, '#15803d'], Auto_Payroll: [Banknote, '#15803d'],
  'payroll-report': [FileBarChart, '#65a30d'], Loans: [Landmark, '#b45309'], Loan_Payments: [PiggyBank, '#c2410c'],
  Lessons_Learnt: [Lightbulb, '#f59e0b'], 'report-lessons_learnt': [Lightbulb, '#f59e0b'],
  Market_Indicators: [TrendingUp, '#0ea5e9'], Power_Sector_Watch: [Zap, '#eab308'], audit: [History, '#94a3b8'], claims: [Wallet, '#f5a623'],
}
const SPARE = ['#6366f1', '#14b8a6', '#f97316', '#0ea5e9', '#a855f7', '#22c55e', '#ef4444', '#eab308']
export const lookOf = (key: string): [LucideIcon, string] =>
  LOOK[key] || [FileText, SPARE[[...key].reduce((n, c) => n + c.charCodeAt(0), 0) % SPARE.length]]

/** Automobile tabs: the icon of their Green Energy twin, or their own. */
Object.assign(LOOK, {
  Auto_Vehicles: [Car, '#0ea5e9'], Auto_Fleet_Cars: [Car, '#2563eb'], Auto_Odometer: [Gauge, '#64748b'], Auto_Vendors: [Briefcase, '#0891b2'],
  Auto_Clients: [Users, '#14b8a6'], Auto_Buyer_Payments: [Wallet, '#2563eb'], Auto_Supplier_Payments: [HandCoins, '#ca8a04'],
  Auto_Vendor_Payments: [Wallet, '#0d9488'], Auto_Client_Payments: [Banknote, '#15803d'], Auto_Client_Loans: [Landmark, '#b45309'],
  Auto_Client_Loan_Repayments: [PiggyBank, '#c2410c'], Auto_Marketer_Referrals: [UserPlus, '#db2777'], Auto_Marketer_Payments: [HandCoins, '#d946ef'],
  Auto_Repayments: [PiggyBank, '#c2410c'], vouchers: [FileOutput, '#7c3aed'], statements: [FileBarChart, '#0284c7'], 'loan-schedule': [CalendarClock, '#b45309'],
})
/** Portal home screens: quick actions and the sections of the page. */
Object.assign(LOOK, {
  'portal-proof': [Receipt, '#f97316'], 'portal-messages': [MessageCircle, '#0ea5e9'], 'portal-problem': [AlertTriangle, '#ef4444'],
  'portal-feedback': [Star, '#f5a623'], 'portal-todo': [ClipboardList, '#6366f1'], 'portal-service': [Wrench, '#e11d48'],
  'portal-install': [Zap, '#eab308'], 'portal-pay': [CreditCard, '#2563eb'], 'portal-docs': [FolderOpen, '#a16207'], 'portal-empire-docs': [FileText, '#1d4ed8'],
  'portal-agreement': [FileText, '#64748b'], 'portal-account': [Users, '#14b8a6'], 'portal-invite': [Megaphone, '#ec4899'],
  'portal-cars': [Car, '#0284c7'], 'portal-simulator': [Calculator, '#f59e0b'], 'portal-statements': [FileBarChart, '#0891b2'], 'portal-commission': [Coins, '#ca8a04'],
  'portal-marketing': [Clapperboard, '#9333ea'], 'marketing-materials': [Clapperboard, '#9333ea'], 'marketer-payouts': [HandCoins, '#16a34a'], 'technician-bonus': [Star, '#f59e0b'], talk: [Radio, '#dc2626'], 'site-photos': [Camera, '#0891b2'], 'portal-site-photos': [Camera, '#0891b2'], 'talk-log': [Radio, '#7c3aed'], Technician_Bonuses: [Star, '#d97706'],
})
/** Reports (Reports tab): keyed report-<id>. */
Object.assign(LOOK, {
  'report-receivables': [HandCoins, '#2563eb'], 'report-past_due_loans': [Clock, '#dc2626'], 'report-repayment_schedule': [CalendarClock, '#b45309'],
  'report-vat_summary': [Percent, '#0891b2'], 'report-vat_register': [FileSpreadsheet, '#0e7490'], 'report-profitability': [PieChart, '#16a34a'],
  'report-revenue_by_employee': [BarChart3, '#7c3aed'], 'report-revenue_by_marketer': [Megaphone, '#ec4899'],
  'report-company_performance': [LineChart, '#0ea5e9'], 'report-business_insights': [Lightbulb, '#eab308'], 'report-payroll': [Banknote, '#15803d'], 'report-warranty': [ShieldCheck, '#0d9488'], 'report-shutdown_boxes': [Zap, '#ca8a04'],
  'report-auto_dashboard': [Gauge, '#0284c7'], 'report-auto_profitability': [PieChart, '#16a34a'], 'report-auto_vat': [Percent, '#0891b2'],
  'report-auto_loan_schedule': [CalendarClock, '#b45309'], 'report-auto_client_statement': [FileBarChart, '#0d9488'],
})
for (const k of Object.keys(LOOK)) if (!k.startsWith('Auto_') && !LOOK['Auto_' + k]) LOOK['Auto_' + k] = LOOK[k]

export type App = { key: string; href: string; title: string; view?: boolean; badge?: number; note?: string }
export type Group = { label: string; apps: App[] }
export type Look = 'tiles' | 'cards' | 'launcher'

/** Each person picks how the tabs look; remembered on this phone or computer. */
const LOOK_KEY = 'empire_tabs_look'
const GROUP_KEY = 'empire_tabs_group'
const LOOKS: { id: Look; label: string; icon: LucideIcon }[] = [
  { id: 'tiles', label: 'Tiles', icon: LayoutGrid }, { id: 'cards', label: 'Cards', icon: List }, { id: 'launcher', label: 'Launcher', icon: Rocket },
]

function greeting() {
  const h = new Date().getHours()
  return h < 12 ? 'Good morning' : h < 17 ? 'Good afternoon' : 'Good evening'
}


/** The look this person picked (remembered on this phone or computer). */
export function useLook(): [Look, (v: Look) => void] {
  const [look, setLook] = useState<Look>('tiles')
  useEffect(() => {
    try { const v = localStorage.getItem(LOOK_KEY); if (v === 'tiles' || v === 'cards' || v === 'launcher') setLook(v) } catch { /* private mode */ }
  }, [])
  return [look, (v: Look) => { setLook(v); try { localStorage.setItem(LOOK_KEY, v) } catch { /* private mode */ } }]
}

/** The look picker and the tabs in that look. */
export default function TabLauncher({ groups, name, compact, id, noun = 'tab' }: { groups: Group[]; name?: string; compact?: boolean; id?: string; noun?: string }) {
  const [look, choose] = useLook()
  return (
    <div className="space-y-4">
      <LookPicker look={look} onChange={choose} />
      {look === 'cards' ? <Cards groups={groups} noun={noun} /> : look === 'launcher' ? <Launcher groups={groups} name={name || ''} compact={compact} id={id} /> : <Tiles groups={groups} />}
    </div>
  )
}

export function Tiles({ groups }: { groups: Group[] }) {
  return (
    <div className="space-y-6">
      {groups.map((g) => (
        <section key={g.label}>
          <div className="mb-3 flex items-center gap-2 px-0.5">
            <h2 className="shrink-0 text-xs font-bold uppercase tracking-wider text-empire-navy">{g.label}</h2>
            <span className="h-px flex-1 bg-gray-200" />
          </div>
          <div className="grid grid-cols-2 gap-3 sm:grid-cols-3 lg:grid-cols-5 2xl:grid-cols-6">
            {g.apps.map((a) => {
              const [Icon, color] = lookOf(a.key)
              return (
                <Link key={a.key + a.href} href={a.href}
                  className={`relative flex min-h-[112px] flex-col overflow-hidden rounded-2xl p-3.5 text-white shadow-[0_8px_16px_-10px_rgba(10,31,58,0.6)] transition hover:-translate-y-0.5 hover:shadow-[0_12px_20px_-10px_rgba(10,31,58,0.6)] active:scale-[0.97] ${a.view ? 'opacity-75 saturate-[0.35]' : ''}`}
                  style={{ background: `linear-gradient(135deg, ${color}, ${color}cc)` }}>
                  <span className="pointer-events-none absolute -bottom-6 -right-6 h-20 w-20 rounded-full bg-white/15" />
                  <span className="flex h-10 w-10 items-center justify-center rounded-xl bg-white/20">
                    <Icon size={20} color="#fff" strokeWidth={2} />
                  </span>
                  <span className="mt-3 text-[14.5px] font-bold leading-tight">{a.title}</span>
                  {a.note && <span className="mt-0.5 text-[11px] text-white/85">{a.note}</span>}
                  {a.view && <Eye size={12} className="absolute right-3 top-3 text-white/80" aria-label="View only" />}
                  {a.badge && !a.view && (
                    <span className="absolute right-3 top-3 flex h-[22px] min-w-[22px] items-center justify-center rounded-full bg-white px-1.5 text-[11px] font-extrabold text-empire-navy">
                      {a.badge > 99 ? '99+' : a.badge}
                    </span>
                  )}
                </Link>
              )
            })}
          </div>
        </section>
      ))}
    </div>
  )
}

const POS_KEY = 'empire_look_pos'
type Pos = { x: number; y: number }

/** Keeps a floating picker on screen (it is about 260 by 40). */
function clampPos(p: Pos, el?: HTMLElement | null): Pos {
  const w = el?.offsetWidth ?? 260, h = el?.offsetHeight ?? 40
  return { x: Math.max(4, Math.min(window.innerWidth - w - 4, p.x)), y: Math.max(4, Math.min(window.innerHeight - h - 4, p.y)) }
}

/**
 * Tiles / Cards / Launcher. Drag it by its grip to float it anywhere on the screen (remembered on this device);
 * double-click the grip to put it back in its place.
 */
function LookPicker({ look, onChange }: { look: Look; onChange: (v: Look) => void }) {
  const box = useRef<HTMLDivElement>(null)
  const drag = useRef<{ dx: number; dy: number } | null>(null)
  const [pos, setPos] = useState<Pos | null>(null)

  useEffect(() => {
    try {
      const saved = JSON.parse(localStorage.getItem(POS_KEY) || 'null')
      if (saved && typeof saved.x === 'number' && typeof saved.y === 'number') setPos(clampPos(saved))
    } catch { /* nothing saved */ }
    const onResize = () => setPos((p) => (p ? clampPos(p, box.current) : p))
    window.addEventListener('resize', onResize)
    return () => window.removeEventListener('resize', onResize)
  }, [])

  const save = (p: Pos | null) => {
    try { if (p) localStorage.setItem(POS_KEY, JSON.stringify(p)); else localStorage.removeItem(POS_KEY) } catch { /* private mode */ }
  }
  const down = (e: React.PointerEvent) => {
    const r = box.current!.getBoundingClientRect()
    drag.current = { dx: e.clientX - r.left, dy: e.clientY - r.top }
    e.currentTarget.setPointerCapture(e.pointerId)
    e.preventDefault()
  }
  const move = (e: React.PointerEvent) => {
    if (!drag.current) return
    setPos(clampPos({ x: e.clientX - drag.current.dx, y: e.clientY - drag.current.dy }, box.current))
  }
  const up = () => {
    if (!drag.current) return
    drag.current = null
    setPos((p) => { save(p); return p })
  }
  const reset = () => { setPos(null); save(null) }

  const floating = pos !== null
  return (
    <div className={floating ? 'h-0' : 'flex justify-end'}>
    <div ref={box}
      className={`flex items-center gap-1.5 ${floating ? 'fixed z-40 rounded-full border border-gray-200 bg-white/95 py-0.5 pl-1 pr-0.5 shadow-lg backdrop-blur' : ''}`}
      style={floating ? { left: pos.x, top: pos.y } : undefined}>
      <span onPointerDown={down} onPointerMove={move} onPointerUp={up} onPointerCancel={up} onDoubleClick={reset}
        title={floating ? 'Drag to move. Double-click to put it back.' : 'Drag to move'}
        aria-label="Move the look picker" role="button"
        className="flex cursor-grab touch-none select-none items-center gap-0.5 rounded-full px-1 py-1 text-gray-400 hover:text-empire-navy active:cursor-grabbing">
        <GripVertical size={14} />
        <span className="text-[11px] text-gray-500">Look</span>
      </span>
      <div className="flex rounded-full border border-gray-200 bg-white p-0.5">
        {LOOKS.map(({ id, label, icon: Icon }) => (
          <button key={id} type="button" onClick={() => onChange(id)} aria-pressed={look === id}
            className={`flex items-center gap-1 rounded-full px-2.5 py-1 text-[11px] font-semibold ${look === id ? 'bg-empire-navy text-white' : 'text-gray-600'}`}>
            <Icon size={12} /> {label}
          </button>
        ))}
      </div>
      {floating && (
        <button type="button" onClick={reset} aria-label="Put the look picker back" title="Put it back"
          className="flex h-7 w-7 items-center justify-center rounded-full text-gray-400 hover:bg-gray-100 hover:text-empire-navy">
          <Undo2 size={13} />
        </button>
      )}
    </div>
    </div>
  )
}

/** B: white cards in a list, a search box and a navy banner for each group. */
function Cards({ groups, noun = 'tab' }: { groups: Group[]; noun?: string }) {
  const [q, setQ] = useState('')
  const t = q.trim().toLowerCase()
  const shown = groups.map((g) => ({ ...g, apps: g.apps.filter((a) => !t || a.title.toLowerCase().includes(t)) })).filter((g) => g.apps.length)
  return (
    <div className="space-y-4">
      <label className="relative block">
        <Search size={16} className="absolute left-3 top-1/2 -translate-y-1/2 text-gray-400" />
        <input value={q} onChange={(e) => setQ(e.target.value)} placeholder={`Find a ${noun}…`}
          className="w-full rounded-xl border border-gray-200 bg-white py-2.5 pl-9 pr-3 text-sm focus:border-empire-gold focus:outline-none" />
      </label>
      {shown.length === 0 && <p className="text-sm text-gray-500">No {noun} matches “{q}”.</p>}
      {shown.map((g) => (
        <section key={g.label} className="space-y-2">
          <div className="flex items-center justify-between rounded-2xl px-4 py-3 text-white" style={{ background: 'linear-gradient(120deg, #0a1f3a, #173a6a)' }}>
            <span className="text-sm font-bold">{g.label}</span>
            <span className="rounded-full bg-empire-gold px-2.5 py-0.5 text-[11px] font-extrabold text-empire-navy">{g.apps.length} {noun}{g.apps.length === 1 ? '' : 's'}</span>
          </div>
          {g.apps.map((a) => {
            const [Icon, color] = lookOf(a.key)
            return (
              <Link key={a.key + a.href} href={a.href} className="flex items-center gap-3 rounded-xl border border-gray-100 bg-white px-3 py-2.5 shadow-sm transition hover:border-gray-200 active:scale-[0.99]">
                <span className="flex h-10 w-10 shrink-0 items-center justify-center rounded-xl" style={{ background: `${color}1f` }}>
                  <Icon size={19} color={color} strokeWidth={2} />
                </span>
                <span className="min-w-0 flex-1">
                  <span className="block truncate text-sm font-semibold text-empire-navy">{a.title}</span>
                  {a.note && <span className="block truncate text-[11px] text-gray-500">{a.note}</span>}
                </span>
                {a.badge && !a.view && <span className="flex h-5 min-w-[20px] items-center justify-center rounded-full bg-red-500 px-1.5 text-[11px] font-extrabold text-white">{a.badge > 99 ? '99+' : a.badge}</span>}
                {a.view ? <Eye size={16} className="text-gray-400" /> : <ChevronRight size={18} className="text-gray-300" />}
              </Link>
            )
          })}
        </section>
      ))}
    </div>
  )
}

/** C: dark home-screen launcher, one group at a time picked with chips. */
function Launcher({ groups, name, compact, id }: { groups: Group[]; name: string; compact?: boolean; id?: string }) {
  // each screen (Tabs, Reports, ...) remembers its own group
  const groupKey = id ? `${GROUP_KEY}_${id}` : GROUP_KEY
  const [chip, setChip] = useState<string | null>(null)
  useEffect(() => { try { setChip(localStorage.getItem(groupKey)) } catch { /* private mode */ } }, [groupKey])
  const current = groups.find((g) => g.label === chip) || groups[0]
  const pick = (c: string) => { setChip(c); try { localStorage.setItem(groupKey, c) } catch { /* private mode */ } }
  const short = (l: string) => l.replace(/ \(.*\)$/, '').replace(/^You can add and change$/, 'Your tabs').replace(/^View only.*/, 'View only')
  const attention = groups.reduce((n, g) => n + g.apps.reduce((m, a) => m + (a.view ? 0 : a.badge || 0), 0), 0)
  if (!current) return null
  return (
    <div className="-mx-1 overflow-hidden rounded-3xl p-4 pb-6 text-white shadow-lg sm:p-6" style={{ background: 'radial-gradient(circle at 15% 0%, #1d3f73 0%, #0a1f3a 55%)', minHeight: compact ? undefined : '70vh' }}>
      <div className="mb-4">
        <h1 className="font-heading text-xl font-extrabold">{greeting()}{name ? `, ${name}` : ''}</h1>
        <p className="mt-0.5 text-xs text-slate-300">{attention > 0 ? `${attention} thing${attention === 1 ? '' : 's'} need${attention === 1 ? 's' : ''} your attention` : 'Pick up where you left off'}</p>
      </div>
      <div className="-mx-4 mb-5 flex gap-2 overflow-x-auto px-4 pb-1 sm:-mx-6 sm:px-6" style={{ scrollbarWidth: 'none' }}>
        {groups.map((g) => {
          const on = g === current
          const n = g.apps.reduce((m, a) => m + (a.view ? 0 : a.badge || 0), 0)
          return (
            <button key={g.label} type="button" onClick={() => pick(g.label)} title={g.label}
              className={`relative shrink-0 rounded-full px-3.5 py-1.5 text-xs font-semibold transition-colors ${on ? 'bg-empire-gold text-empire-navy' : 'bg-white/10 text-slate-200 hover:bg-white/15'}`}>
              {short(g.label)}
              {n > 0 && !on && <span className="absolute -right-1 -top-1 h-2.5 w-2.5 rounded-full bg-red-500 ring-2 ring-[#0a1f3a]" />}
            </button>
          )
        })}
      </div>
      <p className="mb-3 text-[11px] font-semibold uppercase tracking-wider text-slate-400">{current.label}</p>
      <div className="grid grid-cols-3 gap-3 sm:grid-cols-4 md:grid-cols-5 lg:grid-cols-7 2xl:grid-cols-8">
        {current.apps.map((a) => {
          const [Icon, color] = lookOf(a.key)
          return (
            <Link key={a.key + a.href} href={a.href}
              className={`relative flex flex-col items-center rounded-2xl border border-white/10 bg-white/[0.07] px-1.5 pb-3 pt-3.5 text-center transition hover:-translate-y-0.5 hover:bg-white/[0.12] active:scale-95 ${a.view ? 'opacity-60' : ''}`}>
              <span className="flex h-12 w-12 items-center justify-center rounded-2xl" style={{ background: `linear-gradient(140deg, ${color}, ${color}b3)`, boxShadow: `0 6px 16px -6px ${color}` }}>
                <Icon size={22} color="#fff" strokeWidth={2} />
              </span>
              <span className="mt-2 line-clamp-2 text-[11.5px] font-semibold leading-tight">{a.title}</span>
              {a.view && <Eye size={11} className="absolute left-2 top-2 text-slate-400" aria-label="View only" />}
              {a.badge && !a.view && <span className="absolute right-1.5 top-1.5 flex h-[18px] min-w-[18px] items-center justify-center rounded-full bg-red-500 px-1 text-[10px] font-extrabold">{a.badge > 99 ? '99+' : a.badge}</span>}
            </Link>
          )
        })}
      </div>
    </div>
  )
}
