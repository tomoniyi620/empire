'use client'
import { useEffect } from 'react'
import { useQuery } from '@tanstack/react-query'
import Navbar from '@/components/public/Navbar'
import Footer from '@/components/public/Footer'
import { getContentSection, recordVisit } from '@/lib/api'
import { generateSessionId } from '@/lib/utils'

export type LegalSection = { heading: string; body: (string | string[])[] }

/** Privacy Policy and Terms: same look as the other public pages; the contact details come from Site Content. */
export default function LegalPage({ path, kicker, title, updated, intro, sections }: {
  path: string; kicker: string; title: string; updated: string; intro: string
  sections: (contact: { email: string; phone: string; address: string }) => LegalSection[]
}) {
  const { data: contactContent = {} } = useQuery({ queryKey: ['content', 'contact'], queryFn: () => getContentSection('contact') })
  const { data: footerContent = {} } = useQuery({ queryKey: ['content', 'footer'], queryFn: () => getContentSection('footer') })

  useEffect(() => {
    const sid = sessionStorage.getItem('emp_sid') || generateSessionId()
    sessionStorage.setItem('emp_sid', sid)
    recordVisit(path, document.referrer, sid)
  }, [path])

  const c = contactContent as Record<string, string>
  const contact = { email: c.email || 'info@empireinvestmentsintl.com', phone: c.phone || '', address: c.address || '' }

  return (
    <>
      <Navbar />
      <main className="pt-[108px]">
        <div className="bg-energy-gradient py-20 text-center">
          <p className="text-empire-gold font-medium tracking-widest uppercase text-sm mb-2">{kicker}</p>
          <h1 className="section-title text-white">{title}</h1>
          <div className="gold-divider" />
        </div>
        <article className="container mx-auto px-4 py-14 max-w-3xl text-gray-700 leading-relaxed">
          <p className="text-sm text-gray-500 mb-6">Last updated: {updated}</p>
          <p className="mb-8">{intro}</p>
          {sections(contact).map((s, i) => (
            <section key={s.heading} className="mb-8">
              <h2 className="font-heading text-xl font-bold text-empire-navy mb-3">{i + 1}. {s.heading}</h2>
              {s.body.map((b, j) => Array.isArray(b)
                ? <ul key={j} className="list-disc pl-6 space-y-1.5 mb-3">{b.map((li) => <li key={li}>{li}</li>)}</ul>
                : <p key={j} className="mb-3">{b}</p>)}
            </section>
          ))}
        </article>
      </main>
      <Footer content={footerContent} contactContent={contactContent} />
    </>
  )
}
