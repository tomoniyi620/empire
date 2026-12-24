'use client'
import Link from 'next/link'
import { useQuery } from '@tanstack/react-query'
import { Radio } from 'lucide-react'
import api from '@/lib/api'

/** Header link to the walkie-talkie, with the number of voice messages not yet heard. */
export default function TalkIcon({ base }: { base: '/staff' | '/auto' | '/portal' }) {
  const { data: unread = 0 } = useQuery({
    queryKey: ['talk-unread'],
    queryFn: async () => (await api.get<{ unread: number }[]>('/talk/channels')).data.reduce((n, c) => n + (c.unread || 0), 0),
    refetchInterval: 60_000,
    retry: false,
  })
  return (
    <Link href={`${base}/talk/`} aria-label="Walkie-talkie" title="Walkie-talkie" className="relative p-2 text-gray-300 hover:text-empire-gold">
      <Radio size={18} />
      {unread > 0 && <span className="absolute top-0.5 right-0.5 min-w-[16px] h-4 rounded-full bg-red-600 text-white text-[10px] flex items-center justify-center px-1">{unread}</span>}
    </Link>
  )
}
