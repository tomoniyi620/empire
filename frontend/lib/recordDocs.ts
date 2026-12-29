import api from '@/lib/api'
import { blobTo } from '@/lib/paydocs'

/** Documents attached to a record on the Legal and HR tabs (contracts, licences, certificates, letters ...). */
export interface RecordDocInfo {
  id: number
  fileName: string
  contentType: string
  size: number
  uploadedBy: string
  uploadedAt: string
}

/** The tabs whose forms take documents (the server keeps the same list). */
export const DOC_SHEETS = [
  'Compliance_Register', 'Legal_Contracts', 'Legal_Matters', 'HR_Leave', 'HR_Discipline', 'HR_Training', 'HSE_Incidents',
  'Data_Protection_Log', 'RFQs', 'Customers',
]

export const listRecordDocs = (sheet: string, key: string) =>
  api.get<{ docs: RecordDocInfo[]; canUpload: boolean }>('/record-docs', { params: { sheet, key } }).then((r) => r.data)

export const uploadRecordDoc = (file: File, sheet: string, key: string) => {
  const fd = new FormData()
  fd.append('file', file)
  fd.append('sheet', sheet)
  fd.append('key', key)
  return api.post<RecordDocInfo>('/record-docs', fd, { headers: { 'Content-Type': 'multipart/form-data' } }).then((r) => r.data)
}

export const deleteRecordDoc = (id: number) => api.delete(`/record-docs/${id}`).then((r) => r.data)

/** PDFs and pictures open in a new tab; Word and Excel files download. */
export const openRecordDoc = (d: RecordDocInfo) =>
  blobTo(`/record-docs/${d.id}/file`, undefined, /pdf|image/.test(d.contentType || ''), d.fileName)
