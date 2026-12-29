export type UserRole = 'SUPER_ADMIN' | 'ADMIN' | 'STAFF' | 'CUSTOMER' | 'TECHNICIAN' | 'SUPPLIER' | 'MARKETER'
  | 'AUTO_CUSTOMER' | 'AUTO_CLIENT' | 'AUTO_VENDOR' | 'AUTO_MARKETER' | 'GUARANTOR'
export type Department = 'SALES' | 'FINANCE' | 'OPERATIONS' | 'LEGAL_HR' | 'AUTOMOBILE' | 'ACCOUNTS' | 'AUTO_SALES' | 'AUTO_FINANCE' | 'AUTO_OPERATIONS' | 'SAFETY'

export interface AuthUser {
  username: string
  email: string
  role: UserRole
  department?: Department | null
  /** Every department of a staff user, main first (someone can work in both businesses). */
  departments?: string[]
  /** Every portal role of this login: a marketer who is also a customer, or a staff member who is a customer. */
  roles?: string[]
  partyName?: string | null
  mustChangePassword?: boolean
  token: string
}

export interface SiteContent {
  id: number
  section: string
  contentKey: string
  value: string | null
  label: string | null
  contentType: 'TEXT' | 'HTML' | 'IMAGE_URL' | 'URL'
  updatedAt: string
}

export interface PortfolioItem {
  id: number
  title: string
  description: string | null
  beforeImage: string | null
  afterImage: string | null
  beforeImages: string[]
  afterImages: string[]
  category: string | null
  orderIndex: number
  visible: boolean
  location: string | null
  projectValue: string | null
  completionDate: string | null
  createdAt: string
}

export interface MediaFile {
  id: number
  filename: string
  originalName: string
  publicUrl: string
  mimeType: string
  fileSize: number
  altText: string | null
  createdAt: string
}

export interface User {
  id: number
  username: string
  fullName?: string | null
  phone?: string | null
  email: string
  role: UserRole
  department?: Department | null
  /** More departments, comma separated, e.g. "AUTOMOBILE". */
  extraDepartments?: string | null
  /** Staff only: approves payments, reversals and power-on overrides. */
  manager?: boolean | null
  /** More portal roles, comma separated, e.g. "CUSTOMER". */
  extraRoles?: string | null
  partyName?: string | null
  active: boolean
  lastLoginAt: string | null
  createdAt: string
}

export interface ActivityLog {
  id: number
  user: { id: number; username: string; role: UserRole } | null
  action: string
  details: string | null
  resourceType: string | null
  resourceId: number | null
  ipAddress: string | null
  createdAt: string
}

export interface AnalyticsStats {
  totalVisits30d: number
  totalVisits7d: number
  totalVisits24h: number
  adminActions30d: number
  dailyVisits: { date: string; visits: number }[]
  topPages: { page: string; visits: number }[]
  visitsByHour: { hour: number; visits: number }[]
  visitsByCountry: { country: string; code: string; visits: number }[]
}

export interface MapPoint {
  lat: number
  lng: number
  city: string
  country: string
  visits: number
}

export interface ContentSection {
  [key: string]: string
}

export type InvoiceStatus = 'DRAFT' | 'SENT' | 'PAID' | 'CANCELLED'

export interface InvoiceLineItem {
  description: string
  quantity: number
  unitPrice: number
  amount?: number
}

export interface Invoice {
  id: number
  invoiceNumber: string
  publicToken: string
  clientName: string
  clientEmail: string | null
  clientAddress: string | null
  issueDate: string
  dueDate: string | null
  status: InvoiceStatus
  currency: string
  taxRate: number
  notes: string | null
  items: InvoiceLineItem[]
  subtotal: number
  taxAmount: number
  total: number
  createdAt: string
  updatedAt: string
}
