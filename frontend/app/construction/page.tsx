'use client'
import { Building2, ClipboardCheck, HardHat, SunMedium } from 'lucide-react'
import DivisionPage from '@/components/public/DivisionPage'

export default function ConstructionPage() {
  return (
    <DivisionPage
      section="construction"
      projectCategory="Construction"
      path="/construction"
      imageSlot="construction_page"
      icon={HardHat}
      automobileEmail
      serviceIcons={[Building2, ClipboardCheck, SunMedium]}
      defaults={{
        eyebrow: 'Empire Construction',
        title: 'Built right,',
        title_highlight: 'built to last.',
        intro: 'Empire International delivers building and renovation projects for homes and businesses, from planning to handover.',
        points: 'New builds, Renovations, Solar-ready buildings',
        services_title: 'What we do',
        services_intro: 'One team to plan, build and hand over your project.',
        service1_title: 'Building projects',
        service1_text: 'Homes and commercial buildings, delivered with quality materials and careful workmanship.',
        service2_title: 'Renovation and finishing',
        service2_text: 'Upgrades, extensions and finishing work that bring your property up to standard.',
        service3_title: 'Solar-ready from the start',
        service3_text: 'Plan solar and battery backup into your building while it goes up, with our green energy team.',
        cta_title: 'Planning a building project?',
        cta_text: 'Tell us about your site and what you want to build. Our team will help you plan the next step.',
      }}
    />
  )
}
