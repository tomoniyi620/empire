import { SITE_URL } from '@/lib/site'
/*
 * Referral links: https://www.empireinvestmentsintl.com/?ref=MKT-0001 (a marketer), CUST-0001 (a customer) or an
 * employee ID. The code is kept on this device for 60 days and sent with any enquiry, so the lead is credited.
 */
const KEY = 'empire_ref'
const DAYS = 60
const CODE = /^(MKT|CUST|EMP)-\d{1,6}$/i

export function captureRef() {
  if (typeof window === 'undefined') return
  try {
    const v = new URLSearchParams(window.location.search).get('ref')?.trim()
    if (v && CODE.test(v)) localStorage.setItem(KEY, JSON.stringify({ code: v.toUpperCase(), at: Date.now() }))
  } catch { /* private browsing */ }
}

export function getRef(): string | undefined {
  if (typeof window === 'undefined') return undefined
  try {
    const x = JSON.parse(localStorage.getItem(KEY) || 'null')
    if (!x?.code || Date.now() - Number(x.at) > DAYS * 86400_000) return undefined
    return String(x.code)
  } catch { return undefined }
}


export const referralLink = (code: string) => `${SITE_URL}/solar-energy/?ref=${encodeURIComponent(code)}`
