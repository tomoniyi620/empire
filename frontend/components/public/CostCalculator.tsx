'use client'
import { useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Calculator, CheckCircle2, Eye, Fuel, Home, PlugZap, Send, Sun } from 'lucide-react'
import api, { getGeneratorVsSolar, type GeneratorVsSolar } from '@/lib/api'
import { cn } from '@/lib/utils'
import { DAYS, backupFor, bedNote, dailyKwh, round100, fuelMonth as fuelCost, litresPerHour, naira, plan, solarFor, type Pkg, type Plan } from '@/lib/powerCost'
import { getRef } from '@/lib/referral'
import { useVatOff } from '@/components/public/PackagesGlance'

const PHONE = '09066059936'
const num = (s: string) => { const n = Number(String(s).replace(/[^0-9.]/g, '')); return Number.isFinite(n) && n > 0 ? n : 0 }

const SIZES = [0.9, 1.2, 2.5, 3.5, 5, 7.5, 10, 15, 20, 30]


/**
 * "What your generator really costs": the visitor types their generator, grid power and appliances; it works out what
 * they spend a month now, suggests the package that fits their daily use, shows the payback, and sends their details
 * to Sales as a lead (the website chat's endpoint). All estimates; prices from the live package list.
 */
export default function CostCalculator() {
  const { data } = useQuery({ queryKey: ['generator-vs-solar'], queryFn: getGeneratorVsSolar, retry: false, staleTime: 600_000 })
  const catalogue = data?.catalogue ?? []
  if (!catalogue.length) return null
  return <Calc data={data!} catalogue={catalogue} />
}

function Calc({ data, catalogue }: { data: GeneratorVsSolar; catalogue: Pkg[] }) {
  const vatOff = useVatOff()
  // the home
  const [bedrooms, setBedrooms] = useState(2)
  const [fridges, setFridges] = useState(1)
  const [freezers, setFreezers] = useState(0)
  const [acs, setAcs] = useState(0)
  const [pump, setPump] = useState(false)
  const [kitchen, setKitchen] = useState(false)
  const [ownKwh, setOwnKwh] = useState('')
  // the generator
  const [hasGen, setHasGen] = useState(true)
  const [kva, setKva] = useState(5)
  const [fuelType, setFuelType] = useState<'petrol' | 'diesel'>('petrol')
  const [genHours, setGenHours] = useState(String(data.hours ?? 8))
  const [fuelPrice, setFuelPrice] = useState(data.petrol ? String(Math.round(data.petrol)) : '')
  const [knowSpend, setKnowSpend] = useState(false)
  const [weeklySpend, setWeeklySpend] = useState('')
  const [service, setService] = useState(String(data.service_month ?? 15000))
  // the grid
  const [hasGrid, setHasGrid] = useState(true)
  const [gridHours, setGridHours] = useState('8')
  const [gridBill, setGridBill] = useState('')
  const [countGrid, setCountGrid] = useState(false)

  const pickSize = (k: number) => {
    setKva(k)
    const t = k > 7.5 ? 'diesel' : 'petrol'
    setFuelType(t)
    const p = t === 'diesel' ? data.diesel : data.petrol
    if (p) setFuelPrice(String(Math.round(p)))
  }
  const pickFuel = (t: 'petrol' | 'diesel') => {
    setFuelType(t)
    const p = t === 'diesel' ? data.diesel : data.petrol
    if (p) setFuelPrice(String(Math.round(p)))
  }

  const r = useMemo(() => {
    const need = num(ownKwh) || dailyKwh({ bedrooms, fridges, freezers, acs, pump, kitchen })

    const hours = Math.min(24, num(genHours))
    const lph = litresPerHour(kva, fuelType === 'diesel')
    const fuelMonth = !hasGen ? 0 : knowSpend ? round100(num(weeklySpend) * (DAYS / 7)) : fuelCost(kva, fuelType === 'diesel', hours, num(fuelPrice))
    const serviceMonth = hasGen ? num(service) : 0
    const genMonth = fuelMonth + serviceMonth
    const gridMonth = hasGrid ? num(gridBill) : 0
    const nowMonth = genMonth + gridMonth

    const { pkg, tooBig } = solarFor(catalogue, need)
    // battery backup only (no panels): worth it only where the grid is on long enough to charge it
    const backup = hasGrid && num(gridHours) >= 12 ? backupFor(catalogue, need) : undefined
    const withGrid = countGrid || !hasGen
    return { need, estimated: !num(ownKwh), lph, hours, fuelMonth, serviceMonth, genMonth, gridMonth, nowMonth,
      main: pkg ? plan(pkg, genMonth + (withGrid ? gridMonth : 0)) : null, tooBig, backup: backup ? plan(backup, genMonth) : null }
  }, [bedrooms, fridges, freezers, acs, pump, kitchen, ownKwh, hasGen, kva, fuelType, genHours, fuelPrice, knowSpend, weeklySpend,
    service, hasGrid, gridHours, gridBill, countGrid, catalogue])

  const summary = [
    `About ${r.need} kWh a day${r.estimated ? ` (${bedrooms} bed, ${fridges} fridge, ${freezers} freezer, ${acs} AC${pump ? ', water pump' : ''}${kitchen ? ', kitchen appliances' : ''})` : ' (their figure)'}.`,
    hasGen ? `Generator ${knowSpend ? `fuel about ${naira(num(weeklySpend))} a week` : `${kva} kVA ${fuelType}, ${r.hours} h a day at ${naira(num(fuelPrice))}/L`}, about ${naira(r.genMonth)} a month.` : 'No generator.',
    hasGrid ? `Grid about ${num(gridHours)} h a day, ${naira(r.gridMonth)} a month.` : 'No grid.',
    r.main ? `Calculator suggested ${r.main.p.name}${r.tooBig ? ' (needs more than the largest package)' : ''}.` : '',
  ].filter(Boolean).join(' ')

  return (
    <section id="cost-calculator" className="bg-empire-cream py-20 md:py-28">
      <div className="container mx-auto px-4">
        <div className="mb-10 max-w-2xl">
          <p className="mb-2 flex items-center gap-2 font-semibold text-empire-gold-dark"><Calculator size={18} /> Cost calculator</p>
          <h2 className="section-title">What your generator really costs</h2>
          <p className="mt-3 text-gray-600">
            Tell us about your generator, your grid supply and your home. We&apos;ll show what you spend now and the solar package that fits.
          </p>
        </div>

        <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,0.9fr)] lg:items-start">
          <div className="space-y-5">
            <Step n={1} icon={Fuel} title="Your generator">
              <Toggle value={hasGen} onChange={setHasGen} yes="I use a generator" no="No generator" />
              {hasGen && (
                <div className="mt-4 space-y-4">
                  <Field label="Generator size (kVA)">
                    <div className="flex flex-wrap gap-2">
                      {SIZES.map((s) => (
                        <Chip key={s} on={kva === s} onClick={() => pickSize(s)}>{s}</Chip>
                      ))}
                    </div>
                  </Field>
                  <div className="grid gap-4 sm:grid-cols-2">
                    <Field label="Fuel">
                      <div className="flex gap-2">
                        <Chip on={fuelType === 'petrol'} onClick={() => pickFuel('petrol')}>Petrol</Chip>
                        <Chip on={fuelType === 'diesel'} onClick={() => pickFuel('diesel')}>Diesel</Chip>
                      </div>
                    </Field>
                    <Field label="Servicing and repairs, ₦ a month">
                      <Money value={service} onChange={setService} />
                    </Field>
                  </div>
                  <label className="flex items-center gap-2 text-sm text-gray-700">
                    <input type="checkbox" checked={knowSpend} onChange={(e) => setKnowSpend(e.target.checked)} className="accent-empire-gold" />
                    I know how much I spend on fuel
                  </label>
                  {knowSpend ? (
                    <Field label="Fuel, ₦ a week">
                      <Money value={weeklySpend} onChange={setWeeklySpend} placeholder="e.g. 40,000" />
                    </Field>
                  ) : (
                    <div className="grid gap-4 sm:grid-cols-2">
                      <Field label="Hours it runs a day">
                        <Plain value={genHours} onChange={setGenHours} suffix="hours" />
                      </Field>
                      <Field label={`${fuelType === 'diesel' ? 'Diesel' : 'Petrol'} price, ₦ a litre`}>
                        <Money value={fuelPrice} onChange={setFuelPrice} placeholder="e.g. 1,200" />
                      </Field>
                    </div>
                  )}
                </div>
              )}
            </Step>

            <Step n={2} icon={PlugZap} title="Your grid power">
              <Toggle value={hasGrid} onChange={setHasGrid} yes="I have grid (NEPA) power" no="No grid power" />
              {hasGrid && (
                <div className="mt-4 grid gap-4 sm:grid-cols-2">
                  <Field label="Hours of light a day, roughly">
                    <Plain value={gridHours} onChange={setGridHours} suffix="hours" />
                  </Field>
                  <Field label="Electricity bill or top-ups, ₦ a month">
                    <Money value={gridBill} onChange={setGridBill} placeholder="e.g. 30,000" />
                  </Field>
                </div>
              )}
            </Step>

            <Step n={3} icon={Home} title="Your home">
              <div className="grid gap-4 sm:grid-cols-2">
                <Counter label="Bedrooms" value={bedrooms} onChange={setBedrooms} min={1} max={8} />
                <Counter label="Air conditioners" value={acs} onChange={setAcs} max={10} />
                <Counter label="Fridges" value={fridges} onChange={setFridges} max={6} />
                <Counter label="Freezers" value={freezers} onChange={setFreezers} max={6} />
              </div>
              <div className="mt-4 flex flex-wrap gap-x-6 gap-y-2 text-sm text-gray-700">
                <label className="flex items-center gap-2"><input type="checkbox" checked={pump} onChange={(e) => setPump(e.target.checked)} className="accent-empire-gold" /> Water pump</label>
                <label className="flex items-center gap-2"><input type="checkbox" checked={kitchen} onChange={(e) => setKitchen(e.target.checked)} className="accent-empire-gold" /> Microwave, kettle or iron most days</label>
              </div>
              <div className="mt-4 max-w-xs">
                <Field label="Or, if you know it: daily use in kWh">
                  <Plain value={ownKwh} onChange={setOwnKwh} suffix="kWh" placeholder="optional" />
                </Field>
              </div>
            </Step>
          </div>

          <Results r={r} bedrooms={bedrooms} hasGen={hasGen} hasGrid={hasGrid} countGrid={countGrid} setCountGrid={setCountGrid} summary={summary} />
        </div>

        <p className="mt-6 max-w-3xl text-xs text-gray-500">
          Estimates only. A generator is taken to burn about {r.lph.toFixed(1)} litres an hour at {kva} kVA{data.petrol || data.diesel ? ', and fuel starts at today’s price from our market figures' : ''}.
          Daily use is a rough guide from your appliances; our site assessment measures it properly before you buy. Prices {vatOff ? 'carry no VAT on solar equipment (Nigeria Tax Act 2025) and' : 'exclude VAT and'}
          include supply, installation and set-up. Savings count the package&apos;s optional yearly maintenance.
        </p>
      </div>
    </section>
  )
}

type Result = {
  need: number; estimated: boolean; genMonth: number; fuelMonth: number; serviceMonth: number; gridMonth: number; nowMonth: number; tooBig: boolean
  main: Plan | null
  backup: Plan | null
}

function Results({ r, bedrooms, hasGen, hasGrid, countGrid, setCountGrid, summary }: Readonly<{
  r: Result; bedrooms: number; hasGen: boolean; hasGrid: boolean; countGrid: boolean; setCountGrid: (v: boolean) => void; summary: string
}>) {
  const vatOff = useVatOff()
  const [showPrice, setShowPrice] = useState(false)
  const [asking, setAsking] = useState(false)
  const m = r.main
  return (
    <div className="space-y-4 lg:sticky lg:top-28">
      <div className="rounded-2xl bg-empire-navy p-5 text-white shadow-lg">
        <p className="text-xs font-semibold uppercase tracking-wide text-white/60">What you spend now</p>
        <p className="mt-1 text-3xl font-extrabold">{naira(r.nowMonth)}<span className="text-base font-semibold text-white/70"> a month</span></p>
        <div className="mt-3 space-y-1 text-sm text-white/80">
          {hasGen && <Line label="Generator fuel" value={r.fuelMonth} />}
          {hasGen && <Line label="Generator servicing" value={r.serviceMonth} />}
          {hasGrid && <Line label="Grid power" value={r.gridMonth} />}
        </div>
        <p className="mt-3 rounded-lg bg-white/10 px-3 py-2 text-sm">
          That is <b className="text-empire-gold">{naira(r.nowMonth * 12)}</b> a year, and <b className="text-empire-gold">{naira(r.nowMonth * 60)}</b> over 5 years.
        </p>
      </div>

      {m && (
        <div className="rounded-2xl border-2 border-emerald-500/40 bg-white p-5 shadow-lg">
          <p className="flex items-center gap-1.5 text-xs font-semibold uppercase tracking-wide text-emerald-700"><Sun size={14} /> The package for you</p>
          <h3 className="mt-1 font-heading text-2xl font-bold text-empire-navy">{m.p.name}</h3>
          <p className="text-sm text-gray-600">
            Made for about {m.p.daily_min}–{m.p.daily_max} kWh a day; your home uses about <b>{r.need} kWh</b>{r.estimated ? ' (estimate)' : ''}.
            {m.p.panels > 0 && ` ${m.p.panels} solar panels, so the sun charges it every day.`}
          </p>
          {bedNote(m.p.name, bedrooms) && !r.tooBig && <p className="mt-1 text-sm text-gray-500">{bedNote(m.p.name, bedrooms)}</p>}
          {r.tooBig && (
            <p className="mt-2 rounded-lg bg-amber-50 px-3 py-2 text-sm text-amber-800">
              Your home needs more than our largest package. We&apos;ll design a bigger system for you after a site assessment.
            </p>
          )}

          {hasGrid && hasGen && r.gridMonth > 0 && (
            <label className="mt-3 flex items-center gap-2 text-sm text-gray-700">
              <input type="checkbox" checked={countGrid} onChange={(e) => setCountGrid(e.target.checked)} className="accent-emerald-600" />
              Also count my grid bill as saved
            </label>
          )}

          <div className="mt-3 grid grid-cols-2 gap-3">
            <Stat tone="green" label="You save about" value={m.saving > 0 ? `${naira(m.saving)}/mo` : '—'} />
            <Stat tone="green" label="Pays for itself in" value={m.payback ? `${m.payback} months` : '—'} />
          </div>
          {m.saving <= 0 && (
            <p className="mt-2 text-sm text-gray-600">Fill in what you spend on your generator or grid to see the saving.</p>
          )}
          {m.saving > 0 && (
            <div className="mt-3 rounded-xl bg-gray-50 p-3 text-sm">
              <p className="font-semibold text-empire-navy">Over 5 years</p>
              <Bar label="Keep paying as now" value={m.fiveYearsNow} max={Math.max(m.fiveYearsNow, m.fiveYearsSolar)} tone="bg-red-500" />
              <Bar label={`${m.p.name}, maintenance included`} value={m.fiveYearsSolar} max={Math.max(m.fiveYearsNow, m.fiveYearsSolar)} tone="bg-emerald-500" />
              {m.fiveYearsNow > m.fiveYearsSolar && (
                <p className="mt-2 font-semibold text-emerald-700">About {naira(Math.round((m.fiveYearsNow - m.fiveYearsSolar) / 10000) * 10000)} better off.</p>
              )}
            </div>
          )}

          <div className="mt-4 flex flex-wrap items-center gap-2">
            {showPrice ? (
              <p className="text-sm text-gray-700">Price: <b className="text-lg text-empire-navy">{naira(m.p.price)}</b> <span className="text-gray-500">{vatOff ? 'no VAT on solar equipment' : 'excl. VAT'}</span></p>
            ) : (
              <button type="button" onClick={() => setShowPrice(true)}
                className="inline-flex items-center gap-1 rounded-full border border-empire-gold/60 bg-empire-gold/10 px-3 py-1 text-xs font-semibold text-empire-gold-dark hover:bg-empire-gold/20">
                <Eye size={13} /> Show price
              </button>
            )}
          </div>

          {r.backup && r.backup.p.name !== m.p.name && (
            <p className="mt-3 rounded-lg bg-sky-50 px-3 py-2 text-sm text-sky-900">
              <b>On a budget?</b> Your grid is on long enough to charge a battery. <b>{r.backup.p.name}</b> (no panels) keeps your power on when the grid
              goes off{r.backup.payback ? ` and pays for itself in about ${r.backup.payback} months from generator savings` : ''}.
            </p>
          )}

          {!asking ? (
            <button type="button" onClick={() => setAsking(true)} className="btn-gold mt-4 w-full justify-center">
              Get this package
            </button>
          ) : (
            <AskForm pkg={r.tooBig ? 'Custom' : m.p.name} summary={summary} onCancel={() => setAsking(false)} />
          )}
        </div>
      )}
    </div>
  )
}

function AskForm({ pkg, summary, onCancel }: Readonly<{ pkg: string; summary: string; onCancel: () => void }>) {
  const [f, setF] = useState({ name: '', phone: '', location: '', email: '', website: '' })
  const [consent, setConsent] = useState(false)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [done, setDone] = useState(false)

  async function submit(e: React.FormEvent) {
    e.preventDefault()
    setError('')
    if (!consent) { setError('Please tick the box so we may contact you.'); return }
    setBusy(true)
    try {
      await api.post('/public/chat-lead', { business: 'SOLAR', via: 'calculator', ref: getRef(), packageInterest: pkg, details: summary, ...f, consent })
      setDone(true)
    } catch (err: any) {
      setError(err?.response?.data?.message || 'Could not send. Please call or chat ' + PHONE + '.')
    } finally {
      setBusy(false)
    }
  }

  if (done) return (
    <p className="mt-4 flex items-start gap-2 rounded-xl bg-emerald-50 p-3 text-sm text-emerald-800">
      <CheckCircle2 size={18} className="mt-0.5 shrink-0" />
      Thank you, {f.name.split(' ')[0]}. Our team will call you to book a site assessment and confirm the right system.
    </p>
  )
  const input = 'w-full rounded-lg border border-gray-200 bg-white px-3 py-2 text-sm'
  return (
    <form onSubmit={submit} className="mt-4 space-y-2">
      <p className="text-sm text-gray-600">Leave your details and we&apos;ll call you to book a site assessment. We&apos;ll send your figures with it.</p>
      <input required value={f.name} onChange={(e) => setF({ ...f, name: e.target.value })} placeholder="Your name" className={input} autoComplete="name" />
      <input required value={f.phone} onChange={(e) => setF({ ...f, phone: e.target.value })} placeholder="Phone (WhatsApp if possible)" inputMode="tel" className={input} autoComplete="tel" />
      <input value={f.location} onChange={(e) => setF({ ...f, location: e.target.value })} placeholder="Area and city, e.g. Gwarinpa, Abuja" className={input} />
      <input value={f.email} onChange={(e) => setF({ ...f, email: e.target.value })} placeholder="Email (optional)" type="email" className={input} autoComplete="email" />
      <input tabIndex={-1} autoComplete="off" value={f.website} onChange={(e) => setF({ ...f, website: e.target.value })} className="hidden" aria-hidden="true" name="website" />
      <label className="flex items-start gap-2 text-[11px] text-gray-600">
        <input type="checkbox" checked={consent} onChange={(e) => setConsent(e.target.checked)} className="mt-0.5 accent-empire-gold" />
        I agree that Empire International Limited may contact me about this request and keep my details for that purpose.
      </label>
      {error && <p className="text-[12px] text-red-600">{error}</p>}
      <div className="flex gap-2">
        <button type="submit" disabled={busy} className="btn-gold flex-1 justify-center py-2 text-sm"><Send size={14} /> {busy ? 'Sending…' : 'Send'}</button>
        <button type="button" onClick={onCancel} className="px-2 text-sm text-gray-500">Cancel</button>
      </div>
    </form>
  )
}

/* ---------- small pieces ---------- */

function Step({ n, icon: Icon, title, children }: Readonly<{ n: number; icon: React.ElementType; title: string; children: React.ReactNode }>) {
  return (
    <div className="rounded-2xl border border-gray-200 bg-white p-5 shadow-sm">
      <h3 className="mb-4 flex items-center gap-3 font-heading text-lg font-bold text-empire-navy">
        <span className="flex h-8 w-8 items-center justify-center rounded-full bg-empire-gold/15 text-sm text-empire-gold-dark">{n}</span>
        <Icon size={18} className="text-empire-gold-dark" /> {title}
      </h3>
      {children}
    </div>
  )
}

function Field({ label, children }: Readonly<{ label: string; children: React.ReactNode }>) {
  return (
    <div>
      <p className="mb-1.5 text-sm font-medium text-gray-700">{label}</p>
      {children}
    </div>
  )
}

function Chip({ on, onClick, children }: Readonly<{ on: boolean; onClick: () => void; children: React.ReactNode }>) {
  return (
    <button type="button" onClick={onClick} aria-pressed={on}
      className={cn('rounded-full border px-3 py-1.5 text-sm font-semibold transition-colors',
        on ? 'border-empire-navy bg-empire-navy text-white' : 'border-gray-200 bg-white text-gray-700 hover:border-empire-gold')}>
      {children}
    </button>
  )
}

function Toggle({ value, onChange, yes, no }: Readonly<{ value: boolean; onChange: (v: boolean) => void; yes: string; no: string }>) {
  return (
    <div className="flex flex-wrap gap-2">
      <Chip on={value} onClick={() => onChange(true)}>{yes}</Chip>
      <Chip on={!value} onClick={() => onChange(false)}>{no}</Chip>
    </div>
  )
}

function Money({ value, onChange, placeholder }: Readonly<{ value: string; onChange: (v: string) => void; placeholder?: string }>) {
  const shown = value === '' ? '' : Number(value.replace(/[^0-9]/g, '') || 0).toLocaleString('en-NG')
  return (
    <div className="flex items-center rounded-xl border border-gray-200 bg-white px-3 focus-within:border-empire-gold">
      <span className="text-gray-400">₦</span>
      <input inputMode="numeric" value={shown} placeholder={placeholder} onChange={(e) => onChange(e.target.value.replace(/[^0-9]/g, ''))}
        className="w-full bg-transparent px-2 py-2.5 outline-none" />
    </div>
  )
}

function Plain({ value, onChange, suffix, placeholder }: Readonly<{ value: string; onChange: (v: string) => void; suffix: string; placeholder?: string }>) {
  return (
    <div className="flex items-center rounded-xl border border-gray-200 bg-white px-3 focus-within:border-empire-gold">
      <input inputMode="decimal" value={value} placeholder={placeholder} onChange={(e) => onChange(e.target.value.replace(/[^0-9.]/g, ''))}
        className="w-full bg-transparent py-2.5 outline-none" />
      <span className="text-sm text-gray-400">{suffix}</span>
    </div>
  )
}

function Counter({ label, value, onChange, min = 0, max }: Readonly<{ label: string; value: number; onChange: (v: number) => void; min?: number; max: number }>) {
  return (
    <div className="flex items-center justify-between rounded-xl border border-gray-200 px-3 py-2">
      <span className="text-sm font-medium text-gray-700">{label}</span>
      <div className="flex items-center gap-3">
        <button type="button" aria-label={`Fewer ${label.toLowerCase()}`} onClick={() => onChange(Math.max(min, value - 1))}
          className="h-8 w-8 rounded-full border border-gray-200 text-lg leading-none text-empire-navy hover:border-empire-gold">−</button>
        <span className="w-5 text-center font-bold text-empire-navy">{value}</span>
        <button type="button" aria-label={`More ${label.toLowerCase()}`} onClick={() => onChange(Math.min(max, value + 1))}
          className="h-8 w-8 rounded-full border border-gray-200 text-lg leading-none text-empire-navy hover:border-empire-gold">+</button>
      </div>
    </div>
  )
}

function Line({ label, value }: Readonly<{ label: string; value: number }>) {
  return <p className="flex justify-between"><span>{label}</span><span className="font-semibold text-white">{naira(value)}</span></p>
}

function Stat({ label, value, tone }: Readonly<{ label: string; value: string; tone: 'green' }>) {
  return (
    <div className={cn('rounded-xl p-3', tone === 'green' && 'bg-emerald-50')}>
      <p className="text-xs font-semibold uppercase tracking-wide text-emerald-700/80">{label}</p>
      <p className="mt-0.5 text-xl font-extrabold text-emerald-700">{value}</p>
    </div>
  )
}

function Bar({ label, value, max, tone }: Readonly<{ label: string; value: number; max: number; tone: string }>) {
  return (
    <div className="mt-2">
      <p className="flex justify-between text-xs text-gray-600"><span>{label}</span><span className="font-semibold">{naira(value)}</span></p>
      <div className="mt-1 h-2.5 rounded-full bg-gray-200">
        <div className={cn('h-2.5 rounded-full', tone)} style={{ width: `${max > 0 ? Math.max(3, (value / max) * 100) : 0}%` }} />
      </div>
    </div>
  )
}
