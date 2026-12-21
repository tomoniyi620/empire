'use client'
import { type LucideProps, Building2, Wrench, TrendingUp, Home, Briefcase, MapPin, Sun, BatteryCharging, Zap, Leaf, PlugZap, Gauge, Wind, ShieldCheck } from 'lucide-react'
import type { ContentSection } from '@/lib/types'
import { useFinancing, mentionsFinance } from '@/lib/financing'

const ICON_MAP: Record<string, React.ComponentType<LucideProps>> = {
  building: Building2,
  wrench: Wrench,
  'trending-up': TrendingUp,
  home: Home,
  briefcase: Briefcase,
  'map-pin': MapPin,
  sun: Sun,
  battery: BatteryCharging,
  zap: Zap,
  leaf: Leaf,
  plug: PlugZap,
  gauge: Gauge,
  wind: Wind,
  shield: ShieldCheck,
}

interface ServicesProps {
  content: ContentSection
}

const DEFAULT_SERVICES = [
  { title: 'Residential Solar', desc: 'Rooftop solar systems sized to your home, so you spend less on power and rely less on the grid.', icon: 'sun' },
  { title: 'Commercial Solar', desc: 'Solar for offices, shops, schools and factories that cuts operating costs and protects against outages.', icon: 'zap' },
  { title: 'Battery Storage & Backup', desc: 'Battery and hybrid inverter systems that store solar power and keep you running day and night.', icon: 'battery' },
  { title: 'Maintenance & Monitoring', desc: 'Regular servicing, panel cleaning and performance checks to keep your system at peak output.', icon: 'gauge' },
  { title: 'Extended Warranty', desc: 'Extra years of cover on your panels, inverter and batteries, with priority repairs and replacement parts.', icon: 'shield' },
  { title: 'Solar Financing', desc: 'Flexible payment packages that let you go solar now and pay over time.', icon: 'leaf' },
]

export default function Services({ content }: ServicesProps) {
  const fromAdmin = [1, 2, 3, 4, 5, 6].map((i) => ({
    title: content[`item${i}_title`] || '',
    desc:  content[`item${i}_desc`]  || '',
    icon:  content[`item${i}_icon`]  || 'sun',
  })).filter((s) => s.title)
  const financing = useFinancing()
  const services = (fromAdmin.length ? fromAdmin : DEFAULT_SERVICES).filter((s) => financing || !mentionsFinance(s.title))

  return (
    <section id="services" className="py-24 bg-empire-cream">
      <div className="container mx-auto px-4">
        <div className="text-center mb-16">
          <p className="text-empire-gold-dark font-medium tracking-widest uppercase text-sm mb-2">What We Do</p>
          <h2 className="section-title">{content.title || 'Our Services'}</h2>
          <div className="gold-divider" />
          <p className="section-subtitle mt-4">{content.subtitle || 'End-to-end clean energy solutions, from first assessment to long-term support.'}</p>
        </div>

        <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-8">
          {services.map((service, idx) => {
            const Icon = ICON_MAP[service.icon] || Sun
            return (
              <div key={idx} className="card p-8 group hover:-translate-y-1 transition-all duration-300">
                <div className="w-14 h-14 bg-empire-cream rounded-2xl flex items-center justify-center mb-6 group-hover:bg-empire-gold transition-colors duration-300">
                  <Icon size={24} className="text-empire-gold group-hover:text-empire-navy transition-colors duration-300" />
                </div>
                <h3 className="text-xl font-heading font-semibold text-empire-navy mb-3">
                  {service.title}
                </h3>
                <p className="text-gray-600 leading-relaxed">{service.desc}</p>
              </div>
            )
          })}
        </div>
      </div>
    </section>
  )
}
