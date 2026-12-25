'use client'
import { useRouter } from 'next/navigation'
import { ChoosePassword } from '../ui'
import MySignature from '@/components/SignaturePad'

export default function PasswordPage() {
  const router = useRouter()
  return (
    <div className="space-y-4">
      <ChoosePassword onDone={() => router.push('/portal/')} />
      {/* sign once: it goes on the documents you sign (e.g. a work order you completed) */}
      <MySignature />
    </div>
  )
}
