'use client'
import { useState } from 'react'
import { Smartphone } from 'lucide-react'
import { useInstall } from '@/lib/install'
import { InstallHelp } from '@/components/InstallApp'
import { cn } from '@/lib/utils'
import { shareOrigin } from '@/lib/site'

/**
 * "Get the app" on the public website, so potential clients can keep Empire on their phone: one tap where the
 * browser can install, otherwise the steps for this phone. Hidden when the site is already open as the app.
 */
export default function GetAppButton({ variant = 'nav', onDone }: { variant?: 'nav' | 'icon' | 'menu' | 'footer'; onDone?: () => void }) {
  const { installed, canPrompt, prompt, device } = useInstall()
  const [help, setHelp] = useState(false)
  if (installed) return null

  async function go() {
    // iPhone installs from Safari's Share menu only; elsewhere the browser's own dialog, with the steps as a fallback
    if (!device.startsWith('ios') && canPrompt && (await prompt())) { onDone?.(); return }
    setHelp(true)
  }

  const label = 'Get the app'
  const cls = {
    nav: 'flex items-center gap-1.5 text-sm font-semibold text-empire-navy hover:text-empire-gold transition-colors',
    icon: 'flex items-center gap-1 rounded-full border border-empire-navy/20 px-2.5 py-2 text-xs font-semibold text-empire-navy whitespace-nowrap',
    menu: 'flex w-full items-center gap-2 px-6 py-3.5 text-empire-navy font-semibold hover:bg-empire-cream',
    footer: 'inline-flex items-center gap-2 rounded-md bg-empire-gold px-4 py-2.5 text-sm font-semibold text-empire-navy hover:opacity-90',
  }[variant]

  return (
    <>
      <button type="button" onClick={go} className={cn(cls)} aria-label="Get the Empire app on this phone">
        <Smartphone size={variant === 'menu' ? 18 : 16} />
        {variant === 'icon' ? <span>App</span> : label}
      </button>
      {help && (
        <InstallHelp device={device} link={shareOrigin() + '/'}
          intro="Keep Empire on your phone: see packages and prices, chat with us and get a quote, any time."
          onClose={() => { setHelp(false); onDone?.() }} />
      )}
    </>
  )
}
