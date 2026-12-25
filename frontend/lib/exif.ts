// Reads where and when a JPEG photo was taken from its own EXIF data (GPS and DateTimeOriginal), before it is shrunk
// (shrinking drops that data). Used for photos uploaded from the gallery, where the phone's current position may not be
// where the photo was taken. Returns nothing it cannot read.

export type PhotoInfo = { lat?: number; lng?: number; takenAt?: string }

export async function readPhotoInfo(file: File): Promise<PhotoInfo> {
  try {
    const buf = await file.slice(0, 256 * 1024).arrayBuffer()
    return parse(new DataView(buf))
  } catch {
    return {}
  }
}

function parse(d: DataView): PhotoInfo {
  if (d.byteLength < 4 || d.getUint16(0) !== 0xffd8) return {}
  let o = 2
  while (o + 4 <= d.byteLength) {
    const marker = d.getUint16(o)
    const size = d.getUint16(o + 2)
    if (marker === 0xffe1 && o + 10 <= d.byteLength && d.getUint32(o + 4) === 0x45786966) return tiff(d, o + 10) // "Exif"
    if ((marker & 0xff00) !== 0xff00 || marker === 0xffda) break // start of the picture itself: no EXIF
    o += 2 + size
  }
  return {}
}

function tiff(d: DataView, t: number): PhotoInfo {
  const le = d.getUint16(t) === 0x4949
  const u16 = (p: number) => d.getUint16(p, le)
  const u32 = (p: number) => d.getUint32(p, le)
  const entries = (ifd: number) => {
    const out: Record<number, { type: number; count: number; at: number }> = {}
    if (ifd <= 0 || ifd + 2 > d.byteLength) return out
    const n = u16(ifd)
    for (let i = 0; i < n; i++) {
      const e = ifd + 2 + i * 12
      if (e + 12 > d.byteLength) break
      const type = u16(e + 2), count = u32(e + 4)
      const bytes = count * ({ 1: 1, 2: 1, 3: 2, 4: 4, 5: 8, 7: 1, 9: 4, 10: 8 } as Record<number, number>)[type] || 0
      out[u16(e)] = { type, count, at: bytes > 4 ? t + u32(e + 8) : e + 8 }
    }
    return out
  }
  const ascii = (x?: { count: number; at: number }) => {
    if (!x) return ''
    let s = ''
    for (let i = 0; i < x.count && x.at + i < d.byteLength; i++) { const c = d.getUint8(x.at + i); if (!c) break; s += String.fromCharCode(c) }
    return s
  }
  const rational = (p: number) => { const den = u32(p + 4); return den ? u32(p) / den : 0 }
  const dms = (x?: { count: number; at: number }) =>
    x && x.count >= 3 && x.at + 24 <= d.byteLength ? rational(x.at) + rational(x.at + 8) / 60 + rational(x.at + 16) / 3600 : undefined

  const ifd0 = entries(t + u32(t + 4))
  const info: PhotoInfo = {}
  const exifPtr = ifd0[0x8769], gpsPtr = ifd0[0x8825]
  const exif = exifPtr ? entries(t + u32(exifPtr.at)) : {}
  const when = ascii(exif[0x9003]) || ascii(ifd0[0x0132]) // DateTimeOriginal, else DateTime: "2026:12:20 09:30:05"
  const m = when.match(/^(\d{4}):(\d{2}):(\d{2}) (\d{2}):(\d{2}):(\d{2})/)
  if (m) info.takenAt = `${m[1]}-${m[2]}-${m[3]}T${m[4]}:${m[5]}:${m[6]}`
  if (gpsPtr) {
    const g = entries(t + u32(gpsPtr.at))
    const lat = dms(g[2]), lng = dms(g[4])
    if (lat !== undefined && lng !== undefined && !(lat === 0 && lng === 0)) {
      info.lat = ascii(g[1]) === 'S' ? -lat : lat
      info.lng = ascii(g[3]) === 'W' ? -lng : lng
    }
  }
  return info
}
