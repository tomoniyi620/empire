'use client'
import { useEffect } from 'react'
import { useQuery } from '@tanstack/react-query'
import Navbar from '@/components/public/Navbar'
import About from '@/components/public/About'
import Footer from '@/components/public/Footer'
import { getContentSection, recordVisit } from '@/lib/api'
import { generateSessionId } from '@/lib/utils'

export default function AboutPage() {
  const { data: aboutContent = {} } = useQuery({ queryKey: ['content', 'about'], queryFn: () => getContentSection('about') })
  const { data: footerContent = {} } = useQuery({ queryKey: ['content', 'footer'], queryFn: () => getContentSection('footer') })
  const { data: contactContent = {} } = useQuery({ queryKey: ['content', 'contact'], queryFn: () => getContentSection('contact') })

  useEffect(() => {
    const sid = sessionStorage.getItem('emp_sid') || generateSessionId()
    sessionStorage.setItem('emp_sid', sid)
    recordVisit('/about', document.referrer, sid)
  }, [])

  return (
    <>
      <Navbar />
      <main className="pt-24">
        <div className="bg-empire-navy py-20 text-center">
          <p className="text-empire-gold font-medium tracking-widest uppercase text-sm mb-2">Our Story</p>
          <h1 className="section-title text-white">About Empire Investments</h1>
          <div className="gold-divider" />
        </div>
        <About content={aboutContent} />

        {/* Mission & Vision */}
        <div className="py-24 bg-empire-cream">
          <div className="container mx-auto px-4 grid grid-cols-1 md:grid-cols-2 gap-10">
            <div className="admin-card border-l-4 border-empire-gold">
              <h3 className="font-heading font-bold text-empire-navy text-xl mb-3">Our Mission</h3>
              <p className="text-gray-600 leading-relaxed">{aboutContent.mission}</p>
            </div>
            <div className="admin-card border-l-4 border-empire-navy">
              <h3 className="font-heading font-bold text-empire-navy text-xl mb-3">Our Vision</h3>
              <p className="text-gray-600 leading-relaxed">{aboutContent.vision}</p>
            </div>
          </div>
        </div>
      </main>
      <Footer content={footerContent} contactContent={contactContent} />
    </>
  )
}
