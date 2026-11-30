'use client'
import { useState } from 'react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { Plus, Pencil, Trash2, X, Save, Activity, Shield, ShieldAlert, Clock } from 'lucide-react'
import toast from 'react-hot-toast'
import { getAllUsers, createUser, updateUser, deleteUser, getActivityLogs } from '@/lib/api'
import { getAuthUser } from '@/lib/auth'
import type { User, ActivityLog } from '@/lib/types'
import { formatDate } from '@/lib/utils'
import { useRouter } from 'next/navigation'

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
  const [form, setForm] = useState({ username: '', email: '', password: '', role: 'ADMIN' as 'ADMIN' | 'SUPER_ADMIN', active: true })
  const [deleteId, setDeleteId] = useState<number | null>(null)
  const [activityPage, setActivityPage] = useState(0)

  const { data: users = [] } = useQuery<User[]>({ queryKey: ['admin-users'], queryFn: getAllUsers })
  const { data: activityData } = useQuery({
    queryKey: ['activity-logs', activityPage],
    queryFn: () => getActivityLogs(activityPage, 30),
    enabled: tab === 'activity',
  })

  const { mutate: create, isPending: creating } = useMutation({
    mutationFn: createUser,
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['admin-users'] }); closeModal(); toast.success('User created!') },
    onError: (e: any) => toast.error(e?.response?.data?.message || 'Failed to create user'),
  })

  const { mutate: update, isPending: updating } = useMutation({
    mutationFn: ({ id, data }: { id: number; data: object }) => updateUser(id, data),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['admin-users'] }); closeModal(); toast.success('User updated!') },
    onError: () => toast.error('Failed to update user'),
  })

  const { mutate: remove } = useMutation({
    mutationFn: deleteUser,
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['admin-users'] }); setDeleteId(null); toast.success('User deleted') },
    onError: () => toast.error('Cannot delete this user'),
  })

  function openCreate() {
    setForm({ username: '', email: '', password: '', role: 'ADMIN', active: true })
    setModal({ mode: 'create' })
  }

  function openEdit(user: User) {
    setForm({ username: user.username, email: user.email, password: '', role: user.role, active: user.active })
    setModal({ mode: 'edit', user })
  }

  function closeModal() { setModal(null) }

  function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    const data = { ...form, ...(modal?.mode === 'edit' && !form.password ? { password: undefined } : {}) }
    if (modal?.mode === 'edit' && modal.user) {
      update({ id: modal.user.id, data })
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
            <button onClick={openCreate} className="btn-gold text-sm"><Plus size={16} /> Add Admin</button>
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
                      {user.username}
                    </td>
                    <td className="px-4 py-3 text-gray-600">{user.email}</td>
                    <td className="px-4 py-3">
                      <span className={`inline-flex items-center gap-1 px-2 py-0.5 rounded-full text-xs font-medium ${
                        user.role === 'SUPER_ADMIN' ? 'bg-empire-gold/20 text-empire-gold' : 'bg-blue-50 text-blue-600'
                      }`}>
                        {user.role === 'SUPER_ADMIN' ? <ShieldAlert size={10} /> : <Shield size={10} />}
                        {user.role.replace('_', ' ')}
                      </span>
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

      {/* Create/Edit Modal */}
      {modal && (
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4">
          <div className="bg-white rounded-lg w-full max-w-md shadow-2xl">
            <div className="flex items-center justify-between p-5 border-b">
              <h3 className="font-heading font-semibold text-empire-navy">
                {modal.mode === 'create' ? 'Create Admin User' : 'Edit User'}
              </h3>
              <button onClick={closeModal} className="text-gray-400 hover:text-gray-600"><X size={20} /></button>
            </div>
            <form onSubmit={handleSubmit} className="p-5 space-y-4">
              <div>
                <label className="block text-sm font-medium text-gray-700 mb-1">Username *</label>
                <input required value={form.username} disabled={modal.mode === 'edit'}
                  onChange={(e) => setForm({ ...form, username: e.target.value })}
                  className="w-full border border-gray-200 rounded px-3 py-2 text-sm disabled:bg-gray-50" />
              </div>
              <div>
                <label className="block text-sm font-medium text-gray-700 mb-1">Email *</label>
                <input required type="email" value={form.email}
                  onChange={(e) => setForm({ ...form, email: e.target.value })}
                  className="w-full border border-gray-200 rounded px-3 py-2 text-sm" />
              </div>
              <div>
                <label className="block text-sm font-medium text-gray-700 mb-1">
                  Password {modal.mode === 'edit' ? '(leave blank to keep)' : '*'}
                </label>
                <input type="password" value={form.password} required={modal.mode === 'create'}
                  onChange={(e) => setForm({ ...form, password: e.target.value })}
                  className="w-full border border-gray-200 rounded px-3 py-2 text-sm" />
              </div>
              <div>
                <label className="block text-sm font-medium text-gray-700 mb-1">Role</label>
                <select value={form.role} onChange={(e) => setForm({ ...form, role: e.target.value as any })}
                  className="w-full border border-gray-200 rounded px-3 py-2 text-sm bg-white">
                  <option value="ADMIN">Admin</option>
                  <option value="SUPER_ADMIN">Super Admin</option>
                </select>
              </div>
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
        <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50 p-4">
          <div className="bg-white rounded-lg p-6 max-w-sm w-full shadow-2xl">
            <h3 className="font-heading font-semibold text-empire-navy mb-2">Delete User</h3>
            <p className="text-gray-600 text-sm mb-6">This will permanently delete this admin account.</p>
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
