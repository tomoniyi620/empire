'use client'
import { Copy, Mail, MessageCircle, MessageSquareText, Share2 } from 'lucide-react'
import toast from 'react-hot-toast'
import { copyText, emailUrl, nativeShare, smsUrl, whatsappUrl } from '@/lib/share'

/** One row of share buttons: WhatsApp, SMS, Email, More (phone share sheet) and Copy. */
export default function ShareButtons({ text, subject = 'Empire International Limited', url, compact = false }: {
  text: string; subject?: string; url?: string; compact?: boolean
}) {
  const btn = `flex items-center justify-center gap-1 border border-gray-200 bg-white rounded-md ${compact ? 'px-2 py-1.5 text-xs' : 'px-3 py-2 text-sm'}`
  return (
    <div className="flex flex-wrap gap-2">
      <a href={whatsappUrl(text)} target="_blank" rel="noreferrer" className={`${btn} border-green-200 text-green-800`}>
        <MessageCircle size={compact ? 13 : 15} /> WhatsApp
      </a>
      <a href={smsUrl(text)} className={btn}><MessageSquareText size={compact ? 13 : 15} /> SMS</a>
      <a href={emailUrl(subject, text)} className={btn}><Mail size={compact ? 13 : 15} /> Email</a>
      <button type="button" className={btn} onClick={async () => {
          if (await nativeShare(subject, text, url)) return
          // no share sheet here (older phone, or the site opened without https): copy instead
          if (await copyText(text)) toast.success('Copied. Paste it into any app to share.')
          else toast('Use WhatsApp, SMS or Email on this device')
        }}>
        <Share2 size={compact ? 13 : 15} /> More
      </button>
      <button type="button" className={btn} onClick={async () => { if (await copyText(text)) toast.success('Copied'); else toast.error('Could not copy') }}>
        <Copy size={compact ? 13 : 15} /> Copy
      </button>
    </div>
  )
}
