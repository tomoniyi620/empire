'use client'
import { useState, useEffect } from 'react'
import { MapPin, Phone, Mail, Clock, Send } from 'lucide-react'
import toast from 'react-hot-toast'
import api from '@/lib/api'
import type { ContentSection } from '@/lib/types'
import { useFinancing } from '@/lib/financing'
import { getRef } from '@/lib/referral'

interface ContactProps {
  content: ContentSection
}

export default function Contact({ content }: ContactProps) {
  const financing = useFinancing()
  const [form, setForm] = useState({ name: '', email: '', phone: '', message: '', subject: '', website: '' })
  const [consent, setConsent] = useState(false)
  const [sending, setSending] = useState(false)

  // Pre-fill from the homepage quote box (/contact/?area=...)
  useEffect(() => {
    const area = new URLSearchParams(window.location.search).get('area')
    if (area) {
      setForm((f) => ({
        ...f,
        subject: f.subject || 'Residential Solar',
        message: f.message || `I'd like a free solar quote. My location: ${area}.`,
      }))
    }
  }, [])

  // Saved as a row in Leads (source Website) and Sales is alerted, the same way as the website chat
  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    if (!consent) { toast.error('Please tick the box so we may contact you.'); return }
    setSending(true)
    try {
      await api.post('/public/chat-lead', {
        business: 'SOLAR', via: 'contact', ref: getRef(), name: form.name, phone: form.phone, email: form.email, website: form.website, consent,
        packageInterest: form.subject === 'Commercial Solar' ? 'Custom' : undefined,
        details: (form.subject ? form.subject + '. ' : '') + form.message,
      })
      toast.success('Message sent! We\'ll get back to you within one working day.')
      setForm({ name: '', email: '', phone: '', message: '', subject: '', website: '' })
      setConsent(false)
    } catch (err: any) {
      toast.error(err?.response?.data?.message || 'Could not send. Please call or WhatsApp 09066059936.')
    } finally {
      setSending(false)
    }
  }

  return (
    <section id="contact" className="py-24 bg-empire-cream">
      <div className="container mx-auto px-4">
        <div className="text-center mb-16">
          <p className="text-empire-gold font-medium tracking-widest uppercase text-sm mb-2">Contact Us</p>
          <h2 className="section-title">{content.title || 'Get In Touch'}</h2>
          <div className="gold-divider" />
          <p className="section-subtitle mt-4">{content.subtitle}</p>
        </div>

        <div className="grid grid-cols-1 lg:grid-cols-2 gap-12">
          {/* Contact info */}
          <div>
            <div className="space-y-6 mb-10">
              {[
                { icon: MapPin, label: 'Address', value: content.address },
                { icon: Phone, label: 'Phone', value: content.phone },
                { icon: Mail, label: 'Email', value: content.email },
                { icon: Clock, label: 'Hours', value: content.hours },
              ].filter((item) => item.value).map(({ icon: Icon, label, value }) => (
                <div key={label} className="flex items-start gap-4">
                  <div className="w-12 h-12 bg-empire-navy rounded-xl flex items-center justify-center flex-shrink-0">
                    <Icon size={20} className="text-empire-gold" />
                  </div>
                  <div>
                    <div className="text-sm text-gray-500 font-medium">{label}</div>
                    <div className="text-empire-navy font-medium mt-0.5">{value}</div>
                  </div>
                </div>
              ))}
            </div>
          </div>

          {/* Contact form */}
          <div className="card p-8">
            <form onSubmit={handleSubmit} className="space-y-5">
              <div className="grid grid-cols-1 sm:grid-cols-2 gap-5">
                <div>
                  <label className="block text-sm font-medium text-gray-700 mb-1">Full Name *</label>
                  <input
                    required
                    value={form.name}
                    onChange={(e) => setForm({ ...form, name: e.target.value })}
                    className="w-full border border-gray-200 rounded-xl px-4 py-3 focus:outline-none focus:border-empire-gold transition-colors"
                    placeholder="John Doe"
                  />
                </div>
                <div>
                  <label className="block text-sm font-medium text-gray-700 mb-1">Email *</label>
                  <input
                    required
                    type="email"
                    value={form.email}
                    onChange={(e) => setForm({ ...form, email: e.target.value })}
                    className="w-full border border-gray-200 rounded-xl px-4 py-3 focus:outline-none focus:border-empire-gold transition-colors"
                    placeholder="john@example.com"
                  />
                </div>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-5">
                <div>
                  <label className="block text-sm font-medium text-gray-700 mb-1">Phone *</label>
                  <input
                    required
                    inputMode="tel"
                    autoComplete="tel"
                    value={form.phone}
                    onChange={(e) => setForm({ ...form, phone: e.target.value })}
                    className="w-full border border-gray-200 rounded-xl px-4 py-3 focus:outline-none focus:border-empire-gold transition-colors"
                    placeholder="e.g. 0803 000 0000"
                  />
                </div>
                <div>
                  <label className="block text-sm font-medium text-gray-700 mb-1">Subject</label>
                  <select
                    value={form.subject}
                    onChange={(e) => setForm({ ...form, subject: e.target.value })}
                    className="w-full border border-gray-200 rounded-xl px-4 py-3 focus:outline-none focus:border-empire-gold transition-colors bg-white"
                  >
                    <option value="">Select service...</option>
                    <option>Residential Solar</option>
                    <option>Commercial Solar</option>
                    <option>Battery Storage &amp; Backup</option>
                    <option>Maintenance &amp; Monitoring</option>
                    {financing && <option>Solar Financing</option>}
                    <option>Other</option>
                  </select>
                </div>
              </div>

              <div>
                <label className="block text-sm font-medium text-gray-700 mb-1">Message *</label>
                <textarea
                  required
                  rows={5}
                  value={form.message}
                  onChange={(e) => setForm({ ...form, message: e.target.value })}
                  className="w-full border border-gray-200 rounded-xl px-4 py-3 focus:outline-none focus:border-empire-gold transition-colors resize-none"
                  placeholder="Tell us about your project..."
                />
              </div>

              {/* hidden from people; bots fill it in */}
              <input tabIndex={-1} autoComplete="off" value={form.website} onChange={(e) => setForm({ ...form, website: e.target.value })}
                className="hidden" aria-hidden="true" name="website" />
              <label className="flex items-start gap-2 text-xs text-gray-600">
                <input type="checkbox" checked={consent} onChange={(e) => setConsent(e.target.checked)} className="mt-0.5 accent-empire-gold" />
                I agree that Empire International Limited may contact me about this request and keep my details for that purpose.
              </label>

              <button type="submit" disabled={sending} className="btn-gold w-full justify-center">
                {sending ? 'Sending...' : <>Send Message <Send size={16} /></>}
              </button>
            </form>
          </div>
        </div>
      </div>
    </section>
  )
}
