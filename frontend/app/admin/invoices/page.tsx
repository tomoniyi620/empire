'use client'
import { useState } from 'react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { Plus, Pencil, Trash2, X, Save, Download, Link2, ExternalLink, RefreshCw } from 'lucide-react'
import toast from 'react-hot-toast'
import {
  getInvoices, createInvoice, updateInvoice, deleteInvoice,
  downloadInvoicePdf, regenerateInvoiceLink,
} from '@/lib/api'
import type { Invoice, InvoiceLineItem, InvoiceStatus } from '@/lib/types'
import { cn, formatDay, formatMoney } from '@/lib/utils'
import { shareOrigin } from '@/lib/site'

const STATUSES: InvoiceStatus[] = ['DRAFT', 'SENT', 'PAID', 'CANCELLED']
const CURRENCIES = ['NGN', 'USD', 'GBP', 'EUR']

const STATUS_STYLES: Record<InvoiceStatus, string> = {
  DRAFT: 'bg-gray-100 text-gray-600',
  SENT: 'bg-blue-100 text-blue-700',
  PAID: 'bg-green-100 text-green-700',
  CANCELLED: 'bg-red-100 text-red-600',
}

const today = () => new Date().toISOString().slice(0, 10)

const emptyItem = (): InvoiceLineItem => ({ description: '', quantity: 1, unitPrice: 0 })

const emptyForm = () => ({
  clientName: '', clientEmail: '', clientAddress: '',
  issueDate: today(), dueDate: '',
  status: 'DRAFT' as InvoiceStatus, currency: 'NGN', taxRate: 0, notes: '',
  items: [emptyItem()],
})

type FormState = ReturnType<typeof emptyForm>

const inputCls = 'w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold'

function shareUrl(inv: Invoice) {
  return `${shareOrigin()}/invoice/?token=${encodeURIComponent(inv.publicToken)}`
}

export default function AdminInvoicesPage() {
  const qc = useQueryClient()
  const [modal, setModal] = useState<{ mode: 'create' | 'edit'; invoice?: Invoice } | null>(null)
  const [form, setForm] = useState<FormState>(emptyForm)
  const [deleteId, setDeleteId] = useState<number | null>(null)

  const { data: invoices = [], isLoading } = useQuery<Invoice[]>({
    queryKey: ['admin-invoices'],
    queryFn: getInvoices,
  })

  const refresh = () => qc.invalidateQueries({ queryKey: ['admin-invoices'] })

  const { mutate: create, isPending: creating } = useMutation({
    mutationFn: createInvoice,
    onSuccess: () => { refresh(); closeModal(); toast.success('Invoice created') },
    onError: () => toast.error('Failed to create invoice'),
  })

  const { mutate: update, isPending: updating } = useMutation({
    mutationFn: ({ id, data }: { id: number; data: object }) => updateInvoice(id, data),
    onSuccess: () => { refresh(); closeModal(); toast.success('Invoice updated') },
    onError: () => toast.error('Failed to update invoice'),
  })

  const { mutate: remove } = useMutation({
    mutationFn: deleteInvoice,
    onSuccess: () => { refresh(); setDeleteId(null); toast.success('Invoice deleted') },
    onError: () => toast.error('Failed to delete invoice'),
  })

  const { mutate: regenerate } = useMutation({
    mutationFn: regenerateInvoiceLink,
    onSuccess: () => { refresh(); toast.success('New share link generated; the old link no longer works') },
    onError: () => toast.error('Failed to regenerate link'),
  })

  function openCreate() { setForm(emptyForm()); setModal({ mode: 'create' }) }

  function openEdit(inv: Invoice) {
    setForm({
      clientName: inv.clientName,
      clientEmail: inv.clientEmail ?? '',
      clientAddress: inv.clientAddress ?? '',
      issueDate: inv.issueDate,
      dueDate: inv.dueDate ?? '',
      status: inv.status,
      currency: inv.currency,
      taxRate: inv.taxRate,
      notes: inv.notes ?? '',
      items: inv.items.map(({ description, quantity, unitPrice }) => ({ description, quantity, unitPrice })),
    })
    setModal({ mode: 'edit', invoice: inv })
  }

  function closeModal() { setModal(null); setForm(emptyForm()) }

  function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    const data = {
      ...form,
      clientEmail: form.clientEmail || null,
      dueDate: form.dueDate || null,
    }
    if (modal?.mode === 'edit' && modal.invoice) update({ id: modal.invoice.id, data })
    else create(data)
  }

  function setItem(idx: number, patch: Partial<InvoiceLineItem>) {
    setForm((f) => ({ ...f, items: f.items.map((it, i) => (i === idx ? { ...it, ...patch } : it)) }))
  }

  async function handleDownload(inv: Invoice) {
    try { await downloadInvoicePdf(inv.id, inv.invoiceNumber) }
    catch { toast.error('Failed to download PDF') }
  }

  async function handleCopyLink(inv: Invoice) {
    if (inv.status === 'DRAFT') {
      toast.error('Draft invoices are not publicly viewable. Change the status to Sent first.')
      return
    }
    await navigator.clipboard.writeText(shareUrl(inv))
    toast.success('Share link copied')
  }

  const subtotal = form.items.reduce((s, it) => s + (Number(it.quantity) || 0) * (Number(it.unitPrice) || 0), 0)
  const tax = subtotal * (Number(form.taxRate) || 0) / 100
  const busy = creating || updating

  return (
    <div>
      <div className="flex items-center justify-between mb-6">
        <div>
          <h2 className="text-xl font-heading font-bold text-empire-navy">Invoices</h2>
          <p className="text-gray-500 text-sm mt-1">Create invoices, download PDFs and share a view link with clients</p>
        </div>
        <button onClick={openCreate} className="btn-gold text-sm">
          <Plus size={16} /> New Invoice
        </button>
      </div>

      {isLoading && <div className="text-center py-10 text-gray-400">Loading...</div>}

      {invoices.length > 0 && (
        <div className="bg-white rounded-lg shadow-sm border border-gray-100 overflow-x-auto">
          <table className="w-full text-sm">
            <thead className="bg-gray-50 text-gray-500 text-left">
              <tr>
                <th className="px-4 py-3 font-medium">Invoice #</th>
                <th className="px-4 py-3 font-medium">Client</th>
                <th className="px-4 py-3 font-medium">Issued</th>
                <th className="px-4 py-3 font-medium">Due</th>
                <th className="px-4 py-3 font-medium text-right">Total</th>
                <th className="px-4 py-3 font-medium">Status</th>
                <th className="px-4 py-3 font-medium text-right">Actions</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-gray-100">
              {invoices.map((inv) => (
                <tr key={inv.id} className="hover:bg-gray-50">
                  <td className="px-4 py-3 font-medium text-empire-navy">{inv.invoiceNumber}</td>
                  <td className="px-4 py-3">{inv.clientName}</td>
                  <td className="px-4 py-3 text-gray-500">{formatDay(inv.issueDate)}</td>
                  <td className="px-4 py-3 text-gray-500">{formatDay(inv.dueDate)}</td>
                  <td className="px-4 py-3 text-right font-medium">{formatMoney(inv.total, inv.currency)}</td>
                  <td className="px-4 py-3">
                    <span className={cn('px-2 py-0.5 rounded text-xs font-medium', STATUS_STYLES[inv.status])}>{inv.status}</span>
                  </td>
                  <td className="px-4 py-3">
                    <div className="flex items-center justify-end gap-1">
                      <IconBtn title="Download PDF" onClick={() => handleDownload(inv)}><Download size={16} /></IconBtn>
                      <IconBtn title="Copy share link" onClick={() => handleCopyLink(inv)}><Link2 size={16} /></IconBtn>
                      {inv.status !== 'DRAFT' && (
                        <a href={shareUrl(inv)} target="_blank" rel="noopener noreferrer" title="Open viewer"
                          className="p-2 text-gray-400 hover:text-empire-gold"><ExternalLink size={16} /></a>
                      )}
                      <IconBtn title="Regenerate share link" onClick={() => regenerate(inv.id)}><RefreshCw size={16} /></IconBtn>
                      <IconBtn title="Edit" onClick={() => openEdit(inv)}><Pencil size={16} /></IconBtn>
                      <IconBtn title="Delete" danger onClick={() => setDeleteId(inv.id)}><Trash2 size={16} /></IconBtn>
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}

      {invoices.length === 0 && !isLoading && (
        <div className="text-center py-20 text-gray-400">
          No invoices yet.{' '}
          <button onClick={openCreate} className="text-empire-gold hover:underline">Create one now</button>
        </div>
      )}

      {/* Create / Edit modal */}
      {modal && (
        <div className="fixed inset-0 z-50 flex items-start justify-center overflow-y-auto overscroll-contain bg-black/50 p-4">
          <div className="bg-white rounded-lg w-full max-w-3xl max-h-[90vh] overflow-y-auto shadow-2xl">
            <div className="flex items-center justify-between p-5 border-b sticky top-0 bg-white z-10">
              <h3 className="font-heading font-semibold text-empire-navy">
                {modal.mode === 'create' ? 'New Invoice' : `Edit ${modal.invoice?.invoiceNumber}`}
              </h3>
              <button onClick={closeModal} className="text-gray-400 hover:text-gray-600" aria-label="Close"><X size={20} /></button>
            </div>

            <form onSubmit={handleSubmit} className="p-5 space-y-5">
              <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                <Field id="i-client" label="Client Name *">
                  <input id="i-client" required maxLength={200} value={form.clientName}
                    onChange={(e) => setForm({ ...form, clientName: e.target.value })} className={inputCls} />
                </Field>
                <Field id="i-email" label="Client Email">
                  <input id="i-email" type="email" maxLength={200} value={form.clientEmail}
                    onChange={(e) => setForm({ ...form, clientEmail: e.target.value })} className={inputCls} />
                </Field>
              </div>

              <Field id="i-address" label="Client Address">
                <textarea id="i-address" rows={2} value={form.clientAddress}
                  onChange={(e) => setForm({ ...form, clientAddress: e.target.value })} className={inputCls} />
              </Field>

              <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
                <Field id="i-issue" label="Issue Date *">
                  <input id="i-issue" type="date" required value={form.issueDate}
                    onChange={(e) => setForm({ ...form, issueDate: e.target.value })} className={inputCls} />
                </Field>
                <Field id="i-due" label="Due Date">
                  <input id="i-due" type="date" value={form.dueDate} min={form.issueDate}
                    onChange={(e) => setForm({ ...form, dueDate: e.target.value })} className={inputCls} />
                </Field>
                <Field id="i-status" label="Status">
                  <select id="i-status" value={form.status}
                    onChange={(e) => setForm({ ...form, status: e.target.value as InvoiceStatus })} className={inputCls}>
                    {STATUSES.map((s) => <option key={s} value={s}>{s}</option>)}
                  </select>
                </Field>
                <Field id="i-currency" label="Currency">
                  <select id="i-currency" value={form.currency}
                    onChange={(e) => setForm({ ...form, currency: e.target.value })} className={inputCls}>
                    {CURRENCIES.map((c) => <option key={c} value={c}>{c}</option>)}
                  </select>
                </Field>
              </div>

              {/* Line items */}
              <div>
                <div className="text-sm font-medium text-gray-700 mb-2">Line Items *</div>
                <div className="space-y-2">
                  <div className="hidden md:grid grid-cols-12 gap-2 text-xs text-gray-400 px-1">
                    <div className="col-span-6">Description</div>
                    <div className="col-span-2">Qty</div>
                    <div className="col-span-2">Unit Price</div>
                    <div className="col-span-2 text-right">Amount</div>
                  </div>
                  {form.items.map((it, idx) => (
                    <div key={idx} className="grid grid-cols-12 gap-2 items-center">
                      <input required aria-label="Description" placeholder="Description" maxLength={500} value={it.description}
                        onChange={(e) => setItem(idx, { description: e.target.value })} className={cn(inputCls, 'col-span-12 md:col-span-6')} />
                      <input required aria-label="Quantity" type="number" min={0} step="any" value={it.quantity}
                        onChange={(e) => setItem(idx, { quantity: Number(e.target.value) })} className={cn(inputCls, 'col-span-3 md:col-span-2')} />
                      <input required aria-label="Unit price" type="number" min={0} step="0.01" value={it.unitPrice}
                        onChange={(e) => setItem(idx, { unitPrice: Number(e.target.value) })} className={cn(inputCls, 'col-span-4 md:col-span-2')} />
                      <div className="col-span-4 md:col-span-1 text-right text-sm text-gray-600">
                        {formatMoney((Number(it.quantity) || 0) * (Number(it.unitPrice) || 0), form.currency)}
                      </div>
                      <button type="button" aria-label="Remove line" disabled={form.items.length === 1}
                        onClick={() => setForm((f) => ({ ...f, items: f.items.filter((_, i) => i !== idx) }))}
                        className="col-span-1 text-gray-400 hover:text-red-500 disabled:opacity-30 flex justify-center">
                        <X size={16} />
                      </button>
                    </div>
                  ))}
                </div>
                <button type="button" onClick={() => setForm((f) => ({ ...f, items: [...f.items, emptyItem()] }))}
                  className="mt-2 text-sm text-empire-gold hover:underline flex items-center gap-1">
                  <Plus size={14} /> Add line
                </button>
              </div>

              <div className="grid grid-cols-1 md:grid-cols-2 gap-4 items-start">
                <div className="space-y-4">
                  <Field id="i-tax" label="Tax Rate (%)">
                    <input id="i-tax" type="number" min={0} max={100} step="0.01" value={form.taxRate}
                      onChange={(e) => setForm({ ...form, taxRate: Number(e.target.value) })} className={inputCls} />
                  </Field>
                  <Field id="i-notes" label="Notes / Payment Instructions">
                    <textarea id="i-notes" rows={3} value={form.notes}
                      onChange={(e) => setForm({ ...form, notes: e.target.value })} className={inputCls} />
                  </Field>
                </div>
                <div className="bg-gray-50 rounded p-4 text-sm space-y-2">
                  <div className="flex justify-between"><span className="text-gray-500">Subtotal</span><span>{formatMoney(subtotal, form.currency)}</span></div>
                  <div className="flex justify-between"><span className="text-gray-500">Tax</span><span>{formatMoney(tax, form.currency)}</span></div>
                  <div className="flex justify-between font-bold text-empire-navy border-t pt-2"><span>Total</span><span>{formatMoney(subtotal + tax, form.currency)}</span></div>
                </div>
              </div>

              <div className="flex justify-end gap-3 pt-2 border-t">
                <button type="button" onClick={closeModal} className="px-4 py-2 text-sm text-gray-600 hover:text-gray-800">Cancel</button>
                <button type="submit" disabled={busy} className="btn-gold text-sm disabled:opacity-60">
                  <Save size={16} /> {busy ? 'Saving...' : 'Save Invoice'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Delete confirmation */}
      {deleteId !== null && (
        <div className="fixed inset-0 z-50 flex items-start justify-center overflow-y-auto overscroll-contain bg-black/50 p-4">
          <div className="bg-white rounded-lg p-6 max-w-sm w-full shadow-2xl">
            <h3 className="font-heading font-semibold text-empire-navy mb-2">Delete invoice?</h3>
            <p className="text-sm text-gray-500 mb-5">This cannot be undone and the share link will stop working.</p>
            <div className="flex justify-end gap-3">
              <button onClick={() => setDeleteId(null)} className="px-4 py-2 text-sm text-gray-600">Cancel</button>
              <button onClick={() => remove(deleteId)} className="px-4 py-2 text-sm bg-red-500 text-white rounded hover:bg-red-600">Delete</button>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}

function Field({ id, label, children }: Readonly<{ id: string; label: string; children: React.ReactNode }>) {
  return (
    <div>
      <label htmlFor={id} className="block text-sm font-medium text-gray-700 mb-1">{label}</label>
      {children}
    </div>
  )
}

function IconBtn({ title, onClick, danger, children }: Readonly<{ title: string; onClick: () => void; danger?: boolean; children: React.ReactNode }>) {
  return (
    <button type="button" title={title} aria-label={title} onClick={onClick}
      className={cn('p-2 text-gray-400', danger ? 'hover:text-red-500' : 'hover:text-empire-gold')}>
      {children}
    </button>
  )
}
