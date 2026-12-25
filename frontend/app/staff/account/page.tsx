'use client'
import toast from 'react-hot-toast'
import { ChoosePassword } from '@/app/portal/ui'
import MySignature from '@/components/SignaturePad'
import BackButton from '@/components/BackButton'
import { getAuthUser } from '@/lib/auth'
import MyPayslips from '@/components/MyPayslips'
import TrainingVideos from '@/components/TrainingVideos'

/** Staff and admins: their own account: payslips, training videos, the signature that goes on the documents they sign, and the password. */
export default function StaffAccount() {
  const me = getAuthUser()
  return (
    <div className="max-w-xl space-y-4">
      <BackButton fallback="/staff/" />
      <div>
        <h1 className="text-xl font-semibold text-empire-navy">My account</h1>
        {me && <p className="text-sm text-gray-500">Signed in as {me.username}</p>}
      </div>
      <MyPayslips />
      <TrainingVideos />
      <MySignature />
      <section className="bg-white rounded-lg border border-gray-100 p-4">
        <ChoosePassword onDone={() => toast.success('Password changed')} />
      </section>
    </div>
  )
}
