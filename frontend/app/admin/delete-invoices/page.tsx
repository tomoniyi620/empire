'use client'
import { Fragment, useState } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { AlertTriangle, ChevronDown, ChevronRight, Trash2 } from 'lucide-react'
import toast from 'react-hot-toast'
import {
  deleteStrayLines, errorMessage, fmtMoney, getInvoicesForCleanup, type CleanupLine,
} from '@/lib/ops'
import { confirmDelete } from '@/lib/confirm'

/*
 * Invoice lines that belong to no invoice (e.g. test lines) are listed and can be deleted here.
 * Invoices themselves (solar or Automobile) are not shown on this page and are never deleted from it.
 */
export default function DeleteInvoicesPage() {
  const qc = useQueryClient()
  const { data, isLoading, error } = useQuery({ queryKey: ['invoice-cleanup'], queryFn: getInvoicesForCleanup })
  const [busy, setBusy] = useState<string | null>(null)
  const [open, setOpen] = useState<Record<string, boolean>>({})
  const toggle = (k: string) => setOpen((o) => ({ ...o, [k]: !o[k] }))

  function refresh() {
    qc.invalidateQueries({ queryKey: ['invoice-cleanup'] })
    qc.invalidateQueries({ queryKey: ['ops-rows'] })
    qc.invalidateQueries({ queryKey: ['ops-report'] })
  }

  async function removeLines(invoiceNo: string, lines: number) {
    if (!(await confirmDelete(`Delete ${lines} invoice line(s) marked "${invoiceNo || '(no invoice no.)'}"? This cannot be undone.`, {}))) return
    setBusy('lines' + invoiceNo)
    try {
      const r = await deleteStrayLines(invoiceNo)
      toast.success(`Deleted ${r.linesDeleted} line(s)`)
      refresh()
    } catch (e) {
      toast.error(errorMessage(e, 'Could not delete'))
    } finally {
      setBusy(null)
    }
  }

  return (
    <div className="space-y-6">
      <div>
        <h1 className="font-heading text-2xl font-bold text-empire-navy flex items-center gap-2"><Trash2 className="text-empire-gold" /> Delete Invoices</h1>
        <p className="text-sm text-gray-500">Remove stray invoice lines, e.g. test lines left behind with no invoice. Invoices themselves are not shown or deleted here.</p>
      </div>
      <div className="flex gap-3 bg-amber-50 border border-amber-200 text-amber-900 rounded-lg p-3 text-sm">
        <AlertTriangle size={18} className="shrink-0 mt-0.5" />
        <p>
          Only stray lines (lines whose invoice number matches no invoice) are listed here. Deleting them cannot be undone.
          Solar and Automobile invoices are never deleted from this page.
        </p>
      </div>

      {isLoading && <p className="text-sm text-gray-500">Loading invoices…</p>}
      {error && <p className="text-sm text-red-600">{errorMessage(error, 'Could not load invoices')}</p>}

      {data && (
        <>
          <Section title="Stray invoice lines" subtitle="Lines whose invoice number matches no invoice">
            {data.strayLines.length === 0 ? <Empty text="No stray lines." /> : (
              <Table head={['Marked invoice no.', 'Lines', 'Total incl. VAT', 'First descriptions', '']}>
                {data.strayLines.map((g) => (
                  <Fragment key={g.invoiceNo || '(blank)'}>
                  <tr>
                    <td className="px-3 py-2 font-mono text-xs">
                      <button onClick={() => toggle('s' + g.invoiceNo)} className="inline-flex items-center gap-1">
                        {open['s' + g.invoiceNo] ? <ChevronDown size={14} /> : <ChevronRight size={14} />}{g.invoiceNo || '(blank)'}
                      </button>
                    </td>
                    <td className="px-3 py-2">{g.lines}</td>
                    <td className="px-3 py-2 text-right tabular-nums">{fmtMoney(g.total)}</td>
                    <td className="px-3 py-2 max-w-md truncate text-gray-600">{g.sample}</td>
                    <td className="px-3 py-2 text-right">
                      <DelButton busy={busy === 'lines' + g.invoiceNo} onClick={() => removeLines(g.invoiceNo, g.lines)} label="Delete lines" />
                    </td>
                  </tr>
                  {open['s' + g.invoiceNo] && <LinesRow items={g.lineItems} colSpan={5} />}
                  </Fragment>
                ))}
              </Table>
            )}
          </Section>

        </>
      )}
    </div>
  )
}

function Section({ title, subtitle, children }: { title: string; subtitle: string; children: React.ReactNode }) {
  return (
    <section className="bg-white rounded-xl border border-gray-100 shadow-sm">
      <div className="px-4 py-3 border-b border-gray-100">
        <h2 className="font-heading font-semibold text-empire-navy">{title}</h2>
        <p className="text-xs text-gray-500">{subtitle}</p>
      </div>
      {children}
    </section>
  )
}

function Table({ head, children }: { head: string[]; children: React.ReactNode }) {
  return (
    <div className="overflow-x-auto">
      <table className="min-w-full text-sm">
        <thead className="bg-empire-cream text-gray-600 text-xs">
          <tr>{head.map((h, i) => <th key={i} className="px-3 py-2 text-left font-medium whitespace-nowrap">{h}</th>)}</tr>
        </thead>
        <tbody className="divide-y divide-gray-100">{children}</tbody>
      </table>
    </div>
  )
}

function Empty({ text }: { text: string }) {
  return <p className="px-4 py-5 text-sm text-gray-500">{text}</p>
}

function DelButton({ onClick, busy, label }: { onClick: () => void; busy: boolean; label: string }) {
  return (
    <button onClick={onClick} disabled={busy}
      className="inline-flex items-center gap-1 text-xs font-medium text-red-700 border border-red-200 rounded-md px-2.5 py-1 hover:bg-red-50 disabled:opacity-50">
      <Trash2 size={13} /> {busy ? 'Deleting…' : label}
    </button>
  )
}

function LinesRow({ items, colSpan }: { items: CleanupLine[]; colSpan: number }) {
  return (
    <tr>
      <td colSpan={colSpan} className="bg-gray-50 px-6 py-3">
        {items.length === 0 ? <p className="text-xs text-gray-500">No lines.</p> : (
          <table className="min-w-full text-xs">
            <thead className="text-gray-500">
              <tr>
                <th className="text-left font-medium py-1 pr-3">Description</th>
                <th className="text-right font-medium py-1 px-3">Qty</th>
                <th className="text-right font-medium py-1 px-3">Unit price</th>
                <th className="text-right font-medium py-1 px-3">Excl. VAT</th>
                <th className="text-right font-medium py-1 px-3">VAT</th>
                <th className="text-right font-medium py-1 pl-3">Incl. VAT</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-gray-200">
              {items.map((l) => (
                <tr key={l.key}>
                  <td className="py-1 pr-3">{l.description || '—'}{l.warrantyNo ? <span className="text-gray-500"> · {l.warrantyNo}</span> : null}</td>
                  <td className="py-1 px-3 text-right tabular-nums">{l.qty}</td>
                  <td className="py-1 px-3 text-right tabular-nums">{fmtMoney(l.unitPrice)}</td>
                  <td className="py-1 px-3 text-right tabular-nums">{fmtMoney(l.totalExclVat)}</td>
                  <td className="py-1 px-3 text-right tabular-nums">{fmtMoney(l.vat)}</td>
                  <td className="py-1 pl-3 text-right tabular-nums">{fmtMoney(l.totalInclVat)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </td>
    </tr>
  )
}
