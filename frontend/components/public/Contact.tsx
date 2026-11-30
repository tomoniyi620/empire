'use client'
import { useState } from 'react'
import { MapPin, Phone, Mail, Clock, Send } from 'lucide-react'
import toast from 'react-hot-toast'
import type { ContentSection } from '@/lib/types'

interface ContactProps {
  content: ContentSection
}

export default function Contact({ content }: ContactProps) {
  const [form, setForm] = useState({ name: '', email: '', phone: '', message: '', subject: '' })
  const [sending, setSending] = useState(false)

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setSending(true)
    await new Promise((r) => setTimeout(r, 1000))
    toast.success('Message sent! We\'ll get back to you within 24 hours.')
    setForm({ name: '', email: '', phone: '', message: '', subject: '' })
    setSending(false)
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
                  <div className="w-12 h-12 bg-empire-navy rounded-sm flex items-center justify-center flex-shrink-0">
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
                    className="w-full border border-gray-200 rounded-sm px-4 py-3 focus:outline-none focus:border-empire-gold transition-colors"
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
                    className="w-full border border-gray-200 rounded-sm px-4 py-3 focus:outline-none focus:border-empire-gold transition-colors"
                    placeholder="john@example.com"
                  />
                </div>
              </div>

              <div className="grid grid-cols-1 sm:grid-cols-2 gap-5">
                <div>
                  <label className="block text-sm font-medium text-gray-700 mb-1">Phone</label>
                  <input
                    value={form.phone}
                    onChange={(e) => setForm({ ...form, phone: e.target.value })}
                    className="w-full border border-gray-200 rounded-sm px-4 py-3 focus:outline-none focus:border-empire-gold transition-colors"
                    placeholder="+1 (555) 000-0000"
                  />
                </div>
                <div>
                  <label className="block text-sm font-medium text-gray-700 mb-1">Subject</label>
                  <select
                    value={form.subject}
                    onChange={(e) => setForm({ ...form, subject: e.target.value })}
                    className="w-full border border-gray-200 rounded-sm px-4 py-3 focus:outline-none focus:border-empire-gold transition-colors bg-white"
                  >
                    <option value="">Select service...</option>
                    <option>Real Estate Development</option>
                    <option>Property Renovation</option>
                    <option>Property Management</option>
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
                  className="w-full border border-gray-200 rounded-sm px-4 py-3 focus:outline-none focus:border-empire-gold transition-colors resize-none"
                  placeholder="Tell us about your project..."
                />
              </div>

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
