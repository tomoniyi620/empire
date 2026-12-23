/**
 * Turns a printable document on screen into an A4 PDF file, to save or send, with nothing left out:
 * - the document is laid out off screen at least 900 px wide (the same on a phone as on a computer), and as wide as its
 *   widest table, with nothing scrolled or clipped, so every column of a wide table is in the file; a wide document
 *   goes on landscape pages;
 * - pages break between rows and blocks, never through a line of text;
 * - each page is drawn on its own, so a long report never runs past the size a phone can draw in one picture.
 */
export async function makePdf(el: HTMLElement, fileName: string): Promise<File> {
  const [{ default: html2canvas }, { jsPDF }] = await Promise.all([import('html2canvas'), import('jspdf')])

  const host = document.createElement('div')
  host.style.cssText = 'position:fixed;left:-100000px;top:0;background:#ffffff;'
  const doc = el.cloneNode(true) as HTMLElement
  doc.querySelectorAll('[data-html2canvas-ignore]').forEach((n) => n.remove())
  doc.style.width = '900px'
  doc.style.margin = '0'
  doc.style.background = '#ffffff'
  host.appendChild(doc)
  document.body.appendChild(host)
  try {
    // nothing scrolls or is cut off: every column and every row is laid out in full
    const unclip = () => doc.querySelectorAll<HTMLElement>('*').forEach((n) => {
      const cs = getComputedStyle(n)
      if (cs.overflowX !== 'visible' || cs.overflowY !== 'visible') n.style.overflow = 'visible'
      if (cs.maxHeight !== 'none') n.style.maxHeight = 'none'
      if (cs.position === 'sticky') n.style.position = 'static'
      if (n.tagName === 'TD' || n.tagName === 'TH') n.style.breakInside = 'avoid'
    })
    unclip()
    let width = 900
    doc.querySelectorAll<HTMLElement>('table, pre').forEach((t) => { width = Math.max(width, Math.ceil(t.scrollWidth) + 48) })
    width = Math.max(width, Math.ceil(doc.scrollWidth))
    doc.style.width = width + 'px'
    unclip()
    // a table cell left with a fixed narrow width can still overflow it: widen once more to fit
    width = Math.max(width, Math.ceil(doc.scrollWidth))
    doc.style.width = width + 'px'

    const landscape = width > 1000
    const pdf = new jsPDF({ unit: 'mm', format: 'a4', orientation: landscape ? 'landscape' : 'portrait', compress: true })
    const margin = 10
    const pageW = (landscape ? 297 : 210) - margin * 2
    const pageH = (landscape ? 210 : 297) - margin * 2
    const pagePx = Math.floor(pageH * (width / pageW)) // page height in CSS pixels at this width
    const total = Math.ceil(doc.scrollHeight)

    // where a page may break: the top of a table row, or of a block that is not inside a row
    const top0 = doc.getBoundingClientRect().top
    const breaks = new Set<number>([total])
    doc.querySelectorAll<HTMLElement>('*').forEach((n) => {
      const tr = n.closest('tr')
      if (tr && tr !== n) return
      const d = getComputedStyle(n).display
      if (n.tagName !== 'TR' && !/^(block|flex|grid|table|list-item|flow-root)$/.test(d)) return
      const r = n.getBoundingClientRect()
      // a few pixels above the row or block, so the top of its first line is never shaved off
      if (r.height > 0) { breaks.add(Math.floor(r.top - top0) - 3); breaks.add(Math.floor(r.bottom - top0) - 3) }
    })
    const points = Array.from(breaks).filter((b) => b > 0 && b <= total).sort((a, b) => a - b)

    // draw one page at a time through a window onto the document
    const view = document.createElement('div')
    view.style.cssText = `position:fixed;left:-100000px;top:0;width:${width}px;overflow:hidden;background:#ffffff;`
    document.body.appendChild(view)
    host.removeChild(doc)
    view.appendChild(doc)
    try {
      const scale = Math.min(2, Math.sqrt(12_000_000 / (width * pagePx))) // sharp, but within what a phone can draw
      for (let y = 0, page = 0; y < total - 1; page++) {
        let end = y + pagePx
        if (end < total) {
          const fit = points.filter((b) => b > y + pagePx * 0.25 && b <= y + pagePx)
          if (fit.length) end = fit[fit.length - 1]
        } else end = total
        const h = end - y
        view.style.height = h + 'px'
        doc.style.marginTop = -y + 'px'
        const canvas = await html2canvas(view, { scale, useCORS: true, backgroundColor: '#ffffff', width, height: h, windowWidth: width })
        if (page > 0) pdf.addPage()
        pdf.addImage(canvas.toDataURL('image/jpeg', 0.92), 'JPEG', margin, margin, pageW, h * (pageW / width))
        y = end
      }
    } finally {
      view.remove()
    }
    return new File([pdf.output('blob')], fileName, { type: 'application/pdf' })
  } finally {
    host.remove()
  }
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
