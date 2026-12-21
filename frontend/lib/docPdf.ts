/* Turns a printable document on screen into an A4 PDF file, to save or send. */

export async function makePdf(el: HTMLElement, fileName: string): Promise<File> {
  const [{ default: html2canvas }, { jsPDF }] = await Promise.all([import('html2canvas'), import('jspdf')])
  const canvas = await html2canvas(el, {
    scale: 2,
    useCORS: true, // logo from the media library; skipped if its server does not allow it
    backgroundColor: '#ffffff',
    windowWidth: 900, // same layout on a phone as on a computer
  })
  const pdf = new jsPDF({ unit: 'mm', format: 'a4', orientation: 'portrait', compress: true })
  const margin = 10
  const pageW = 210 - margin * 2
  const pageH = 297 - margin * 2
  const pxPerMm = canvas.width / pageW
  const slicePx = Math.floor(pageH * pxPerMm)

  // cut the tall image into A4 pages
  for (let y = 0, page = 0; y < canvas.height; y += slicePx, page++) {
    const h = Math.min(slicePx, canvas.height - y)
    const part = document.createElement('canvas')
    part.width = canvas.width
    part.height = h
    part.getContext('2d')!.drawImage(canvas, 0, y, canvas.width, h, 0, 0, canvas.width, h)
    if (page > 0) pdf.addPage()
    pdf.addImage(part.toDataURL('image/jpeg', 0.92), 'JPEG', margin, margin, pageW, h / pxPerMm)
  }
  return new File([pdf.output('blob')], fileName, { type: 'application/pdf' })
}

export function downloadFile(file: File) {
  const url = URL.createObjectURL(file)
  const a = document.createElement('a')
  a.href = url
  a.download = file.name
  document.body.appendChild(a)
  a.click()
  a.remove()
  setTimeout(() => URL.revokeObjectURL(url), 10_000)
}

/** True where the phone's share sheet can send a file (most Android and iPhone browsers). */
export function canShareFile(file: File): boolean {
  const n = navigator as any
  return !!(n.canShare && n.share && n.canShare({ files: [file] }))
}

export async function shareFile(file: File, title: string, text: string): Promise<boolean> {
  try {
    await (navigator as any).share({ files: [file], title, text })
    return true
  } catch (e: any) {
    return e?.name === 'AbortError' // closed the sheet: nothing else to do
  }
}

/** Nigerian numbers for wa.me: 0906 605 9936 → 2349066059936. */
export function waNumber(phone: string | undefined | null): string {
  let d = String(phone ?? '').replace(/\D/g, '')
  if (!d) return ''
  if (d.startsWith('0') && d.length === 11) d = '234' + d.slice(1)
  return d
}
