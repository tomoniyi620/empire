/**
 * How wide the Solar and Automobile apps are. Lists and reports (tabs, records, reports, payouts, documents) use the
 * room on a laptop or desktop; forms, chat and the home page stay a readable column on every screen.
 */
const WIDE = /\/(tabs|sheet|report|reports|technician-bonus|marketer-payouts|payment-documents|receipts|claims|audit|items|bank-charges|vouchers|statements|loans|site-photos|qaqc)\/?$/

export function isWidePage(pathname: string | null | undefined) {
  return !!pathname && WIDE.test(pathname.replace(/\/$/, '') + '/')
}

/** The width class for the header, page and bottom bar, so all three line up. */
export function appWidth(pathname: string | null | undefined) {
  return isWidePage(pathname) ? 'max-w-3xl lg:max-w-6xl 2xl:max-w-7xl' : 'max-w-3xl'
}
