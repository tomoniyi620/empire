'use client'
import { useEffect } from 'react'
import { useRouter } from 'next/navigation'

/** Automobile is now its own app at /auto/ (like Solar Operations at /staff/); old links land there. */
export default function AutomobileRedirect() {
  const router = useRouter()
  useEffect(() => { router.replace('/auto/') }, [router])
  return <p className="text-sm text-gray-500">Opening the Automobile app…</p>
}
