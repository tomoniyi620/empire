import api from '@/lib/api'
import type { Material } from '@/app/portal/Materials'

export type StaffMaterial = Material & { createdBy?: string; downloads?: number }
export type Audience = 'SOLAR' | 'AUTO' | 'BOTH'
export const AUDIENCE_LABEL: Record<Audience, string> = { SOLAR: 'Solar marketers', AUTO: 'Automobile marketers', BOTH: 'All marketers' }

/**
 * Sends a file to the marketing materials in pieces (big videos are over the server's single-upload limit),
 * then files it with its title and caption and, unless told not to, tells the marketers.
 */
export async function sendMaterial(file: Blob, fileName: string, info: { title: string; caption: string; audience: Audience; notify: boolean },
  onProgress?: (fraction: number) => void): Promise<StaffMaterial & { notified: number }> {
  const start = (await api.post('/marketing/uploads', { fileName, size: file.size, contentType: file.type })).data as { uploadId: string; chunkSize: number }
  const step = Math.min(start.chunkSize || 4 * 1048576, 4 * 1048576)
  try {
    let index = 0
    for (let at = 0; at < file.size; at += step, index++) {
      const piece = file.slice(at, Math.min(at + step, file.size))
      let tries = 0
      for (;;) {
        try {
          await api.put(`/marketing/uploads/${start.uploadId}/${index}`, piece, { headers: { 'Content-Type': 'application/octet-stream' }, timeout: 0 })
          break
        } catch (e: any) {
          // a dropped connection on a phone: try the same piece again a few times
          if (++tries >= 3 || (e?.response && e.response.status < 500)) throw e
          await new Promise((r) => setTimeout(r, 1500 * tries))
        }
      }
      onProgress?.(Math.min(1, (at + step) / file.size))
    }
    return (await api.post(`/marketing/uploads/${start.uploadId}/finish`, info, { timeout: 0 })).data
  } catch (e) {
    api.delete(`/marketing/uploads/${start.uploadId}`).catch(() => undefined)
    throw e
  }
}
