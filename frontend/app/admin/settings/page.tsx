'use client'
import { useState, useEffect } from 'react'
import { useQuery, useMutation, useQueryClient } from '@tanstack/react-query'
import { Save, Globe, Phone, Mail, MapPin, Clock, ImageIcon, X, Megaphone, Upload, Landmark } from 'lucide-react'
import toast from 'react-hot-toast'
import api, { bulkUpsertContent, uploadMedia } from '@/lib/api'
import { BUILT_IN_FIGURES, CAMPAIGN_DEFAULTS, CASH_FLIER, salesDocLinks, useSalesDocs } from '@/components/public/Campaign'
import type { SiteContent } from '@/lib/types'
import MediaPicker from '@/components/admin/MediaPicker'
import { IMAGE_SLOTS } from '@/lib/siteImages'
import { AssistantSwitch, LabelReaderSwitch } from '@/components/StaffAssistant'

/** Client Stories on the homepage (site_content section 'testimonials'). A story with no name is not shown. */
const STORY_KEYS = ['title', ...[1, 2, 3].flatMap((i) => [`item${i}_name`, `item${i}_role`, `item${i}_text`])]

/** Current campaign: the button in the homepage hero that opens the flier (site_content section 'campaign'). */
const CAMPAIGN_KEYS = ['enabled', 'button_label', 'title', 'text', 'flier_url', 'preview_url', 'preview2_url'] as const

/** Customer financing switch and the flier / booklet versions without finance plans (site_content section 'features'). */
const FEATURE_KEYS = ['financing', 'auto_docs', 'flier_url_no_finance', 'preview_url_no_finance', 'preview2_url_no_finance', 'booklet_url_no_finance'] as const
const NO_FINANCE_FILES = [
  ['flier_url_no_finance', 'Flier without finance plans (PDF or image)', 'application/pdf,image/*', CASH_FLIER.flier_url],
  ['preview_url_no_finance', 'Picture of that flier, for the homepage pop-up', 'image/*', CASH_FLIER.preview_url],
  ['preview2_url_no_finance', 'Picture of page 2 of that flier (if it has 2 pages)', 'image/*', CASH_FLIER.preview2_url],
  ['booklet_url_no_finance', 'Booklet without finance plans (PDF), for the customer and marketer portals', 'application/pdf', CASH_FLIER.booklet_url],
] as const

// Inline SVG icons for social platforms (Lucide deprecated branded icons)
function SocialIcon({ platform, color }: Readonly<{ platform: string; color: string }>) {
  const paths: Record<string, string> = {
    whatsapp: 'M17.472 14.382c-.297-.149-1.758-.867-2.03-.967-.273-.099-.471-.148-.67.15-.197.297-.767.966-.94 1.164-.173.199-.347.223-.644.075-.297-.15-1.255-.463-2.39-1.475-.883-.788-1.48-1.761-1.653-2.059-.173-.297-.018-.458.13-.606.134-.133.298-.347.446-.52.149-.174.198-.298.298-.497.099-.198.05-.371-.025-.52-.075-.149-.669-1.612-.916-2.207-.242-.579-.487-.5-.669-.51-.173-.008-.371-.01-.57-.01-.198 0-.52.074-.792.372-.272.297-1.04 1.016-1.04 2.479 0 1.462 1.065 2.875 1.213 3.074.149.198 2.096 3.2 5.077 4.487.709.306 1.262.489 1.694.625.712.227 1.36.195 1.871.118.571-.085 1.758-.719 2.006-1.413.248-.694.248-1.289.173-1.413-.074-.124-.272-.198-.57-.347zM12 0C5.373 0 0 5.373 0 12c0 2.113.549 4.09 1.515 5.813L.057 23.884l6.27-1.44A11.945 11.945 0 0 0 12 24c6.627 0 12-5.373 12-12S18.627 0 12 0zm0 21.818a9.818 9.818 0 0 1-5.007-1.378l-.36-.214-3.721.853.873-3.63-.234-.374A9.818 9.818 0 1 1 12 21.818z',
    instagram: 'M12 2.163c3.204 0 3.584.012 4.85.07 3.252.148 4.771 1.691 4.919 4.919.058 1.265.069 1.645.069 4.849 0 3.205-.012 3.584-.069 4.849-.149 3.225-1.664 4.771-4.919 4.919-1.266.058-1.644.07-4.85.07-3.204 0-3.584-.012-4.849-.07-3.26-.149-4.771-1.699-4.919-4.92-.058-1.265-.07-1.644-.07-4.849 0-3.204.013-3.583.07-4.849.149-3.227 1.664-4.771 4.919-4.919 1.266-.057 1.645-.069 4.849-.069zM12 0C8.741 0 8.333.014 7.053.072 2.695.272.273 2.69.073 7.052.014 8.333 0 8.741 0 12c0 3.259.014 3.668.072 4.948.2 4.358 2.618 6.78 6.98 6.98C8.333 23.986 8.741 24 12 24c3.259 0 3.668-.014 4.948-.072 4.354-.2 6.782-2.618 6.979-6.98.059-1.28.073-1.689.073-4.948 0-3.259-.014-3.667-.072-4.947-.196-4.354-2.617-6.78-6.979-6.98C15.668.014 15.259 0 12 0zm0 5.838a6.162 6.162 0 1 0 0 12.324 6.162 6.162 0 0 0 0-12.324zM12 16a4 4 0 1 1 0-8 4 4 0 0 1 0 8zm6.406-11.845a1.44 1.44 0 1 0 0 2.881 1.44 1.44 0 0 0 0-2.881z',
    facebook: 'M24 12.073C24 5.405 18.627 0 12 0S0 5.405 0 12.073C0 18.1 4.388 23.094 10.125 24v-8.437H7.078v-3.49h3.047V9.41c0-3.025 1.793-4.697 4.533-4.697 1.312 0 2.686.235 2.686.235v2.97h-1.513c-1.491 0-1.956.93-1.956 1.874v2.25h3.328l-.532 3.49h-2.796V24C19.612 23.094 24 18.1 24 12.073z',
    twitter: 'M18.244 2.25h3.308l-7.227 8.26 8.502 11.24H16.17l-5.214-6.817L4.99 21.75H1.68l7.73-8.835L1.254 2.25H8.08l4.713 6.231zm-1.161 17.52h1.833L7.084 4.126H5.117z',
    linkedin: 'M20.447 20.452h-3.554v-5.569c0-1.328-.027-3.037-1.852-3.037-1.853 0-2.136 1.445-2.136 2.939v5.667H9.351V9h3.414v1.561h.046c.477-.9 1.637-1.85 3.37-1.85 3.601 0 4.267 2.37 4.267 5.455v6.286zM5.337 7.433a2.062 2.062 0 0 1-2.063-2.065 2.064 2.064 0 1 1 2.063 2.065zm1.782 13.019H3.555V9h3.564v11.452zM22.225 0H1.771C.792 0 0 .774 0 1.729v20.542C0 23.227.792 24 1.771 24h20.451C23.2 24 24 23.227 24 22.271V1.729C24 .774 23.2 0 22.222 0h.003z',
    youtube: 'M23.498 6.186a3.016 3.016 0 0 0-2.122-2.136C19.505 3.545 12 3.545 12 3.545s-7.505 0-9.377.505A3.017 3.017 0 0 0 .502 6.186C0 8.07 0 12 0 12s0 3.93.502 5.814a3.016 3.016 0 0 0 2.122 2.136c1.871.505 9.376.505 9.376.505s7.505 0 9.377-.505a3.015 3.015 0 0 0 2.122-2.136C24 15.93 24 12 24 12s0-3.93-.502-5.814zM9.545 15.568V8.432L15.818 12l-6.273 3.568z',
    tiktok: 'M12.525.02c1.31-.02 2.61-.01 3.91-.02.08 1.53.63 3.09 1.75 4.17 1.12 1.11 2.7 1.62 4.24 1.79v4.03c-1.44-.05-2.89-.35-4.2-.97-.57-.26-1.1-.59-1.62-.93-.01 2.92.01 5.84-.02 8.75-.08 1.4-.54 2.79-1.35 3.94-1.31 1.92-3.58 3.17-5.91 3.21-1.43.08-2.86-.31-4.08-1.03-2.02-1.19-3.44-3.37-3.65-5.71-.02-.5-.03-1-.01-1.49.18-1.9 1.12-3.72 2.58-4.96 1.66-1.44 3.98-2.13 6.15-1.72.02 1.48-.04 2.96-.04 4.44-.99-.32-2.15-.23-3.02.37-.63.41-1.11 1.04-1.36 1.75-.21.51-.15 1.07-.14 1.61.24 1.64 1.82 3.02 3.5 2.87 1.12-.01 2.19-.66 2.77-1.61.19-.33.4-.67.41-1.06.1-1.79.06-3.57.07-5.36.01-4.03-.01-8.05.02-12.07z',
    telegram: 'M11.944 0A12 12 0 0 0 0 12a12 12 0 0 0 12 12 12 12 0 0 0 12-12A12 12 0 0 0 12 0a12 12 0 0 0-.056 0zm4.962 7.224c.1-.002.321.023.465.14a.506.506 0 0 1 .171.325c.016.093.036.306.02.472-.18 1.898-.962 6.502-1.36 8.627-.168.9-.499 1.201-.82 1.23-.696.065-1.225-.46-1.9-.902-1.056-.693-1.653-1.124-2.678-1.8-1.185-.78-.417-1.21.258-1.91.177-.184 3.247-2.977 3.307-3.23.007-.032.014-.15-.056-.212s-.174-.041-.249-.024c-.106.024-1.793 1.14-5.061 3.345-.48.33-.913.49-1.302.48-.428-.008-1.252-.241-1.865-.44-.752-.245-1.349-.374-1.297-.789.027-.216.325-.437.893-.663 3.498-1.524 5.83-2.529 6.998-3.014 3.332-1.386 4.025-1.627 4.476-1.635z',
  }
  return (
    <svg viewBox="0 0 24 24" fill={color} width="18" height="18">
      <path d={paths[platform] ?? ''} />
    </svg>
  )
}

// Social media platforms config
const SOCIAL_PLATFORMS = [
  { key: 'whatsapp_url',  label: 'WhatsApp',   svgKey: 'whatsapp',  placeholder: 'https://wa.me/1234567890',          color: '#25D366' },
  { key: 'instagram_url', label: 'Instagram',  svgKey: 'instagram', placeholder: 'https://instagram.com/yourpage',    color: '#E1306C' },
  { key: 'facebook_url',  label: 'Facebook',   svgKey: 'facebook',  placeholder: 'https://facebook.com/yourpage',     color: '#1877F2' },
  { key: 'twitter_url',   label: 'Twitter / X', svgKey: 'twitter',  placeholder: 'https://twitter.com/yourhandle',    color: '#1DA1F2' },
  { key: 'linkedin_url',  label: 'LinkedIn',   svgKey: 'linkedin',  placeholder: 'https://linkedin.com/company/...',  color: '#0A66C2' },
  { key: 'youtube_url',   label: 'YouTube',    svgKey: 'youtube',   placeholder: 'https://youtube.com/@yourchannel', color: '#FF0000' },
  { key: 'tiktok_url',    label: 'TikTok',     svgKey: 'tiktok',    placeholder: 'https://tiktok.com/@yourhandle',   color: '#000000' },
  { key: 'telegram_url',  label: 'Telegram',   svgKey: 'telegram',  placeholder: 'https://t.me/yourgroup',            color: '#2CA5E0' },
]

const GENERAL_FIELDS = [
  { key: 'site_title',  label: 'Site Title',          placeholder: 'Empire International' },
  { key: 'tagline',     label: 'Tagline',             placeholder: 'Own your power.' },
  { key: 'copyright',   label: 'Copyright Text',      placeholder: '© 2024 Empire International. All rights reserved.' },
]

const CONTACT_FIELDS = [
  { key: 'address',  label: 'Address',        icon: MapPin,  placeholder: 'Lagos, Nigeria' },
  { key: 'phone',    label: 'Phone Number',   icon: Phone,   placeholder: '+234 800 EMPIRE' },
  { key: 'email',    label: 'Email Address',  icon: Mail,    placeholder: 'info@empire.com' },
  { key: 'hours',    label: 'Business Hours', icon: Clock,   placeholder: 'Mon–Fri: 8:00 AM – 6:00 PM' },
  { key: 'map_url',  label: 'Google Maps Embed URL', icon: Globe, placeholder: 'https://www.google.com/maps/embed?pb=...' },
]

type SettingsMap = Record<string, string>

export default function SiteSettingsPage() {
  const qc = useQueryClient()
  const [values, setValues] = useState<SettingsMap>({})
  const [dirty, setDirty] = useState<Set<string>>(new Set())
  const [pickerFor, setPickerFor] = useState<(typeof IMAGE_SLOTS)[number] | null>(null)
  const [uploading, setUploading] = useState<string | null>(null)

  async function uploadTo(key: 'flier_url' | 'preview_url' | 'preview2_url', file: File | undefined) {
    if (!file) return
    setUploading(key)
    try {
      const media = await uploadMedia(file, key === 'flier_url' ? 'Campaign flier' : 'Campaign flier preview')
      set('campaign', key, media.publicUrl)
      toast.success('Uploaded. Press Save Campaign to put it live.')
    } catch {
      toast.error(key === 'flier_url' ? 'Upload failed (PDF or image, up to 10 MB)' : 'Upload failed (image up to 10 MB)')
    } finally {
      setUploading(null)
    }
  }

  async function uploadFeature(key: (typeof FEATURE_KEYS)[number], file: File | undefined) {
    if (!file) return
    setUploading(key)
    try {
      const media = await uploadMedia(file, 'Without finance: ' + key.replace(/_/g, ' '))
      set('features', key, media.publicUrl)
      toast.success('Uploaded. Press Save to put it live.')
    } catch {
      toast.error('Upload failed (up to 10 MB)')
    } finally {
      setUploading(null)
    }
  }

  const { data: allContent = [] } = useQuery<SiteContent[]>({
    queryKey: ['admin-content'],
    queryFn: () => import('@/lib/api').then(m => m.getAllContent()),
  })

  // Populate local state from fetched content
  useEffect(() => {
    const map: SettingsMap = {}
    allContent.forEach((c) => {
      const key = `${c.section}.${c.contentKey}`
      map[key] = c.value ?? ''
    })
    setValues(map)
  }, [allContent])

  const { mutate: save, isPending: saving } = useMutation({
    mutationFn: (dtos: object[]) => bulkUpsertContent(dtos),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ['admin-content'] })
      qc.invalidateQueries({ queryKey: ['content'] })
      setDirty(new Set())
      toast.success('Settings saved!')
    },
    onError: (e: unknown) => {
      const r = (e as { response?: { status?: number; data?: { message?: string; error?: string } } })?.response
      const why = r?.status === 401 ? 'you were signed out: sign in again and save'
        : r?.status === 403 ? 'only an admin or the super admin can change settings'
        : r?.data?.message || r?.data?.error || (r ? `error ${r.status}` : 'no connection to the server')
      toast.error(`Failed to save settings: ${why}`, { duration: 8000 })
    },
  })

  function get(section: string, key: string) {
    return values[`${section}.${key}`] ?? ''
  }

  function set(section: string, key: string, val: string) {
    const mapKey = `${section}.${key}`
    setValues((prev) => ({ ...prev, [mapKey]: val }))
    setDirty((prev) => new Set(prev).add(mapKey))
  }

  function buildDto(section: string, key: string, contentType = 'TEXT') {
    const existing = allContent.find(c => c.section === section && c.contentKey === key)
    return {
      id: existing?.id,
      section,
      contentKey: key,
      value: get(section, key),
      label: existing?.label ?? key,
      contentType,
    }
  }

  function saveSection(section: string, keys: string[], contentType = 'TEXT') {
    const dtos = keys.map(k => buildDto(section, k, contentType))
    save(dtos)
  }

  function saveAll() {
    const dtos = [
      ...GENERAL_FIELDS.map(f => buildDto('footer', f.key)),
      ...CONTACT_FIELDS.map(f => buildDto('contact', f.key, f.key === 'map_url' ? 'URL' : 'TEXT')),
      ...SOCIAL_PLATFORMS.map(p => buildDto('footer', p.key, 'URL')),
      buildDto('seo', 'site_title'),
      buildDto('seo', 'description'),
      buildDto('seo', 'keywords'),
      ...IMAGE_SLOTS.map(sl => buildDto(sl.section, sl.key, 'IMAGE_URL')),
      ...STORY_KEYS.map(k => buildDto('testimonials', k)),
      ...CAMPAIGN_KEYS.map(k => buildDto('campaign', k)),
      ...FEATURE_KEYS.map(k => buildDto('features', k)),
    ]
    save(dtos)
  }

  let saveAllLabel = 'Save All'
  if (saving) saveAllLabel = 'Saving…'
  else if (dirty.size > 0) saveAllLabel = `Save All (${dirty.size})`

  return (
    <div className="max-w-3xl space-y-8">
      <div className="flex items-center justify-between">
        <div>
          <h2 className="text-xl font-heading font-bold text-empire-navy">Site Settings</h2>
          <p className="text-gray-500 text-sm mt-1">Manage website images, global settings and social media links</p>
        </div>
        <button
          onClick={saveAll}
          disabled={saving || dirty.size === 0}
          className="btn-gold text-sm disabled:opacity-50"
        >
          <Save size={15} /> {saveAllLabel}
        </button>
      </div>

      <AssistantSwitch />
      <LabelReaderSwitch />

      {/* Website Images */}
      <section className="admin-card space-y-4">
        <div className="border-b pb-3">
          <h3 className="font-heading font-semibold text-empire-navy">Website Images</h3>
          <p className="text-sm text-gray-500 mt-1">
            Choose any image from the Media Library. Remove one to go back to the built-in default.
          </p>
        </div>
        <div className="divide-y divide-gray-100">
          {IMAGE_SLOTS.map((slot) => {
            const current = get(slot.section, slot.key)
            const shown = current || slot.fallback
            const mapKey = `${slot.section}.${slot.key}`
            return (
              <div key={slot.id} className="flex items-start gap-4 py-4">
                <div className="relative flex-shrink-0 w-32 h-24 rounded-lg border border-gray-200 bg-gray-50 overflow-hidden flex items-center justify-center">
                  {shown ? (
                    <img src={shown} alt={slot.label} className="w-full h-full object-contain" />
                  ) : (
                    <span className="text-[11px] text-gray-400 text-center px-2">Built-in design</span>
                  )}
                  {current && (
                    <button
                      onClick={() => set(slot.section, slot.key, '')}
                      className="absolute top-1 right-1 w-5 h-5 bg-red-500 text-white rounded-full flex items-center justify-center hover:bg-red-600"
                      title="Use default"
                    >
                      <X size={10} />
                    </button>
                  )}
                </div>
                <div className="flex-1 min-w-0 space-y-2">
                  <div>
                    <p className="text-sm font-semibold text-empire-navy">{slot.label}</p>
                    <p className="text-xs text-gray-500">{slot.where}</p>
                  </div>
                  <div className="flex gap-2 flex-wrap items-center">
                    <button
                      onClick={() => setPickerFor(slot)}
                      className="flex items-center gap-2 px-3 py-1.5 bg-empire-navy text-white text-xs rounded hover:bg-empire-navy/90 transition-colors"
                    >
                      <ImageIcon size={13} /> {current ? 'Change' : 'Choose image'}
                    </button>
                    {current && (
                      <button
                        onClick={() => set(slot.section, slot.key, '')}
                        className="px-3 py-1.5 border border-gray-300 text-gray-600 text-xs rounded hover:border-red-400 hover:text-red-500 transition-colors"
                      >
                        Use default
                      </button>
                    )}
                    {dirty.has(mapKey) && <span className="text-xs text-yellow-600">Unsaved</span>}
                  </div>
                </div>
              </div>
            )
          })}
        </div>
        <div className="pt-1">
          <button
            onClick={() => save(IMAGE_SLOTS.map(sl => buildDto(sl.section, sl.key, 'IMAGE_URL')))}
            disabled={saving}
            className="btn-gold text-sm"
          >
            <Save size={14} /> Save Images
          </button>
        </div>
      </section>

      {/* Customer financing */}
      <section className="admin-card space-y-4">
        <div className="border-b pb-3">
          <h3 className="font-heading font-semibold text-empire-navy flex items-center gap-2"><Landmark size={18} /> Customer financing</h3>
          <p className="text-sm text-gray-500 mt-1">
            Off until a finance company is on board. When off, customers do not see finance plans, instalments, the
            &quot;Solar Financing&quot; service or the finance application in their portal, and the cash-only flier and booklet
            are used instead. Leave the boxes below blank to use the built-in cash versions, or upload newer ones. Staff tools
            such as the loan simulator keep working.
          </p>
          <p className="text-sm text-gray-500 mt-1">
            When on, the flier and booklet with finance plans are used everywhere: the homepage campaign, the staff
            &quot;Website, flier and booklet&quot; panel and the customer and marketer portals; the package prices on the
            website show the deposit and monthly payment; and the loan simulator is shown on the staff Tools tab. A flier uploaded under Current campaign is used instead of the
            built-in one.
          </p>
        </div>
        <div className="max-w-xs">
          <label className="block text-sm font-medium text-gray-700 mb-1">Fliers made by the app</label>
          <select value={(get('features', 'auto_docs') || 'On').toLowerCase() === 'off' ? 'Off' : 'On'}
            onChange={(e) => set('features', 'auto_docs', e.target.value)}
            className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold">
            <option value="On">On (made from today&apos;s prices)</option>
            <option value="Off">Off (use the fixed built-in files)</option>
          </select>
          {dirty.has('features.auto_docs') && <p className="text-xs text-yellow-600 mt-0.5">Unsaved</p>}
        </div>
        <SalesDocsPreview autoOff={(get('features', 'auto_docs') || '').toLowerCase() === 'off'} />
        <div className="max-w-xs">
          <label className="block text-sm font-medium text-gray-700 mb-1">Offer financed packages to customers</label>
          <select value={(get('features', 'financing') || 'Off').toLowerCase() === 'on' ? 'On' : 'Off'}
            onChange={(e) => set('features', 'financing', e.target.value)}
            className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold">
            <option value="Off">Off (hide all finance information)</option>
            <option value="On">On (show finance plans)</option>
          </select>
          {dirty.has('features.financing') && <p className="text-xs text-yellow-600 mt-0.5">Unsaved</p>}
        </div>
        {NO_FINANCE_FILES.map(([key, label, accept, builtIn]) => (
          <div key={key}>
            <label className="block text-sm font-medium text-gray-700 mb-1">{label}</label>
            <div className="flex gap-2">
              <input value={get('features', key)} onChange={(e) => set('features', key, e.target.value)} placeholder={builtIn}
                className="flex-1 min-w-0 border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold" />
              <label className="btn-navy text-xs px-4 cursor-pointer whitespace-nowrap">
                <Upload size={14} /> {uploading === key ? 'Uploading…' : 'Upload'}
                <input type="file" accept={accept} className="hidden" disabled={!!uploading}
                  onChange={(e) => { uploadFeature(key, e.target.files?.[0]); e.target.value = '' }} />
              </label>
            </div>
            {dirty.has(`features.${key}`) && <p className="text-xs text-yellow-600 mt-0.5">Unsaved</p>}
          </div>
        ))}
        <div className="pt-1">
          <button onClick={() => saveSection('features', [...FEATURE_KEYS])} disabled={saving} className="btn-gold text-sm">
            <Save size={14} /> Save Customer financing
          </button>
        </div>
      </section>

      {/* Current campaign */}
      <section className="admin-card space-y-4">
        <div className="border-b pb-3">
          <h3 className="font-heading font-semibold text-empire-navy flex items-center gap-2"><Megaphone size={18} /> Current Campaign</h3>
          <p className="text-sm text-gray-500 mt-1">
            The gold button at the top of the homepage. It opens the flier with a Download button. Leave a field blank to use
            the built-in Own Your Power flier and wording.
          </p>
        </div>
        <div className="grid sm:grid-cols-2 gap-3">
          <div>
            <label className="block text-sm font-medium text-gray-700 mb-1">Show the button</label>
            <select value={get('campaign', 'enabled') || 'Yes'} onChange={(e) => set('campaign', 'enabled', e.target.value)}
              className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold">
              <option value="Yes">Yes</option>
              <option value="No">No (hide it)</option>
            </select>
          </div>
          <Field label="Button label" value={get('campaign', 'button_label')} placeholder={CAMPAIGN_DEFAULTS.button_label}
            onChange={(v) => set('campaign', 'button_label', v)} dirty={dirty.has('campaign.button_label')} />
        </div>
        <Field label="Campaign name" value={get('campaign', 'title')} placeholder={CAMPAIGN_DEFAULTS.title}
          onChange={(v) => set('campaign', 'title', v)} dirty={dirty.has('campaign.title')} />
        <div>
          <label className="block text-sm font-medium text-gray-700 mb-1">Short description</label>
          <textarea rows={3} value={get('campaign', 'text')} placeholder={CAMPAIGN_DEFAULTS.text}
            onChange={(e) => set('campaign', 'text', e.target.value)}
            className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold" />
        </div>
        {([
          ['flier_url', 'Flier to download (PDF or image)', 'application/pdf,image/*'],
          ['preview_url', 'Preview picture shown in the pop-up (an image of the flier)', 'image/*'],
          ['preview2_url', 'Picture of page 2 (if the flier has 2 pages)', 'image/*'],
        ] as const).map(([key, label, accept]) => (
          <div key={key}>
            <label className="block text-sm font-medium text-gray-700 mb-1">{label}</label>
            <div className="flex gap-2">
              <input value={get('campaign', key)} onChange={(e) => set('campaign', key, e.target.value)}
                placeholder={CAMPAIGN_DEFAULTS[key]}
                className="flex-1 min-w-0 border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold" />
              <label className="btn-navy text-xs px-4 cursor-pointer whitespace-nowrap">
                <Upload size={14} /> {uploading === key ? 'Uploading…' : 'Upload'}
                <input type="file" accept={accept} className="hidden" disabled={!!uploading}
                  onChange={(e) => { uploadTo(key, e.target.files?.[0]); e.target.value = '' }} />
              </label>
            </div>
            {dirty.has(`campaign.${key}`) && <p className="text-xs text-yellow-600 mt-0.5">Unsaved</p>}
          </div>
        ))}
        <div className="flex gap-2">
          {[get('campaign', 'preview_url') || CAMPAIGN_DEFAULTS.preview_url,
            get('campaign', 'preview2_url') || (get('campaign', 'preview_url') ? '' : CAMPAIGN_DEFAULTS.preview2_url)]
            .filter(Boolean).map((src, i) => (
              <img key={i} src={src} alt={`Flier preview, page ${i + 1}`} className="h-40 w-auto rounded border border-gray-200" />
            ))}
        </div>
        <p className="text-xs text-gray-500">New flier? Upload the PDF, then a picture of page 1 as the preview and, for a 2-page flier, a picture of page 2 (screenshots are fine).</p>
        <div className="pt-1">
          <button onClick={() => saveSection('campaign', [...CAMPAIGN_KEYS])} disabled={saving} className="btn-gold text-sm">
            <Save size={14} /> Save Campaign
          </button>
        </div>
      </section>

      {/* Client Stories */}
      <section className="admin-card space-y-4">
        <div className="border-b pb-3">
          <h3 className="font-heading font-semibold text-empire-navy">Client Stories</h3>
          <p className="text-sm text-gray-500 mt-1">
            Up to three customer reviews on the homepage. A story shows only when it has a name; the
            whole section stays hidden until at least one is filled in. Use real customers&apos; words, with their permission.
          </p>
        </div>
        <Field
          label="Section heading"
          value={get('testimonials', 'title')}
          placeholder="What Our Clients Say"
          onChange={(v) => set('testimonials', 'title', v)}
          dirty={dirty.has('testimonials.title')}
        />
        {[1, 2, 3].map((i) => (
          <div key={i} className="rounded-lg border border-gray-100 bg-gray-50/60 p-4 space-y-3">
            <div className="flex items-center justify-between">
              <p className="text-sm font-semibold text-empire-navy">Story {i}</p>
              {(get('testimonials', `item${i}_name`) || get('testimonials', `item${i}_text`)) && (
                <button
                  onClick={() => ['name', 'role', 'text'].forEach((f) => set('testimonials', `item${i}_${f}`, ''))}
                  className="text-xs text-gray-500 hover:text-red-500"
                >
                  Clear
                </button>
              )}
            </div>
            <div className="grid sm:grid-cols-2 gap-3">
              <Field
                label="Customer name"
                value={get('testimonials', `item${i}_name`)}
                placeholder="e.g. Adaeze N."
                onChange={(v) => set('testimonials', `item${i}_name`, v)}
                dirty={dirty.has(`testimonials.item${i}_name`)}
              />
              <Field
                label="Who they are"
                value={get('testimonials', `item${i}_role`)}
                placeholder="e.g. Homeowner, Lekki"
                onChange={(v) => set('testimonials', `item${i}_role`, v)}
                dirty={dirty.has(`testimonials.item${i}_role`)}
              />
            </div>
            <div>
              <label className="block text-sm font-medium text-gray-700 mb-1">What they said</label>
              <textarea
                rows={3}
                value={get('testimonials', `item${i}_text`)}
                onChange={(e) => set('testimonials', `item${i}_text`, e.target.value)}
                className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold"
              />
              {dirty.has(`testimonials.item${i}_text`) && <p className="text-xs text-yellow-600 mt-0.5">Unsaved</p>}
            </div>
          </div>
        ))}
        <div className="pt-1">
          <button
            onClick={() => saveSection('testimonials', STORY_KEYS)}
            disabled={saving}
            className="btn-gold text-sm"
          >
            <Save size={14} /> Save Client Stories
          </button>
        </div>
      </section>

      {/* General */}
      <section className="admin-card space-y-5">
        <h3 className="font-heading font-semibold text-empire-navy border-b pb-3">General</h3>
        {GENERAL_FIELDS.map(({ key, label, placeholder }) => (
          <Field
            key={key}
            label={label}
            value={get('footer', key)}
            placeholder={placeholder}
            onChange={(v) => set('footer', key, v)}
            dirty={dirty.has(`footer.${key}`)}
          />
        ))}
        <div className="pt-2">
          <button
            onClick={() => saveSection('footer', GENERAL_FIELDS.map(f => f.key))}
            disabled={saving}
            className="btn-gold text-sm"
          >
            <Save size={14} /> Save General
          </button>
        </div>
      </section>

      {/* SEO */}
      <section className="admin-card space-y-5">
        <h3 className="font-heading font-semibold text-empire-navy border-b pb-3">SEO</h3>
        {[
          { key: 'site_title',   label: 'Page Title',        placeholder: 'Empire International | Solar & Battery Storage' },
          { key: 'description',  label: 'Meta Description',   placeholder: '160-char page description…' },
          { key: 'keywords',     label: 'Meta Keywords',      placeholder: 'solar, battery storage, inverter, Nigeria' },
        ].map(({ key, label, placeholder }) => (
          <Field
            key={key}
            label={label}
            value={get('seo', key)}
            placeholder={placeholder}
            onChange={(v) => set('seo', key, v)}
            dirty={dirty.has(`seo.${key}`)}
          />
        ))}
        <div className="pt-2">
          <button
            onClick={() => saveSection('seo', ['site_title', 'description', 'keywords'])}
            disabled={saving}
            className="btn-gold text-sm"
          >
            <Save size={14} /> Save SEO
          </button>
        </div>
      </section>

      {/* Contact Info */}
      <section className="admin-card space-y-5">
        <h3 className="font-heading font-semibold text-empire-navy border-b pb-3">Contact Information</h3>
        {CONTACT_FIELDS.map(({ key, label, icon: Icon, placeholder }) => (
          <div key={key}>
            <label className="flex items-center gap-2 text-sm font-medium text-gray-700 mb-1">
              <Icon size={14} className="text-empire-gold" /> {label}
            </label>
            {key === 'map_url' ? (
              <textarea
                rows={3}
                value={get('contact', key)}
                onChange={(e) => set('contact', key, e.target.value)}
                placeholder={placeholder}
                className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold resize-none font-mono"
              />
            ) : (
              <input
                value={get('contact', key)}
                onChange={(e) => set('contact', key, e.target.value)}
                placeholder={placeholder}
                className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold"
              />
            )}
            {dirty.has(`contact.${key}`) && <p className="text-xs text-yellow-600 mt-0.5">Unsaved</p>}
          </div>
        ))}
        <div className="pt-2">
          <button
            onClick={() => saveSection('contact', CONTACT_FIELDS.map(f => f.key), 'TEXT')}
            disabled={saving}
            className="btn-gold text-sm"
          >
            <Save size={14} /> Save Contact Info
          </button>
        </div>
      </section>

      {/* Social Media */}
      <section className="admin-card space-y-5">
        <h3 className="font-heading font-semibold text-empire-navy border-b pb-3">Social Media Links</h3>
        <p className="text-sm text-gray-500">Leave blank to hide from the website footer.</p>
        <div className="space-y-4">
          {SOCIAL_PLATFORMS.map(({ key, label, svgKey, placeholder, color }) => (
            <div key={key} className="flex items-center gap-3">
              <div
                className="w-9 h-9 rounded-lg flex items-center justify-center flex-shrink-0"
                style={{ backgroundColor: color + '20' }}
              >
                <SocialIcon platform={svgKey} color={color} />
              </div>
              <div className="flex-1">
                <label className="text-xs font-medium text-gray-500 block mb-0.5">{label}</label>
                <input
                  value={get('footer', key)}
                  onChange={(e) => set('footer', key, e.target.value)}
                  placeholder={placeholder}
                  className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold"
                />
              </div>
              {dirty.has(`footer.${key}`) && (
                <span className="text-xs text-yellow-600 flex-shrink-0">Unsaved</span>
              )}
            </div>
          ))}
        </div>
        <div className="pt-2">
          <button
            onClick={() => saveSection('footer', SOCIAL_PLATFORMS.map(p => p.key), 'URL')}
            disabled={saving}
            className="btn-gold text-sm"
          >
            <Save size={14} /> Save Social Media
          </button>
        </div>
      </section>

      {pickerFor && (
        <MediaPicker
          onSelect={(url) => {
            set(pickerFor.section, pickerFor.key, url)
            setPickerFor(null)
          }}
          onClose={() => setPickerFor(null)}
        />
      )}
    </div>
  )
}

function Field({
  label, value, placeholder, onChange, dirty,
}: Readonly<{
  label: string; value: string; placeholder: string; onChange: (v: string) => void; dirty: boolean
}>) {
  return (
    <div>
      <label className="block text-sm font-medium text-gray-700 mb-1">{label}</label>
      <input
        value={value}
        onChange={(e) => onChange(e.target.value)}
        placeholder={placeholder}
        className="w-full border border-gray-200 rounded px-3 py-2 text-sm focus:outline-none focus:border-empire-gold"
      />
      {dirty && <p className="text-xs text-yellow-600 mt-0.5">Unsaved</p>}
    </div>
  )
}

/**
 * The flier and booklet the app makes from today's prices (and an approved price change): links to each version.
 * With the app-made copies turned off, the check on the fixed files' printed figures is shown instead.
 */
function SalesDocsPreview({ autoOff }: Readonly<{ autoOff: boolean }>) {
  const { data } = useSalesDocs()
  if (!data) return null
  if (autoOff || !data.auto) return <BuiltInFliersCheck />
  const link = (doc: 'flier' | 'booklet', fin: boolean, label: string) => (
    <a href={salesDocLinks(data, doc, fin).pdf.replace('?', `?plan=${fin ? 'finance' : 'cash'}&`)} target="_blank" rel="noreferrer"
      className="text-empire-navy underline hover:text-empire-gold">{label}</a>
  )
  return (
    <div className="rounded border border-green-200 bg-green-50 p-3 text-sm text-green-900">
      <p>The flier and booklet are made by the app from today&apos;s prices, maintenance fees and finance terms. When a
        price change is approved, they are made again, so the website, the staff panel and the portals always show the
        current figures. Uploaded fliers and booklets are still used instead where you add them.</p>
      <p className="mt-2 text-xs flex flex-wrap gap-x-4 gap-y-1">
        <span className="font-semibold">See them:</span>
        {link('flier', false, 'Flier (cash)')}{link('booklet', false, 'Booklet (cash)')}
        {link('flier', true, 'Flier (with finance)')}{link('booklet', true, 'Booklet (with finance)')}
      </p>
    </div>
  )
}

/**
 * The built-in fliers and booklets have the December 2026 figures printed in them: warn when today's package prices
 * (or, with financing on, the monthly payments) no longer match, so nobody shares out-of-date figures.
 */
function BuiltInFliersCheck() {
  const { data } = useQuery({
    queryKey: ['package-prices-check'],
    queryFn: () => api.get('/public/package-prices').then((r) => r.data as { prices?: Record<string, number>; finance?: Record<string, { monthly: number }> }),
    staleTime: 60_000,
  })
  if (!data?.prices) return null
  const off: string[] = []
  for (const [name, fig] of Object.entries(BUILT_IN_FIGURES)) {
    const price = data.prices[name], monthly = data.finance?.[name]?.monthly
    if (price && Math.abs(price - fig.price) > 1) off.push(`${name}: price now ₦${Math.round(price).toLocaleString('en-NG')} (printed ₦${fig.price.toLocaleString('en-NG')})`)
    else if (monthly && Math.abs(monthly - fig.monthly) > 1) off.push(`${name}: monthly now ₦${Math.round(monthly).toLocaleString('en-NG')} (printed ₦${fig.monthly.toLocaleString('en-NG')})`)
  }
  if (!off.length) return <p className="text-xs text-green-700">The built-in flier and booklet match today&apos;s prices{data.finance ? ' and finance plans' : ''}.</p>
  return (
    <div className="rounded border border-red-200 bg-red-50 p-3 text-sm text-red-800">
      <p className="font-semibold">The built-in flier and booklet show older figures. Upload updated versions before they are shared.</p>
      <ul className="list-disc ml-5 mt-1 text-xs">{off.map((x) => <li key={x}>{x}</li>)}</ul>
    </div>
  )
}
