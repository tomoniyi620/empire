'use client'
import { useEffect } from 'react'
import Cookies from 'js-cookie'
import { SIGNED_IN_KEY } from '@/lib/auth'

/*
 * Where the installed Empire app opens. Someone who has signed in on this phone goes to their app (the sign-in
 * page sends a signed-in person on to their portal or staff app); anyone else, such as a client who installed
 * the app from the website, sees the website with the packages, the chat and the Login link.
 */
export default function OpenApp() {
  useEffect(() => {
    let signedInBefore = false
    try { signedInBefore = localStorage.getItem(SIGNED_IN_KEY) === '1' } catch { /* private mode */ }
    window.location.replace(Cookies.get('empire_token') || signedInBefore ? '/login/' : '/')
  }, [])
  return <div className="min-h-screen bg-white" />
}
