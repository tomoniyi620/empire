'use client'
import { useQuery } from '@tanstack/react-query'
import dynamic from 'next/dynamic'
import {
  AreaChart, Area, XAxis, YAxis, CartesianGrid, Tooltip, ResponsiveContainer,
  BarChart, Bar, PieChart, Pie, Cell, LineChart, Line
} from 'recharts'
import { Eye, Globe, Clock, TrendingUp } from 'lucide-react'
import { getAnalyticsStats, getMapData } from '@/lib/api'
import type { AnalyticsStats, MapPoint } from '@/lib/types'

const VisitorMap = dynamic(() => import('@/components/admin/VisitorMap'), { ssr: false })

const COLORS = ['#E0B23A', '#0B2A5B', '#4F81BD', '#70AD47', '#FF5733', '#C70039']

export default function AnalyticsPage() {
  const { data: stats, isLoading: statsLoading } = useQuery<AnalyticsStats>({
    queryKey: ['analytics', 'stats'],
    queryFn: getAnalyticsStats,
    refetchInterval: 60_000,
  })

  const { data: mapData = [] } = useQuery<MapPoint[]>({
    queryKey: ['analytics', 'map'],
    queryFn: getMapData,
  })

  const kpiCards = [
    { label: 'Today', value: stats?.totalVisits24h ?? 0, icon: Clock, delta: null },
    { label: 'Last 7 Days', value: stats?.totalVisits7d ?? 0, icon: Eye, delta: null },
    { label: 'Last 30 Days', value: stats?.totalVisits30d ?? 0, icon: TrendingUp, delta: null },
    { label: 'Countries', value: stats?.visitsByCountry?.length ?? 0, icon: Globe, delta: null },
  ]

  if (statsLoading) {
    return <div className="text-center py-20 text-gray-400">Loading analytics...</div>
  }

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-xl font-heading font-bold text-empire-navy">Analytics</h2>
        <p className="text-gray-500 text-sm mt-1">Website visitor data and geographic distribution</p>
      </div>

      {/* KPI cards */}
      <div className="grid grid-cols-2 lg:grid-cols-4 gap-4">
        {kpiCards.map(({ label, value, icon: Icon }) => (
          <div key={label} className="admin-card text-center">
            <Icon size={20} className="text-empire-gold mx-auto mb-2" />
            <div className="text-2xl font-bold text-empire-navy">{value.toLocaleString()}</div>
            <div className="text-gray-500 text-sm">{label}</div>
          </div>
        ))}
      </div>

      {/* Visitor map */}
      <div className="admin-card">
        <h3 className="font-heading font-semibold text-empire-navy mb-4">Visitor Locations (30 days)</h3>
        <div className="h-96 rounded overflow-hidden border border-gray-100">
          <VisitorMap points={mapData} />
        </div>
      </div>

      {/* Charts */}
      <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
        {/* Daily visitors */}
        <div className="admin-card">
          <h3 className="font-heading font-semibold text-empire-navy mb-4">Daily Visitors (30 days)</h3>
          <ResponsiveContainer width="100%" height={220}>
            <AreaChart data={stats?.dailyVisits || []}>
              <defs>
                <linearGradient id="aGrad" x1="0" y1="0" x2="0" y2="1">
                  <stop offset="5%" stopColor="#E0B23A" stopOpacity={0.3} />
                  <stop offset="95%" stopColor="#E0B23A" stopOpacity={0} />
                </linearGradient>
              </defs>
              <CartesianGrid strokeDasharray="3 3" stroke="#f0f0f0" />
              <XAxis dataKey="date" tick={{ fontSize: 11 }} tickFormatter={(v) => v.slice(5)} />
              <YAxis tick={{ fontSize: 11 }} />
              <Tooltip />
              <Area type="monotone" dataKey="visits" stroke="#E0B23A" fill="url(#aGrad)" strokeWidth={2} />
            </AreaChart>
          </ResponsiveContainer>
        </div>

        {/* Visits by hour */}
        <div className="admin-card">
          <h3 className="font-heading font-semibold text-empire-navy mb-4">Visits by Hour (7 days)</h3>
          <ResponsiveContainer width="100%" height={220}>
            <BarChart data={stats?.visitsByHour || []}>
              <CartesianGrid strokeDasharray="3 3" stroke="#f0f0f0" />
              <XAxis dataKey="hour" tick={{ fontSize: 11 }} tickFormatter={(h) => `${h}:00`} />
              <YAxis tick={{ fontSize: 11 }} />
              <Tooltip />
              <Bar dataKey="visits" fill="#0B2A5B" radius={[3, 3, 0, 0]} />
            </BarChart>
          </ResponsiveContainer>
        </div>

        {/* Top pages */}
        <div className="admin-card">
          <h3 className="font-heading font-semibold text-empire-navy mb-4">Top Pages (30 days)</h3>
          <div className="space-y-3">
            {(stats?.topPages || []).slice(0, 8).map(({ page, visits }) => (
              <div key={page} className="flex items-center gap-3">
                <div className="text-sm text-gray-600 truncate flex-1">{page || '/'}</div>
                <div className="text-sm font-medium text-empire-navy w-12 text-right">{visits}</div>
                <div className="w-24 bg-gray-100 rounded-full h-2">
                  <div
                    className="bg-empire-gold rounded-full h-2"
                    style={{ width: `${Math.min(100, (visits / ((stats?.topPages[0]?.visits || 1))) * 100)}%` }}
                  />
                </div>
              </div>
            ))}
          </div>
        </div>

        {/* Country breakdown */}
        <div className="admin-card">
          <h3 className="font-heading font-semibold text-empire-navy mb-4">Visitors by Country (30 days)</h3>
          {(stats?.visitsByCountry || []).length > 0 ? (
            <div className="flex gap-6">
              <div className="flex-shrink-0">
                <PieChart width={150} height={150}>
                  <Pie data={(stats?.visitsByCountry || []).slice(0, 6)}
                    dataKey="visits" nameKey="country" cx="50%" cy="50%" outerRadius={60}>
                    {(stats?.visitsByCountry || []).slice(0, 6).map((_, i) => (
                      <Cell key={i} fill={COLORS[i % COLORS.length]} />
                    ))}
                  </Pie>
                  <Tooltip />
                </PieChart>
              </div>
              <div className="flex-1 space-y-2">
                {(stats?.visitsByCountry || []).slice(0, 8).map(({ country, visits, code }, i) => (
                  <div key={country || i} className="flex items-center gap-2 text-sm">
                    <span className="text-base" title={country}>{getFlagEmoji(code)}</span>
                    <span className="flex-1 truncate text-gray-600">{country || 'Unknown'}</span>
                    <span className="font-medium text-empire-navy">{visits.toLocaleString()}</span>
                  </div>
                ))}
              </div>
            </div>
          ) : (
            <div className="text-center py-8 text-gray-400">No country data yet</div>
          )}
        </div>
      </div>
    </div>
  )
}

function getFlagEmoji(countryCode: string): string {
  if (!countryCode || countryCode.length !== 2) return '🌍'
  return countryCode.toUpperCase().split('').map(
    (c) => String.fromCodePoint(127397 + c.charCodeAt(0))
  ).join('')
}
