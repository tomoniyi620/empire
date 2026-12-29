'use client'
import Link from 'next/link'
import { useQuery } from '@tanstack/react-query'
import { Mail } from 'lucide-react'
import { getMailUnread } from '@/lib/mail'

/** The envelope in the top bar, with the unread count; only for logins that have a mailbox. */
export default function MailIcon({ base = '/staff', tone = 'dark' }: { base?: string; tone?: 'dark' | 'light' }) {
  const { data } = useQuery({ queryKey: ['mail-unread'], queryFn: getMailUnread, refetchInterval: 120_000, retry: false })
  if (!data || data.mailboxes === 0) return null
  return (
    <Link href={`${base}/email/`} aria-label="Email"
      className={`relative p-2 ${tone === 'light' ? 'text-gray-400' : 'text-gray-300'} hover:text-empire-gold`}>
      <Mail size={tone === 'light' ? 20 : 18} />
      {data.unread > 0 && <span className="absolute top-0.5 right-0.5 min-w-[16px] h-4 rounded-full bg-red-600 text-white text-[10px] flex items-center justify-center px-1">{data.unread > 99 ? '99+' : data.unread}</span>}
    </Link>
  )
}
