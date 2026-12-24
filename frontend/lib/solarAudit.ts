/** The existing-system audit on a site assessment, as label/value lines for the office view and the printed report. */
export function auditLines(json: any): [string, string][] {
  let a: any = null
  try { a = typeof json === 'string' ? (json ? JSON.parse(json) : null) : json } catch { a = null }
  if (!a || typeof a !== 'object') return []
  const j = (...p: any[]) => p.filter((x) => x !== undefined && x !== null && String(x).trim() !== '').join(' ')
  const inv = a.inverter || {}, b = a.batteries || {}, p = a.panels || {}, r = a.readings || {}, s = a.safety || {}
  const out: [string, string][] = []
  const add = (k: string, v: string) => { if (v && v.trim()) out.push([k, v.trim()]) }
  add('Installed', j(a.installed_by && `by ${a.installed_by}`, a.installed_year && `in ${a.installed_year}`))
  add('Inverter', j(inv.make, inv.model, inv.kva && `${inv.kva} kVA`, inv.type && `(${inv.type})`, inv.status && `· ${inv.status}`, inv.serial && `· serial ${inv.serial}`))
  add('Batteries', j(b.count && `${b.count} ×`, b.make, b.type, b.volts && `${b.volts} V`, b.ah && `${b.ah} Ah`, b.bank_volts && `· ${b.bank_volts} V bank`,
    b.age_years && `· ${b.age_years} years old`, b.health && `· ${b.health}`))
  add('Panels', j(p.count && `${p.count} ×`, p.make, p.watts && `${p.watts} W`, p.condition && `· ${p.condition}`))
  add('Readings', j(r.battery_pct && `battery ${r.battery_pct}%`, r.battery_v && `${r.battery_v} V`, r.load_w && `· load ${r.load_w} W`,
    r.pv_w && `· solar ${r.pv_w} W`, r.daily_kwh && `· ${r.daily_kwh} kWh today`))
  const names: Record<string, string> = { dc_isolator: 'DC isolator', ac_breaker: 'AC breaker', surge: 'Surge protection', earth: 'Earthing', cables: 'Cables' }
  add('Safety', Object.entries(names).filter(([k]) => s[k]).map(([k, l]) => `${l}: ${s[k]}`).join(', '))
  add('Customer says', a.problems || '')
  add('Recommendation', a.recommendation || '')
  return out
}
