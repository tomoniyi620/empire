'use client'
import { useEffect } from 'react'
import { useQuery } from '@tanstack/react-query'
import Navbar from '@/components/public/Navbar'
import Hero from '@/components/public/Hero'
import About from '@/components/public/About'
import Services from '@/components/public/Services'
import PortfolioPreview from '@/components/public/PortfolioPreview'
import Testimonials from '@/components/public/Testimonials'
import Contact from '@/components/public/Contact'
import Footer from '@/components/public/Footer'
import { getContentSection, getPublicPortfolio, recordVisit } from '@/lib/api'
import { generateSessionId } from '@/lib/utils'

export default function HomePage() {
  const { data: heroContent = {} } = useQuery({
    queryKey: ['content', 'hero'],
    queryFn: () => getContentSection('hero'),
  })
  const { data: aboutContent = {} } = useQuery({
    queryKey: ['content', 'about'],
    queryFn: () => getContentSection('about'),
  })
  const { data: servicesContent = {} } = useQuery({
    queryKey: ['content', 'services'],
    queryFn: () => getContentSection('services'),
  })
  const { data: testimonialsContent = {} } = useQuery({
    queryKey: ['content', 'testimonials'],
    queryFn: () => getContentSection('testimonials'),
  })
  const { data: contactContent = {} } = useQuery({
    queryKey: ['content', 'contact'],
    queryFn: () => getContentSection('contact'),
  })
  const { data: footerContent = {} } = useQuery({
    queryKey: ['content', 'footer'],
    queryFn: () => getContentSection('footer'),
  })
  const { data: portfolio = [] } = useQuery({
    queryKey: ['portfolio', 'public'],
    queryFn: getPublicPortfolio,
  })

  useEffect(() => {
    const sessionId = sessionStorage.getItem('emp_sid') || generateSessionId()
    sessionStorage.setItem('emp_sid', sessionId)
    recordVisit('/', document.referrer, sessionId)
  }, [])

  return (
    <>
      <Navbar />
      <main>
        <Hero content={heroContent} />
        <About content={aboutContent} />
        <Services content={servicesContent} />
        <PortfolioPreview items={portfolio} />
        <Testimonials content={testimonialsContent} />
        <Contact content={contactContent} />
      </main>
      <Footer content={footerContent} contactContent={contactContent} />
    </>
  )
}
