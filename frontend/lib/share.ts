/* Ways to send a message or link: WhatsApp, SMS, email, the phone's share sheet, or copy. */
import { shareOrigin } from './site'

export const whatsappUrl = (text: string) => `https://wa.me/?text=${encodeURIComponent(text)}`

/** Opens the phone's own messages app. "sms:?&body=" works on both Android and iPhone. */
export const smsUrl = (text: string, phone = '') => `sms:${phone}?&body=${encodeURIComponent(text)}`

export const emailUrl = (subject: string, body: string, to = '') =>
  `mailto:${to}?subject=${encodeURIComponent(subject)}&body=${encodeURIComponent(body)}`

export async function copyText(text: string): Promise<boolean> {
  try {
    if (navigator.clipboard && window.isSecureContext) {
      await navigator.clipboard.writeText(text)
      return true
    }
  } catch { /* fall through to the older way */ }
  // the clipboard API only works on https; this works on plain http too
  try {
    const ta = document.createElement('textarea')
    ta.value = text
    ta.setAttribute('readonly', '')
    ta.style.position = 'fixed'
    ta.style.top = '-1000px'
    document.body.appendChild(ta)
    ta.select()
    ta.setSelectionRange(0, text.length)
    const ok = document.execCommand('copy')
    document.body.removeChild(ta)
    return ok
  } catch {
    return false
  }
}

/** The phone's built-in share sheet (any app). Returns false if not available or cancelled. */
export async function nativeShare(title: string, text: string, url?: string): Promise<boolean> {
  try {
    if (typeof navigator !== 'undefined' && (navigator as any).share) {
      await (navigator as any).share({ title, text, url })
      return true
    }
  } catch {
    return true // the person closed the sheet; don't fall back to another method
  }
  return false
}

export function getAppLink(): string {
  return `${shareOrigin()}/get-app`
}

/** The welcome message for a staff member: a one-time link that signs them in and installs the app, plus their username. */
export function staffWelcomeText(a: { username: string; fullName?: string | null; partyName?: string | null; tempPassword?: string; signInCode: string }): string {
  const origin = shareOrigin()
  return [
    `Good day ${(a.fullName || '').trim().split(/\s+/)[0] || a.partyName || a.username},`,
    'Your Empire International Limited staff app is ready.',
    '',
    '1. Open this link on your phone. It signs you in and puts the app on your phone:',
    `${origin}/login?u=${encodeURIComponent(a.username)}&c=${encodeURIComponent(a.signInCode)}`,
    '(The link works once, within 7 days.)',
    '',
    `2. ${a.tempPassword ? 'Choose your own password, then tap' : 'Tap'} Install (Android) or Share, then Add to Home Screen (iPhone).`,
    '',
    `Your username: ${a.username}`,
    a.tempPassword ? `Temporary password: ${a.tempPassword}` : 'Your password stays the same.',
    `If the link has expired, sign in at ${origin}/login`,
    'Questions? Call or chat 09066059936.',
  ].join('\n')
}

export function appInviteText(name?: string): string {
  return [
    `${name ? `Good day ${name}, ` : ''}get the Empire International Limited app on your phone:`,
    getAppLink(),
    'Customers, staff, technicians, suppliers and marketers sign in there. Tap "Add to Home Screen" to use it like an app.',
    'Questions? Call or chat 09066059936.',
  ].join('\n')
}
