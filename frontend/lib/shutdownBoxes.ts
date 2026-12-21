import api from '@/lib/api'

/* Shutdown boxes (Callny G203 relays) through Simbase: setup steps, power codes, the box's replies */

export interface BoxLinkStatus { configured: boolean; auto: boolean; canSend: boolean }
export interface BoxState {
  setup_stage?: string; box_state?: string; last_state_sent?: string; last_code_sent?: string
  last_code_at?: string; last_box_reply?: string; last_reply_at?: string; last_check_at?: string; send_error?: string
  field_hold_until?: string; field_hold_by?: string; field_hold_wo?: string; state_alert?: string
}
export type BoxAction = 'setup' | 'send' | 'replies' | 'check' | 'factory' | 'on' | 'off' | 'auto'

export const getBoxLinkStatus = () => api.get<BoxLinkStatus>('/shutdown-boxes/status').then((r) => r.data)
export const boxAction = (key: string, action: BoxAction, step?: number, old?: string) =>
  api.post<BoxState>(`/shutdown-boxes/${encodeURIComponent(key)}/${action}`, null, { params: { ...(step ? { step } : {}), ...(old ? { old } : {}) } }).then((r) => r.data)
