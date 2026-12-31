import api from './api'

/** Staff email in the app: company mailboxes read and sent over the mail server (the same one Roundcube uses). */

export type MyMailbox = { id: number; address: string; label: string; unread: number; problem?: string | null }
export type MailFolder = { name: string; label: string; unread: number }
export type MailItem = { uid: number; from: string; to: string; subject: string; date: string | null; seen: boolean; flagged: boolean; attachments: boolean }
export type MailList = { folder: string; total: number; page: number; pages: number; unread: number; items: MailItem[] }
export type MailAttachment = { index: number; name: string; type: string; size: number }
export type MailMessage = {
  uid: number; folder: string; subject: string; from: string; fromAddress: string; replyTo: string; to: string; cc: string
  date: string | null; messageId: string; references: string; text: string; html: string; remoteImagesBlocked: boolean
  attachments: MailAttachment[]
}

export const getMyMailboxes = () => api.get<MyMailbox[]>('/mail/mailboxes').then((r) => r.data)
export const getMailUnread = () => api.get<{ unread: number; mailboxes: number }>('/mail/unread').then((r) => r.data)
export const getFolders = (id: number) => api.get<MailFolder[]>(`/mail/${id}/folders`).then((r) => r.data)
export const getMail = (id: number, folder: string, page: number, q?: string) =>
  api.get<MailList>(`/mail/${id}/messages`, { params: { folder, page, q: q || undefined } }).then((r) => r.data)
export const readMail = (id: number, folder: string, uid: number, images = false) =>
  api.get<MailMessage>(`/mail/${id}/messages/${uid}`, { params: { folder, images } }).then((r) => r.data)
export const flagMail = (id: number, folder: string, uid: number, flag: 'seen' | 'flagged', on: boolean) =>
  api.post(`/mail/${id}/messages/${uid}/flag`, { folder, flag, on }).then((r) => r.data)
export const moveMail = (id: number, folder: string, uid: number, to: string) =>
  api.post<{ message: string }>(`/mail/${id}/messages/${uid}/move`, { folder, to }).then((r) => r.data)
export const deleteMail = (id: number, folder: string, uid: number) =>
  api.delete<{ message: string }>(`/mail/${id}/messages/${uid}`, { params: { folder } }).then((r) => r.data)

/** This login's signature (saved, or the suggested one if never saved; empty: none). */
export type MailSignature = { signature: string; saved: boolean; suggested: string }
export const getSignature = () => api.get<MailSignature>('/mail/signature').then((r) => r.data)
export const saveSignature = (signature: string) => api.put<MailSignature>('/mail/signature', { signature }).then((r) => r.data)

export type Outgoing = {
  to: string; cc: string; bcc: string; subject: string; text: string
  inReplyTo?: string; references?: string; forwardFolder?: string; forwardUid?: number; files: File[]
}

export const sendMail = (id: number, o: Outgoing) => {
  const fd = new FormData()
  fd.append('to', o.to); fd.append('cc', o.cc); fd.append('bcc', o.bcc)
  fd.append('subject', o.subject); fd.append('text', o.text)
  if (o.inReplyTo) fd.append('inReplyTo', o.inReplyTo)
  if (o.references) fd.append('references', o.references)
  if (o.forwardUid != null) { fd.append('forwardUid', String(o.forwardUid)); fd.append('forwardFolder', o.forwardFolder || 'INBOX') }
  for (const f of o.files) fd.append('files', f)
  return api.post<{ sent: boolean }>(`/mail/${id}/send`, fd, { headers: { 'Content-Type': 'multipart/form-data' } }).then((r) => r.data)
}

/** An attachment: pictures and PDFs open in a new tab, everything else downloads. */
export async function openAttachment(id: number, folder: string, uid: number, a: MailAttachment) {
  const r = await api.get(`/mail/${id}/messages/${uid}/attachments/${a.index}`, { params: { folder }, responseType: 'blob' })
  const url = URL.createObjectURL(r.data as Blob)
  const show = /^(image\/(png|jpeg|gif|webp)|application\/pdf)$/.test(a.type)
  if (show) window.open(url, '_blank', 'noopener')
  else {
    const link = document.createElement('a')
    link.href = url
    link.download = a.name
    document.body.appendChild(link)
    link.click()
    link.remove()
  }
  setTimeout(() => URL.revokeObjectURL(url), 60_000)
}

// ---- admins: mailboxes and who uses them
export type AdminMailbox = { id: number; address: string; label: string; users: string[]; active: boolean; unread: number; lastCheckAt: string | null; problem: string | null }
export const getAdminMailboxes = () => api.get<AdminMailbox[]>('/admin/mailboxes').then((r) => r.data)
export const getMailStaff = () => api.get<{ username: string; name: string }[]>('/admin/mailboxes/staff').then((r) => r.data)
export const addMailbox = (b: { address: string; label: string; password: string; users: string[] }) =>
  api.post<AdminMailbox>('/admin/mailboxes', b).then((r) => r.data)
export const changeMailbox = (id: number, b: { label?: string; password?: string; users?: string[]; active?: boolean }) =>
  api.put<AdminMailbox>(`/admin/mailboxes/${id}`, b).then((r) => r.data)
export const removeMailbox = (id: number) => api.delete(`/admin/mailboxes/${id}`).then((r) => r.data)

// ---- the app's own email: which address each topic sends from (sales@, finance@, support@, info@), and a test
export type EmailTopic = { topic: 'SALES' | 'FINANCE' | 'SUPPORT' | 'GENERAL'; address: string; sendsFrom: string | null }
export const getAppEmail = () => api.get<EmailTopic[]>('/admin/email/status').then((r) => r.data)
export const testAppEmail = (to: string, topic: EmailTopic['topic']) => api.post<{ sent: boolean }>('/admin/email/test', { to, topic }).then((r) => r.data)
