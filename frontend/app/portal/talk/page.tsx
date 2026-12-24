'use client'
import { Suspense } from 'react'
import WalkieTalkie from '@/components/talk/WalkieTalkie'

export default function TalkPage() {
  return <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}><WalkieTalkie base="/portal" /></Suspense>
}
