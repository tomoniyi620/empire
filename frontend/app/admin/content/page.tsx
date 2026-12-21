'use client'
import { useState } from 'react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { type LucideProps, Save, Search, ChevronDown, ChevronRight, Image as ImageIcon, Type, Code, Link as LinkIcon } from 'lucide-react'
import dynamic from 'next/dynamic'
import toast from 'react-hot-toast'
import { getAllContent, upsertContent } from '@/lib/api'
import type { SiteContent } from '@/lib/types'
import MediaPicker from '@/components/admin/MediaPicker'

const RichTextEditor = dynamic(() => import('@/components/admin/RichTextEditor'), { ssr: false })

const SECTION_LABELS: Record<string, string> = {
  hero: 'Hero Section',
  about: 'About Section',
  services: 'Services Section',
  testimonials: 'Testimonials',
  contact: 'Contact Info',
  footer: 'Footer',
  seo: 'SEO Settings',
  construction: 'Construction Page',
  automobile: 'Automobile Page',
}

const TYPE_ICONS: Record<string, React.ComponentType<LucideProps>> = {
  TEXT: Type,
  HTML: Code,
  IMAGE_URL: ImageIcon,
  URL: LinkIcon,
}

export default function ContentEditorPage() {
  const qc = useQueryClient()
  const [search, setSearch] = useState('')
  const [expanded, setExpanded] = useState<Set<string>>(new Set(['hero']))
  const [edits, setEdits] = useState<Record<number, string>>({})
  const [mediaPicker, setMediaPicker] = useState<{ id: number } | null>(null)

  const { data: allContent = [], isLoading } = useQuery<SiteContent[]>({
    queryKey: ['admin-content'],
    queryFn: getAllContent,
  })

  const { mutate: save, isPending: saving } = useMutation({
    mutationFn: (item: SiteContent) => upsertContent({
      id: item.id,
      section: item.section,
      contentKey: item.contentKey,
      value: edits[item.id] ?? item.value ?? '',
      label: item.label,
      contentType: item.contentType,
    }),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['admin-content'] })
      toast.success('Content saved!')
    },
    onError: () => toast.error('Failed to save content'),
  })

  const grouped = allContent.reduce<Record<string, SiteContent[]>>((acc, item) => {
    if (!acc[item.section]) acc[item.section] = []
    acc[item.section].push(item)
    return acc
  }, {})

  const filteredGroups = Object.entries(grouped).filter(([section, items]) => {
    if (!search) return true
    return section.includes(search.toLowerCase()) ||
      items.some((i) =>
        i.label?.toLowerCase().includes(search.toLowerCase()) ||
        i.contentKey.toLowerCase().includes(search.toLowerCase())
      )
  })

  function toggleSection(section: string) {
    setExpanded((prev) => {
      const next = new Set(prev)
      next.has(section) ? next.delete(section) : next.add(section)
      return next
    })
  }

  function getValue(item: SiteContent) {
    return item.id in edits ? edits[item.id] : (item.value ?? '')
  }

  function handleChange(id: number, value: string) {
    setEdits((prev) => ({ ...prev, [id]: value }))
  }

  const hasUnsaved = (item: SiteContent) =>
    item.id in edits && edits[item.id] !== (item.value ?? '')

  return (
    <div className="max-w-4xl">
      <div className="flex items-center justify-between mb-6">
        <div>
          <h2 className="text-xl font-heading font-bold text-empire-navy">Content Editor</h2>
          <p className="text-gray-500 text-sm mt-1">Edit all website text and images</p>
        </div>
      </div>

      {/* Search */}
      <div className="relative mb-6">
        <Search size={16} className="absolute left-3 top-1/2 -translate-y-1/2 text-gray-400" />
        <input
          value={search}
          onChange={(e) => setSearch(e.target.value)}
          placeholder="Search content..."
          className="w-full border border-gray-200 rounded-lg pl-10 pr-4 py-2.5 text-sm focus:outline-none focus:border-empire-gold"
        />
      </div>

      {isLoading && <div className="text-center py-10 text-gray-400">Loading content...</div>}

      <div className="space-y-3">
        {filteredGroups.map(([section, items]) => (
          <div key={section} className="admin-card p-0 overflow-hidden">
            <button
              onClick={() => toggleSection(section)}
              className="w-full flex items-center justify-between px-5 py-4 hover:bg-gray-50 transition-colors"
            >
              <div className="flex items-center gap-3">
                {expanded.has(section) ? <ChevronDown size={16} /> : <ChevronRight size={16} />}
                <span className="font-heading font-semibold text-empire-navy">
                  {SECTION_LABELS[section] || section.charAt(0).toUpperCase() + section.slice(1)}
                </span>
                <span className="text-xs bg-gray-100 text-gray-500 px-2 py-0.5 rounded-full">
                  {items.length} fields
                </span>
                {items.some(hasUnsaved) && (
                  <span className="text-xs bg-yellow-100 text-yellow-700 px-2 py-0.5 rounded-full">
                    Unsaved changes
                  </span>
                )}
              </div>
            </button>

            {expanded.has(section) && (
              <div className="divide-y divide-gray-100">
                {items.map((item) => {
                  const Icon = TYPE_ICONS[item.contentType] || Type
                  return (
                    <div key={item.id} className="px-5 py-4">
                      <div className="flex items-center justify-between mb-2">
                        <div className="flex items-center gap-2">
                          <Icon size={14} className="text-gray-400" />
                          <label className="text-sm font-medium text-gray-700">
                            {item.label || item.contentKey}
                          </label>
                          <span className="text-xs text-gray-400">{item.contentType}</span>
                        </div>
                        <div className="flex items-center gap-2">
                          {hasUnsaved(item) && (
                            <button
                              onClick={() => save(item)}
                              disabled={saving}
                              className="flex items-center gap-1 text-xs bg-empire-gold text-empire-navy px-3 py-1.5 rounded-sm font-medium hover:bg-empire-gold-light transition-colors"
                            >
                              <Save size={12} />
                              Save
                            </button>
                          )}
                        </div>
                      </div>

                      {item.contentType === 'IMAGE_URL' ? (
                        <div className="flex items-center gap-3">
                          {getValue(item) && (
                            <img
                              src={getValue(item)}
                              alt=""
                              className="w-24 h-16 object-cover rounded border border-gray-200"
                              onError={(e) => ((e.target as HTMLImageElement).style.display = 'none')}
                            />
                          )}
                          <div className="flex-1 flex gap-2">
                            <input
                              value={getValue(item)}
                              onChange={(e) => handleChange(item.id, e.target.value)}
                              className="flex-1 border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold"
                              placeholder="/images/example.jpg or https://..."
                            />
                            <button
                              onClick={() => setMediaPicker({ id: item.id })}
                              className="px-3 py-2 bg-gray-100 hover:bg-gray-200 rounded text-sm transition-colors"
                            >
                              Browse
                            </button>
                          </div>
                        </div>
                      ) : item.contentType === 'HTML' ? (
                        <RichTextEditor
                          value={getValue(item)}
                          onChange={(html) => handleChange(item.id, html)}
                        />
                      ) : getValue(item).length > 80 || getValue(item).includes('\n') ? (
                        // longer text (mission, vision, descriptions) keeps its paragraphs: a blank line starts a new one
                        <textarea
                          rows={Math.min(12, Math.max(3, Math.ceil(getValue(item).length / 90) + (getValue(item).match(/\n/g) || []).length))}
                          value={getValue(item)}
                          onChange={(e) => handleChange(item.id, e.target.value)}
                          className="w-full border border-gray-200 rounded px-3 py-2 text-sm leading-relaxed focus:outline-none focus:border-empire-gold"
                        />
                      ) : (
                        <input
                          value={getValue(item)}
                          onChange={(e) => handleChange(item.id, e.target.value)}
                          className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold"
                        />
                      )}
                    </div>
                  )
                })}
              </div>
            )}
          </div>
        ))}
      </div>

      {/* Media picker modal */}
      {mediaPicker && (
        <MediaPicker
          onSelect={(url) => {
            handleChange(mediaPicker.id, url)
            setMediaPicker(null)
          }}
          onClose={() => setMediaPicker(null)}
        />
      )}
    </div>
  )
}
