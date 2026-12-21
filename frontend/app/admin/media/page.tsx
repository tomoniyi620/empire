'use client'
import { useState, useCallback } from 'react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { useDropzone } from 'react-dropzone'
import { Upload, Trash2, Copy, Search, X } from 'lucide-react'
import toast from 'react-hot-toast'
import { getAllMedia, uploadMedia, deleteMedia } from '@/lib/api'
import type { MediaFile } from '@/lib/types'
import { formatFileSize, formatDate } from '@/lib/utils'

function copyUrl(url: string) {
  navigator.clipboard.writeText(url)
  toast.success('URL copied!')
}

export default function MediaLibraryPage() {
  const qc = useQueryClient()
  const [search, setSearch] = useState('')
  const [selected, setSelected] = useState<MediaFile | null>(null)
  const [deleteId, setDeleteId] = useState<number | null>(null)
  const [uploading, setUploading] = useState(false)

  const { data: files = [], isLoading } = useQuery<MediaFile[]>({
    queryKey: ['admin-media'],
    queryFn: getAllMedia,
  })

  const { mutate: remove } = useMutation({
    mutationFn: deleteMedia,
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['admin-media'] })
      setDeleteId(null)
      setSelected(null)
      toast.success('File deleted')
    },
    onError: () => toast.error('Failed to delete'),
  })

  const onDrop = useCallback(async (acceptedFiles: File[]) => {
    setUploading(true)
    for (const file of acceptedFiles) {
      try {
        const media = await uploadMedia(file)
        // Inject new file at the top of the cache immediately — no refetch delay
        qc.setQueryData<MediaFile[]>(['admin-media'], (prev = []) => [media, ...prev])
        toast.success(`Uploaded: ${file.name}`)
      } catch {
        toast.error(`Failed to upload: ${file.name}`)
      }
    }
    setUploading(false)
  }, [qc])

  const { getRootProps, getInputProps, isDragActive } = useDropzone({
    onDrop,
    accept: { 'image/*': ['.jpeg', '.jpg', '.png', '.gif', '.webp', '.svg'] },
    maxSize: 10 * 1024 * 1024,
  })

  const filtered = files.filter((f) =>
    !search || f.originalName.toLowerCase().includes(search.toLowerCase())
  )

  let dropText = 'Drag & drop images here, or click to browse'
  if (uploading) dropText = 'Uploading...'
  else if (isDragActive) dropText = 'Drop images here'

  let gridContent: React.ReactNode
  if (isLoading) {
    gridContent = <div className="text-center py-20 text-gray-400">Loading...</div>
  } else if (filtered.length === 0) {
    gridContent = <div className="text-center py-20 text-gray-400">No media found</div>
  } else {
    gridContent = (
      <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 lg:grid-cols-5 xl:grid-cols-6 gap-3">
        {filtered.map((file) => (
          <div
            key={file.id}
            className={`relative aspect-square border rounded-lg overflow-hidden transition-all group ${
              selected?.id === file.id ? 'ring-2 ring-empire-gold border-empire-gold' : 'border-gray-200 hover:border-empire-gold'
            }`}
          >
            {file.mimeType === 'application/pdf' ? (
              <div className="w-full h-full flex flex-col items-center justify-center gap-1 bg-empire-cream text-empire-navy pointer-events-none">
                <span className="text-lg font-bold">PDF</span>
                <span className="px-2 text-[11px] text-gray-500 text-center line-clamp-2">{file.originalName}</span>
              </div>
            ) : (
              <img
                src={file.publicUrl}
                alt={file.altText || file.originalName}
                className="w-full h-full object-cover pointer-events-none"
              />
            )}
            {/* Full-card select button sits at z-0; action buttons at z-10 capture their own clicks first */}
            <button
              type="button"
              aria-label={`Select ${file.originalName}`}
              onClick={() => setSelected(file)}
              className="absolute inset-0 w-full h-full focus:outline-none focus-visible:ring-2 focus-visible:ring-empire-gold"
            />
            <div className="absolute inset-0 bg-black/0 group-hover:bg-black/40 transition-colors flex items-center justify-center pointer-events-none">
              <div className="opacity-0 group-hover:opacity-100 flex gap-2 pointer-events-auto relative z-10">
                <button onClick={() => copyUrl(file.publicUrl)}
                  className="p-2 bg-white rounded-full shadow hover:bg-empire-gold transition-colors">
                  <Copy size={14} className="text-empire-navy" />
                </button>
                <button onClick={() => setDeleteId(file.id)}
                  className="p-2 bg-white rounded-full shadow hover:bg-red-500 hover:text-white transition-colors">
                  <Trash2 size={14} className="text-red-500 group-hover:text-inherit" />
                </button>
              </div>
            </div>
          </div>
        ))}
      </div>
    )
  }

  return (
    <div className="space-y-6">
      <div>
        <h2 className="text-xl font-heading font-bold text-empire-navy">Media Library</h2>
        <p className="text-gray-500 text-sm mt-1">{files.length} files • Upload images for use across the website</p>
      </div>

      {/* Drop zone */}
      <div
        {...getRootProps()}
        className={`border-2 border-dashed rounded-lg p-10 text-center cursor-pointer transition-colors ${
          isDragActive ? 'border-empire-gold bg-empire-gold/5' : 'border-gray-200 hover:border-empire-gold'
        }`}
      >
        <input {...getInputProps()} />
        <Upload size={28} className={`mx-auto mb-3 ${isDragActive ? 'text-empire-gold' : 'text-gray-300'}`} />
        <p className="text-gray-500 text-sm">{dropText}</p>
        <p className="text-xs text-gray-400 mt-1">JPEG, PNG, GIF, WebP, SVG · Max 10MB each</p>
      </div>

      {/* Search */}
      <div className="relative">
        <Search size={16} className="absolute left-3 top-1/2 -translate-y-1/2 text-gray-400" />
        <input
          value={search}
          onChange={(e) => setSearch(e.target.value)}
          placeholder="Search files..."
          className="w-full border border-gray-200 rounded-lg pl-10 pr-4 py-2.5 text-sm focus:outline-none focus:border-empire-gold"
        />
      </div>

      {/* Grid */}
      {gridContent}

      {/* File detail panel */}
      {selected && (
        <div className="fixed right-0 top-0 h-full w-80 bg-white shadow-2xl border-l border-gray-100 z-40 p-5 overflow-y-auto">
          <div className="flex items-center justify-between mb-4">
            <h3 className="font-heading font-semibold text-empire-navy">File Details</h3>
            <button onClick={() => setSelected(null)}><X size={18} className="text-gray-400" /></button>
          </div>
          {selected.mimeType === 'application/pdf' ? (
            <a href={selected.publicUrl} target="_blank" rel="noopener noreferrer"
              className="w-full aspect-square rounded-lg mb-4 flex items-center justify-center bg-empire-cream text-empire-navy font-bold">Open PDF</a>
          ) : (
            <img src={selected.publicUrl} alt="" className="w-full aspect-square object-cover rounded-lg mb-4" />
          )}
          <div className="space-y-3 text-sm">
            <div>
              <div className="text-xs text-gray-400 uppercase font-medium">Filename</div>
              <div className="text-gray-700 break-all mt-0.5">{selected.originalName}</div>
            </div>
            <div>
              <div className="text-xs text-gray-400 uppercase font-medium">Size</div>
              <div className="text-gray-700 mt-0.5">{formatFileSize(selected.fileSize)}</div>
            </div>
            <div>
              <div className="text-xs text-gray-400 uppercase font-medium">Type</div>
              <div className="text-gray-700 mt-0.5">{selected.mimeType}</div>
            </div>
            <div>
              <div className="text-xs text-gray-400 uppercase font-medium">Uploaded</div>
              <div className="text-gray-700 mt-0.5">{formatDate(selected.createdAt)}</div>
            </div>
            <div>
              <div className="text-xs text-gray-400 uppercase font-medium">URL</div>
              <div className="text-gray-700 mt-0.5 break-all text-xs bg-gray-50 p-2 rounded">{selected.publicUrl}</div>
            </div>
          </div>
          <div className="flex gap-2 mt-5">
            <button onClick={() => copyUrl(selected.publicUrl)}
              className="flex-1 btn-gold text-sm py-2 justify-center">
              <Copy size={14} /> Copy URL
            </button>
            <button onClick={() => setDeleteId(selected.id)}
              className="px-3 py-2 border border-red-200 text-red-500 rounded-sm hover:bg-red-50 transition-colors">
              <Trash2 size={16} />
            </button>
          </div>
        </div>
      )}

      {/* Delete confirm */}
      {deleteId && (
        <div className="fixed inset-0 z-50 flex items-start justify-center overflow-y-auto overscroll-contain bg-black/50 p-4">
          <div className="bg-white rounded-lg p-6 max-w-sm w-full shadow-2xl">
            <h3 className="font-heading font-semibold text-empire-navy mb-2">Delete File</h3>
            <p className="text-gray-600 text-sm mb-6">This file will be permanently deleted. Any pages using this image will show a broken link.</p>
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
