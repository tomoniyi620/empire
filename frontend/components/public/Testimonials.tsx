'use client'
import { Star, Quote } from 'lucide-react'
import { useQuery } from '@tanstack/react-query'
import type { ContentSection } from '@/lib/types'
import { getPublicReviews } from '@/lib/api'

interface TestimonialsProps {
  content: ContentSection
}

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']

/**
 * Client Stories. Customer reviews from the app appear here automatically: 3 stars or more, with the
 * customer's consent, shown as first name and last-name initial. Until there are any, the testimonials
 * typed in the Content Editor are shown.
 */
export default function Testimonials({ content }: TestimonialsProps) {
  const { data: reviews = [] } = useQuery({ queryKey: ['public-reviews'], queryFn: getPublicReviews, retry: false, staleTime: 300_000 })
  const fromApp = reviews.map((r) => {
    const [y, m] = r.month.split('-')
    return { name: r.name, role: `Verified ${r.from || (r.business === 'Automobile' ? 'Empire Automobile customer' : 'customer')}${y && m ? ` · ${MONTHS[Number(m) - 1]} ${y}` : ''}`, text: r.text, rating: r.rating }
  })
  const typed = [1, 2, 3].map((i) => ({
    name: content[`item${i}_name`] || '',
    role: content[`item${i}_role`] || '',
    text: content[`item${i}_text`] || '',
    rating: 5,
  })).filter((t) => t.name)
  const testimonials = fromApp.length > 0 ? fromApp.slice(0, 6) : typed

  if (testimonials.length === 0) return null

  return (
    <section className="py-24 bg-white">
      <div className="container mx-auto px-4">
        <div className="text-center mb-16">
          <p className="text-empire-gold-dark font-medium tracking-widest uppercase text-sm mb-2">Client Stories</p>
          <h2 className="section-title">{content.title || 'What Our Clients Say'}</h2>
          <div className="gold-divider" />
        </div>

        <div className="grid grid-cols-1 md:grid-cols-3 gap-8">
          {testimonials.map((t, idx) => (
            <div key={idx} className="card p-8 relative">
              <Quote size={40} className="text-empire-gold/20 absolute top-6 right-6" />
              <div className="flex gap-1 mb-4" aria-label={`${t.rating} out of 5 stars`}>
                {[...Array(5)].map((_, i) => (
                  <Star key={i} size={16} className={i < t.rating ? 'text-empire-gold fill-empire-gold' : 'text-gray-300'} />
                ))}
              </div>
              <p className="text-gray-600 leading-relaxed mb-6 italic">"{t.text}"</p>
              <div className="flex items-center gap-3 pt-4 border-t border-gray-100">
                <div className="w-10 h-10 rounded-full bg-empire-navy flex items-center justify-center">
                  <span className="text-empire-gold font-heading font-bold text-sm">
                    {t.name.charAt(0)}
                  </span>
                </div>
                <div>
                  <div className="font-semibold text-empire-navy">{t.name}</div>
                  <div className="text-gray-500 text-sm">{t.role}</div>
                </div>
              </div>
            </div>
          ))}
        </div>
      </div>
    </section>
  )
}
