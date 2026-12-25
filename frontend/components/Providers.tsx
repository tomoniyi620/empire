'use client'
import { Toaster } from 'react-hot-toast'
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { useEffect, useState } from 'react'
import { captureRef } from '@/lib/referral'
import GuidedChat from '@/components/public/GuidedChat'

export default function Providers({ children }: { children: React.ReactNode }) {
  const [queryClient] = useState(() => new QueryClient({
    defaultOptions: { queries: { retry: 1, staleTime: 30_000 } },
  }))
  // a referral link (?ref=MKT-0001): remember who sent this visitor, for any enquiry they make
  useEffect(() => { captureRef() }, [])

  return (
    <QueryClientProvider client={queryClient}>
      {children}
      <GuidedChat />
      <Toaster
        position="top-right"
        toastOptions={{
          duration: 4000,
          style: { fontFamily: 'Inter, sans-serif' },
          success: { iconTheme: { primary: '#E0B23A', secondary: '#fff' } },
        }}
      />
    </QueryClientProvider>
  )
}
