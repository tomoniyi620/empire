'use client'
import { useState } from 'react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { Plus, Pencil, Trash2, EyeOff, X, Save, Upload } from 'lucide-react'
import toast from 'react-hot-toast'
import { getAdminPortfolio, createPortfolioItem, updatePortfolioItem, deletePortfolioItem, uploadMedia } from '@/lib/api'
import type { PortfolioItem } from '@/lib/types'
import MediaPicker from '@/components/admin/MediaPicker'

const MAX_PHOTOS = 6

/** Project categories. Construction and Automobile projects also show on those pages. */
const CATEGORIES = ['Solar', 'Construction', 'Automobile']

const EMPTY_FORM = {
  title: '', description: '',
  beforeImages: [] as string[],
  afterImages: [] as string[],
  category: '', orderIndex: 0, visible: true,
  location: '', projectValue: '', completionDate: '',
}

type FormState = typeof EMPTY_FORM

export default function AdminPortfolioPage() {
  const qc = useQueryClient()
  const [modal, setModal] = useState<{ mode: 'create' | 'edit'; item?: PortfolioItem } | null>(null)
  const [form, setForm] = useState<FormState>(EMPTY_FORM)
  const [picker, setPicker] = useState<{ type: 'before' | 'after' } | null>(null)
  const [deleteId, setDeleteId] = useState<number | null>(null)

  const { data: items = [], isLoading } = useQuery<PortfolioItem[]>({
    queryKey: ['admin-portfolio'],
    queryFn: getAdminPortfolio,
  })

  const { mutate: create, isPending: creating } = useMutation({
    mutationFn: createPortfolioItem,
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['admin-portfolio'] }); closeModal(); toast.success('Project created!') },
    onError: () => toast.error('Failed to create project'),
  })

  const { mutate: update, isPending: updating } = useMutation({
    mutationFn: ({ id, data }: { id: number; data: object }) => updatePortfolioItem(id, data),
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['admin-portfolio'] }); closeModal(); toast.success('Project updated!') },
    onError: () => toast.error('Failed to update project'),
  })

  const { mutate: remove } = useMutation({
    mutationFn: deletePortfolioItem,
    onSuccess: () => { qc.invalidateQueries({ queryKey: ['admin-portfolio'] }); setDeleteId(null); toast.success('Project deleted') },
    onError: () => toast.error('Failed to delete'),
  })

  function openCreate() { setForm(EMPTY_FORM); setModal({ mode: 'create' }) }

  function openEdit(item: PortfolioItem) {
    setForm({
      title: item.title,
      description: item.description ?? '',
      beforeImages: item.beforeImages ?? (item.beforeImage ? [item.beforeImage] : []),
      afterImages: item.afterImages ?? (item.afterImage ? [item.afterImage] : []),
      category: item.category ?? '',
      orderIndex: item.orderIndex,
      visible: item.visible,
      location: item.location ?? '',
      projectValue: item.projectValue ?? '',
      completionDate: item.completionDate ?? '',
    })
    setModal({ mode: 'edit', item })
  }

  function closeModal() { setModal(null); setForm(EMPTY_FORM) }

  function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (modal?.mode === 'edit' && modal.item) {
      update({ id: modal.item.id, data: form })
    } else {
      create(form)
    }
  }

  function addImage(type: 'before' | 'after', url: string) {
    const key = type === 'before' ? 'beforeImages' : 'afterImages'
    setForm((f) => {
      if (f[key].length >= MAX_PHOTOS) return f
      return { ...f, [key]: [...f[key], url] }
    })
  }

  const [uploading, setUploading] = useState<'' | 'before' | 'after'>('')

  /** Uploads several photos at once into the free slots (up to MAX_PHOTOS in all). */
  async function uploadImages(type: 'before' | 'after', list: FileList | null) {
    if (!list?.length) return
    const key = type === 'before' ? 'beforeImages' : 'afterImages'
    const room = MAX_PHOTOS - form[key].length
    const files = Array.from(list).filter((f) => f.type.startsWith('image/'))
    if (files.length > room) toast.error(`Only ${room} more photo${room === 1 ? '' : 's'} fit here; the first ${room} were added.`)
    setUploading(type)
    let added = 0
    for (const f of files.slice(0, room)) {
      try {
        const media = await uploadMedia(f, form.title || 'Project photo')
        addImage(type, media.publicUrl)
        added++
      } catch {
        toast.error(`${f.name}: upload failed (images up to 10 MB)`)
      }
    }
    setUploading('')
    if (added) { qc.invalidateQueries({ queryKey: ['admin-media'] }); toast.success(`${added} photo${added === 1 ? '' : 's'} added`) }
  }

  function removeImage(type: 'before' | 'after', idx: number) {
    const key = type === 'before' ? 'beforeImages' : 'afterImages'
    setForm((f) => ({ ...f, [key]: f[key].filter((_, i) => i !== idx) }))
  }

  const busy = creating || updating

  return (
    <div>
      <div className="flex items-center justify-between mb-6">
        <div>
          <h2 className="text-xl font-heading font-bold text-empire-navy">Portfolio Manager</h2>
          <p className="text-gray-500 text-sm mt-1">Manage before &amp; after project photos (up to {MAX_PHOTOS} each)</p>
        </div>
        <button onClick={openCreate} className="btn-gold text-sm">
          <Plus size={16} /> Add Project
        </button>
      </div>

      {isLoading && <div className="text-center py-10 text-gray-400">Loading...</div>}

      <div className="grid grid-cols-1 md:grid-cols-2 xl:grid-cols-3 gap-5">
        {items.map((item) => (
          <PortfolioCard key={item.id} item={item} onEdit={() => openEdit(item)} onDelete={() => setDeleteId(item.id)} />
        ))}
      </div>

      {items.length === 0 && !isLoading && (
        <div className="text-center py-20 text-gray-400">
          No portfolio items yet.{' '}
          <button onClick={openCreate} className="text-empire-gold hover:underline">Add one now</button>
        </div>
      )}

      {/* Edit / Create modal */}
      {modal && (
        <div className="fixed inset-0 z-50 flex items-start justify-center overflow-y-auto overscroll-contain bg-black/50 p-4">
          <div className="bg-white rounded-lg w-full max-w-2xl max-h-[90vh] overflow-y-auto shadow-2xl">
            <div className="flex items-center justify-between p-5 border-b sticky top-0 bg-white z-10">
              <h3 className="font-heading font-semibold text-empire-navy">
                {modal.mode === 'create' ? 'Add Portfolio Project' : 'Edit Project'}
              </h3>
              <button onClick={closeModal} className="text-gray-400 hover:text-gray-600"><X size={20} /></button>
            </div>

            <form onSubmit={handleSubmit} className="p-5 space-y-5">
              <div>
                <label htmlFor="f-title" className="block text-sm font-medium text-gray-700 mb-1">Project Title *</label>
                <input id="f-title" required value={form.title} onChange={(e) => setForm({ ...form, title: e.target.value })}
                  className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold" />
              </div>

              <div>
                <label htmlFor="f-desc" className="block text-sm font-medium text-gray-700 mb-1">Description</label>
                <textarea id="f-desc" rows={3} value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })}
                  className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold resize-none" />
              </div>

              {/* Before photos */}
              <ImageSlots
                label="Before Photos"
                images={form.beforeImages}
                onRemove={(i) => removeImage('before', i)}
                onAdd={() => setPicker({ type: 'before' })}
                onUpload={(f) => uploadImages('before', f)}
                uploading={uploading === 'before'}
              />

              {/* After photos */}
              <ImageSlots
                label="After Photos"
                images={form.afterImages}
                onRemove={(i) => removeImage('after', i)}
                onAdd={() => setPicker({ type: 'after' })}
                onUpload={(f) => uploadImages('after', f)}
                uploading={uploading === 'after'}
              />

              <div className="grid grid-cols-2 gap-4">
                <div>
                  <label htmlFor="f-category" className="block text-sm font-medium text-gray-700 mb-1">Category</label>
                  <select id="f-category" value={form.category} onChange={(e) => setForm({ ...form, category: e.target.value })}
                    className="w-full border border-gray-200 rounded px-3 py-2 text-sm bg-white focus:outline-none focus:border-empire-gold">
                    <option value="">Choose…</option>
                    {[...CATEGORIES, ...(form.category && !CATEGORIES.includes(form.category) ? [form.category] : [])].map((c) => (
                      <option key={c} value={c}>{c}</option>
                    ))}
                  </select>
                  <p className="text-xs text-gray-400 mt-1">Construction and Automobile projects also show on those pages.</p>
                </div>
                <div>
                  <label htmlFor="f-location" className="block text-sm font-medium text-gray-700 mb-1">Location</label>
                  <input id="f-location" value={form.location} onChange={(e) => setForm({ ...form, location: e.target.value })}
                    className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold" />
                </div>
                <div>
                  <label htmlFor="f-value" className="block text-sm font-medium text-gray-700 mb-1">Project Value</label>
                  <input id="f-value" value={form.projectValue} onChange={(e) => setForm({ ...form, projectValue: e.target.value })}
                    placeholder="e.g. $250,000"
                    className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold" />
                </div>
                <div>
                  <label htmlFor="f-date" className="block text-sm font-medium text-gray-700 mb-1">Completion Date</label>
                  <input id="f-date" value={form.completionDate} onChange={(e) => setForm({ ...form, completionDate: e.target.value })}
                    placeholder="e.g. March 2024"
                    className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold" />
                </div>
                <div>
                  <label htmlFor="f-order" className="block text-sm font-medium text-gray-700 mb-1">Display Order</label>
                  <input id="f-order" type="number" value={form.orderIndex} onChange={(e) => setForm({ ...form, orderIndex: +e.target.value })}
                    className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold" />
                </div>
                <div className="flex items-center gap-3 mt-6">
                  <input type="checkbox" id="visible" checked={form.visible}
                    onChange={(e) => setForm({ ...form, visible: e.target.checked })}
                    className="w-4 h-4 accent-empire-gold" />
                  <label htmlFor="visible" className="text-sm font-medium text-gray-700">Visible on website</label>
                </div>
              </div>

              <div className="flex justify-end gap-3 pt-4 border-t">
                <button type="button" onClick={closeModal} className="btn-outline-gold text-sm px-4 py-2">Cancel</button>
                <button type="submit" disabled={busy} className="btn-gold text-sm px-4 py-2">
                  <Save size={14} /> {busy ? 'Saving...' : 'Save Project'}
                </button>
              </div>
            </form>
          </div>
        </div>
      )}

      {/* Media picker */}
      {picker && (
        <MediaPicker
          onSelect={(url) => { addImage(picker.type, url); setPicker(null) }}
          onClose={() => setPicker(null)}
        />
      )}

      {/* Delete confirm */}
      {deleteId && (
        <div className="fixed inset-0 z-50 flex items-start justify-center overflow-y-auto overscroll-contain bg-black/50 p-4">
          <div className="bg-white rounded-lg p-6 max-w-sm w-full shadow-2xl">
            <h3 className="font-heading font-semibold text-empire-navy mb-2">Delete Project</h3>
            <p className="text-gray-600 text-sm mb-6">This will permanently delete this portfolio item. Are you sure?</p>
            <div className="flex gap-3">
              <button onClick={() => setDeleteId(null)} className="flex-1 btn-outline-gold text-sm py-2">Cancel</button>
              <button onClick={() => remove(deleteId)} className="flex-1 bg-red-600 text-white rounded-sm py-2 text-sm font-medium hover:bg-red-700">Delete</button>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}

// ── Sub-components ────────────────────────────────────────────────────────────

function ImageSlots({
  label, images, onRemove, onAdd, onUpload, uploading,
}: Readonly<{
  label: string
  images: string[]
  onRemove: (i: number) => void
  onAdd: () => void
  onUpload: (files: FileList | null) => void
  uploading: boolean
}>) {
  return (
    <div>
      <label className="block text-sm font-medium text-gray-700 mb-2">
        {label}{' '}
        <span className="text-gray-400 font-normal">({images.length}/{MAX_PHOTOS})</span>
      </label>
      {images.length < MAX_PHOTOS && (
        <label className={`mb-2 inline-flex items-center gap-1.5 btn-navy text-xs px-3 py-1.5 cursor-pointer ${uploading ? 'opacity-60 pointer-events-none' : ''}`}>
          <Upload size={13} /> {uploading ? 'Uploading…' : `Upload photos (up to ${MAX_PHOTOS - images.length} at once)`}
          <input type="file" accept="image/*" multiple className="hidden" disabled={uploading}
            onChange={(e) => { onUpload(e.target.files); e.target.value = '' }} />
        </label>
      )}
      <div className="grid grid-cols-6 gap-2">
        {images.map((url, idx) => (
          <div key={url + idx} className="relative aspect-square group">
            <img
              src={url}
              alt=""
              className="w-full h-full object-cover rounded border border-gray-200"
              onError={(e) => { (e.target as HTMLImageElement).src = '/images/placeholder.jpg' }}
            />
            <button
              type="button"
              onClick={() => onRemove(idx)}
              className="absolute -top-1.5 -right-1.5 w-5 h-5 bg-red-500 text-white rounded-full flex items-center justify-center hover:bg-red-600 opacity-0 group-hover:opacity-100 transition-opacity"
              title="Remove"
            >
              <X size={10} />
            </button>
            <div className="absolute bottom-0 left-0 right-0 bg-black/50 text-white text-[10px] text-center py-0.5 rounded-b opacity-0 group-hover:opacity-100 transition-opacity">
              {idx + 1}
            </div>
          </div>
        ))}
        {images.length < MAX_PHOTOS && (
          <button
            type="button"
            onClick={onAdd}
            className="aspect-square border-2 border-dashed border-gray-200 rounded flex flex-col items-center justify-center text-gray-400 hover:border-empire-gold hover:text-empire-gold transition-colors gap-1"
          >
            <Plus size={18} />
            <span className="text-[10px]">Library</span>
          </button>
        )}
      </div>
    </div>
  )
}

function PortfolioCard({ item, onEdit, onDelete }: Readonly<{
  item: PortfolioItem
  onEdit: () => void
  onDelete: () => void
}>) {
  let beforeImages: string[] = item.beforeImages?.length ? item.beforeImages : []
  if (!beforeImages.length && item.beforeImage) beforeImages = [item.beforeImage]

  let afterImages: string[] = item.afterImages?.length ? item.afterImages : []
  if (!afterImages.length && item.afterImage) afterImages = [item.afterImage]

  const fallback = '/images/placeholder.jpg'
  const beforeSrc = beforeImages[0] || fallback
  const afterSrc  = afterImages[0]  || beforeSrc

  return (
    <div className="admin-card p-0 overflow-hidden group/acard">
      <div className="relative aspect-[16/9] overflow-hidden">
        {/* Before image */}
        <img
          src={beforeSrc}
          alt={`${item.title} — before`}
          className="absolute inset-0 w-full h-full object-cover transition-opacity duration-500"
          onError={(e) => { (e.target as HTMLImageElement).src = fallback }}
        />
        {/* After image fades in on hover */}
        <img
          src={afterSrc}
          alt={`${item.title} — after`}
          className="absolute inset-0 w-full h-full object-cover transition-opacity duration-500 opacity-0 group-hover/acard:opacity-100"
          onError={(e) => { (e.target as HTMLImageElement).src = fallback }}
        />
        {/* Before label */}
        <div className="absolute top-2 left-2 text-xs font-medium px-2 py-0.5 rounded bg-black/60 text-white transition-opacity group-hover/acard:opacity-0 pointer-events-none">
          Before ({beforeImages.length})
        </div>
        {/* After label */}
        <div className="absolute top-2 left-2 text-xs font-medium px-2 py-0.5 rounded bg-empire-gold text-empire-navy opacity-0 transition-opacity group-hover/acard:opacity-100 pointer-events-none">
          After ({afterImages.length})
        </div>
        {!item.visible && (
          <div className="absolute top-2 right-2 bg-red-500 text-white text-xs px-2 py-0.5 rounded flex items-center gap-1 pointer-events-none">
            <EyeOff size={10} /> Hidden
          </div>
        )}
      </div>

      <div className="p-4">
        <h3 className="font-semibold text-empire-navy truncate">{item.title}</h3>
        <div className="flex flex-wrap gap-2 mt-1 text-xs text-gray-500">
          {item.category && <span className="bg-gray-100 px-2 py-0.5 rounded">{item.category}</span>}
          {item.location && <span>{item.location}</span>}
          {item.projectValue && <span className="text-empire-gold font-medium">{item.projectValue}</span>}
        </div>
        <div className="flex gap-2 mt-3">
          <button onClick={onEdit} className="flex-1 flex items-center justify-center gap-1 text-xs py-1.5 border border-gray-200 rounded hover:bg-gray-50 transition-colors">
            <Pencil size={12} /> Edit
          </button>
          <button onClick={onDelete} className="flex items-center justify-center gap-1 text-xs py-1.5 px-3 border border-red-200 text-red-500 rounded hover:bg-red-50 transition-colors">
            <Trash2 size={12} />
          </button>
        </div>
      </div>
    </div>
  )
}
