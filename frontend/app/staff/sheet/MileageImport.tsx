'use client'
import { useRef, useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { FileUp, Gauge } from 'lucide-react'
import toast from 'react-hot-toast'
import { errorMessage, importMileage, type MileageImportResult } from '@/lib/ops'

/**
 * Odometer tab: import the GPS tracker's Monthly Mileage report (iTrackSafeX, PDF). Shows what it found first;
 * nothing is saved until Import is tapped. The same month imported again updates its rows.
 */
export default function MileageImport() {
  const qc = useQueryClient()
  const input = useRef<HTMLInputElement>(null)
  const [file, setFile] = useState<File | null>(null)
  const [preview, setPreview] = useState<MileageImportResult | null>(null)
  const [busy, setBusy] = useState(false)

  async function choose(f: File | undefined) {
    if (!f) return
    setFile(f)
    setPreview(null)
    setBusy(true)
    try { setPreview(await importMileage(f, false)) } catch (e) { toast.error(errorMessage(e, 'Could not read the report')); setFile(null) }
    finally { setBusy(false); if (input.current) input.current.value = '' }
  }

  async function apply() {
    if (!file) return
    setBusy(true)
    try {
      const r = await importMileage(file, true)
      toast.success(`${r.monthName}: ${r.added} added, ${r.updated} updated`)
      qc.invalidateQueries({ queryKey: ['ops-rows', 'Auto_Odometer'] })
      qc.invalidateQueries({ queryKey: ['ops-report'] })
      setPreview(null); setFile(null)
    } catch (e) { toast.error(errorMessage(e, 'Import failed')) }
    finally { setBusy(false) }
  }

  const matched = preview?.cars.filter((c) => c.fleet_car_id) || []
  return (
    <div className="bg-white rounded-lg border border-gray-100 p-3 mb-3">
      <div className="flex items-center justify-between gap-2">
        <span className="flex items-center gap-2 text-sm font-semibold text-empire-navy"><Gauge size={16} className="text-empire-gold-dark" /> GPS tracker mileage</span>
        <button type="button" onClick={() => input.current?.click()} disabled={busy}
          className="flex items-center gap-1 text-xs font-medium border border-empire-gold/50 text-empire-navy bg-empire-cream rounded px-2.5 py-1.5 disabled:opacity-50">
          <FileUp size={14} /> {busy && !preview ? 'Reading…' : 'Import mileage'}
        </button>
        <input ref={input} type="file" accept="application/pdf,.pdf" className="hidden" onChange={(e) => choose(e.target.files?.[0])} />
      </div>
      <p className="text-[11px] text-gray-500 mt-1">
        In iTrackSafeX, download Reports › Monthly Mileage as PDF, then import it here. Cars are matched by plate number.
      </p>
      {preview && (
        <div className="mt-3 space-y-2">
          <p className="text-xs text-gray-700">Found <b>{preview.monthName}</b>:</p>
          <ul className="divide-y divide-gray-100 border border-gray-100 rounded">
            {preview.cars.map((c, i) => (
              <li key={i} className="px-2.5 py-2 text-xs flex items-start justify-between gap-2">
                <span>
                  <span className="font-medium text-empire-navy">{c.fleet_car_id || c.plate}</span>
                  <span className="text-gray-500"> · {c.vehicle || c.name}</span>
                  <span className={`block ${c.fleet_car_id ? 'text-gray-500' : 'text-red-600'}`}>{c.action}</span>
                </span>
                <span className="font-semibold text-empire-navy whitespace-nowrap">{Number(c.km).toLocaleString('en-NG')} km</span>
              </li>
            ))}
          </ul>
          <div className="flex gap-2">
            <button type="button" onClick={apply} disabled={busy || matched.length === 0} className="btn-navy flex-1 justify-center py-2 text-xs disabled:opacity-50">
              {busy ? 'Importing…' : `Import ${matched.length} car${matched.length === 1 ? '' : 's'}`}
            </button>
            <button type="button" onClick={() => { setPreview(null); setFile(null) }} className="px-3 py-2 text-xs text-gray-500 border border-gray-200 rounded-md">Cancel</button>
          </div>
        </div>
      )}
    </div>
  )
}
