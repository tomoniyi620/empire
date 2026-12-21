'use client'
import { useEffect } from 'react'
import { useQuery } from '@tanstack/react-query'
import Navbar from '@/components/public/Navbar'
import About from '@/components/public/About'
import IntegratedEnterprise from '@/components/public/IntegratedEnterprise'
import { BrandClose, CompanyHero, CoreValues, Philosophy, Pillars } from '@/components/public/CompanyStory'
import Footer from '@/components/public/Footer'
import { getContentSection, recordVisit } from '@/lib/api'
import { generateSessionId } from '@/lib/utils'
import { useFinancing, withoutFinance } from '@/lib/financing'
import Link from 'next/link'
import { ArrowRight, Eye, Target } from 'lucide-react'

export default function AboutPage() {
  const { data: aboutContent = {} } = useQuery({ queryKey: ['content', 'about'], queryFn: () => getContentSection('about') })
  const financing = useFinancing()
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
      <main className="pt-[108px]">
        <CompanyHero />
        <About content={aboutContent} company />
        <IntegratedEnterprise />
        <Pillars />
        <Philosophy />

        {/* Mission & Vision */}
        <div className="py-24 bg-empire-cream">
          <div className="container mx-auto px-4 grid grid-cols-1 md:grid-cols-2 gap-10">
            <div className="rounded-3xl bg-white p-8 shadow-sm border-t-4 border-empire-gold">
              <div className="mb-4 flex items-center gap-3">
                <span className="flex h-11 w-11 items-center justify-center rounded-2xl bg-gold-gradient text-empire-navy"><Target size={22} /></span>
                <h3 className="font-heading font-extrabold text-empire-navy text-2xl">Our Mission</h3>
              </div>
              <div className="space-y-3">
                {withoutFinance(aboutContent.mission, financing).split(/\n\s*\n|\n/).filter((x) => x.trim()).map((para, i) => (
                  <p key={i} className="text-gray-600 leading-relaxed">{para}</p>
                ))}
              </div>
            </div>
            <div className="rounded-3xl bg-white p-8 shadow-sm border-t-4 border-empire-navy">
              <div className="mb-4 flex items-center gap-3">
                <span className="flex h-11 w-11 items-center justify-center rounded-2xl bg-empire-navy text-empire-gold"><Eye size={22} /></span>
                <h3 className="font-heading font-extrabold text-empire-navy text-2xl">Our Vision</h3>
              </div>
              <div className="space-y-3">
                {withoutFinance(aboutContent.vision, financing).split(/\n\s*\n|\n/).filter((x) => x.trim()).map((para, i) => (
                  <p key={i} className="text-gray-600 leading-relaxed">{para}</p>
                ))}
              </div>
              <Link href="/empire-international/#vision" className="mt-6 inline-flex items-center gap-2 font-semibold text-empire-navy hover:text-empire-gold-dark">
                Read our expanded vision <ArrowRight size={18} />
              </Link>
            </div>
          </div>
        </div>

        <CoreValues />
        <BrandClose />
      </main>
      <Footer content={footerContent} contactContent={contactContent} />
    </>
  )
}
