'use client'
import { useState } from 'react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { X, Upload, Check, ImageIcon } from 'lucide-react'
import { getAllMedia, uploadMedia } from '@/lib/api'
import type { MediaFile } from '@/lib/types'
import toast from 'react-hot-toast'

interface MediaPickerProps {
  onSelect: (url: string) => void
  onClose: () => void
}

export default function MediaPicker({ onSelect, onClose }: Readonly<MediaPickerProps>) {
  const qc = useQueryClient()
  const [selected, setSelected] = useState<string | null>(null)
  const [uploading, setUploading] = useState(false)
  const [tab, setTab] = useState<'library' | 'upload'>('library')

  const { data: allFiles = [], isLoading } = useQuery<MediaFile[]>({
    queryKey: ['admin-media'],
    queryFn: getAllMedia,
  })
  // the picker chooses pictures; PDFs (campaign fliers) stay in the media library only
  const files = allFiles.filter((f) => f.mimeType !== 'application/pdf')

  const { mutate: upload } = useMutation({
    mutationFn: (file: File) => uploadMedia(file),
    onMutate: () => setUploading(true),
    onSuccess: (media) => {
      qc.invalidateQueries({ queryKey: ['admin-media'] })
      setSelected(media.publicUrl)
      setTab('library')
      toast.success('Uploaded — now click "Use Image"')
    },
    onError: () => toast.error('Upload failed'),
    onSettled: () => setUploading(false),
  })

  function handleFileInput(e: React.ChangeEvent<HTMLInputElement>) {
    const file = e.target.files?.[0]
    if (file) upload(file)
  }

  return (
    // z-[200] ensures this floats above any z-50 modals it's opened from
    <div className="fixed inset-0 z-[200] flex items-center justify-center bg-black/60 p-4">
      <div className="bg-white rounded-lg w-full max-w-3xl max-h-[85vh] flex flex-col shadow-2xl">

        {/* Header */}
        <div className="flex items-center justify-between px-5 py-4 border-b">
          <div className="flex items-center gap-2">
            <ImageIcon size={18} className="text-empire-gold" />
            <h3 className="font-heading font-semibold text-empire-navy">Choose Image</h3>
          </div>
          <button onClick={onClose} className="text-gray-400 hover:text-gray-600 transition-colors">
            <X size={20} />
          </button>
        </div>

        {/* Tabs */}
        <div className="flex border-b">
          <button
            onClick={() => setTab('library')}
            className={`flex-1 py-2.5 text-sm font-medium transition-colors ${
              tab === 'library'
                ? 'border-b-2 border-empire-gold text-empire-gold'
                : 'text-gray-500 hover:text-gray-700'
            }`}
          >
            Media Library
            {files.length > 0 && (
              <span className="ml-1.5 text-xs bg-empire-navy/10 text-empire-navy px-1.5 py-0.5 rounded-full">
                {files.length}
              </span>
            )}
          </button>
          <button
            onClick={() => setTab('upload')}
            className={`flex-1 py-2.5 text-sm font-medium transition-colors ${
              tab === 'upload'
                ? 'border-b-2 border-empire-gold text-empire-gold'
                : 'text-gray-500 hover:text-gray-700'
            }`}
          >
            Upload New
          </button>
        </div>

        {/* Library tab */}
        {tab === 'library' && (
          <div className="flex-1 min-h-0 overflow-y-auto overscroll-contain p-4">
            {isLoading && (
              <div className="text-center py-12 text-gray-400">Loading library…</div>
            )}
            {!isLoading && files.length === 0 && (
              <div className="text-center py-12 text-gray-400 space-y-3">
                <ImageIcon size={36} className="mx-auto opacity-30" />
                <p className="text-sm">No photos in the library yet.</p>
                <button
                  onClick={() => setTab('upload')}
                  className="text-empire-gold text-sm hover:underline"
                >
                  Upload your first image →
                </button>
              </div>
            )}
            {files.length > 0 && (
              <>
                <p className="text-xs text-gray-400 mb-3">
                  Click any image to select it, then click <strong>Use Image</strong>.
                </p>
                <div className="grid grid-cols-3 sm:grid-cols-4 md:grid-cols-5 gap-3">
                  {files.map((file) => (
                    <button
                      key={file.id}
                      onClick={() => setSelected(file.publicUrl)}
                      title={file.originalName}
                      className={`relative aspect-square border-2 rounded overflow-hidden transition-all ${
                        selected === file.publicUrl
                          ? 'border-empire-gold ring-2 ring-empire-gold/30'
                          : 'border-transparent hover:border-empire-gold/50'
                      }`}
                    >
                      <img
                        src={file.publicUrl}
                        alt={file.altText || file.originalName}
                        className="w-full h-full object-cover"
                      />
                      {selected === file.publicUrl ? (
                        <div className="absolute inset-0 bg-empire-gold/20 flex items-center justify-center">
                          <div className="w-7 h-7 bg-empire-gold rounded-full flex items-center justify-center">
                            <Check size={14} className="text-empire-navy" />
                          </div>
                        </div>
                      ) : (
                        <div className="absolute inset-0 bg-black/0 hover:bg-black/10 transition-colors" />
                      )}
                      <div className="absolute bottom-0 left-0 right-0 bg-black/60 text-white text-[10px] p-1 truncate opacity-0 hover:opacity-100 transition-opacity">
                        {file.originalName}
                      </div>
                    </button>
                  ))}
                </div>
              </>
            )}
          </div>
        )}

        {/* Upload tab */}
        {tab === 'upload' && (
          <div className="flex-1 flex flex-col items-center justify-center p-8 gap-4">
            <div className="w-16 h-16 bg-empire-gold/10 rounded-full flex items-center justify-center">
              <Upload size={28} className="text-empire-gold" />
            </div>
            <div className="text-center">
              <p className="font-medium text-empire-navy mb-1">Upload a new image</p>
              <p className="text-sm text-gray-400">JPEG, PNG, GIF or WebP · Max 10 MB</p>
            </div>
            <label className={`btn-gold text-sm px-6 py-2.5 cursor-pointer ${uploading ? 'opacity-60 pointer-events-none' : ''}`}>
              {uploading ? 'Uploading…' : 'Choose File'}
              <input
                type="file"
                accept="image/*"
                className="hidden"
                onChange={handleFileInput}
                disabled={uploading}
              />
            </label>
            <p className="text-xs text-gray-400">
              After uploading the image will appear in the library and be pre-selected.
            </p>
          </div>
        )}

        {/* Footer */}
        <div className="px-5 py-4 border-t flex items-center justify-between bg-gray-50">
          <span className="text-sm text-gray-500">
            {selected ? (
              <span className="flex items-center gap-1.5 text-empire-gold font-medium">
                <Check size={14} /> 1 image selected
              </span>
            ) : 'No image selected'}
          </span>
          <div className="flex gap-3">
            <button onClick={onClose} className="btn-outline-gold text-sm px-4 py-2">
              Cancel
            </button>
            <button
              onClick={() => { if (selected) onSelect(selected) }}
              disabled={!selected}
              className="btn-gold text-sm px-4 py-2 disabled:opacity-40 disabled:cursor-not-allowed"
            >
              Use Image
            </button>
          </div>
        </div>
      </div>
    </div>
  )
}
