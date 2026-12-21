'use client'
import { Suspense } from 'react'
import { useSearchParams } from 'next/navigation'
import { useQuery } from '@tanstack/react-query'
import { Download, Printer } from 'lucide-react'
import { getContentSection, getPublicInvoice, publicInvoicePdfUrl } from '@/lib/api'
import type { ContentSection, Invoice, InvoiceStatus } from '@/lib/types'
import { cn, formatDay, formatMoney } from '@/lib/utils'
import Tagline from '@/components/Tagline'

const STATUS_STYLES: Record<InvoiceStatus, string> = {
  DRAFT: 'bg-gray-100 text-gray-600',
  SENT: 'bg-blue-100 text-blue-700',
  PAID: 'bg-green-100 text-green-700',
  CANCELLED: 'bg-red-100 text-red-600',
}

export default function InvoiceViewerPage() {
  return (
    <Suspense fallback={<Centered>Loading invoice...</Centered>}>
      <InvoiceViewer />
    </Suspense>
  )
}

function InvoiceViewer() {
  const token = useSearchParams().get('token') ?? ''

  const { data: invoice, isLoading, isError } = useQuery<Invoice>({
    queryKey: ['public-invoice', token],
    queryFn: () => getPublicInvoice(token),
    enabled: !!token,
    retry: false,
  })
  const { data: contact = {} } = useQuery<ContentSection>({ queryKey: ['content', 'contact'], queryFn: () => getContentSection('contact') })
  const { data: footer = {} } = useQuery<ContentSection>({ queryKey: ['content', 'footer'], queryFn: () => getContentSection('footer') })

  if (!token || isError) return <Centered>This invoice link is invalid or has expired.</Centered>
  if (isLoading || !invoice) return <Centered>Loading invoice...</Centered>

  const cur = invoice.currency

  return (
    <div className="min-h-screen bg-gray-100 py-10 px-4 print:bg-white print:p-0">
      <div className="max-w-3xl mx-auto">
        <div className="flex justify-end gap-3 mb-4 print:hidden">
          <button onClick={() => window.print()} className="btn-outline-gold text-sm">
            <Printer size={16} /> Print
          </button>
          <a href={publicInvoicePdfUrl(token, true)} className="btn-gold text-sm">
            <Download size={16} /> Download PDF
          </a>
        </div>

        <div className="bg-white shadow-lg rounded-lg p-8 md:p-12 print:shadow-none print:rounded-none">
          {/* Header */}
          <div className="flex flex-col md:flex-row md:justify-between gap-6 border-b-4 border-empire-gold pb-6">
            <div>
              <div className="font-heading font-bold text-xl text-empire-navy">{footer.site_title || 'Empire International'}</div>
              <div className="text-sm text-gray-500 mt-1 space-y-0.5">
                {contact.address && <div>{contact.address}</div>}
                {contact.phone && <div>{contact.phone}</div>}
                {contact.email && <div>{contact.email}</div>}
              </div>
            </div>
            <div className="md:text-right">
              <div className="font-heading font-bold text-3xl text-empire-navy tracking-wide">INVOICE</div>
              <div className="text-empire-gold font-semibold">{invoice.invoiceNumber}</div>
              <div className="text-sm text-gray-500 mt-2">Issued: {formatDay(invoice.issueDate)}</div>
              {invoice.dueDate && <div className="text-sm text-gray-500">Due: {formatDay(invoice.dueDate)}</div>}
              <span className={cn('inline-block mt-2 px-2 py-0.5 rounded text-xs font-medium', STATUS_STYLES[invoice.status])}>
                {invoice.status}
              </span>
            </div>
          </div>

          {/* Bill to */}
          <div className="mt-6">
            <div className="text-xs font-bold text-empire-gold tracking-wider">BILL TO</div>
            <div className="font-semibold text-empire-navy mt-1">{invoice.clientName}</div>
            {invoice.clientAddress && <div className="text-sm text-gray-600 whitespace-pre-line">{invoice.clientAddress}</div>}
            {invoice.clientEmail && <div className="text-sm text-gray-600">{invoice.clientEmail}</div>}
          </div>

          {/* Items */}
          <div className="mt-8 overflow-x-auto">
            <table className="w-full text-sm">
              <thead>
                <tr className="bg-empire-navy text-white">
                  <th className="text-left px-3 py-2 font-medium">Description</th>
                  <th className="text-right px-3 py-2 font-medium">Qty</th>
                  <th className="text-right px-3 py-2 font-medium">Unit Price</th>
                  <th className="text-right px-3 py-2 font-medium">Amount</th>
                </tr>
              </thead>
              <tbody>
                {invoice.items.map((it, i) => (
                  <tr key={i} className={i % 2 ? 'bg-gray-50' : ''}>
                    <td className="px-3 py-2">{it.description}</td>
                    <td className="px-3 py-2 text-right">{it.quantity}</td>
                    <td className="px-3 py-2 text-right">{formatMoney(it.unitPrice, cur)}</td>
                    <td className="px-3 py-2 text-right">{formatMoney(it.amount ?? it.quantity * it.unitPrice, cur)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>

          {/* Totals */}
          <div className="mt-6 flex justify-end">
            <div className="w-full sm:w-72 text-sm space-y-2">
              <div className="flex justify-between"><span className="text-gray-500">Subtotal</span><span>{formatMoney(invoice.subtotal, cur)}</span></div>
              {invoice.taxRate > 0 && (
                <div className="flex justify-between"><span className="text-gray-500">Tax ({invoice.taxRate}%)</span><span>{formatMoney(invoice.taxAmount, cur)}</span></div>
              )}
              <div className="flex justify-between bg-empire-navy text-white font-bold px-3 py-2 rounded-sm">
                <span>Total</span><span>{formatMoney(invoice.total, cur)}</span>
              </div>
            </div>
          </div>

          {invoice.notes && (
            <div className="mt-8">
              <div className="text-xs font-bold text-empire-gold tracking-wider">NOTES</div>
              <div className="text-sm text-gray-600 whitespace-pre-line mt-1">{invoice.notes}</div>
            </div>
          )}

          <div className="mt-10 text-center text-empire-gold text-sm font-medium">Thank you for your business.</div>
          <Tagline />
        </div>
      </div>
    </div>
  )
}

function Centered({ children }: Readonly<{ children: React.ReactNode }>) {
  return <div className="min-h-screen flex items-center justify-center text-gray-500">{children}</div>
}
