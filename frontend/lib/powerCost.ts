import type { GeneratorVsSolar } from '@/lib/api'

/*
 * Generator-versus-solar sums shared by the website's cost calculator and the guided chat, so both give the same
 * answer. Same estimates as on quotes (backend RunningCosts.java).
 */

export type Pkg = NonNullable<GeneratorVsSolar['catalogue']>[number]

export const DAYS = 30.4
export const naira = (n: number) => `₦${Math.round(n).toLocaleString('en-NG')}`

/** Rough daily energy (kWh) for the things in a home; the site assessment measures the real figure. */
export const USE = { basePerHome: 1, perBedroom: 0.8, fridge: 1.2, freezer: 1.8, ac: 4, pump: 1, kitchen: 1 }

export function dailyKwh(h: { bedrooms: number; fridges: number; freezers: number; acs: number; pump?: boolean; kitchen?: boolean }) {
  const kwh = USE.basePerHome + USE.perBedroom * h.bedrooms + USE.fridge * h.fridges + USE.freezer * h.freezers + USE.ac * h.acs
    + (h.pump ? USE.pump : 0) + (h.kitchen ? USE.kitchen : 0)
  return Math.round(kwh * 10) / 10
}

/** Litres an hour for a generator of that size. */
export const litresPerHour = (kva: number, diesel: boolean) => (diesel ? Math.max(1, 0.22 * kva) : Math.max(0.6, 0.3 * kva))

/** Fuel a month for a generator run `hours` a day at `fuelPrice` a litre. */
export const fuelMonth = (kva: number, diesel: boolean, hours: number, fuelPrice: number) =>
  round100(litresPerHour(kva, diesel) * Math.min(24, hours) * DAYS * fuelPrice)

/** To the nearest ₦100, as on quotes. */
export const round100 = (n: number) => Math.round(n / 100) * 100

/**
 * When the home has more bedrooms than the package's name says ("Standard (2 bed)" for a 3-bed home): a sentence
 * saying packages are sized by power use, not bedrooms. Empty otherwise.
 */
export function bedNote(pkgName: string, bedrooms: number) {
  const n = Number(/\((\d+) bed\)/.exec(pkgName)?.[1] ?? 0)
  return n > 0 && bedrooms > n
    ? `The name says ${n} bed, but packages are sized by the power a home uses, not its bedrooms, and yours fits this one.` : ''
}

/** The smallest solar package (with panels) made for that daily use; the largest, with tooBig, when none is. */
export function solarFor(catalogue: Pkg[], need: number) {
  const solar = catalogue.filter((p) => p.panels > 0)
  const fit = solar.find((p) => p.daily_max >= need)
  return { pkg: fit ?? solar[solar.length - 1], tooBig: !fit && solar.length > 0 }
}

/** The cheapest battery-backup package (no panels) for that daily use. Only worth it where the grid is on 12+ hours. */
export const backupFor = (catalogue: Pkg[], need: number) => catalogue.filter((p) => p.panels === 0).find((p) => p.daily_max >= need)

/** What a package saves against `spendMonth` (what goes away), its payback and the 5-year sums. */
export function plan(p: Pkg, spendMonth: number) {
  const upkeep = round100(p.maint_year / 12)
  const saving = round100(spendMonth - upkeep)
  return {
    p, upkeep, saving,
    payback: saving > 0 ? Math.round(p.price / saving) : null,
    fiveYearsNow: spendMonth * 60,
    fiveYearsSolar: p.price + upkeep * 60,
  }
}
export type Plan = ReturnType<typeof plan>
