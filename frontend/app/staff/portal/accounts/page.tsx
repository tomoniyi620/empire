'use client'
import { useMemo, useState } from 'react'
import Link from 'next/link'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft } from 'lucide-react'
import ShareButtons from '@/components/share/ShareButtons'
import toast from 'react-hot-toast'
import { errorMessage, fmtDate } from '@/lib/ops'
import { accountAppLink, combineAccounts, combinedMessage, createAccount, getAccounts, loginMessage, resetAccount, separateAccount, setAccountActive, setAccountRole, ROLE_LABEL, type PortalAccount } from '@/lib/portal'
import { getAuthUser } from '@/lib/auth'
import { isAutoRole, useAppBase, usePortalRoleFilter } from '@/lib/appBase'
import { shareOrigin } from '@/lib/site'

const PARTY_TAB: Record<string, string> = {
  CUSTOMER: 'Customers', TECHNICIAN: 'Technicians', SUPPLIER: 'Suppliers', MARKETER: 'Marketers',
  AUTO_CUSTOMER: 'Automobile Customers', AUTO_CLIENT: 'Automobile Clients', AUTO_VENDOR: 'Automobile Vendors', AUTO_MARKETER: 'Automobile Marketers',
  GUARANTOR: 'Guarantors',
}

export default function PortalAccounts() {
  const qc = useQueryClient()
  const { data, isLoading, isError } = useQuery({ queryKey: ['portal-accounts'], queryFn: getAccounts })
  const [role, setRole] = useState('')
  const [name, setName] = useState('')
  const [busy, setBusy] = useState(false)
  const [issued, setIssued] = useState<PortalAccount | null>(null)
  const [filter, setFilter] = useState('')
  const [combined, setCombined] = useState<PortalAccount | null>(null)
  const [keepFor, setKeepFor] = useState<Record<string, number>>({})
  /** Adding a portal whose tab spells the person's name differently: choose the name there. */
  const [picking, setPicking] = useState<{ id: number; role: string; name: string } | null>(null)

  const base = useAppBase()
  const mineRole = usePortalRoleFilter()
  const roles = (data?.roles || []).filter((r) => mineRole(r))
  const rolesOf = (a: PortalAccount) => (a.roles?.length ? a.roles : [a.role])
  const accounts = useMemo(() => (data?.accounts || []).filter((a) => rolesOf(a).some((r) => mineRole(r))), [data, base]) // eslint-disable-line react-hooks/exhaustive-deps
  const allRoles = data?.roles || []
  const allAccounts = data?.accounts || []
  const here = base === '/auto'
  /** Label for a portal, saying the business when it is the other one. */
  const roleName = (r: string) => (ROLE_LABEL[r] || r) + (isAutoRole(r) !== here ? (isAutoRole(r) ? ' (Automobile)' : ' (Solar)') : '')
  const namesOf = (a: PortalAccount) => [a.partyName, ...Object.values(a.names || {}), ...Object.values(a.extraNames || {}).flat()].filter(Boolean).map((n) => n.trim().toLowerCase())
  const activeRole = role || roles[0] || ''
  const taken = useMemo(() => new Set(accounts.filter((a) => rolesOf(a).includes(activeRole)).map((a) => a.partyName.toLowerCase())), [accounts, activeRole])
  const names = (data?.names?.[activeRole] || []).filter((n) => !taken.has(n.toLowerCase()))

  async function create(e: React.FormEvent) {
    e.preventDefault()
    if (!activeRole || !name) return
    setBusy(true)
    try {
      const a = await createAccount(activeRole, name)
      setIssued(a)
      setName('')
      qc.invalidateQueries({ queryKey: ['portal-accounts'] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not create the login'))
    } finally {
      setBusy(false)
    }
  }

  const superAdmin = getAuthUser()?.role === 'SUPER_ADMIN'

  /** Super admin: a role leaves this login and gets its own login again (the undo of combining). */
  async function separate(a: PortalAccount, r: string, name?: string) {
    const nm = name || a.names?.[r] || a.partyName
    const what = name ? `${nm} (${roleName(r)})` : `${roleName(r)} (${nm})`
    const goes = name ? `the forms sent as ${nm}` : `the forms sent as ${roleName(r)}`
    if (!window.confirm(`Separate ${what} from ${a.username}?\n\nIt gets its own login with a new temporary password, and ${goes} go with it. ${a.username} keeps the rest.`)) return
    setBusy(true)
    try {
      const out = await separateAccount(a.id, r, name)
      setIssued(out)
      toast.success(out.restored ? `${out.username} is back as its own login` : `New login ${out.username} for ${nm}`)
      qc.invalidateQueries({ queryKey: ['portal-accounts'] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not separate the login'))
    } finally {
      setBusy(false)
    }
  }

  async function sendApp(a: PortalAccount) {
    try {
      setIssued(await accountAppLink(a.id))
      window.scrollTo({ top: 0, behavior: 'smooth' })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not make the link'))
    }
  }

  async function reset(a: PortalAccount) {
    if (!window.confirm(`Give ${a.partyName} a new temporary password? Their old password stops working.`)) return
    try {
      setIssued(await resetAccount(a.id))
      qc.invalidateQueries({ queryKey: ['portal-accounts'] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not reset'))
    }
  }

  /** One login for a person in several roles: a marketer who buys a system, a technician who refers clients. */
  async function changeRole(a: PortalAccount, r: string, add: boolean, name?: string) {
    if (!add && !window.confirm(`Take the ${roleName(r)} portal off ${a.partyName}'s login?`)) return
    if (add && !name) {
      // their name must be in that portal's tab; if it is spelled differently there, choose it
      const tab = data?.names?.[r] || []
      if (!tab.some((n) => n.trim().toLowerCase() === a.partyName.trim().toLowerCase())) {
        if (!tab.length) { toast.error(`Add them to the ${PARTY_TAB[r] || 'matching'} tab first`); return }
        setPicking({ id: a.id, role: r, name: '' })
        return
      }
    }
    try {
      await setAccountRole(a.id, r, add, name)
      toast.success(add ? `${a.partyName} can now also use the ${roleName(r)} portal` : 'Role taken off')
      setPicking(null)
      qc.invalidateQueries({ queryKey: ['portal-accounts'] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not change the roles'))
    }
  }

  /** Combine another login into this one: the person signs in with this one only. */
  async function linkTo(a: PortalAccount, otherId: number) {
    const o = allAccounts.find((x) => x.id === otherId)
    if (!o) return
    const sameName = namesOf(a).some((n) => namesOf(o).includes(n))
    const sharedRole = rolesOf(a).some((r) => rolesOf(o).includes(r))
    const text = `Combine ${o.username} (${o.partyName}) into ${a.username} (${a.partyName})?\n\n`
      + (sameName ? '' : sharedRole
        ? `The names are different in the same portal. ${a.username} will have both names (${a.partyName} and ${o.partyName}) and switch between them in the portal. You can separate them again later.\n\n`
        : 'The names are different. Only do this if they are the same person.\n\n')
      + `${o.username} will stop working. Its portals, forms, documents, messages and payment proofs move to ${a.username}.`
    if (!window.confirm(text)) return
    setBusy(true)
    try {
      const result = await combineAccounts(a.id, o.id, true)
      setCombined({ ...result, combinedFrom: o.username })
      toast.success(`${a.partyName} now has one login`)
    } catch (err) {
      toast.error(errorMessage(err, 'Could not combine the logins'))
    } finally {
      setBusy(false)
      qc.invalidateQueries({ queryKey: ['portal-accounts'] })
    }
  }

  // the same person with more than one login (one per portal): offer to combine them into one sign-in
  const sameName = useMemo(() => {
    // across Solar and Automobile, matching any of a login's names
    const groups: PortalAccount[][] = []
    for (const a of allAccounts) {
      if (!a.active || !a.partyName) continue
      const g = groups.find((x) => x.some((b) => namesOf(b).some((n) => namesOf(a).includes(n))))
      if (g) g.push(a); else groups.push([a])
    }
    return groups.filter((g) => g.length > 1 && g.some((a) => accounts.includes(a)))
  }, [allAccounts, accounts]) // eslint-disable-line react-hooks/exhaustive-deps

  /** The login to keep: the one chosen, else the one signed into most recently. */
  function keeperOf(g: PortalAccount[]) {
    const chosen = g.find((a) => a.id === keepFor[g[0].partyName.toLowerCase()])
    if (chosen) return chosen
    return [...g].sort((x, y) => (y.lastLogin || '').localeCompare(x.lastLogin || ''))[0]
  }

  async function combine(g: PortalAccount[]) {
    const keep = keeperOf(g)
    const others = g.filter((a) => a.id !== keep.id)
    if (!window.confirm(`Combine ${g.length} logins for ${keep.partyName} into ${keep.username}?\n\n`
      + `${others.map((o) => o.username).join(', ')} will stop working. Their forms, documents, messages and payment proofs move to ${keep.username}.`)) return
    setBusy(true)
    try {
      let result: PortalAccount = keep
      for (const o of others) result = await combineAccounts(keep.id, o.id)
      setCombined({ ...result, combinedFrom: others.map((o) => o.username).join(' and ') })
      toast.success(`${keep.partyName} now has one login`)
      qc.invalidateQueries({ queryKey: ['portal-accounts'] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not combine the logins'))
      qc.invalidateQueries({ queryKey: ['portal-accounts'] })
    } finally {
      setBusy(false)
    }
  }

  async function toggle(a: PortalAccount) {
    try {
      await setAccountActive(a.id, !a.active)
      toast.success(a.active ? 'Login switched off' : 'Login switched on')
      qc.invalidateQueries({ queryKey: ['portal-accounts'] })
    } catch (err) {
      toast.error(errorMessage(err, 'Could not change'))
    }
  }

  const msg = issued ? loginMessage(issued, shareOrigin()) : ''
  const combinedMsg = combined ? combinedMessage(combined, shareOrigin()) : ''
  const field = 'w-full border border-gray-200 rounded-md px-3 py-2.5 text-sm bg-white'
  const list = accounts.filter((a) => !filter || rolesOf(a).includes(filter))

  return (
    <div className="space-y-4">
      <div className="flex items-center gap-2">
        <Link href={`${base}/portal/`} aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={20} /></Link>
        <div>
          <h1 className="font-heading text-lg font-semibold text-empire-navy">Portal logins</h1>
          <p className="text-[11px] text-gray-500">{base === '/auto'
            ? 'Automobile: car buyers, fleet clients (car owners) and fleet operators (vendors)'
            : 'Sales: customers and marketers · Finance: customers · Operations: technicians and suppliers'}</p>
        </div>
      </div>

      {isLoading && <p className="text-sm text-gray-500">Loading…</p>}
      {isError && <p className="text-sm text-red-600">Could not load logins.</p>}
      {data && roles.length === 0 && <p className="text-sm text-gray-600">Your department does not manage portal logins.</p>}

      {issued && (
        <section className="bg-green-50 border border-green-200 rounded-lg p-3 space-y-2">
          <div className="text-sm font-medium text-green-800">Login ready for {issued.partyName}</div>
          <pre className="text-xs whitespace-pre-wrap bg-white border border-green-100 rounded p-2">{msg}</pre>
          <p className="text-[11px] text-green-800">{issued.tempPassword ? 'This password is shown only once. Send it now by WhatsApp, SMS or email; they will choose their own when they sign in.' : 'Send it now by WhatsApp, SMS or email. The link signs them in and installs the app; their password stays the same.'}</p>
          <ShareButtons text={msg} subject="Your Empire International Limited portal login" compact />
          <button onClick={() => setIssued(null)} className="text-sm text-gray-600 underline">Done</button>
        </section>
      )}

      {combined && (
        <section className="bg-green-50 border border-green-200 rounded-lg p-3 space-y-2">
          <div className="text-sm font-medium text-green-800">{combined.partyName} now has one login: {combined.username}</div>
          <pre className="text-xs whitespace-pre-wrap bg-white border border-green-100 rounded p-2">{combinedMsg}</pre>
          <p className="text-[11px] text-green-800">Let them know. If they do not remember the password for {combined.username}, press New password on their login below.</p>
          <ShareButtons text={combinedMsg} subject="Your Empire International Limited login" compact />
          <button onClick={() => setCombined(null)} className="text-sm text-gray-600 underline">Done</button>
        </section>
      )}

      {sameName.length > 0 && (
        <section className="bg-amber-50 border border-amber-200 rounded-lg p-3 space-y-3">
          <div>
            <h2 className="text-sm font-semibold text-amber-900">One sign-in for each person</h2>
            <p className="text-[11px] text-amber-800">These people have a separate login for each portal. Combine them so they sign in once and switch portals with tabs.</p>
          </div>
          {sameName.map((g) => {
            const keep = keeperOf(g)
            return (
              <div key={g[0].partyName} className="bg-white rounded-md border border-amber-100 p-2.5 space-y-2">
                <div className="text-sm text-empire-navy">{g[0].partyName}</div>
                <div className="flex flex-col gap-1">
                  {g.map((a) => (
                    <label key={a.id} className="flex items-center gap-2 text-[12px] text-gray-700">
                      <input type="radio" name={`keep-${g[0].partyName}`} checked={keep.id === a.id}
                        onChange={() => setKeepFor({ ...keepFor, [g[0].partyName.toLowerCase()]: a.id })} />
                      <span>Keep <b>{a.username}</b> · {rolesOf(a).map(roleName).join(' + ')} · {a.mustChangePassword ? 'not signed in yet' : a.lastLogin ? `last in ${fmtDate(a.lastLogin)}` : 'active'}</span>
                    </label>
                  ))}
                </div>
                <button onClick={() => combine(g)} disabled={busy} className="btn-navy w-full py-2 text-sm">
                  {busy ? 'Combining…' : `Combine into ${keep.username}`}
                </button>
              </div>
            )
          })}
          <p className="text-[11px] text-amber-800">Same person but the name is spelled differently in two tabs? Make the names match in the tabs and they will show here.</p>
        </section>
      )}

      {roles.length > 0 && (
        <form onSubmit={create} className="bg-white rounded-lg border border-gray-100 p-3 space-y-3">
          <h2 className="text-sm font-semibold text-empire-navy">Create a login</h2>
          <div className="grid grid-cols-2 gap-3">
            <select value={activeRole} onChange={(e) => { setRole(e.target.value); setName('') }} className={field}>
              {roles.map((r) => <option key={r} value={r}>{ROLE_LABEL[r]}</option>)}
            </select>
            <select value={name} onChange={(e) => setName(e.target.value)} className={field} required>
              <option value="">Choose…</option>
              {names.map((n) => <option key={n} value={n}>{n}</option>)}
            </select>
          </div>
          <p className="text-[11px] text-gray-500">
            The name list comes from the {PARTY_TAB[activeRole] || 'matching'} tab. Add them there first if they are missing.
          </p>
          <button type="submit" disabled={busy || !name} className="btn-gold w-full py-2.5 text-sm">{busy ? 'Creating…' : 'Create login'}</button>
        </form>
      )}

      {accounts.length > 0 && (
        <section className="space-y-2">
          <div className="flex gap-1.5 flex-wrap">
            {['', ...roles].map((r) => (
              <button key={r || 'all'} onClick={() => setFilter(r)}
                className={`text-xs rounded-full border px-3 py-1 ${filter === r ? 'bg-empire-navy text-white border-empire-navy' : 'bg-white border-gray-200 text-gray-600'}`}>
                {r ? ROLE_LABEL[r] : 'All'}
              </button>
            ))}
          </div>
          <ul className="bg-white rounded-lg border border-gray-100 divide-y divide-gray-100">
            {list.map((a) => (
              <li key={a.id} className="px-3 py-2.5">
                <div className="flex items-start justify-between gap-2">
                  <div className="min-w-0">
                    <div className={`text-sm ${a.active ? 'text-empire-navy' : 'text-gray-400 line-through'}`}>{a.partyName}</div>
                    <div className="text-[11px] text-gray-500">
                      {rolesOf(a).map((r) => roleName(r) + (a.names?.[r] ? ` as "${a.names[r]}"` : '') + (a.extraNames?.[r]?.length ? ` and "${a.extraNames[r].join('", "')}"` : '')).join(' + ')} · {a.username} · {a.mustChangePassword ? 'not signed in yet' : a.lastLogin ? `last in ${fmtDate(a.lastLogin)}` : 'active'}
                    </div>
                  </div>
                  <div className="flex gap-1 shrink-0">
                    {a.active && <button onClick={() => sendApp(a)} className="text-xs border border-green-200 text-green-800 rounded px-2 py-1">Send app</button>}
                    <button onClick={() => reset(a)} className="text-xs border border-gray-200 rounded px-2 py-1">New password</button>
                    <button onClick={() => toggle(a)} className="text-xs border border-gray-200 rounded px-2 py-1">{a.active ? 'Switch off' : 'Switch on'}</button>
                  </div>
                </div>
                <div className="mt-1.5 flex flex-wrap items-center gap-1.5">
                  {rolesOf(a).filter((r) => r !== a.role && allRoles.includes(r)).map((r) => (
                    <button key={r} onClick={() => changeRole(a, r, false)}
                      className="text-[11px] rounded-full bg-gray-100 px-2 py-0.5 text-gray-600 hover:bg-red-50 hover:text-red-600">{roleName(r)} ×</button>
                  ))}
                  {superAdmin && rolesOf(a).filter((r) => r !== a.role).map((r) => (
                    <button key={`sep-${r}`} onClick={() => separate(a, r)} disabled={busy}
                      className="text-[11px] rounded-full border border-empire-gold/50 bg-empire-gold/10 px-2 py-0.5 text-empire-navy">Separate {roleName(r)}</button>
                  ))}
                  {superAdmin && Object.entries(a.extraNames || {}).flatMap(([r, ns]) => ns.map((n) => (
                    <button key={`sepn-${r}-${n}`} onClick={() => separate(a, r, n)} disabled={busy}
                      className="text-[11px] rounded-full border border-empire-gold/50 bg-empire-gold/10 px-2 py-0.5 text-empire-navy">Separate {n}</button>
                  )))}
                  {allRoles.some((r) => !rolesOf(a).includes(r)) && (
                    <select value="" onChange={(e) => e.target.value && changeRole(a, e.target.value, true)}
                      className="text-[11px] border border-gray-200 rounded px-1.5 py-0.5 bg-white text-gray-600">
                      <option value="">+ Add role…</option>
                      {[...allRoles].sort((x, y) => Number(isAutoRole(x) !== here) - Number(isAutoRole(y) !== here))
                        .filter((r) => !rolesOf(a).includes(r)).map((r) => <option key={r} value={r}>{roleName(r)}</option>)}
                    </select>
                  )}
                  {a.active && allAccounts.some((o) => o.id !== a.id && o.active) && (
                    <select value="" disabled={busy} onChange={(e) => e.target.value && linkTo(a, Number(e.target.value))}
                      className="text-[11px] border border-gray-200 rounded px-1.5 py-0.5 bg-white text-gray-600 max-w-[11rem]">
                      <option value="">Link to another login…</option>
                      {allAccounts.filter((o) => o.id !== a.id && o.active).map((o) => (
                        <option key={o.id} value={o.id}>{o.partyName} · {rolesOf(o).map(roleName).join(' + ')} · {o.username}</option>
                      ))}
                    </select>
                  )}
                </div>
                {picking?.id === a.id && (
                  <div className="mt-2 rounded-md border border-amber-200 bg-amber-50 p-2 space-y-2">
                    <p className="text-[11px] text-amber-900">
                      {a.partyName} is not in the {PARTY_TAB[picking.role] || 'matching'} tab under that name. Choose their name there:
                    </p>
                    <select value={picking.name} onChange={(e) => setPicking({ ...picking, name: e.target.value })}
                      className="w-full border border-gray-200 rounded px-2 py-1.5 text-sm bg-white">
                      <option value="">Choose…</option>
                      {(data?.names?.[picking.role] || []).map((n) => <option key={n} value={n}>{n}</option>)}
                    </select>
                    <div className="flex gap-2">
                      <button disabled={!picking.name} onClick={() => changeRole(a, picking.role, true, picking.name)}
                        className="btn-navy text-xs px-3 py-1.5">Add {roleName(picking.role)}</button>
                      <button onClick={() => setPicking(null)} className="text-xs text-gray-600 px-2">Cancel</button>
                    </div>
                  </div>
                )}
              </li>
            ))}
          </ul>
        </section>
      )}
    </div>
  )
}
