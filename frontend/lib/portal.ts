import axios from 'axios'
import Cookies from 'js-cookie'

/* Outside portals (customers, technicians, suppliers, marketers) and the staff review side */

const api = axios.create({ baseURL: '/api' })

api.interceptors.request.use((config) => {
  const token = Cookies.get('empire_token')
  if (token) config.headers.Authorization = `Bearer ${token}`
  // a login with several portal roles says which one it is looking at; staff screens never send it
  const acting = getActingRole()
  if (typeof window !== 'undefined' && window.location.pathname.startsWith('/portal')) {
    if (acting) config.headers['X-Portal-Role'] = acting
    // and, where the super admin coupled several names in one role, which name
    const party = getActingName()
    if (party) config.headers['X-Portal-Party'] = encodeURIComponent(party)
  }
  return config
})

const ACTING_KEY = 'empire_portal_role'
/** The portal role being viewed, for logins with more than one (customer and marketer, for example). */
export function getActingRole(): string | null {
  if (typeof window === 'undefined') return null
  try { return localStorage.getItem(ACTING_KEY) } catch { return null }
}
export function setActingRole(role: string | null) {
  try { role ? localStorage.setItem(ACTING_KEY, role) : localStorage.removeItem(ACTING_KEY) } catch { /* private mode */ }
  setActingName(null)
}
const NAME_KEY = 'empire_portal_name'
/** The name being viewed, for a login the super admin coupled to more than one name in a role (a person and their school). */
export function getActingName(): string | null {
  if (typeof window === 'undefined') return null
  try { return localStorage.getItem(NAME_KEY) } catch { return null }
}
export function setActingName(name: string | null) {
  try { name ? localStorage.setItem(NAME_KEY, name) : localStorage.removeItem(NAME_KEY) } catch { /* private mode */ }
}

api.interceptors.response.use(
  (r) => r,
  (error) => {
    if (error.response?.status === 401) {
      Cookies.remove('empire_token')
      Cookies.remove('empire_user')
      if (typeof window !== 'undefined') window.location.href = '/login'
    }
    return Promise.reject(error)
  }
)

export type FormType =
  | 'FINANCE_APPLICATION' | 'SCHEDULE_C_CUSTOMER' | 'MOU_ACCEPTANCE' | 'QAQC' | 'SCHEDULE_C_INSTALLER'
  | 'PO_CONFIRMATION' | 'MARKETER_PROFILE' | 'LEAD' | 'ISSUE_REPORT' | 'FEEDBACK' | 'SITE_ASSESSMENT' | 'MARKETER_REFERRAL' | 'GUARANTOR_FORM'

export type FormStatus = 'DRAFT' | 'SUBMITTED' | 'APPROVED' | 'REJECTED'

export interface Submission {
  id: number
  type: FormType
  refKey: string | null
  status: FormStatus
  ownerUsername: string
  ownerRole: string
  partyName: string
  submittedAt: string | null
  updatedAt: string | null
  reviewedBy: string | null
  reviewedAt: string | null
  reviewNote: string | null
  resultNote: string | null
  data?: Record<string, any>
  documents?: PortalDoc[]
  documentsHidden?: boolean
  /** Site Settings → Customer financing (customers and marketers). */
  financing?: boolean
  /** Every portal role of this login, and whether it can also open the staff app. */
  roles?: string[]
  /** Every name this login has in the role being viewed (more than one when the super admin coupled them). */
  names?: string[]
  staffApp?: boolean
  installerRecord?: Record<string, any>
}

export interface PortalDoc {
  id: number
  docType: string
  fileName: string
  contentType: string
  size: number
  submissionId: number | null
  uploadedAt: string | null
}

export type Overview = Record<string, any> & {
  role: 'CUSTOMER' | 'TECHNICIAN' | 'SUPPLIER' | 'MARKETER' | 'AUTO_CUSTOMER' | 'AUTO_CLIENT' | 'AUTO_VENDOR' | 'AUTO_MARKETER' | 'GUARANTOR'
  business?: 'SOLAR' | 'AUTOMOBILE'
  partyName: string
  username: string
  submissions: Submission[]
  settings: Record<string, any>
}

export const FORM_TITLES: Record<FormType, string> = {
  FINANCE_APPLICATION: 'Finance application',
  SCHEDULE_C_CUSTOMER: 'Schedule C: delivery and access acknowledgement',
  MOU_ACCEPTANCE: 'Memorandum of Understanding',
  QAQC: 'QA/QC checklist (QC-01)',
  SCHEDULE_C_INSTALLER: 'Schedule C: installed equipment record',
  PO_CONFIRMATION: 'Purchase order confirmation',
  MARKETER_PROFILE: 'My details and bank account',
  LEAD: 'New lead',
  ISSUE_REPORT: 'Report a problem',
  FEEDBACK: 'Feedback',
  SITE_ASSESSMENT: 'Site assessment',
  MARKETER_REFERRAL: 'Refer a marketer',
  GUARANTOR_FORM: 'Guarantor form (Schedule D)',
}

/** Forms where each one sent is new (not one per record). */
export const isRepeatable = (type: FormType, refKey: string | null) =>
  type === 'LEAD' || type === 'MARKETER_REFERRAL' || type === 'ISSUE_REPORT' || (type === 'FEEDBACK' && !refKey)

export const STATUS_LABEL: Record<FormStatus, string> = {
  DRAFT: 'Draft (not sent)',
  SUBMITTED: 'Sent, waiting for Empire',
  APPROVED: 'Approved',
  REJECTED: 'Sent back: needs changes',
}

export const STATUS_TONE: Record<FormStatus, string> = {
  DRAFT: 'bg-gray-50 text-gray-600 border-gray-200',
  SUBMITTED: 'bg-amber-50 text-amber-700 border-amber-200',
  APPROVED: 'bg-green-50 text-green-700 border-green-200',
  REJECTED: 'bg-red-50 text-red-700 border-red-200',
}

/* ---------- portal user ---------- */

export const getOverview = () => api.get<Overview>('/portal/me').then((r) => r.data)
/** Operations staff: a work order for the QA/QC checklist. */
export const getFieldQaqc = (wo: string) => api.get<Overview>('/portal/field/qaqc', { params: { wo } }).then((r) => r.data)
/** Technician: change quantities and notes on their work order's parts list. Shortfalls go to Operations as potential PO lines. */
export const saveWoParts = (wo: string, lines: { key: string; qty: number; note: string }[]) =>
  api.post<{ changed: number; toOrder: Record<string, number> }>(`/portal/work-orders/${encodeURIComponent(wo)}/parts`, { lines }).then((r) => r.data)
/** Technician: a shutdown box on their open job (or allowed by an admin): setup, replies, check, factory, on, off, done. */
export const fieldBoxAction = (key: string, action: string, step?: number) =>
  api.post<Record<string, any>>(`/shutdown-boxes/field/${encodeURIComponent(key)}/${action}`, null, { params: step ? { step } : {} }).then((r) => r.data)
export const getFieldAssessment = (id: string) => api.get<Overview>('/portal/field/assessment', { params: { id } }).then((r) => r.data)
export const saveForm = (body: { id?: number | null; type: FormType; refKey?: string | null; data: Record<string, any> }, submit: boolean) =>
  api.post<Submission>(`/portal/forms?submit=${submit}`, body).then((r) => r.data)
export const getMyDocs = () => api.get<PortalDoc[]>('/portal/documents').then((r) => r.data)
export const uploadDoc = (file: File, docType: string, submissionId?: number | null) => {
  const fd = new FormData()
  fd.append('file', file)
  fd.append('docType', docType)
  if (submissionId) fd.append('submissionId', String(submissionId))
  return api.post<PortalDoc>('/portal/documents', fd).then((r) => r.data)
}
export const deleteDoc = (id: number) => api.delete(`/portal/documents/${id}`)
export const changePassword = (current: string, next: string) => api.post('/account/password', { current, next })

/** A fleet operator's odometer reading for one of their cars (dated today). */
export const recordOdometer = (fleetCarId: string, km: number) =>
  api.post<{ reading_no: string; odometer_km: number }>('/portal/odometer', { fleet_car_id: fleetCarId, odometer_km: km }).then((r) => r.data)

/* ---------- proof of payment (customers, car buyers, car owners, fleet operators) ---------- */

export interface Proof {
  id: number
  uploadedAt: string
  date: string | null
  amount: number | null
  reference: string | null
  notes: string | null
  fileName: string
  status: string
  /** Why Finance did not accept the payment; then more proof can be sent for it. */
  reason?: string
  canSendMore?: boolean
  payment?: string
}
export const PAYING_ROLES = ['CUSTOMER', 'AUTO_CUSTOMER', 'AUTO_CLIENT', 'AUTO_VENDOR']
export const getProofs = () => api.get<{ proofs: Proof[]; business: string }>('/portal/payment-proofs').then((r) => r.data)
export const sendProof = (file: File, f: { amount: string; date: string; reference: string; note: string; forProof?: string }) => {
  const fd = new FormData()
  fd.append('file', file)
  Object.entries(f).forEach(([k, v]) => v && fd.append(k, v))
  return api.post<Proof>('/portal/payment-proofs', fd).then((r) => r.data)
}
export const withdrawProof = (id: number) => api.delete(`/portal/payment-proofs/${id}`)
export const openProof = (id: number) => openDoc(id, `/portal/payment-proofs/${id}/file`)
/** Marketers: the proof (transfer receipt) of a commission payment Empire made to them. */
export const openPaidProof = (paymentNo: string) => openDoc(0, `/portal/paid-to-me/${encodeURIComponent(paymentNo)}/proof`)

/** Opens a private document in a new tab (the request carries the sign-in token). */
export async function openDoc(id: number, path = `/portal/documents/${id}/file`) {
  const win = window.open('', '_blank')
  try {
    const r = await api.get(path, { responseType: 'blob' })
    const url = URL.createObjectURL(r.data)
    if (win) win.location.href = url
    else window.location.href = url
    setTimeout(() => URL.revokeObjectURL(url), 60_000)
  } catch (e) {
    if (win) win.close()
    throw e
  }
}

/* ---------- messages ---------- */

export interface Message {
  id: number
  fromStaff: boolean
  author: string
  staffUsername: string | null
  body: string
  documentId: number | null
  createdAt: string | null
  read: boolean
}

export interface Thread {
  username: string
  role: string
  partyName: string
  lastMessage: string
  lastAt: string | null
  unread: number
}

export const getMessages = () => api.get<Message[]>('/portal/messages').then((r) => r.data)
export const sendMessage = (body: string, documentId?: number | null) =>
  api.post<Message>('/portal/messages', { body, documentId: documentId ?? null }).then((r) => r.data)
export const getThreads = () => api.get<Thread[]>('/portal-admin/messages').then((r) => r.data)
export const getStaffUnread = () => api.get<{ unread: number }>('/portal-admin/messages/unread').then((r) => r.data.unread)
export const getThread = (username: string) =>
  api.get<{ username: string; role: string; partyName: string; messages: Message[] }>(`/portal-admin/messages/${encodeURIComponent(username)}`).then((r) => r.data)
export const replyThread = (username: string, body: string) =>
  api.post<Message>(`/portal-admin/messages/${encodeURIComponent(username)}`, { body }).then((r) => r.data)

/** Date and time for chat bubbles, e.g. "9 Dec, 14:05". */
export function msgTime(iso: string | null) {
  if (!iso) return ''
  const d = new Date(iso)
  if (isNaN(d.getTime())) return ''
  return d.toLocaleString('en-GB', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit' })
}

/* ---------- staff ---------- */

export const getInbox = (status?: string) =>
  api.get<Submission[]>('/portal-admin/inbox', { params: status ? { status } : {} }).then((r) => r.data)
export const getReview = (id: number) => api.get<Submission>(`/portal-admin/forms/${id}`).then((r) => r.data)
export interface NewLogin { username: string; tempPassword: string; signInCode?: string; partyName?: string }
export const approveForm = (id: number, note?: string) => api.post<Submission & { newLogin?: NewLogin }>(`/portal-admin/forms/${id}/approve`, { note }).then((r) => r.data)
export const deleteForm = (id: number) => api.delete(`/portal-admin/forms/${id}`)
export const rejectForm = (id: number, note: string) => api.post<Submission>(`/portal-admin/forms/${id}/reject`, { note }).then((r) => r.data)

export interface PortalAccount {
  id: number
  username: string
  role: string
  /** Every portal role of this login (main first). */
  roles?: string[]
  partyName: string
  /** Their name in a role's tab where it is spelled differently from partyName. */
  names?: Record<string, string>
  /** Further names coupled to this login by the super admin, by role. */
  extraNames?: Record<string, string[]>
  active: boolean
  mustChangePassword: boolean
  lastLogin: string | null
  tempPassword?: string
  /** One-time code for the sign-in link (new or reset logins only) */
  signInCode?: string
  /** After combining: the username that stopped working. */
  combinedFrom?: string
}

export const getAccounts = () =>
  api.get<{ accounts: PortalAccount[]; roles: string[]; names: Record<string, string[]> }>('/portal-admin/accounts').then((r) => r.data)
/** Give an existing login another portal role, or take one away. */
export const setAccountRole = (id: number, role: string, add: boolean, partyName?: string) =>
  api.post<PortalAccount>(`/portal-admin/accounts/${id}/roles`, { role, add, partyName }).then((r) => r.data)
export const createAccount = (role: string, partyName: string) =>
  api.post<PortalAccount>('/portal-admin/accounts', { role, partyName }).then((r) => r.data)
/** One sign-in for a person with a login per portal: otherId's roles and history move to keepId. */
export const combineAccounts = (keepId: number, otherId: number, samePerson = false) =>
  api.post<PortalAccount>(`/portal-admin/accounts/${keepId}/combine`, { otherId, samePerson }).then((r) => r.data)
export const separateAccount = (id: number, role: string, name?: string) =>
  api.post<PortalAccount & { separatedFrom: string; restored: boolean }>(`/portal-admin/accounts/${id}/separate`, { role, name }).then((r) => r.data)
/** Super admin: send a finished site assessment back to draft so it can be corrected. */
export const reopenAssessment = (id: string, reason: string) =>
  api.post<{ assessment_id: string; filledInBy: string }>(`/portal-admin/assessments/${encodeURIComponent(id)}/reopen`, { reason }).then((r) => r.data)
/** A new one-time sign-in link to send with the app; their password stays the same. */
export const accountAppLink = (id: number) => api.post<PortalAccount>(`/portal-admin/accounts/${id}/app-link`).then((r) => r.data)
export const resetAccount = (id: number) => api.post<PortalAccount>(`/portal-admin/accounts/${id}/reset`).then((r) => r.data)
export const setAccountActive = (id: number, active: boolean) =>
  api.post<PortalAccount>(`/portal-admin/accounts/${id}/active`, { active }).then((r) => r.data)

export const ROLE_LABEL: Record<string, string> = {
  CUSTOMER: 'Customer', TECHNICIAN: 'Technician', SUPPLIER: 'Supplier', MARKETER: 'Marketer',
  AUTO_CUSTOMER: 'Car buyer', AUTO_CLIENT: 'Fleet client', AUTO_VENDOR: 'Fleet operator', AUTO_MARKETER: 'Automobile marketer',
  GUARANTOR: 'Guarantor',
}

/** A fleet client's monthly statement (Automobile), once Empire has sent it. month is YYYY-MM. */
export const getMyStatement = (month: string) =>
  api.get<Record<string, any>>('/portal/statement', { params: { month } }).then((r) => r.data)

/** Message telling a person their logins were combined into one. */
export function combinedMessage(a: PortalAccount, origin: string) {
  const portals = (a.roles?.length ? a.roles : [a.role]).map((r) => ROLE_LABEL[r] || r).join(', ')
  return [
    `Good day ${a.partyName},`,
    'You now have one login for all your Empire International Limited portals' + (portals ? ` (${portals}).` : '.'),
    `Sign in: ${origin}/login`,
    `Username: ${a.username}, with the password you use for it.`,
    a.combinedFrom ? `The username ${a.combinedFrom} no longer works.` : '',
    'After you sign in, use the tabs at the top to move between your portals.',
  ].filter(Boolean).join('\n')
}

/** WhatsApp message with the sign-in details for a new or reset login. */
export function loginMessage(a: PortalAccount, origin: string) {
  return [
    `Good day ${a.partyName},`,
    `Your Empire International Limited ${ROLE_LABEL[a.role]?.toLowerCase() || ''} app is ready.`,
    '',
    ...(a.signInCode
      ? ['1. Open this link on your phone. It signs you in and puts the app on your phone:',
         `${origin}/login?u=${encodeURIComponent(a.username)}&c=${encodeURIComponent(a.signInCode)}`,
         '(The link works once, within 7 days.)',
         '',
         `2. ${a.tempPassword ? 'Choose your own password, then tap' : 'Tap'} Install (Android) or Share, then Add to Home Screen (iPhone).`,
         '']
      : [`Sign in: ${origin}/login`, 'You will be asked to choose your own password the first time you sign in.', '']),
    `Your username: ${a.username}`,
    a.tempPassword ? `Temporary password: ${a.tempPassword}` : 'Your password stays the same.',
    ...(a.signInCode ? [`If the link has expired, sign in at ${origin}/login`] : []),
    'Questions? Call or chat 09066059936.',
  ].join('\n')
}
