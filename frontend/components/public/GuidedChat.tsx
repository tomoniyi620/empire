'use client'
import { useEffect, useRef, useState } from 'react'
import { usePathname } from 'next/navigation'
import { useQuery } from '@tanstack/react-query'
import { MessageCircle, Phone, Send, X } from 'lucide-react'
import api, { getGeneratorVsSolar, type GeneratorVsSolar } from '@/lib/api'
import { bedNote, dailyKwh, fuelMonth, litresPerHour, naira, plan, solarFor } from '@/lib/powerCost'
import { useFinancing } from '@/lib/financing'
import { PACKAGES as BOOKLET, exVat, useLivePackages, useVatOff } from '@/components/public/PackagesGlance'
import { getRef } from '@/lib/referral'

/** The packages with today's prices (set on each render of the chat; the booklet's until the app answers). */
let PACKAGES = BOOKLET

/*
 * Guided chat for the public site: no AI. Visitors pick from buttons, get answers taken from the booklet and the
 * website, and leave their details, which go to Leads (solar, construction) or Automobile Leads.
 */

const PHONE = '09066059936'
const WHATSAPP = 'https://wa.me/2349066059936'
const EMAIL = 'info@empireinvestmentsintl.com'
const HIDDEN_ON = ['/welcome', '/admin', '/staff', '/auto', '/portal', '/login', '/invoice', '/get-app']

type Business = 'SOLAR' | 'CONSTRUCTION' | 'AUTOMOBILE'
type Option = { label: string; go: () => void }
type Line = { from: 'bot' | 'me'; text: string }
type Lead = { business: Business; packageInterest?: string; interest?: string; details?: string }

const pkgName = (p: (typeof PACKAGES)[number]) => (p.fits ? `${p.name} (${p.fits})` : p.name)
const pkgText = (p: (typeof PACKAGES)[number], vatOff: boolean) =>
  `${pkgName(p)}: ${p.panels === 'None' ? 'no panels' : `${p.panels} panels (${p.array})`}, ${p.inverter} inverter, ${p.battery} battery. `
  + `${p.price} ${exVat(vatOff)}, supplied, installed and set up. Optional yearly maintenance ${p.maint}${vatOff ? ' (plus VAT)' : ''}.`
  + (p.monthly ? ` Or own it with a ${p.term}-month plan: ${p.deposit} deposit, then ${p.monthly} a month`
    + (p.maintInLoan ? ' (the first year\'s maintenance included, required on a financed purchase)' : '') + (vatOff ? '.' : '. VAT is paid with the deposit.') : '')
const byName = (n: string) => PACKAGES.find((p) => pkgName(p) === n)!
const CALCULATOR = '/services/#cost-calculator'
const GEN_SIZES: [string, number][] = [['Small, up to 2.5 kVA', 2.5], ['3.5 kVA', 3.5], ['5 kVA', 5], ['7.5 kVA', 7.5], ['10 kVA (diesel)', 10], ['15 to 20 kVA (diesel)', 15]]
const millions = (n: number) => n >= 1_000_000 ? `₦${(n / 1_000_000).toFixed(1)} million` : naira(n)

export default function GuidedChat() {
  const path = usePathname() || '/'
  PACKAGES = useLivePackages()
  const vatOff = useVatOff()
  const financing = useFinancing()
  const [open, setOpen] = useState(false)
  const [lines, setLines] = useState<Line[]>([])
  const [options, setOptions] = useState<Option[]>([])
  const [lead, setLead] = useState<Lead | null>(null)
  const endRef = useRef<HTMLDivElement>(null)
  // generator-vs-solar figures at today's fuel prices (the same as the website's comparison and cost calculator);
  // a ref, because the chat's buttons keep the functions of the render that made them
  const { data: costs } = useQuery({ queryKey: ['generator-vs-solar'], queryFn: getGeneratorVsSolar, retry: false, staleTime: 600_000,
    enabled: !HIDDEN_ON.some((p) => path.startsWith(p)) })
  const costsRef = useRef<GeneratorVsSolar | undefined>(costs)
  costsRef.current = costs

  useEffect(() => { endRef.current?.scrollIntoView({ block: 'end' }) }, [lines, options, lead])

  if (HIDDEN_ON.some((p) => path.startsWith(p))) return null

  /* ---------- conversation helpers ---------- */
  const say = (text: string | string[], next: Option[]) => {
    setLines((l) => [...l, ...(Array.isArray(text) ? text : [text]).map((t) => ({ from: 'bot' as const, text: t }))])
    setOptions(next)
    setLead(null)
  }
  const pick = (label: string, then: () => void) => ({
    label,
    go: () => { setLines((l) => [...l, { from: 'me', text: label }]); then() },
  })
  const ask = (l: Lead, text: string) => {
    setLines((x) => [...x, { from: 'bot', text }])
    setOptions([])
    setLead(l)
  }
  const back = () => pick('Back to the start', start)
  const person = () => pick('Talk to a person', talk)

  /* ---------- the steps ---------- */
  function start() {
    say('What can we help you with today?', [
      pick('Solar power for my home or business', solar),
      pick('What does my generator really cost me?', genStart),
      pick('Buy a car or fleet management', car),
      pick('A construction project', construction),
      pick('I have a question', faq),
      pick('Talk to a person', talk),
    ])
  }

  function solar() {
    say('Great. What do you need?', [
      pick('Solar for my home', home),
      pick('Compare my generator with solar', genStart),
      pick('Battery backup only (no panels)', backupOnly),
      pick('Solar for a shop, office or business', () =>
        ask({ business: 'SOLAR', packageInterest: 'Custom', details: 'Business / commercial system' },
          'We design custom systems for shops, offices and other businesses. Leave your details and our team will call you to plan it.')),
      pick('See all packages and prices', allPackages),
      back(),
    ])
  }

  function home() {
    const rec = (n: string) => () => recommend(byName(n))
    say('How many bedrooms does the home have? This helps us suggest the right package.', [
      pick('1 bedroom', rec('Starter (1 bed)')),
      pick('2 bedrooms', rec('Standard (2 bed)')),
      pick('3 bedrooms', rec('Premium (3 bed)')),
      pick('4 bedrooms', rec('Heavy (4 bed)')),
      pick('5 or more', rec('Heavy (5 bed)')),
      pick('Not sure', () => ask({ business: 'SOLAR', packageInterest: 'Custom', details: 'Home; not sure of size' },
        'No problem. We offer a free site assessment: we look at your roof and the power you use before we quote. Leave your details and we will call you.')),
    ])
  }

  function backupOnly() {
    say('These keep the power on from the grid or a generator, with no panels:', [
      ...PACKAGES.filter((p) => p.panels === 'None').map((p) => pick(`${pkgName(p)}, ${p.price}`, () => recommend(p))),
      back(),
    ])
  }

  function allPackages() {
    say(`All packages, cheapest first (Naira, ${exVat(vatOff)}). Tap one for details:`,
      [...PACKAGES.map((p) => pick(`${pkgName(p)}, ${p.price}`, () => recommend(p))), back()])
  }

  function recommend(p: (typeof PACKAGES)[number]) {
    const c = costsRef.current?.packages?.find((x) => x.name === pkgName(p))
    const vs = c ? `Against a generator: a home this size usually runs a ${c.generator} generator, which costs about ${naira(c.gen_month)} a month in fuel and servicing at today's prices.`
      + (c.payback_months ? ` This package pays for itself in about ${c.payback_months} months${c.five_year_saving && c.five_year_saving > 0 ? ` and saves about ${millions(c.five_year_saving)} over 5 years` : ''}.` : '') : ''
    say(vs ? [pkgText(p, vatOff), vs] : pkgText(p, vatOff), [
      pick('Get a quote for this package', () => ask({ business: 'SOLAR', packageInterest: pkgName(p) },
        'Leave your details and our team will call you with a written quote.')),
      pick('See all packages', allPackages),
      person(),
    ])
  }

  /* ---------- generator against solar, at today's fuel prices ---------- */
  function genStart() {
    if (!costsRef.current?.catalogue?.length) {
      say('Our cost calculator works this out from your own figures.', [
        pick('Open the cost calculator', () => { window.location.href = CALCULATOR }), back(),
      ])
      return
    }
    say("Let's work it out. What size is your generator?", [
      ...GEN_SIZES.map(([label, kva]) => pick(label, () => genHours(kva))),
      pick("I don't have a generator", () => say(
        'Then solar is about your grid bill and the power you go without. The cost calculator works it out from your bill.',
        [pick('Open the cost calculator', () => { window.location.href = CALCULATOR }), pick('Find a package by bedrooms', home), back()])),
      back(),
    ])
  }

  function genHours(kva: number) {
    say('About how many hours a day does it run?', [
      ...[4, 6, 8, 12, 16].map((h) => pick(h === 16 ? '16 or more' : `${h} hours`, () => genAcs(kva, h))),
    ])
  }

  function genAcs(kva: number, hours: number) {
    say('How many air conditioners do you want to run?', [
      ...[0, 1, 2, 3].map((n) => pick(n === 0 ? 'None' : n === 3 ? '3 or more' : String(n), () => genBeds(kva, hours, n))),
    ])
  }

  function genBeds(kva: number, hours: number, acs: number) {
    say('And how many bedrooms?', [
      ...[1, 2, 3, 4, 5].map((n) => pick(n === 5 ? '5 or more' : `${n} bedroom${n > 1 ? 's' : ''}`, () => genResult(kva, hours, acs, n))),
    ])
  }

  function genResult(kva: number, hours: number, acs: number, bedrooms: number) {
    const c = costsRef.current!
    const diesel = kva > 7.5
    const price = diesel ? c.diesel : c.petrol
    if (!price) {
      say(`We don't have today's ${diesel ? 'diesel' : 'petrol'} price yet. Type your own in the cost calculator.`, [
        pick('Open the cost calculator', () => { window.location.href = CALCULATOR }), back(),
      ])
      return
    }
    const fuel = fuelMonth(kva, diesel, hours, price)
    const service = c.service_month ?? 15000
    const gen = fuel + service
    const need = dailyKwh({ bedrooms, fridges: 1, freezers: bedrooms >= 3 ? 1 : 0, acs })
    const { pkg, tooBig } = solarFor(c.catalogue ?? [], need)
    const text = [
      `A ${kva} kVA ${diesel ? 'diesel' : 'petrol'} generator burns about ${litresPerHour(kva, diesel).toFixed(1)} litres an hour. `
        + `Run ${hours} hours a day at ${naira(price)} a litre, that is about ${naira(fuel)} a month in fuel, plus about ${naira(service)} for servicing.`,
      `Total: about ${naira(gen)} a month, ${millions(gen * 12)} a year, ${millions(gen * 60)} over 5 years. And it is never paid off.`,
    ]
    if (!pkg) { say(text, [pick('Talk to a person', talk), back()]); return }
    const pl = plan(pkg, gen)
    const booklet = PACKAGES.find((x) => pkgName(x) === pkg.name)
    text.push(tooBig
      ? `Your home needs about ${need} kWh a day, more than our largest package (${pkg.name}). We would design a bigger system for you after a site assessment.`
      : `For your home (about ${need} kWh a day) we suggest ${pkg.name}`
        + (booklet ? `: ${booklet.panels} panels, ${booklet.inverter} inverter, ${booklet.battery} battery, ${booklet.price} ${exVat(vatOff)}.` : '.')
        + (pl.payback ? ` It pays for itself in about ${pl.payback} months` : '')
        + (pl.fiveYearsNow > pl.fiveYearsSolar ? ` and leaves you about ${millions(Math.round((pl.fiveYearsNow - pl.fiveYearsSolar) / 10000) * 10000)} better off over 5 years, maintenance included.` : '.')
        + (bedNote(pkg.name, bedrooms) ? ' ' + bedNote(pkg.name, bedrooms) : ''))
    text.push('Estimates only; our site assessment measures your real use before we quote.')
    const details = `Chat cost check: ${kva} kVA ${diesel ? 'diesel' : 'petrol'} generator, ${hours} h a day, about ${naira(gen)} a month; `
      + `${bedrooms} bed, ${acs} AC, about ${need} kWh a day. Suggested ${pkg.name}${tooBig ? ' (needs a bigger custom system)' : ''}.`
    say(text, [
      pick(tooBig ? 'Plan a bigger system with us' : `Get a quote for ${pkg.name}`, () => ask(
        { business: 'SOLAR', packageInterest: tooBig ? 'Custom' : pkg.name, details },
        'Leave your details and our team will call you to book a site assessment. We will send your figures with it.')),
      pick('Add my grid bill and other details', () => { window.location.href = CALCULATOR }),
      pick('Try another generator', genStart),
      person(),
    ])
  }

  function car() {
    say('Empire Automobile. What would you like to do?', [
      pick('Buy a car', () => ask({ business: 'AUTOMOBILE', interest: 'buy' },
        'We sell cars we have sourced and checked, with clear pricing and paperwork. Tell us what you are looking for and we will call you.')),
      pick('Put my car to work (fleet management)', () => ask({ business: 'AUTOMOBILE', interest: 'fleet_owner' },
        'Hand your car to us: we place it with a trusted operator, collect the monthly payments and pay you after our management fee. Leave your details and we will call you.')),
      pick('Run a car from your fleet', () => ask({ business: 'AUTOMOBILE', interest: 'operator' },
        'Drivers and transport businesses can run a car from our fleet and pay monthly. Leave your details and we will call you.')),
      back(),
    ])
  }

  function construction() {
    const go = (what: string) => () => ask({ business: 'CONSTRUCTION', details: what },
      'Tell us a little about your site and what you want to build. Our team will call you to plan the next step.')
    say('Empire Construction plans, builds and hands over projects for homes and businesses. What is your project?', [
      pick('A new building', go('New build')),
      pick('Renovation or finishing', go('Renovation / finishing')),
      pick('A solar-ready building', go('Solar-ready building')),
      back(),
    ])
  }

  const FAQ: [string, string][] = [
    ['Is solar cheaper than a generator?', (() => {
      const list = costs?.packages ?? []
      if (!list.length) return 'Usually, yes: after the system is paid for, sunshine is free while a generator keeps burning fuel. Try "What does my generator really cost me?" to see your own figures.'
      return 'Usually, yes. At today\'s fuel prices:\n' + list.map((x) => `• ${x.name}: the ${x.generator} generator costs about ${naira(x.gen_month)} a month`
        + (x.payback_months ? `; the package pays for itself in about ${x.payback_months} months` : '')).join('\n')
    })()],
    ['What is included in the price?', 'Supply, installation and set-up of the panels, inverter and batteries in the package, by our own team. Prices are in Naira and ' + (vatOff ? 'carry no VAT on the solar equipment (Nigeria Tax Act 2025); yearly maintenance carries VAT.' : 'exclude VAT.')],
    ['What warranties do I get?', 'Solar panels: 10 years. Batteries: 5 years. Inverters: 1 year. We use trusted brands (or equal).'],
    ['How do I pay?', financing
      ? 'You can pay the package price in full, or ask our team about payment plans. Once your order is confirmed we supply, install and set up your system.'
      : 'Pay the package price in full to confirm your order. Then we supply, install and set up your system.'],
    ['Do I need maintenance?', 'It is optional. Yearly maintenance and tech support keep your system running well; the price depends on the package, from ₦100,000 a year.'],
    ['Can you design a custom system?', 'Yes. We design systems for homes and for shops, offices and other businesses. We also supply parts to other installers.'],
    ['How does Refer and Earn work?', 'Refer a client to Empire International Limited and earn a tiered referral payment on the package they buy: the rate rises as your referred sales add up, and you are paid as the client pays. Call or chat ' + PHONE + ' for details.'],
    ['Where are you?', '11 Crescent C Close, House 7, Kado Estate, Abuja.'],
  ]

  function faq() {
    say('Choose a question:', [
      ...FAQ.map(([q, a]) => pick(q, () => say(a, [
        ...(q.startsWith('Is solar cheaper') ? [pick('Work out my generator cost', genStart)] : []),
        pick('Get a quote', solar), pick('Another question', faq), person(),
      ]))),
      back(),
    ])
  }

  function talk() {
    say([`Call or chat us on ${PHONE}, or email ${EMAIL}. Or leave your details and we will call you.`], [
      pick('Leave my details', () => ask({ business: 'SOLAR', packageInterest: undefined, details: 'Asked to be called back' },
        'Please leave your details.')),
      back(),
    ])
  }

  function openChat() {
    setOpen(true)
    if (lines.length === 0) {
      setLines([{ from: 'bot', text: 'Good day! Welcome to Empire International Limited.' }])
      start()
    }
  }

  return (
    <>
      {!open && (
        <button onClick={openChat} aria-label="Chat with us"
          className="fixed z-40 bottom-5 right-5 flex items-center gap-2 rounded-full bg-empire-navy text-white shadow-xl px-4 py-3 hover:bg-empire-navy/90"
          style={{ marginBottom: 'env(safe-area-inset-bottom)' }}>
          <MessageCircle size={20} className="text-empire-gold" />
          <span className="text-sm font-semibold">Chat with us</span>
        </button>
      )}
      {open && (
        <div className="fixed z-50 inset-0 sm:inset-auto sm:bottom-5 sm:right-5 sm:w-[380px] sm:h-[600px] sm:max-h-[85vh] bg-white sm:rounded-2xl shadow-2xl flex flex-col overflow-hidden"
          role="dialog" aria-label="Chat with Empire">
          <div className="bg-empire-navy text-white px-4 py-3 flex items-center justify-between" style={{ paddingTop: 'max(0.75rem, env(safe-area-inset-top))' }}>
            <div>
              <div className="font-heading font-semibold text-sm">Empire International</div>
              <div className="text-[11px] text-gray-300">Usually replies within one working day</div>
            </div>
            <div className="flex items-center gap-1">
              <a href={`tel:${PHONE}`} aria-label="Call us" className="p-2 text-gray-300 hover:text-empire-gold"><Phone size={18} /></a>
              <button onClick={() => setOpen(false)} aria-label="Close chat" className="p-2 text-gray-300 hover:text-empire-gold"><X size={20} /></button>
            </div>
          </div>

          <div className="flex-1 overflow-y-auto px-3 py-3 space-y-2 bg-empire-cream/40">
            {lines.map((l, i) => (
              <div key={i} className={l.from === 'me' ? 'flex justify-end' : 'flex'}>
                <div className={`max-w-[85%] rounded-2xl px-3 py-2 text-sm whitespace-pre-line ${l.from === 'me'
                  ? 'bg-empire-gold text-empire-navy rounded-br-sm' : 'bg-white text-gray-800 border border-gray-100 rounded-bl-sm'}`}>
                  {l.text}
                </div>
              </div>
            ))}
            {options.length > 0 && (
              <div className="flex flex-wrap gap-1.5 pt-1">
                {options.map((o) => (
                  <button key={o.label} onClick={o.go}
                    className="text-left text-[13px] rounded-full border border-empire-navy/20 bg-white text-empire-navy px-3 py-1.5 hover:border-empire-gold hover:bg-empire-cream">
                    {o.label}
                  </button>
                ))}
              </div>
            )}
            {lead && <LeadForm lead={lead} onDone={(name) => say(
              `Thank you, ${name.split(' ')[0]}. Our team will call you within one working day. If it is urgent, call or chat ${PHONE}.`,
              [pick('Back to the start', start), pick('Chat on WhatsApp', () => { window.open(WHATSAPP, '_blank') })])}
              onCancel={start} />}
            <div ref={endRef} />
          </div>

          <div className="border-t border-gray-100 px-3 py-2 flex items-center justify-between text-[11px] text-gray-500"
            style={{ paddingBottom: 'max(0.5rem, env(safe-area-inset-bottom))' }}>
            <span>Prefer to talk? <a href={`tel:${PHONE}`} className="underline">Call</a> or <a href={WHATSAPP} target="_blank" rel="noreferrer" className="underline">WhatsApp</a></span>
            <button onClick={() => { setLines([]); setLead(null); setLines([{ from: 'bot', text: 'Good day! Welcome to Empire International Limited.' }]); start() }}
              className="underline">Start again</button>
          </div>
        </div>
      )}
    </>
  )
}

function LeadForm({ lead, onDone, onCancel }: { lead: Lead; onDone: (name: string) => void; onCancel: () => void }) {
  const [f, setF] = useState({ name: '', phone: '', location: '', email: '', details: '', website: '' })
  const [consent, setConsent] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  async function submit(e: React.FormEvent) {
    e.preventDefault()
    setError('')
    if (!consent) { setError('Please tick the box so we may contact you.'); return }
    setBusy(true)
    try {
      // what was chosen in the chat goes as the topic, so typing in the box below never loses it
      await api.post('/public/chat-lead', { business: lead.business, packageInterest: lead.packageInterest, interest: lead.interest, topic: lead.details || '', ...f, consent, ref: getRef() })
      onDone(f.name)
    } catch (err: any) {
      setError(err?.response?.data?.message || 'Could not send. Please call or chat ' + PHONE + '.')
    } finally {
      setBusy(false)
    }
  }

  const input = 'w-full border border-gray-200 rounded-lg px-3 py-2 text-sm bg-white'
  return (
    <form onSubmit={submit} className="bg-white border border-gray-100 rounded-2xl p-3 space-y-2">
      <input required value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} placeholder="Your name" className={input} autoComplete="name" />
      <input required value={f.phone} onChange={(e) => setF({ ...f, phone: e.target.value })} placeholder="Phone (WhatsApp if possible)" inputMode="tel" className={input} autoComplete="tel" />
      <input value={f.location} onChange={(e) => setF({ ...f, location: e.target.value })} placeholder="Area and city, e.g. Gwarinpa, Abuja" className={input} />
      <input value={f.email} onChange={(e) => setF({ ...f, email: e.target.value })} placeholder="Email (optional)" type="email" className={input} autoComplete="email" />
      <textarea value={f.details} onChange={(e) => setF({ ...f, details: e.target.value })} placeholder="Anything else we should know? (optional)" rows={2} className={input} />
      {/* hidden from people; bots fill it in */}
      <input tabIndex={-1} autoComplete="off" value={f.website} onChange={(e) => setF({ ...f, website: e.target.value })}
        className="hidden" aria-hidden="true" name="website" />
      <label className="flex items-start gap-2 text-[11px] text-gray-600">
        <input type="checkbox" checked={consent} onChange={(e) => setConsent(e.target.checked)} className="mt-0.5 accent-empire-gold" />
        I agree that Empire International Limited may contact me about this request and keep my details for that purpose.
      </label>
      {error && <p className="text-[12px] text-red-600">{error}</p>}
      <div className="flex gap-2">
        <button type="submit" disabled={busy} className="btn-gold flex-1 justify-center py-2 text-sm">
          <Send size={14} /> {busy ? 'Sending…' : 'Send'}
        </button>
        <button type="button" onClick={onCancel} className="text-sm text-gray-500 px-2">Cancel</button>
      </div>
    </form>
  )
}
