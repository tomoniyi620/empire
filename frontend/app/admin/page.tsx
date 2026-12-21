'use client'
import { useQuery } from '@tanstack/react-query'
import { Users, Eye, FileText, Image, Activity, TrendingUp, Clock, Globe } from 'lucide-react'
import {
  AreaChart, Area, XAxis, YAxis, CartesianGrid, Tooltip, ResponsiveContainer, BarChart, Bar
} from 'recharts'
import { getAnalyticsStats, getAllUsers, getActivityLogs } from '@/lib/api'
import { getAuthUser, isSuperAdmin } from '@/lib/auth'
import { formatDate } from '@/lib/utils'
import type { AnalyticsStats } from '@/lib/types'
import Link from 'next/link'

export default function AdminDashboard() {
  const user = getAuthUser()

  const { data: stats } = useQuery<AnalyticsStats>({
    queryKey: ['analytics', 'stats'],
    queryFn: getAnalyticsStats,
    refetchInterval: 60_000,
  })

  const { data: activityPage } = useQuery({
    queryKey: ['activity-logs'],
    queryFn: () => getActivityLogs(0, 10),
    enabled: isSuperAdmin(user),
  })

  const statCards = [
    { label: 'Visitors Today', value: stats?.totalVisits24h ?? '—', icon: Eye, color: 'text-blue-600', bg: 'bg-blue-50' },
    { label: 'Visitors (7 days)', value: stats?.totalVisits7d ?? '—', icon: TrendingUp, color: 'text-green-600', bg: 'bg-green-50' },
    { label: 'Visitors (30 days)', value: stats?.totalVisits30d ?? '—', icon: Globe, color: 'text-purple-600', bg: 'bg-purple-50' },
    { label: 'Admin Actions (30d)', value: stats?.adminActions30d ?? '—', icon: Activity, color: 'text-empire-gold', bg: 'bg-yellow-50' },
  ]

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-xl font-heading font-bold text-empire-navy">
          Welcome back, {user?.username}
        </h2>
        <p className="text-gray-500 text-sm mt-1">Here's what's happening with your website</p>
      </div>

      {/* Stat Cards */}
      <div className="grid grid-cols-1 sm:grid-cols-2 xl:grid-cols-4 gap-5">
        {statCards.map(({ label, value, icon: Icon, color, bg }) => (
          <div key={label} className="admin-card flex items-center gap-4">
            <div className={`w-12 h-12 rounded-lg ${bg} flex items-center justify-center`}>
              <Icon size={22} className={color} />
            </div>
            <div>
              <div className="text-2xl font-bold text-empire-navy">{value.toLocaleString()}</div>
              <div className="text-gray-500 text-sm">{label}</div>
            </div>
          </div>
        ))}
      </div>

      {/* Charts row */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        {/* Daily visits chart */}
        <div className="admin-card">
          <h3 className="font-heading font-semibold text-empire-navy mb-4">Daily Visitors (30 days)</h3>
          {stats?.dailyVisits && stats.dailyVisits.length > 0 ? (
            <ResponsiveContainer width="100%" height={220}>
              <AreaChart data={stats.dailyVisits}>
                <defs>
                  <linearGradient id="visitGrad" x1="0" y1="0" x2="0" y2="1">
                    <stop offset="5%" stopColor="#E0B23A" stopOpacity={0.3} />
                    <stop offset="95%" stopColor="#E0B23A" stopOpacity={0} />
                  </linearGradient>
                </defs>
                <CartesianGrid strokeDasharray="3 3" stroke="#f0f0f0" />
                <XAxis dataKey="date" tick={{ fontSize: 11 }} tickFormatter={(v) => v.slice(5)} />
                <YAxis tick={{ fontSize: 11 }} />
                <Tooltip />
                <Area type="monotone" dataKey="visits" stroke="#E0B23A" fill="url(#visitGrad)" strokeWidth={2} />
              </AreaChart>
            </ResponsiveContainer>
          ) : (
            <div className="h-[220px] flex items-center justify-center text-gray-400">No data yet</div>
          )}
        </div>

        {/* Top pages */}
        <div className="admin-card">
          <h3 className="font-heading font-semibold text-empire-navy mb-4">Top Pages (30 days)</h3>
          {stats?.topPages && stats.topPages.length > 0 ? (
            <ResponsiveContainer width="100%" height={220}>
              <BarChart data={stats.topPages} layout="vertical">
                <CartesianGrid strokeDasharray="3 3" stroke="#f0f0f0" />
                <XAxis type="number" tick={{ fontSize: 11 }} />
                <YAxis type="category" dataKey="page" tick={{ fontSize: 11 }} width={80} />
                <Tooltip />
                <Bar dataKey="visits" fill="#0B2A5B" radius={[0, 4, 4, 0]} />
              </BarChart>
            </ResponsiveContainer>
          ) : (
            <div className="h-[220px] flex items-center justify-center text-gray-400">No data yet</div>
          )}
        </div>
      </div>

      {/* Quick links & Activity */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        {/* Quick actions */}
        <div className="admin-card">
          <h3 className="font-heading font-semibold text-empire-navy mb-4">Quick Actions</h3>
          <div className="grid grid-cols-2 gap-3">
            {[
              { href: '/admin/content', label: 'Edit Content', icon: FileText },
              { href: '/admin/portfolio', label: 'Add Project', icon: Image },
              { href: '/admin/analytics', label: 'View Analytics', icon: TrendingUp },
              { href: '/admin/media', label: 'Upload Media', icon: Image },
            ].map(({ href, label, icon: Icon }) => (
              <Link key={href} href={href}
                className="flex items-center gap-3 p-4 bg-gray-50 rounded-lg hover:bg-empire-navy hover:text-white group transition-colors">
                <Icon size={18} className="text-empire-gold group-hover:text-empire-gold" />
                <span className="text-sm font-medium">{label}</span>
              </Link>
            ))}
          </div>
        </div>

        {/* Recent activity (super admin) */}
        {isSuperAdmin(user) && (
          <div className="admin-card">
            <h3 className="font-heading font-semibold text-empire-navy mb-4">Recent Activity</h3>
            <div className="space-y-3">
              {activityPage?.content?.slice(0, 6).map((log: any) => (
                <div key={log.id} className="flex items-start gap-3 text-sm">
                  <div className="w-8 h-8 bg-empire-navy/10 rounded-full flex items-center justify-center flex-shrink-0 mt-0.5">
                    <Activity size={14} className="text-empire-navy" />
                  </div>
                  <div>
                    <span className="font-medium">{log.user?.username ?? 'System'}</span>
                    {' — '}
                    <span className="text-gray-600">{log.action.replace(/_/g, ' ')}</span>
                    {log.details && <div className="text-gray-400 text-xs">{log.details}</div>}
                    <div className="text-gray-400 text-xs flex items-center gap-1 mt-0.5">
                      <Clock size={10} /> {formatDate(log.createdAt)}
                    </div>
                  </div>
                </div>
              ))}
              {(!activityPage?.content || activityPage.content.length === 0) && (
                <div className="text-gray-400 text-sm text-center py-4">No activity yet</div>
              )}
            </div>
            <Link href="/admin/users" className="block text-center text-empire-gold text-sm mt-4 hover:underline">
              View all activity →
            </Link>
          </div>
        )}
      </div>
    </div>
  )
}
