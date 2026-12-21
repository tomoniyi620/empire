'use client'
import { useState } from 'react'
import { useRouter } from 'next/navigation'
import { ArrowRight, MapPin } from 'lucide-react'
import type { ContentSection } from '@/lib/types'
import SolarIllustration from '@/components/public/SolarIllustration'
import { useSiteImages } from '@/lib/siteImages'
import { CampaignButton } from '@/components/public/Campaign'

interface HeroProps {
  content: ContentSection
}

export default function Hero({ content }: HeroProps) {
  const img = useSiteImages()
  const router = useRouter()
  const [area, setArea] = useState('')

  function startQuote(e: React.FormEvent) {
    e.preventDefault()
    const q = area.trim() ? `?area=${encodeURIComponent(area.trim())}` : ''
    router.push(`/contact/${q}#contact`)
  }

  return (
    <section className="pt-[124px] md:pt-[124px] px-3 md:px-5 bg-white">
      <div className="relative overflow-hidden rounded-[28px] md:rounded-[40px] bg-energy-gradient">
        {img('hero_bg') && (
          <div
            className="absolute inset-0 bg-cover bg-center opacity-30"
            style={{ backgroundImage: `url(${img('hero_bg')})` }}
          />
        )}
        <div className="absolute -top-40 right-[-8rem] h-[30rem] w-[30rem] rounded-full bg-sky-400/20 blur-3xl" />
        <div className="absolute bottom-[-14rem] left-[-6rem] h-[26rem] w-[26rem] rounded-full bg-blue-500/25 blur-3xl" />

        <div className="relative container mx-auto px-5 md:px-10 py-14 md:py-20 lg:py-24 grid lg:grid-cols-[1.05fr_1fr] gap-12 items-center">
          <div>
            <CampaignButton />
            <p className="text-empire-sun font-semibold text-sm md:text-base mb-4">
              Solar · Battery storage · Backup power
            </p>
            <h1 className="font-heading font-extrabold tracking-tight text-white text-5xl md:text-6xl lg:text-7xl leading-[1.02] mb-6">
              {content.headline || 'Own your power.'}
            </h1>
            <p className="text-lg md:text-xl text-blue-50/85 max-w-xl mb-10">
              {content.subheadline ||
                'Lower bills. Reliable backup. Clean energy from your own roof. Empire International designs, installs and looks after your system from day one.'}
            </p>

            {/* Quote starter */}
            <form
              onSubmit={startQuote}
              className="bg-white rounded-3xl md:rounded-full p-2 flex flex-col md:flex-row gap-2 max-w-xl shadow-2xl"
            >
              <label className="flex items-center gap-3 flex-1 px-4">
                <MapPin size={20} className="text-empire-gold flex-shrink-0" />
                <span className="sr-only">Your city or area</span>
                <input
                  value={area}
                  onChange={(e) => setArea(e.target.value)}
                  placeholder="Enter your city or area"
                  className="w-full py-3 text-empire-navy placeholder:text-gray-400 bg-transparent focus:outline-none"
                />
              </label>
              <button type="submit" className="btn-gold px-7 py-3.5 group">
                {content.cta_text || 'Get a free quote'}
                <ArrowRight size={18} className="group-hover:translate-x-1 transition-transform" />
              </button>
            </form>
            <p className="text-blue-50/60 text-sm mt-4 pl-2">
              Free site assessment. No obligation.
            </p>
          </div>

          <div className="hidden md:block">
            {img('hero_side') ? (
              <img src={img('hero_side')} alt="Solar panels on a home" className="w-full rounded-3xl shadow-2xl object-cover aspect-[4/3]" />
            ) : (
              <SolarIllustration />
            )}
          </div>
        </div>
      </div>
    </section>
  )
}
