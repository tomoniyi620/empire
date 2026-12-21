'use client'
import { useRouter } from 'next/navigation'
import { ChoosePassword } from '../ui'

export default function PasswordPage() {
  const router = useRouter()
  return <ChoosePassword onDone={() => router.push('/portal/')} />
}
