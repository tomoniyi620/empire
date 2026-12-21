'use client'
import { fmtMoney, type RunningCosts } from '@/lib/ops'

/**
 * "What you spend on power now": the customer's generator (fuel and servicing) and grid bill against the solar
 * system, with how soon it pays for itself. Shown on the printed quote and in the custom quote builder.
 */
export default function RunningCostsBox({ rc, compact = false }: { rc?: RunningCosts | null; compact?: boolean }) {
  if (!rc?.available || !rc.generator || !rc.solar) return null
  const g = rc.generator
  const years = rc.payback_months ? (rc.payback_months / 12) : 0
  const cell = 'px-2 py-1 border-b border-gray-200'
  return (
    <div className={`break-inside-avoid border border-empire-gold/60 rounded-md p-3 ${compact ? 'bg-empire-gold/5' : 'mb-4'}`}>
      <p className="font-semibold text-empire-navy mb-1 text-sm">WHAT YOU SPEND ON POWER NOW, AND WHAT SOLAR SAVES</p>
      <table className="w-full text-xs">
        <thead>
          <tr className="text-gray-600 text-left">
            <th className={cell}></th><th className={`${cell} text-right`}>Per month</th><th className={`${cell} text-right`}>Over 5 years</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <td className={cell}>{g.label}<span className="block text-[10px] text-gray-500">Fuel {fmtMoney(g.fuel_month)} + servicing {fmtMoney(g.service_month)}</span></td>
            <td className={`${cell} text-right`}>{fmtMoney(g.month)}</td><td className={`${cell} text-right`}>{fmtMoney(g.five_years)}</td>
          </tr>
          {rc.grid && (
            <tr>
              <td className={cell}>{rc.grid.label}</td>
              <td className={`${cell} text-right`}>{fmtMoney(rc.grid.month)}</td><td className={`${cell} text-right`}>{fmtMoney(rc.grid.five_years)}</td>
            </tr>
          )}
          <tr>
            <td className={cell}>{rc.solar.label}<span className="block text-[10px] text-gray-500">No fuel{rc.solar.upkeep_month > 0 ? `; maintenance about ${fmtMoney(rc.solar.upkeep_month)} a month` : ''}</span></td>
            <td className={`${cell} text-right`}>{rc.solar.upkeep_month > 0 ? fmtMoney(rc.solar.upkeep_month) : '₦0 fuel'}</td>
            <td className={`${cell} text-right`}>{fmtMoney(rc.solar.price)} once</td>
          </tr>
        </tbody>
      </table>
      {rc.payback_months ? (
        <p className="mt-2 text-sm text-empire-navy">
          <b>Pays for itself in about {rc.payback_months} months{years >= 1 ? ` (${years.toFixed(1)} years)` : ''}</b>
          {rc.five_year_saving && rc.five_year_saving > 0 ? <> · saves about <b>{fmtMoney(rc.five_year_saving)}</b> on generator costs over 5 years</> : null}
          {rc.grid ? ', and cuts your grid bill.' : '.'}
        </p>
      ) : null}
      {rc.basis && <p className="mt-1 text-[10px] text-gray-500">{rc.basis}</p>}
    </div>
  )
}
