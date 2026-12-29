'use client'
import type { UserRole } from '@/lib/types'
import { useState } from 'react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { Plus, Pencil, Trash2, X, Save, Activity, Shield, ShieldAlert, Clock, Send } from 'lucide-react'
import toast from 'react-hot-toast'
import { getAllUsers, createUser, updateUser, deleteUser, getActivityLogs, getAppLink } from '@/lib/api'
import { staffWelcomeText } from '@/lib/share'
import ShareButtons from '@/components/share/ShareButtons'
import { getAuthUser } from '@/lib/auth'
import { setAccountRole } from '@/lib/portal'
import type { User, ActivityLog } from '@/lib/types'
import { formatDate } from '@/lib/utils'
import { useRouter } from 'next/navigation'


const DEPT_LABELS: Record<string, string> = { SALES: 'Sales', FINANCE: 'Finance', OPERATIONS: 'Operations', LEGAL_HR: 'Legal, HR and Compliance', AUTOMOBILE: 'Automobile (all)', AUTO_SALES: 'Automobile Sales', AUTO_FINANCE: 'Automobile Finance', AUTO_OPERATIONS: 'Automobile Operations', ACCOUNTS: 'Accounts and Audit', SAFETY: 'Health, Safety and Environment' }
const PORTAL_LABELS: Record<string, string> = {
  CUSTOMER: 'Solar customer', MARKETER: 'Solar marketer', TECHNICIAN: 'Technician', SUPPLIER: 'Supplier',
  AUTO_CUSTOMER: 'Car buyer', AUTO_CLIENT: 'Car owner (fleet)', AUTO_VENDOR: 'Fleet operator', AUTO_MARKETER: 'Auto marketer',
  GUARANTOR: 'Guarantor',
}
const csv = (s?: string | null) => (s || '').split(/[,\s]+/).filter(Boolean)
type Form = { fullName: string; phone: string; username: string; email: string; password: string; role: UserRole; department: string; extraDepartments: string[]; manager: boolean; partyName: string; extraRoles: string[]; active: boolean }
const EMPTY: Form = { fullName: '', phone: '', username: '', email: '', password: '', role: 'ADMIN', department: '', extraDepartments: [], manager: false, partyName: '', extraRoles: [], active: true }

export default function UsersPage() {
  const router = useRouter()
  const me = getAuthUser()

  if (me?.role !== 'SUPER_ADMIN') {
    router.replace('/admin')
    return null
  }

  return <UsersContent me={me} />
}

function UsersContent({ me }: { me: any }) {
  const qc = useQueryClient()
  const [tab, setTab] = useState<'users' | 'activity'>('users')
  const [modal, setModal] = useState<{ mode: 'create' | 'edit'; user?: User } | null>(null)
  const [form, setForm] = useState<Form>(EMPTY)
  const [deleteId, setDeleteId] = useState<number | null>(null)
  const [activityPage, setActivityPage] = useState(0)
  // the welcome message to send (after creating a login, or "Send app link")
  const [welcome, setWelcome] = useState<any | null>(null)
  const [linkFor, setLinkFor] = useState<User | null>(null)
  const [newPassword, setNewPassword] = useState(false)
  const { mutate: makeLink, isPending: linking } = useMutation({
    mutationFn: () => getAppLink(linkFor!.id, newPassword),
    onSuccess: (r) => { setLinkFor(null); setWelcome(r); qc.invalidateQueries({ queryKey: ['admin-users'] }) },
    onError: (e: any) => toast.error(e?.response?.data?.message || 'Could not make the link'),
  })

  const { data: users = [] } = useQuery<User[]>({ queryKey: ['admin-users'], queryFn: getAllUsers })
  const { data: activityData } = useQuery({
    queryKey: ['activity-logs', activityPage],
    queryFn: () => getActivityLogs(activityPage, 30),
    enabled: tab === 'activity',
  })

  const { mutate: create, isPending: creating } = useMutation({
    mutationFn: createUser,
    onSuccess: (r: any) => { qc.invalidateQueries({ queryKey: ['admin-users'] }); closeModal(); toast.success('User created!'); setWelcome(r) },
    onError: (e: any) => toast.error(e?.response?.data?.message || 'Failed to create user'),
  })

  const { mutate: update, isPending: updating } = useMutation({
    mutationFn: async ({ id, data, before }: { id: number; data: object; before: string[] }) => {
      await updateUser(id, data)
      // portal roles go through Portal access, which checks the name is in that portal's tab
      for (const r of form.extraRoles.filter((x) => !before.includes(x))) await setAccountRole(id, r, true)
      for (const r of before.filter((x) => !form.extraRoles.includes(x))) await setAccountRole(id, r, false)
    },
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['admin-users'] }); closeModal(); toast.success('User updated!') },
    onError: (e: any) => { qc.invalidateQueries({ queryKey: ['admin-users'] }); toast.error(e?.response?.data?.message || 'Failed to update user') },
  })

  const { mutate: remove } = useMutation({
    mutationFn: deleteUser,
    onSuccess: (r: any) => {
      qc.invalidateQueries({ queryKey: ['admin-users'] }); setDeleteId(null)
      const gone: Record<string, number> = r?.data?.uploadsDeleted || {}
      const list = Object.entries(gone).map(([k, n]) => `${k}: ${n}`).join(', ')
      toast.success(list ? `User deleted. Uploads: ${list}` : 'User deleted', { duration: list ? 8000 : 4000 })
    },
    onError: (e: any) => toast.error(e?.response?.data?.message || 'Cannot delete this user'),
  })

  function openCreate() {
    setForm(EMPTY)
    setModal({ mode: 'create' })
  }

  function openEdit(user: User) {
    setForm({ fullName: user.fullName || '', phone: user.phone || '', username: user.username, email: user.email, password: '', role: user.role, department: user.department || '',
      extraDepartments: csv(user.extraDepartments), manager: !!user.manager, partyName: user.partyName || '', extraRoles: csv(user.extraRoles), active: user.active })
    setModal({ mode: 'edit', user })
  }

  function closeModal() { setModal(null) }

  function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (form.role === 'STAFF' && !form.department) {
      toast.error('Choose a department for this staff member')
      return
    }
    if (form.extraRoles.length && !form.partyName.trim()) {
      toast.error('Type their name as it appears in the customer or marketer tab')
      return
    }
    const { extraRoles: _r, ...rest } = form
    const staff = form.role === 'STAFF'
    const data = {
      ...rest,
      department: staff ? form.department : null,
      extraDepartments: staff ? form.extraDepartments.filter((d) => d !== form.department) : [],
      manager: staff ? form.manager : false,
      partyName: staff ? form.partyName : undefined,
      ...(!form.password ? { password: undefined } : {}),
    }
    if (modal?.mode === 'edit' && modal.user) {
      update({ id: modal.user.id, data, before: csv(modal.user.extraRoles) })
    } else {
      create(data)
    }
  }

  const busy = creating || updating
  const logs: ActivityLog[] = activityData?.content || []

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-xl font-heading font-bold text-empire-navy">User Management</h2>
        <p className="text-gray-500 text-sm mt-1">Manage admin accounts and track activity (Super Admin only)</p>
      </div>

      {/* Tabs */}
      <div className="flex gap-1 bg-gray-100 rounded-lg p-1 w-fit">
        {(['users', 'activity'] as const).map((t) => (
          <button key={t} onClick={() => setTab(t)}
            className={`px-5 py-2 rounded-md text-sm font-medium transition-colors ${
              tab === t ? 'bg-white shadow-sm text-empire-navy' : 'text-gray-500 hover:text-gray-700'
            }`}>
            {t === 'users' ? 'Admin Users' : 'Activity Log'}
          </button>
        ))}
      </div>

      {tab === 'users' && (
        <>
          <div className="flex justify-end">
            <button onClick={openCreate} className="btn-gold text-sm"><Plus size={16} /> Add User</button>
          </div>

          <div className="admin-card overflow-x-auto p-0">
            <table className="w-full text-sm">
              <thead className="bg-gray-50 border-b border-gray-100">
                <tr>
                  {['Username', 'Email', 'Role', 'Status', 'Last Login', 'Created', 'Actions'].map((h) => (
                    <th key={h} className="text-left px-4 py-3 text-xs font-semibold text-gray-500 uppercase tracking-wider">{h}</th>
                  ))}
                </tr>
              </thead>
              <tbody className="divide-y divide-gray-50">
                {users.map((user) => (
                  <tr key={user.id} className="hover:bg-gray-50">
                    <td className="px-4 py-3 font-medium text-empire-navy flex items-center gap-2">
                      <div className="w-8 h-8 bg-empire-navy rounded-full flex items-center justify-center text-empire-gold text-xs font-bold">
                        {user.username.charAt(0).toUpperCase()}
                      </div>
                      <span className="min-w-0">
                        <span className="block">{user.username}</span>
                        {(user.fullName || user.phone) && <span className="block text-xs font-normal text-gray-500">{[user.fullName, user.phone].filter(Boolean).join(' · ')}</span>}
                      </span>
                    </td>
                    <td className="px-4 py-3 text-gray-600">{user.email}</td>
                    <td className="px-4 py-3">
                      <span className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-xs font-medium ${
                        user.role === 'SUPER_ADMIN' ? 'bg-empire-gold/20 text-empire-gold' : 'bg-blue-50 text-blue-600'
                      }`}>
                        {user.role === 'SUPER_ADMIN' ? <ShieldAlert size={10} /> : <Shield size={10} />}
                        {user.role.replace('_', ' ')}
                      </span>
                      {user.role === 'STAFF' && user.department && (
                        <span className="ml-1 text-xs text-gray-500">{[user.department, ...csv(user.extraDepartments)].map((d) => DEPT_LABELS[d] || d).join(', ')}{user.manager ? ' · Manager' : ''}</span>
                      )}
                      {csv(user.extraRoles).length > 0 && (
                        <span className="block text-[11px] text-gray-500">Also: {csv(user.extraRoles).map((r) => PORTAL_LABELS[r] || r).join(', ')}</span>
                      )}
                    </td>
                    <td className="px-4 py-3">
                      <span className={`px-2 py-0.5 rounded-full text-xs font-medium ${
                        user.active ? 'bg-green-50 text-green-600' : 'bg-red-50 text-red-500'
                      }`}>
                        {user.active ? 'Active' : 'Disabled'}
                      </span>
                    </td>
                    <td className="px-4 py-3 text-gray-500">{formatDate(user.lastLoginAt)}</td>
                    <td className="px-4 py-3 text-gray-500">{formatDate(user.createdAt)}</td>
                    <td className="px-4 py-3">
                      <div className="flex gap-1">
                        {(user.role === 'STAFF' || user.role === 'ADMIN') && user.active && (
                          <button onClick={() => { setNewPassword(false); setLinkFor(user) }} title="Send the app with a sign-in link"
                            className="p-1.5 text-gray-400 hover:text-green-600 rounded transition-colors">
                            <Send size={14} />
                          </button>
                        )}
                        <button onClick={() => openEdit(user)}
                          className="p-1.5 text-gray-400 hover:text-empire-gold rounded transition-colors">
                          <Pencil size={14} />
                        </button>
                        {user.id !== me?.id && (
                          <button onClick={() => setDeleteId(user.id)}
                            className="p-1.5 text-gray-400 hover:text-red-500 rounded transition-colors">
                            <Trash2 size={14} />
                          </button>
                        )}
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </>
      )}

      {tab === 'activity' && (
        <div className="admin-card p-0 overflow-hidden">
          <table className="w-full text-sm">
            <thead className="bg-gray-50 border-b border-gray-100">
              <tr>
                {['Time', 'User', 'Action', 'Details', 'IP'].map((h) => (
                  <th key={h} className="text-left px-4 py-3 text-xs font-semibold text-gray-500 uppercase tracking-wider">{h}</th>
                ))}
              </tr>
            </thead>
            <tbody className="divide-y divide-gray-50">
              {logs.map((log) => (
                <tr key={log.id} className="hover:bg-gray-50">
                  <td className="px-4 py-3 text-gray-500 text-xs whitespace-nowrap">
                    <Clock size={10} className="inline mr-1" />
                    {formatDate(log.createdAt)}
                  </td>
                  <td className="px-4 py-3 font-medium text-empire-navy">{log.user?.username ?? '—'}</td>
                  <td className="px-4 py-3">
                    <span className={`px-2 py-0.5 rounded text-xs font-medium ${getActionColor(log.action)}`}>
                      {log.action.replace(/_/g, ' ')}
                    </span>
                  </td>
                  <td className="px-4 py-3 text-gray-600 max-w-xs truncate">{log.details}</td>
                  <td className="px-4 py-3 text-gray-400 text-xs">{log.ipAddress ?? '—'}</td>
                </tr>
              ))}
              {logs.length === 0 && (
                <tr><td colSpan={5} className="text-center py-10 text-gray-400">No activity logs</td></tr>
              )}
            </tbody>
          </table>
          {/* Pagination */}
          <div className="flex justify-between items-center px-4 py-3 border-t bg-gray-50">
            <button onClick={() => setActivityPage(Math.max(0, activityPage - 1))} disabled={activityPage === 0}
              className="text-sm text-gray-600 disabled:opacity-40 hover:text-empire-gold">← Previous</button>
            <span className="text-xs text-gray-400">Page {activityPage + 1}</span>
            <button onClick={() => setActivityPage(activityPage + 1)} disabled={!activityData?.last}
              className="text-sm text-gray-600 disabled:opacity-40 hover:text-empire-gold">Next →</button>
          </div>
        </div>
      )}

      {/* Send app link: choose whether to also give a new temporary password */}
      {linkFor && (
        <div className="fixed inset-0 z-50 flex items-start justify-center overflow-y-auto overscroll-contain bg-black/50 p-4">
          <div className="bg-white rounded-lg w-full max-w-md shadow-2xl my-auto p-5 space-y-4">
            <div className="flex items-center justify-between">
              <h3 className="font-heading font-semibold text-empire-navy">Send the app to {linkFor.username}</h3>
              <button onClick={() => setLinkFor(null)} className="text-gray-400 hover:text-gray-600"><X size={20} /></button>
            </div>
            <p className="text-sm text-gray-600">
              They get a link that signs them in and installs the app on their phone. It works once, within 7 days.
            </p>
            <label className="flex items-start gap-2 text-sm text-gray-700">
              <input type="checkbox" checked={newPassword} onChange={(e) => setNewPassword(e.target.checked)} className="mt-1" />
              <span>Also give them a new temporary password (if they forgot theirs). Their current password stops working, and they choose a new one after signing in.</span>
            </label>
            <button onClick={() => makeLink()} disabled={linking} className="btn-gold w-full justify-center">
              <Send size={15} /> {linking ? 'Making the link…' : 'Make the message'}
            </button>
          </div>
        </div>
      )}

      {/* The welcome message, ready to send */}
      {welcome && (
        <div className="fixed inset-0 z-50 flex items-start justify-center overflow-y-auto overscroll-contain bg-black/50 p-4">
          <div className="bg-white rounded-lg w-full max-w-md shadow-2xl my-auto p-5 space-y-4">
            <div className="flex items-center justify-between">
              <h3 className="font-heading font-semibold text-empire-navy">Send {welcome.username} the app</h3>
              <button onClick={() => setWelcome(null)} className="text-gray-400 hover:text-gray-600"><X size={20} /></button>
            </div>
            <p className="text-sm text-gray-600">Send this now. The link is shown only once; make a new one any time with the send button on their row.</p>
            <pre className="whitespace-pre-wrap break-words rounded bg-gray-50 p-3 text-xs text-gray-700">{staffWelcomeText(welcome)}</pre>
            <ShareButtons text={staffWelcomeText(welcome)} subject="Your Empire International Limited staff app" />
            <button onClick={() => setWelcome(null)} className="btn-navy w-full justify-center text-sm">Done</button>
          </div>
        </div>
      )}

      {/* Create/Edit Modal */}
      {modal && (
        <div className="fixed inset-0 z-50 flex items-start justify-center overflow-y-auto overscroll-contain bg-black/50 p-4">
          <div className="bg-white rounded-lg w-full max-w-md shadow-2xl my-auto">
            <div className="flex items-center justify-between p-5 border-b">
              <h3 className="font-heading font-semibold text-empire-navy">
                {modal.mode === 'create' ? 'Create Admin User' : 'Edit User'}
              </h3>
              <button onClick={closeModal} className="text-gray-400 hover:text-gray-600"><X size={20} /></button>
            </div>
            <form onSubmit={handleSubmit} autoComplete="off" className="p-5 space-y-4">
              <div>
                <label className="block text-sm font-medium text-gray-700 mb-1">Full name *</label>
                <input required={modal.mode === 'create'} value={form.fullName} name="new-user-fullname" autoComplete="off" maxLength={150}
                  onChange={(e) => setForm({ ...form, fullName: e.target.value })} placeholder="e.g. Ngozi Adaeze Okafor"
                  className="w-full border border-gray-200 rounded px-3 py-2 text-sm" />
              </div>
              <div>
                <label className="block text-sm font-medium text-gray-700 mb-1">Phone number *</label>
                <input required={modal.mode === 'create'} type="tel" inputMode="tel" value={form.phone} name="new-user-phone" autoComplete="off" maxLength={30}
                  onChange={(e) => setForm({ ...form, phone: e.target.value })} placeholder="e.g. 0803 123 4567"
                  className="w-full border border-gray-200 rounded px-3 py-2 text-sm" />
              </div>
              <div>
                <label className="block text-sm font-medium text-gray-700 mb-1">Username *</label>
                <input required value={form.username} disabled={modal.mode === 'edit'} name="new-user-username" autoComplete="off" data-lpignore="true"
                  onChange={(e) => setForm({ ...form, username: e.target.value })}
                  className="w-full border border-gray-200 rounded px-3 py-2 text-sm disabled:bg-gray-50" />
              </div>
              <div>
                <label className="block text-sm font-medium text-gray-700 mb-1">Email *</label>
                <input required type="email" value={form.email} name="new-user-email" autoComplete="off"
                  onChange={(e) => setForm({ ...form, email: e.target.value })}
                  className="w-full border border-gray-200 rounded px-3 py-2 text-sm" />
              </div>
              <div>
                <label className="block text-sm font-medium text-gray-700 mb-1">
                  Password {modal.mode === 'edit' ? '(leave blank to keep)' : '(leave blank for a temporary one)'}
                </label>
                <input type="password" value={form.password} name="new-user-password" autoComplete="new-password"
                  onChange={(e) => setForm({ ...form, password: e.target.value })}
                  className="w-full border border-gray-200 rounded px-3 py-2 text-sm" />
              </div>
              <div>
                <label className="block text-sm font-medium text-gray-700 mb-1">Role</label>
                <select value={form.role} onChange={(e) => setForm({ ...form, role: e.target.value as any })}
                  className="w-full border border-gray-200 rounded px-3 py-2 text-sm bg-white">
                  <option value="STAFF">Staff (department app)</option>
                  <option value="ADMIN">Admin</option>
                  <option value="SUPER_ADMIN">Super Admin</option>
                </select>
              </div>
              {form.role === 'STAFF' && (
                <div>
                  <label className="block text-sm font-medium text-gray-700 mb-1">Department</label>
                  <select required value={form.department} onChange={(e) => setForm({ ...form, department: e.target.value })}
                    className="w-full border border-gray-200 rounded px-3 py-2 text-sm bg-white">
                    <option value="">Choose…</option>
                    <option value="SALES">Sales</option>
                    <option value="FINANCE">Finance</option>
                    <option value="OPERATIONS">Operations and warehouse</option>
                    <option value="LEGAL_HR">Legal, HR and Compliance</option>
                    <option value="SAFETY">Health, Safety and Environment (both businesses)</option>
                    <option value="ACCOUNTS">Accounts and Audit</option>
                    <option value="AUTO_SALES">Automobile Sales</option>
                    <option value="AUTO_FINANCE">Automobile Finance</option>
                    <option value="AUTO_OPERATIONS">Automobile Operations</option>
                    <option value="AUTOMOBILE">Automobile (all departments)</option>
                  </select>
                  <p className="text-xs text-gray-500 mt-1">Staff see only their department&apos;s tabs, as set in the department workbooks.</p>
                  <label className="block text-sm font-medium text-gray-700 mt-3 mb-1">Also works in</label>
                  <div className="grid grid-cols-2 gap-1">
                    {Object.entries(DEPT_LABELS).filter(([d]) => d !== form.department).map(([d, l]) => (
                      <label key={d} className="flex items-center gap-2 text-sm text-gray-700">
                        <input type="checkbox" className="accent-empire-gold" checked={form.extraDepartments.includes(d)}
                          onChange={(e) => setForm({ ...form, extraDepartments: e.target.checked ? [...form.extraDepartments, d] : form.extraDepartments.filter((x) => x !== d) })} />
                        {l}
                      </label>
                    ))}
                  </div>
                  <p className="text-xs text-gray-500 mt-1">They get the tabs of every department ticked, in Solar and in Automobile.</p>
                  <label className="flex items-center gap-2 text-sm font-medium text-gray-700 mt-3">
                    <input type="checkbox" className="accent-empire-gold" checked={form.manager}
                      onChange={(e) => setForm({ ...form, manager: e.target.checked })} />
                    Manager
                  </label>
                  <p className="text-xs text-gray-500 mt-1">Managers approve cash and UBA payments, reversals and keeping a customer&apos;s power on, and send codes to the shutdown boxes, like Finance. They get the Payments and Shutdown boxes tabs and are told when a payment waits for approval.</p>
                </div>
              )}
              {form.role === 'STAFF' && modal.mode === 'edit' && (
                <div className="border-t border-gray-100 pt-3">
                  <label className="block text-sm font-medium text-gray-700 mb-1">Also a customer, marketer …</label>
                  <input value={form.partyName} onChange={(e) => setForm({ ...form, partyName: e.target.value })}
                    placeholder="Their name exactly as in the Customers or Marketers tab"
                    className="w-full border border-gray-200 rounded px-3 py-2 text-sm" />
                  <div className="grid grid-cols-2 gap-1 mt-2">
                    {Object.entries(PORTAL_LABELS).map(([r, l]) => (
                      <label key={r} className="flex items-center gap-2 text-sm text-gray-700">
                        <input type="checkbox" className="accent-empire-gold" checked={form.extraRoles.includes(r)}
                          onChange={(e) => setForm({ ...form, extraRoles: e.target.checked ? [...form.extraRoles, r] : form.extraRoles.filter((x) => x !== r) })} />
                        {l}
                      </label>
                    ))}
                  </div>
                  <p className="text-xs text-gray-500 mt-1">They then see &quot;My portal&quot; in the staff app, with the same username and password.</p>
                </div>
              )}
              {modal.mode === 'edit' && (
                <div className="flex items-center gap-3">
                  <input type="checkbox" id="active-chk" checked={form.active}
                    onChange={(e) => setForm({ ...form, active: e.target.checked })}
                    className="w-4 h-4 accent-empire-gold" />
                  <label htmlFor="active-chk" className="text-sm font-medium text-gray-700">Account Active</label>
                </div>
              )}
              <div className="flex justify-end gap-3 pt-2">
                <button type="button" onClick={closeModal} className="btn-outline-gold text-sm px-4 py-2">Cancel</button>
                <button type="submit" disabled={busy} className="btn-gold text-sm px-4 py-2">
                  <Save size={14} /> {busy ? 'Saving...' : 'Save'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Delete confirm */}
      {deleteId && (
        <div className="fixed inset-0 z-50 flex items-start justify-center overflow-y-auto overscroll-contain bg-black/50 p-4">
          <div className="bg-white rounded-lg p-6 max-w-sm w-full shadow-2xl">
            <h3 className="font-heading font-semibold text-empire-navy mb-2">Delete User</h3>
            <p className="text-gray-600 text-sm mb-6">This permanently deletes this login and everything it uploaded (pictures, documents, photos, voice clips), its notices and its saved signature. Pictures still used on the website are kept. Its activity history, portal forms and messages are kept for staff, so a new login with the same username sees none of them.</p>
            <div className="flex gap-3">
              <button onClick={() => setDeleteId(null)} className="flex-1 btn-outline-gold text-sm py-2">Cancel</button>
              <button onClick={() => remove(deleteId)} className="flex-1 bg-red-600 text-white rounded-sm py-2 text-sm font-medium hover:bg-red-700">Delete</button>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}

function getActionColor(action: string): string {
  if (action.includes('LOGIN')) return 'bg-green-50 text-green-600'
  if (action.includes('DELETE')) return 'bg-red-50 text-red-500'
  if (action.includes('CREATE')) return 'bg-blue-50 text-blue-600'
  if (action.includes('UPDATE')) return 'bg-yellow-50 text-yellow-600'
  return 'bg-gray-50 text-gray-600'
}
