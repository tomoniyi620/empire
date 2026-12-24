import axios from 'axios'
import Cookies from 'js-cookie'

const api = axios.create({
  baseURL: '/api',
  headers: { 'Content-Type': 'application/json' },
})

api.interceptors.request.use((config) => {
  const token = Cookies.get('empire_token')
  if (token) config.headers.Authorization = `Bearer ${token}`
  return config
})

api.interceptors.response.use(
  (r) => r,
  (error) => {
    if (error.response?.status === 401) {
      Cookies.remove('empire_token')
      Cookies.remove('empire_user')
      if (typeof window !== 'undefined' && !window.location.pathname.startsWith('/login')) {
        // an admin switched the account off or deleted it: say so on the sign-in page
        const off = String(error.response?.data?.message || '').includes('no longer active')
        window.location.href = off ? '/login/?off=1' : '/login'
      }
    }
    return Promise.reject(error)
  }
)

// Auth
export const login = (username: string, password: string) =>
  api.post('/auth/login', { username, password }).then((r) => r.data)
/** Sign in with the one-time link from the welcome message. */
export const linkLogin = (username: string, code: string) =>
  api.post('/auth/link-login', { username, code }).then((r) => r.data)

/** Sign out. This device stops getting the login's notifications (it is linked again at the next sign-in). */
export async function logout() {
  try {
    const reg = typeof navigator !== 'undefined' && 'serviceWorker' in navigator ? await navigator.serviceWorker.getRegistration('/') : undefined
    const sub = await reg?.pushManager?.getSubscription()
    if (sub) await api.post('/push/unsubscribe', { endpoint: sub.endpoint })
    ;(navigator as any).clearAppBadge?.()?.catch?.(() => {})
  } catch { /* still sign out */ }
  return api.post('/auth/logout')
}

export const getMe = () => api.get('/auth/me').then((r) => r.data)

// Content (public)
export const getContentSection = (section: string) =>
  api.get(`/content/${section}`).then((r) => r.data)

// Content (admin)
export const getAllContent = () => api.get('/admin/content').then((r) => r.data)
export const upsertContent = (data: object) =>
  api.put('/admin/content', data).then((r) => r.data)
export const bulkUpsertContent = (data: object[]) =>
  api.put('/admin/content/bulk', data).then((r) => r.data)
export const deleteContent = (id: number) => api.delete(`/admin/content/${id}`)

// Portfolio (public)
export type PublicReview = { name: string; rating: number; text: string; month: string; business?: string; from?: string }
/** The Automobile business's contact email (Automobile settings); also used on the Construction page. */
export const getAutomobileContact = () => api.get<{ email: string | null }>('/public/automobile-contact').then((r) => r.data)
export const getPublicReviews = () => api.get<PublicReview[]>('/public/reviews').then((r) => r.data)

/** Generator or solar: each Home Series package against the typical generator for that home, at today's fuel prices. */
export type GeneratorVsSolar = {
  available: boolean; reason?: string; petrol?: number; diesel?: number; hours?: number; basis?: string
  packages?: { name: string; price: number; generator: string; litres_hour: number; fuel_month: number; service_month: number
    gen_month: number; gen_five_years: number; payback_months: number | null; five_year_saving: number | null }[]
  service_month?: number; grid_tariff?: number
  catalogue?: { name: string; price: number; maint_year: number; daily_min: number; daily_max: number; panels: number; gen_kva: number | null }[]
}
export const getGeneratorVsSolar = () => api.get<GeneratorVsSolar>('/public/generator-vs-solar').then((r) => r.data)

export const getPublicPortfolio = () => api.get('/portfolio').then((r) => r.data)
export const getPortfolioItem = (id: number) =>
  api.get(`/portfolio/${id}`).then((r) => r.data)

// Portfolio (admin)
export const getAdminPortfolio = () => api.get('/admin/portfolio').then((r) => r.data)
export const createPortfolioItem = (data: object) =>
  api.post('/admin/portfolio', data).then((r) => r.data)
export const updatePortfolioItem = (id: number, data: object) =>
  api.put(`/admin/portfolio/${id}`, data).then((r) => r.data)
export const deletePortfolioItem = (id: number) =>
  api.delete(`/admin/portfolio/${id}`)

// Media
export const getAllMedia = () => api.get('/admin/media').then((r) => r.data)
export const uploadMedia = (file: File, altText?: string) => {
  const form = new FormData()
  form.append('file', file)
  if (altText) form.append('altText', altText)
  return api.post('/admin/media/upload', form, {
    headers: { 'Content-Type': 'multipart/form-data' },
  }).then((r) => r.data)
}
export const deleteMedia = (id: number) => api.delete(`/admin/media/${id}`)

// Analytics
export const getAnalyticsStats = () => api.get('/admin/analytics/stats').then((r) => r.data)
export const getMapData = () => api.get('/admin/analytics/map').then((r) => r.data)

// Users (Super Admin)
export const getAllUsers = () => api.get('/super-admin/users').then((r) => r.data)
export const createUser = (data: object) =>
  api.post('/super-admin/users', data).then((r) => r.data)
export const updateUser = (id: number, data: object) =>
  api.put(`/super-admin/users/${id}`, data).then((r) => r.data)
/** A one-time sign-in link to send a staff member with the app; newPassword also gives them a temporary password. */
export const getAppLink = (id: number, newPassword = false) =>
  api.post(`/super-admin/users/${id}/app-link`, { newPassword }).then((r) => r.data)
export const deleteUser = (id: number) => api.delete(`/super-admin/users/${id}`)
export const getActivityLogs = (page = 0, size = 50) =>
  api.get(`/super-admin/activity-logs?page=${page}&size=${size}`).then((r) => r.data)
export const getUserActivityLogs = (userId: number, page = 0) =>
  api.get(`/super-admin/activity-logs/user/${userId}?page=${page}`).then((r) => r.data)

// Invoices (admin)
export const getInvoices = () => api.get('/admin/invoices').then((r) => r.data)
export const createInvoice = (data: object) =>
  api.post('/admin/invoices', data).then((r) => r.data)
export const updateInvoice = (id: number, data: object) =>
  api.put(`/admin/invoices/${id}`, data).then((r) => r.data)
export const deleteInvoice = (id: number) => api.delete(`/admin/invoices/${id}`)
export const regenerateInvoiceLink = (id: number) =>
  api.post(`/admin/invoices/${id}/regenerate-link`).then((r) => r.data)
export const downloadInvoicePdf = async (id: number, invoiceNumber: string) => {
  const r = await api.get(`/admin/invoices/${id}/pdf`, { responseType: 'blob' })
  const url = URL.createObjectURL(r.data)
  const a = document.createElement('a')
  a.href = url
  a.download = `${invoiceNumber}.pdf`
  a.click()
  URL.revokeObjectURL(url)
}

// Invoices (public viewer)
export const getPublicInvoice = (token: string) =>
  api.get(`/invoices/public/${encodeURIComponent(token)}`).then((r) => r.data)
export const publicInvoicePdfUrl = (token: string, download = false) =>
  `/api/invoices/public/${encodeURIComponent(token)}/pdf${download ? '?download=true' : ''}`

// Visit tracking (public)
export const recordVisit = (pagePath: string, referrer?: string, sessionId?: string) =>
  api.post('/visit', { pagePath, referrer, sessionId }).catch(() => {})

export default api
