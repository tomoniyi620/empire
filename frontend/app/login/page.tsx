'use client'
import { useState, useEffect } from 'react'
import { useRouter } from 'next/navigation'
import { Eye, EyeOff, LogIn } from 'lucide-react'
import toast from 'react-hot-toast'
import { login, linkLogin } from '@/lib/api'
import { saveAuth, getAuthUser, homeFor, needsWelcome } from '@/lib/auth'
import { useSiteImages } from '@/lib/siteImages'
import Tagline from '@/components/Tagline'

export default function LoginPage() {
  const img = useSiteImages()
  const router = useRouter()
  const [form, setForm] = useState({ username: '', password: '' })
  const [showPass, setShowPass] = useState(false)
  const [loading, setLoading] = useState(false)
  // one-time sign-in link from the welcome message: /login?u=username&c=code
  const [link, setLink] = useState<{ u: string; c: string } | null>(null)

  useEffect(() => {
    const q = new URLSearchParams(window.location.search)
    const u = q.get('u') || '', c = q.get('c') || ''
    if (q.get('off')) toast.error('Your account is no longer active, so you have been signed out. Contact Empire if you think this is a mistake.', { duration: 12000, id: 'account-off' })
    if (u) setForm((f) => ({ ...f, username: u }))
    if (u && c) { setLink({ u, c }); return }
    const me = getAuthUser()
    if (me) router.replace(homeFor(me))
  }, [router])

  async function signInWithLink() {
    if (!link) return
    setLoading(true)
    try {
      const data = await linkLogin(link.u, link.c)
      saveAuth(data)
      window.history.replaceState(null, '', '/login')
      toast.success(`Welcome, ${data.partyName || data.username}!`)
      // everyone but the super admin: choose a password (if temporary) and install the app on this phone
      router.push(data.role !== 'SUPER_ADMIN' ? '/welcome/' : homeFor(data))
    } catch (err: any) {
      toast.error(err?.response?.data?.message || 'This sign-in link has been used or has expired', { duration: 8000 })
      window.history.replaceState(null, '', `/login?u=${encodeURIComponent(link.u)}`)
      setLink(null)
    } finally {
      setLoading(false)
    }
  }

  async function handleSubmit(e: React.FormEvent) {
    e.preventDefault()
    setLoading(true)
    try {
      const data = await login(form.username, form.password)
      saveAuth(data)
      toast.success(`Welcome back, ${data.username}!`)
      router.push(needsWelcome(data) ? '/welcome/' : homeFor(data))
    } catch (err: any) {
      toast.error(err?.response?.data?.message || 'Invalid credentials')
    } finally {
      setLoading(false)
    }
  }

  return (
    <div className="min-h-screen bg-empire-navy flex items-center justify-center px-4">
      <div className="w-full max-w-md">
        {/* Logo */}
        <div className="text-center mb-10">
          <div className="w-48 bg-white rounded-sm flex items-center justify-center mx-auto mb-4 p-3">
            <img src={img('logo_full')} alt="Empire International Limited: Powering Progress. Moving Possibilities. Building Legacies." className="w-full h-auto object-contain" />
          </div>
          <p className="text-gray-400 text-sm mt-1">Staff, customer, technician, supplier and marketer sign-in</p>
          <a href="/get-app" className="inline-block text-empire-gold text-xs mt-2 underline">New here? Get the app on your phone</a>
        </div>

        <div className="bg-empire-navy-light rounded-sm p-8 shadow-2xl border border-gray-700">
          {link ? (
            <div className="space-y-5">
              <h2 className="font-heading font-semibold text-white text-xl">Welcome</h2>
              <div>
                <p className="text-sm text-gray-300">Signing in as</p>
                <p className="text-lg font-semibold text-empire-gold break-all">{link.u}</p>
              </div>
              <button type="button" onClick={signInWithLink} disabled={loading} className="btn-gold w-full justify-center">
                {loading ? 'Signing in...' : <><LogIn size={18} /> Sign In</>}
              </button>
              <button type="button" onClick={() => setLink(null)} className="w-full text-center text-xs text-gray-400 underline">
                Not you? Sign in with a username and password
              </button>
            </div>
          ) : (<>
          <h2 className="font-heading font-semibold text-white text-xl mb-6">Sign In</h2>

          <form onSubmit={handleSubmit} className="space-y-5">
            <div>
              <label className="block text-sm font-medium text-gray-300 mb-1">Username</label>
              <input
                required
                type="text"
                value={form.username}
                onChange={(e) => setForm({ ...form, username: e.target.value })}
                className="w-full bg-empire-navy border border-gray-600 text-white rounded-sm px-4 py-3 focus:outline-none focus:border-empire-gold transition-colors"
                placeholder="Enter username"
                autoComplete="username"
              />
            </div>

            <div>
              <label className="block text-sm font-medium text-gray-300 mb-1">Password</label>
              <div className="relative">
                <input
                  required
                  type={showPass ? 'text' : 'password'}
                  value={form.password}
                  onChange={(e) => setForm({ ...form, password: e.target.value })}
                  className="w-full bg-empire-navy border border-gray-600 text-white rounded-sm px-4 py-3 pr-12 focus:outline-none focus:border-empire-gold transition-colors"
                  placeholder="Enter password"
                  autoComplete="current-password"
                />
                <button
                  type="button"
                  onClick={() => setShowPass(!showPass)}
                  className="absolute right-4 top-1/2 -translate-y-1/2 text-gray-400 hover:text-empire-gold"
                >
                  {showPass ? <EyeOff size={18} /> : <Eye size={18} />}
                </button>
              </div>
            </div>

            <button
              type="submit"
              disabled={loading}
              className="btn-gold w-full justify-center mt-2"
            >
              {loading ? 'Signing in...' : <><LogIn size={18} /> Sign In</>}
            </button>
          </form>
          </>)}
        </div>

        <p className="text-center text-gray-500 text-sm mt-6">
          <a href="/" className="hover:text-empire-gold transition-colors">← Back to website</a>
        </p>
        <Tagline variant="dark" className="mt-6 text-center text-xs" />
      </div>
    </div>
  )
}
