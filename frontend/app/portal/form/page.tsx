'use client'
import { Suspense } from 'react'
import FormView from './FormView'

export default function FormPage() {
  return (
    <Suspense fallback={<p className="text-sm text-gray-500">Loading…</p>}>
      <FormView />
    </Suspense>
  )
}
