import { ArrowRight } from 'lucide-react'

export default function SolarIllustration() {
  return (
    <div className="relative mx-auto w-full max-w-xl">
      <div className="absolute -inset-5 rounded-full bg-empire-gold/10 blur-3xl" />
      <div className="relative overflow-hidden rounded-xl border border-white/10 bg-empire-navy-light p-3 shadow-2xl sm:p-5">
        <svg
          viewBox="0 0 640 440"
          role="img"
          aria-label="Sunlight reaches rooftop solar panels. Electricity flows to an inverter, which powers the home and charges a battery."
          className="w-full rounded-xl"
        >
          <defs>
            <linearGradient id="solar-sky" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="#c6d9e8" />
              <stop offset="100%" stopColor="#f4d79a" />
            </linearGradient>
            <linearGradient id="solar-panel" x1="0" y1="0" x2="1" y2="1">
              <stop offset="0%" stopColor="#244d59" />
              <stop offset="100%" stopColor="#102d3a" />
            </linearGradient>
            <marker id="solar-flow-arrow" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="7" markerHeight="7" orient="auto">
              <path d="M0 0 10 5 0 10Z" fill="#E0B23A" />
            </marker>
          </defs>
          <rect width="640" height="440" fill="url(#solar-sky)" />
          <circle cx="488" cy="96" r="48" fill="#edb945" />
          <path d="M0 278 Q140 220 278 282 T640 255 V440 H0Z" fill="#7189a0" />
          <path d="M0 330 Q160 278 320 330 T640 306 V440 H0Z" fill="#506b83" />
          <path d="M151 259 314 128l168 131v139H151Z" fill="#f3eee1" />
          <path d="m122 268 192-157 202 157-20 24-182-139-173 139Z" fill="#35443b" />
          <path d="m221 194 100-81 101 79-19 41-166 2Z" fill="url(#solar-panel)" />
          <path d="m253 169 135 0M236 188l168 0M245 207l153 0M276 140l-28 68m58-94-16 95m43-61-4 60m43-28-43 29" fill="none" stroke="#92b9bd" strokeWidth="3" opacity=".8" />
          <rect x="190" y="286" width="72" height="112" rx="2" fill="#b88752" />
          <circle cx="245" cy="342" r="4" fill="#e6c789" />
          <rect x="292" y="284" width="59" height="56" fill="#80aab0" />
          <path d="M321 284v56m-29-28h59" stroke="#f4eee0" strokeWidth="5" />
          <rect x="381" y="284" width="59" height="56" fill="#80aab0" />
          <path d="M410 284v56m-29-28h59" stroke="#f4eee0" strokeWidth="5" />
          <path d="M401 205C438 205 463 226 497 276" fill="none" stroke="#E0B23A" strokeWidth="5" strokeLinecap="round" markerEnd="url(#solar-flow-arrow)" />
          <path d="M497 313C486 313 478 307 463 307" fill="none" stroke="#E0B23A" strokeWidth="5" strokeLinecap="round" markerEnd="url(#solar-flow-arrow)" />
          <path d="M548 294h12" fill="none" stroke="#E0B23A" strokeWidth="5" strokeLinecap="round" markerEnd="url(#solar-flow-arrow)" />
          <rect x="497" y="267" width="51" height="66" rx="5" fill="#0B2A5B" stroke="#E0B23A" strokeWidth="3" />
          <rect x="509" y="278" width="27" height="16" rx="2" fill="#244d59" />
          <path d="m524 280-7 8h6l-3 6 9-9h-6l3-5Z" fill="#F5C542" />
          <circle cx="522" cy="315" r="3" fill="#7fc39a" />
          <rect x="562" y="260" width="57" height="73" rx="5" fill="#0B2A5B" stroke="#E0B23A" strokeWidth="3" />
          <rect x="578" y="254" width="25" height="7" rx="2" fill="#0B2A5B" />
          <path d="M575 279h31m-31 13h31m-31 13h31" stroke="#F5C542" strokeWidth="5" strokeLinecap="round" />
          <text x="522" y="351" fill="#0B2A5B" fontSize="10" fontWeight="700" textAnchor="middle">INVERTER</text>
          <text x="590" y="351" fill="#0B2A5B" fontSize="10" fontWeight="700" textAnchor="middle">BATTERY</text>
          <text x="454" y="299" fill="#0B2A5B" fontSize="9" fontWeight="700" textAnchor="end">TO HOME</text>
          <path d="M80 384h480" stroke="#d4c598" strokeWidth="3" opacity=".6" />
          <path d="M99 384v-40m-14 40c0-23 28-23 28 0m-1 0v-53m-14 18c-18-1-21-19-21-19m37 7c17-3 22-18 22-18" fill="none" stroke="#315070" strokeWidth="7" strokeLinecap="round" />
        </svg>
        <div className="absolute bottom-7 left-7 max-w-[calc(100%-3.5rem)] rounded-xl bg-white px-4 py-3 shadow-lg sm:bottom-9 sm:left-9">
          <span className="mb-1 block text-[10px] font-semibold uppercase tracking-wider text-gray-500">How solar powers your home</span>
          <span className="flex flex-wrap items-center gap-1.5 font-heading text-xs font-bold text-empire-navy sm:text-sm">
            Panels <ArrowRight size={13} className="text-empire-gold" aria-hidden="true" />
            Inverter <ArrowRight size={13} className="text-empire-gold" aria-hidden="true" />
            Home
          </span>
          <span className="mt-1 block text-[10px] text-gray-500">Battery stores extra power for later</span>
        </div>
      </div>
    </div>
  )
}
