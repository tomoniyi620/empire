'use client'
import { useEffect, useState } from 'react'
import { GraduationCap, Play, X } from 'lucide-react'
import { departmentsOf, getAuthUser } from '@/lib/auth'
import type { AuthUser } from '@/lib/types'

/*
 * Staff training videos: the onboarding video for everyone, then the videos for the person's own departments,
 * grouped by business (Solar, Automobile, Company-wide, Construction). Admins see them all.
 * Files: /videos/staff-<key>.mp4 with a cover picture /videos/staff-<key>.jpg.
 * A video is listed only once it has been reviewed and approved (READY).
 */

type Video = { key: string; title: string; group: string; depts: string[] }

const ALL: Video[] = [
  { key: 'onboarding', title: 'Welcome to Empire (start here)', group: 'Start here', depts: ['*'] },
  { key: 'solar_sales', title: 'Solar Sales', group: 'Solar', depts: ['SALES'] },
  { key: 'solar_finance', title: 'Solar Finance', group: 'Solar', depts: ['FINANCE'] },
  { key: 'solar_operations', title: 'Solar Operations', group: 'Solar', depts: ['OPERATIONS'] },
  { key: 'auto_sales', title: 'Automobile Sales', group: 'Automobile', depts: ['AUTOMOBILE', 'AUTO_SALES'] },
  { key: 'auto_finance', title: 'Automobile Finance', group: 'Automobile', depts: ['AUTOMOBILE', 'AUTO_FINANCE'] },
  { key: 'auto_operations', title: 'Automobile Operations', group: 'Automobile', depts: ['AUTOMOBILE', 'AUTO_OPERATIONS'] },
  { key: 'company_legal_hr', title: 'Legal, HR and Compliance', group: 'Company-wide', depts: ['LEGAL_HR'] },
  { key: 'company_accounts', title: 'Accounts and Audit', group: 'Company-wide', depts: ['ACCOUNTS'] },
  { key: 'company_managers', title: 'Managers and admins', group: 'Company-wide', depts: [] },
  { key: 'construction', title: 'Empire Construction', group: 'Construction', depts: ['*'] },
  { key: 'hse_solar', title: 'Health and safety: solar work', group: 'Company-wide', depts: ['OPERATIONS', 'SAFETY'] },
  { key: 'harassment', title: 'Prevention of harassment', group: 'Company-wide', depts: ['*'] },
]

/** Videos approved for the app. Add a key here only after the video has been reviewed and approved. */
const READY: string[] = ['onboarding', 'solar_sales', 'solar_finance', 'solar_operations', 'auto_sales', 'auto_finance', 'auto_operations', 'company_legal_hr', 'company_accounts', 'company_managers', 'construction', 'hse_solar', 'harassment']

export default function TrainingVideos() {
  const [playing, setPlaying] = useState<Video | null>(null)
  const [user, setUser] = useState<AuthUser | null>(null)
  useEffect(() => setUser(getAuthUser()), [])
  if (!user) return null
  const admin = user.role === 'ADMIN' || user.role === 'SUPER_ADMIN'
  const mine = departmentsOf(user)
  const list = ALL.filter((v) => READY.includes(v.key) && (admin || v.depts.includes('*') || v.depts.some((d) => mine.includes(d))))
  if (!list.length) return null
  const groups = [...new Set(list.map((v) => v.group))]

  return (
    <section className="bg-white rounded-lg border border-gray-100 p-3 space-y-3">
      <h2 className="flex items-center gap-2 text-sm font-semibold uppercase tracking-wide text-empire-navy">
        <GraduationCap size={16} className="text-empire-gold-dark" /> Training videos
      </h2>
      {groups.map((g) => (
        <div key={g}>
          <p className="text-[11px] font-semibold uppercase tracking-wide text-gray-400 mb-1.5">{g}</p>
          <div className="grid grid-cols-2 gap-2">
            {list.filter((v) => v.group === g).map((v) => (
              <button key={v.key} type="button" onClick={() => setPlaying(v)} className="flex items-center gap-2 text-left rounded-md border border-gray-100 p-1.5">
                <span className="relative shrink-0">
                  <img src={`/videos/staff-${v.key}.jpg`} alt="" className="w-10 h-16 object-cover rounded" />
                  <span className="absolute inset-0 flex items-center justify-center">
                    <span className="w-6 h-6 rounded-full bg-white/90 flex items-center justify-center"><Play className="w-3 h-3 text-empire-navy" /></span>
                  </span>
                </span>
                <span className="text-xs font-medium text-empire-navy leading-tight">{v.title}</span>
              </button>
            ))}
          </div>
        </div>
      ))}
      {playing && (
        <div className="fixed inset-0 z-[80] flex items-center justify-center bg-black/80 p-3" onClick={() => setPlaying(null)}>
          <div className="relative w-full max-w-sm" onClick={(e) => e.stopPropagation()}>
            <button onClick={() => setPlaying(null)} aria-label="Close" className="absolute -top-10 right-0 p-2 text-white"><X size={22} /></button>
            <video src={`/videos/staff-${playing.key}.mp4`} poster={`/videos/staff-${playing.key}.jpg`} controls autoPlay playsInline preload="metadata"
              className="w-full max-h-[85vh] rounded-lg bg-empire-navy" />
            <p className="mt-2 text-center text-sm text-white">{playing.title}</p>
          </div>
        </div>
      )}
    </section>
  )
}
