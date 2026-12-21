'use client'
import { useEffect } from 'react'
import { useQuery } from '@tanstack/react-query'
import Navbar from '@/components/public/Navbar'
import Services from '@/components/public/Services'
import Contact from '@/components/public/Contact'
import CostCalculator from '@/components/public/CostCalculator'
import Footer from '@/components/public/Footer'
import { getContentSection, recordVisit } from '@/lib/api'
import { generateSessionId } from '@/lib/utils'

export default function ServicesPage() {
  const { data: servicesContent = {} } = useQuery({ queryKey: ['content', 'services'], queryFn: () => getContentSection('services') })
  const { data: contactContent = {} } = useQuery({ queryKey: ['content', 'contact'], queryFn: () => getContentSection('contact') })
  const { data: footerContent = {} } = useQuery({ queryKey: ['content', 'footer'], queryFn: () => getContentSection('footer') })

  useEffect(() => {
    const sid = sessionStorage.getItem('emp_sid') || generateSessionId()
    sessionStorage.setItem('emp_sid', sid)
    recordVisit('/services', document.referrer, sid)
  }, [])

  return (
    <>
      <Navbar />
      <main className="pt-[108px]">
        <div className="bg-energy-gradient py-20 text-center">
          <p className="text-empire-gold font-medium tracking-widest uppercase text-sm mb-2">What We Offer</p>
          <h1 className="section-title text-white">Our Services</h1>
          <div className="gold-divider" />
        </div>
        <Services content={servicesContent} />
        <CostCalculator />
        <Contact content={contactContent} />
      </main>
      <Footer content={footerContent} contactContent={contactContent} />
    </>
  )
}
