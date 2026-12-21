'use client'
import { Paperclip } from 'lucide-react'
import toast from 'react-hot-toast'
import { msgTime, openDoc, type Message } from '@/lib/portal'

/** Chat bubbles: the reader's own messages on the right in gold, the other side's on the left. */
export function Bubbles({ messages, mine, showStaffName = false }: { messages: Message[]; mine: (m: Message) => boolean; showStaffName?: boolean }) {
  return (
    <>
      {messages.map((m) => {
        const own = mine(m)
        return (
          <div key={m.id} className={`flex ${own ? 'justify-end' : 'justify-start'}`}>
            <div className={`max-w-[85%] rounded-2xl px-3 py-2 text-sm shadow-sm ${own ? 'bg-empire-gold/15 text-empire-navy rounded-br-sm' : 'bg-white text-gray-800 rounded-bl-sm border border-gray-100'}`}>
              {!own && <div className="text-[10px] font-semibold text-empire-gold-dark mb-0.5">{m.fromStaff ? `Empire${showStaffName && m.staffUsername ? ` (${m.staffUsername})` : ''}` : m.author}</div>}
              {own && showStaffName && m.fromStaff && m.staffUsername && <div className="text-[10px] text-gray-500 mb-0.5">{m.staffUsername}</div>}
              {m.body && <div className="whitespace-pre-wrap break-words">{m.body}</div>}
              {m.documentId && (
                <button onClick={() => openDoc(m.documentId!).catch(() => toast.error('Could not open'))}
                  className="mt-1 flex items-center gap-1 text-xs underline text-empire-navy"><Paperclip size={12} /> Open attachment</button>
              )}
              <div className="text-[10px] text-gray-400 mt-0.5 text-right">{msgTime(m.createdAt)}</div>
            </div>
          </div>
        )
      })}
    </>
  )
}
