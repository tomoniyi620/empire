import { useQuery } from '@tanstack/react-query'
import { getContentSection } from '@/lib/api'

/*
 * Site Settings → Customer financing (site_content section 'features', key 'financing').
 * Off until a finance company is on board: off hides finance plans, instalments and the finance application from
 * customers. Staff tools (loan simulator, financed quotes) are not affected.
 */

export function useFeatures() {
  const { data, isLoading } = useQuery<Record<string, string>>({
    queryKey: ['content', 'features'],
    queryFn: () => getContentSection('features'),
    staleTime: 60_000,
  })
  return { data: data ?? {}, isLoading }
}

/** True only when the switch is On. While loading it is false, so finance text never flashes up. */
export function useFinancing(): boolean {
  const { data } = useFeatures()
  return String(data.financing ?? '').trim().toLowerCase() === 'on'
}

const FINANCE_RE = /financ|instal{1,2}ments?\b|payment plans?|pay over time|spread the cost|guarantor/i

/** Does this text talk about financing? */
export const mentionsFinance = (s?: string | null) => FINANCE_RE.test(String(s ?? ''))

/**
 * Text edited in Site Settings, with the finance parts taken out when financing is off.
 * Known phrases are trimmed; any other sentence that still mentions financing is dropped.
 */
export function withoutFinance(s: string | null | undefined, on: boolean): string {
  const text = String(s ?? '')
  if (on || !mentionsFinance(text)) return text
  const t = text
    .replace(/,\s*([^,.]+?)\s+and\s+flexible financing/gi, ' and $1')
    .replace(/\s+(and|with|or)\s+(flexible\s+)?financ\w*(\s+(packages?|options?|plans?))?/gi, '')
    .replace(/\s+and\s+\d+-month payment plans/gi, '')
  if (!mentionsFinance(t)) return t
  return t.split(/(?<=[.!?])\s+/).filter((x) => !mentionsFinance(x)).join(' ')
}
