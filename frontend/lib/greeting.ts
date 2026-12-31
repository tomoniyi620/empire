/**
 * The greeting for a message we send: Good morning / Good afternoon / Good evening by the time in Lagos
 * (afternoon from 12 noon, evening from 4 pm), or Good day when the phone number is foreign (+ or 00 and a
 * country code other than Nigeria's 234, or a long number that is plainly not Nigerian).
 */
export function greeting(phone?: string | null, now: Date = new Date()): string {
  if (isForeignPhone(phone)) return 'Good day'
  const hour = Number(new Intl.DateTimeFormat('en-GB', { hour: 'numeric', hourCycle: 'h23', timeZone: 'Africa/Lagos' }).format(now))
  return hour < 12 ? 'Good morning' : hour < 16 ? 'Good afternoon' : 'Good evening'
}

export function isForeignPhone(phone?: string | null): boolean {
  const raw = String(phone ?? '').trim()
  if (!raw) return false
  const digits = raw.replace(/\D/g, '')
  if (!digits) return false
  // + or 00 and then a country code (country codes never start with 0)
  const intl = raw.startsWith('+') ? digits : /^00[1-9]/.test(digits) ? digits.slice(2) : null
  if (intl != null && intl.startsWith('0')) return false
  if (intl != null) return !intl.startsWith('234')
  // no + or 00: Nigerian numbers are 0 + 10 digits, or 234 + 10 digits; anything else this long is foreign
  if (digits.startsWith('0') || digits.startsWith('234')) return false
  return digits.length > 10
}
