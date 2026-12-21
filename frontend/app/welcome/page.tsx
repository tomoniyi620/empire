'use client'
import { useEffect, useState } from 'react'
import { useRouter } from 'next/navigation'
import { CheckCircle2, Download, Smartphone } from 'lucide-react'
import { getAuthUser, homeFor } from '@/lib/auth'
import { useInstall } from '@/lib/install'
import { InstallHelp } from '@/components/InstallApp'
import { ChoosePassword } from '@/app/portal/ui'
import { useSiteImages } from '@/lib/siteImages'
import type { AuthUser } from '@/lib/types'

/*
 * Where a staff member lands from the sign-in link in their welcome message: choose their own password (when it is
 * temporary), then install the app on this phone with one tap (Android, computers) or the two Safari steps (iPhone).
 */
export default function WelcomePage() {
  const img = useSiteImages()
  const router = useRouter()
  const [user, setUser] = useState<AuthUser | null>(null)
  const [passwordDone, setPasswordDone] = useState(false)
  const [help, setHelp] = useState(false)
  const { installed, canPrompt, prompt, device } = useInstall()

  useEffect(() => {
    const u = getAuthUser()
    if (!u) { router.replace('/login'); return }
    setUser(u)
    setPasswordDone(!u.mustChangePassword)
  }, [router])

  if (!user) return <div className="min-h-screen bg-empire-cream" />

  async function install() {
    if (canPrompt && (await prompt())) return
    setHelp(true)
  }

  const ios = device === 'ios-safari' || device === 'ios-other'
  const step = 'flex h-7 w-7 shrink-0 items-center justify-center rounded-full text-sm font-bold'

  return (
    <div className="min-h-screen bg-empire-cream px-4 py-8">
      <div className="mx-auto max-w-md space-y-4">
        <div className="text-center">
          <img src={img('logo_full')} alt="Empire International Limited" className="mx-auto mb-3 w-40" />
          <h1 className="font-heading text-xl font-semibold text-empire-navy">Welcome, {user.partyName || user.username}</h1>
          <p className="text-sm text-gray-600">Two quick steps and your Empire app is ready.</p>
        </div>

        {/* 1. password */}
        <div className="space-y-3">
          <div className="flex items-center gap-2">
            <span className={`${step} ${passwordDone ? 'bg-green-100 text-green-700' : 'bg-empire-navy text-white'}`}>
              {passwordDone ? <CheckCircle2 size={16} /> : 1}
            </span>
            <span className="font-semibold text-empire-navy">{passwordDone ? 'Your password is set' : 'Choose your password'}</span>
          </div>
          {!passwordDone && <ChoosePassword needCurrent={false} onDone={() => setPasswordDone(true)} />}
          {passwordDone && (
            <p className="pl-9 text-sm text-gray-600">Your username is <b>{user.username}</b>.</p>
          )}
        </div>

        {/* 2. install */}
        <div className={`space-y-3 ${passwordDone ? '' : 'pointer-events-none opacity-40'}`}>
          <div className="flex items-center gap-2">
            <span className={`${step} ${installed ? 'bg-green-100 text-green-700' : 'bg-empire-navy text-white'}`}>
              {installed ? <CheckCircle2 size={16} /> : 2}
            </span>
            <span className="font-semibold text-empire-navy">{installed ? 'The app is installed' : 'Put the app on your phone'}</span>
          </div>
          {!installed && (
            <div className="space-y-3 rounded-lg border border-empire-gold/40 bg-white p-4">
              <div className="flex items-center gap-3">
                <Smartphone size={26} className="shrink-0 text-empire-gold-dark" />
                <p className="text-sm text-gray-600">
                  {canPrompt ? 'Tap Install, then Install again on the box your phone shows.'
                    : ios ? 'On iPhone: tap Share, then Add to Home Screen, then Add.'
                    : 'Follow the steps for your phone.'}
                </p>
              </div>
              <button onClick={install} className="btn-gold w-full justify-center">
                <Download size={16} /> {canPrompt ? 'Install the Empire app' : 'Show me how'}
              </button>
              {ios && (
                <p className="text-xs text-gray-500">
                  Then open Empire from your home screen, tap <b>Login</b>, and sign in with username <b>{user.username}</b> and your password.
                </p>
              )}
            </div>
          )}
        </div>

        <button onClick={() => router.replace(homeFor(user))} disabled={!passwordDone}
          className="btn-navy w-full justify-center disabled:opacity-40">
          {installed ? 'Open my app' : 'Continue without installing'}
        </button>
      </div>
      {help && <InstallHelp device={device} onClose={() => setHelp(false)} />}
    </div>
  )
}
