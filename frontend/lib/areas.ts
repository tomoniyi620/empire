// Areas of Abuja with their own solar installation page (/solar-installation/<slug>/), for people searching
// "solar installation in <area>". Add an area here and rebuild: its page, the hub page and the sitemap follow.
export type Area = { slug: string; name: string; note?: string }

export const AREAS: Area[] = [
  { slug: 'gwarinpa', name: 'Gwarinpa' },
  { slug: 'kubwa', name: 'Kubwa' },
  { slug: 'lugbe', name: 'Lugbe' },
  { slug: 'maitama', name: 'Maitama' },
  { slug: 'asokoro', name: 'Asokoro' },
  { slug: 'wuse', name: 'Wuse' },
  { slug: 'garki', name: 'Garki' },
  { slug: 'jabi', name: 'Jabi' },
  { slug: 'kado', name: 'Kado', note: 'Our office is in Kado Estate, so Kado is home ground for our team.' },
  { slug: 'life-camp', name: 'Life Camp' },
  { slug: 'katampe', name: 'Katampe' },
  { slug: 'lokogoma', name: 'Lokogoma' },
  { slug: 'apo', name: 'Apo' },
  { slug: 'guzape', name: 'Guzape' },
]

export const areaBySlug = (slug: string) => AREAS.find((a) => a.slug === slug)
