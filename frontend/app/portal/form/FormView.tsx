'use client'
import { useEffect, useMemo, useState } from 'react'
import Link from 'next/link'
import { useRouter, useSearchParams } from 'next/navigation'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { ArrowLeft } from 'lucide-react'
import toast from 'react-hot-toast'
import { errorMessage } from '@/lib/ops'
import { getAuthUser } from '@/lib/auth'
import { getFieldAssessment, getFieldQaqc, getMyDocs, getOverview, isRepeatable, saveForm, FORM_TITLES, type FormType, type Overview, type PortalDoc, type Submission } from '@/lib/portal'
import { StatusBanner, FormActions } from '../ui'
import type { FormProps } from './forms'
import Tagline from '@/components/Tagline'
import {
  FinanceApplication, GuarantorForm, CustomerScheduleC, MouAcceptance, QaqcChecklist, InstallerScheduleC, PoConfirmation, MarketerProfile, LeadForm, MarketerReferralForm,
  IssueReport, FeedbackForm, SiteAssessmentForm,
} from './forms'


/**
 * One portal form. In the staff app (field = true) Operations staff fill in the QA/QC checklist for a work order;
 * their sign-off is recorded on the work order straight away.
 */
export default function FormView({ field = false }: { field?: boolean }) {
  const params = useSearchParams()
  const router = useRouter()
  const qc = useQueryClient()
  // in the staff app: ?wo= is a QA/QC checklist, ?sa= a site assessment
  const fieldSa = field && !!params.get('sa')
  const type = (fieldSa ? 'SITE_ASSESSMENT' : field ? 'QAQC' : params.get('t') || '') as FormType
  const refKey = fieldSa ? params.get('sa') : field ? params.get('wo') : params.get('ref')
  const idParam = params.get('id')
  const meKey = fieldSa ? ['field-sa', refKey] : field ? ['field-qaqc', refKey] : ['portal-me']
  const back = fieldSa ? `/staff/assessment/?id=${encodeURIComponent(refKey || '')}` : field ? '/staff/qaqc/' : '/portal/'
  const { data: o, isLoading, error } = useQuery({
    queryKey: meKey,
    queryFn: () => (fieldSa ? getFieldAssessment(refKey || '') : field ? getFieldQaqc(refKey || '') : getOverview()),
  })
  const { data: docs = [], refetch: reloadDocs } = useQuery({ queryKey: ['portal-docs'], queryFn: getMyDocs })

  const existing = useMemo<Submission | null>(() => {
    if (!o) return null
    if (idParam) return o.submissions.find((s) => String(s.id) === idParam) || null
    if (isRepeatable(type, refKey)) return null
    return o.submissions.find((s) => s.type === type && (s.refKey || null) === (refKey || null)) || null
  }, [o, idParam, type, refKey])

  const [sub, setSub] = useState<Submission | null>(null)
  const [values, setValues] = useState<Record<string, any>>({})
  const [ready, setReady] = useState(false)
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    if (!o || ready) return
    setSub(existing)
    setValues({ signed_date: new Date().toISOString().slice(0, 10), ...(existing?.data || {}) })
    setReady(true)
  }, [o, existing, ready])

  if (error) return <p className="text-sm text-red-600">{errorMessage(error, 'Could not open this form.')}</p>
  if (isLoading || !o || !ready) return <p className="text-sm text-gray-500">Loading…</p>
  if (!FORM_TITLES[type]) return <p className="text-sm text-red-600">Unknown form.</p>

  // An approved profile or finance application can be updated with a new version
  // the super admin can change a finished site assessment at any time: saving records the changes straight away
  const superEdit = fieldSa && sub?.status === 'APPROVED' && getAuthUser()?.role === 'SUPER_ADMIN'
  const locked = !superEdit && !!sub && (sub.status === 'SUBMITTED' || (sub.status === 'APPROVED' && type !== 'MARKETER_PROFILE' && type !== 'FINANCE_APPLICATION'))
  const set = (k: string, v: any) => setValues((p) => ({ ...p, [k]: v }))

  async function save(submit: boolean) {
    if (submit && type !== 'FEEDBACK' && !window.confirm(superEdit ? 'Save your changes to this finished site assessment? They are recorded straight away.' : fieldSa ? 'Finish this site assessment? It is recorded straight away, and the quote can then be made from it.'
      : field ? 'Sign off this QA/QC checklist? The result is recorded on the work order and cannot be changed.'
      : type === 'ISSUE_REPORT' ? 'Send this problem report to Empire now?' : 'Send this to Empire? You cannot change it while Empire reviews it.')) return
    setSaving(true)
    try {
      const ref = type === 'ISSUE_REPORT' ? (values.serial || null) : refKey
      const res = await saveForm({ id: sub && (sub.status !== 'APPROVED' || superEdit) ? sub.id : null, type, refKey: ref, data: values }, submit)
      setSub(res)
      await qc.invalidateQueries({ queryKey: meKey })
      if (field) qc.invalidateQueries({ queryKey: ['ops-rows', fieldSa ? 'Site_Assessments' : 'Work_Orders'] })
      toast.success(submit ? (superEdit ? 'Changes saved' : fieldSa ? 'Site assessment recorded' : field ? 'Signed off and recorded on the work order' : type === 'FEEDBACK' ? 'Thank you for your feedback' : 'Sent to Empire') : 'Draft saved')
      if (submit) router.push(back)
    } catch (err) {
      toast.error(errorMessage(err, 'Could not save'))
    } finally {
      setSaving(false)
    }
  }

  const props: FormProps = { values, set, setAll: setValues, locked, o, refKey, docs, reloadDocs: () => { reloadDocs() }, sub }

  return (
    <div className="space-y-3">
      <div className="flex items-center gap-2">
        <Link href={back} aria-label="Back" className="p-1 -ml-1 text-gray-500"><ArrowLeft size={20} /></Link>
        <div className="min-w-0">
          <h1 className="font-heading text-lg font-semibold text-empire-navy">{FORM_TITLES[type]}</h1>
          {refKey && <p className="text-[11px] text-gray-500">{refKey}</p>}
        </div>
      </div>
      <StatusBanner sub={sub} />
      {superEdit && <p className="rounded-md border border-amber-200 bg-amber-50 px-3 py-2 text-xs text-amber-800">Super admin: change anything below and tap Save changes. The assessment stays finished.</p>}
      {type === 'FINANCE_APPLICATION' && <FinanceApplication {...props} />}
      {type === 'GUARANTOR_FORM' && <GuarantorForm {...props} />}
      {type === 'SCHEDULE_C_CUSTOMER' && <CustomerScheduleC {...props} />}
      {type === 'MOU_ACCEPTANCE' && <MouAcceptance {...props} />}
      {type === 'QAQC' && <QaqcChecklist {...props} />}
      {type === 'SCHEDULE_C_INSTALLER' && <InstallerScheduleC {...props} />}
      {type === 'PO_CONFIRMATION' && <PoConfirmation {...props} />}
      {type === 'MARKETER_PROFILE' && <MarketerProfile {...props} />}
      {type === 'LEAD' && <LeadForm {...props} />}
      {type === 'MARKETER_REFERRAL' && <MarketerReferralForm {...props} />}
      {type === 'ISSUE_REPORT' && <IssueReport {...props} />}
      {type === 'FEEDBACK' && <FeedbackForm {...props} />}
      {type === 'SITE_ASSESSMENT' && <SiteAssessmentForm {...props} />}
      <FormActions locked={locked} saving={saving} onSave={superEdit ? undefined : () => save(false)} onSubmit={() => save(true)}
        submitLabel={superEdit ? 'Save changes' : fieldSa ? 'Finish the assessment' : field ? 'Sign off' : type === 'FEEDBACK' ? 'Send feedback' : type === 'ISSUE_REPORT' ? 'Send report' : undefined} />
      <Tagline />
    </div>
  )
}
