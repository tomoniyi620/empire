'use client'
import { RefObject, useState } from 'react'
import toast from 'react-hot-toast'
import { Download, Loader2, Mail, MessageCircle, Send, Share2, X } from 'lucide-react'
import { canShareFile, downloadFile, makePdf, shareFile, waNumber } from '@/lib/docPdf'
import { emailUrl, smsUrl } from '@/lib/share'

/**
 * Save as PDF and Send buttons for anything on screen (reports such as the VAT report): makes an A4 PDF of the element,
 * then shares it from the phone, or opens WhatsApp, SMS or email to a number or address typed here, with the PDF saved
 * to Downloads to attach.
 */
export default function SendDoc({ target, fileName, subject, message, phone = '', email = '' }: Readonly<{
  target: RefObject<HTMLElement>; fileName: string; subject: string; message: string; phone?: string; email?: string
}>) {
  const [busy, setBusy] = useState<'' | 'save' | 'send'>('')
  const [file, setFile] = useState<File | null>(null)
  const [open, setOpen] = useState(false)
  const [to, setTo] = useState({ phone, email })
  const [text, setText] = useState(message)

  async function pdf(): Promise<File | null> {
    if (!target.current) return null
    try {
      const f = await makePdf(target.current, fileName.replace(/[^A-Za-z0-9._-]+/g, '-'))
      setFile(f)
      return f
    } catch {
      toast.error('Could not make the PDF. Use Print and choose "Save as PDF" instead.')
      return null
    }
  }

  async function save() {
    setBusy('save')
    const f = await pdf()
    if (f) { downloadFile(f); toast.success(`Saved ${f.name}`) }
    setBusy('')
  }

  async function send() {
    setBusy('send')
    const f = await pdf() // made fresh each time so it matches what is on screen now
    setBusy('')
    if (f) { setText(message); setOpen(true) }
  }

  const wa = waNumber(to.phone)
  const phoneShare = !!file && canShareFile(file)
  const btn = 'flex items-center justify-center gap-2 rounded-md border px-3 py-2.5 text-sm'
  const input = 'w-full border border-gray-200 rounded-md px-2 py-1.5 text-sm'

  return (
    <>
      <div className="flex gap-2 print:hidden" data-html2canvas-ignore>
        <button onClick={save} disabled={!!busy} className="flex items-center gap-1 text-xs text-gray-600 border border-gray-200 bg-white rounded px-2.5 py-1.5">
          {busy === 'save' ? <Loader2 size={14} className="animate-spin" /> : <Download size={14} />} Save PDF
        </button>
        <button onClick={send} disabled={!!busy} className="flex items-center gap-1 text-xs text-empire-navy border border-empire-gold bg-empire-gold/10 rounded px-2.5 py-1.5">
          {busy === 'send' ? <Loader2 size={14} className="animate-spin" /> : <Send size={14} />} Send
        </button>
      </div>
      {open && file && (
        <div className="fixed inset-0 z-50 bg-black/40 flex items-end sm:items-center justify-center p-3 print:hidden" data-html2canvas-ignore onClick={() => setOpen(false)}>
          <div className="w-full max-w-lg rounded-lg bg-white p-4 space-y-3 max-h-[90dvh] overflow-y-auto overscroll-contain" onClick={(e) => e.stopPropagation()}>
            <div className="flex items-start justify-between gap-3">
              <div>
                <p className="font-semibold text-empire-navy">Send {subject}</p>
                <p className="text-xs text-gray-500">{file.name}</p>
              </div>
              <button onClick={() => setOpen(false)} aria-label="Close" className="p-1 text-gray-400"><X size={18} /></button>
            </div>
            <div className="grid grid-cols-2 gap-2">
              <label className="text-xs text-gray-600">WhatsApp / phone
                <input value={to.phone} onChange={(e) => setTo({ ...to, phone: e.target.value })} placeholder="0803…" inputMode="tel" className={input} />
              </label>
              <label className="text-xs text-gray-600">Email
                <input value={to.email} onChange={(e) => setTo({ ...to, email: e.target.value })} placeholder="name@example.com" inputMode="email" className={input} />
              </label>
              <label className="text-xs text-gray-600 col-span-2">Message
                <textarea value={text} onChange={(e) => setText(e.target.value)} rows={4} className={input} />
              </label>
            </div>
            <div className="grid gap-2 sm:grid-cols-2">
              {phoneShare && (
                <button className={`${btn} border-empire-gold bg-empire-gold/10 text-empire-navy sm:col-span-2`}
                  onClick={async () => { await shareFile(file, subject, text) }}>
                  <Share2 size={16} /> Share PDF (WhatsApp, email…)
                </button>
              )}
              <button className={`${btn} border-green-200 text-green-800`}
                onClick={() => { if (!phoneShare) downloadFile(file); window.open(`https://wa.me/${wa}?text=${encodeURIComponent(text)}`, '_blank') }}>
                <MessageCircle size={16} /> WhatsApp{wa ? '' : ' (pick contact)'}
              </button>
              <button className={`${btn} border-gray-200 text-empire-navy`}
                onClick={() => { downloadFile(file); window.location.href = emailUrl(subject, text, to.email.trim()) }}>
                <Mail size={16} /> Email{to.email ? '' : ' (type address)'}
              </button>
              <button className={`${btn} border-gray-200 text-empire-navy`}
                onClick={() => { window.location.href = smsUrl(text, to.phone.replace(/[^\d+]/g, '')) }}>
                <Send size={16} /> SMS (message only)
              </button>
              <button className={`${btn} border-gray-200 text-empire-navy`} onClick={() => downloadFile(file)}>
                <Download size={16} /> Download PDF
              </button>
            </div>
            <p className="text-[11px] text-gray-500">
              {phoneShare
                ? '"Share PDF" sends the file itself. WhatsApp and Email open a message; attach the PDF from your Downloads.'
                : 'The PDF is saved to your Downloads when you press WhatsApp or Email. Attach it to the message that opens.'}
            </p>
          </div>
        </div>
      )}
    </>
  )
}
