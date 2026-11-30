export type UserRole = 'SUPER_ADMIN' | 'ADMIN'

export interface AuthUser {
  username: string
  email: string
  role: UserRole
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
  email: string
  role: UserRole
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
