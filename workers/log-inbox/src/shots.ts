/* Screenshots on a feedback report: up to three images the viewer attached in the app, looked at in
   the app before Send, and sent one by one only after Send, once the text report is filed.

     POST /v1/feedback/image?id=<the draft's 32 hex id>&n=<1, 2 or 3>
     Content-Type: image/png | image/jpeg | image/webp   (or application/octet-stream)

   The header is only a hint and is never believed: the type comes from the bytes (PNG, JPEG or WebP
   signature), and the file is refused when it carries EXIF or XMP (where a photo keeps its location),
   or is cut short or not built as its type says. The app has already re-encoded the picture on the
   device, which drops all of that; this is the second lock, for a modified client or a bug.

   Stored beside the report it belongs to, under its code:
     feedback/FB-7K3Q-M4XP-<id>.txt            the report (feedback.ts)
     feedback/FB-7K3Q-M4XP-<id>.img1.png       the first screenshot, and so on

   so the same 30 day sweep and lifecycle rule that remove the report remove its pictures. A picture
   is taken only for a report that is filed (404 `no_report` otherwise), so nothing is kept that has
   no report; the same picture twice is one object (200 duplicate). Nothing is read from the picture:
   no address, user agent or header is kept either. */

import { FEEDBACK_PREFIX, feedbackCode } from './feedback.ts'
import type { Bucket } from './inbox.ts'

export const SHOT_PATH = '/v1/feedback/image'
/** Each picture, after the app's own downscale. Matches FeedbackShots.MAX_BYTES in core. */
export const MAX_SHOT_BYTES = 2 * 1024 * 1024
export const MAX_SHOTS = 3

export interface ShotType {
  ext: 'png' | 'jpg' | 'webp'
  mime: 'image/png' | 'image/jpeg' | 'image/webp'
}

const PNG: ShotType = { ext: 'png', mime: 'image/png' }
const JPEG: ShotType = { ext: 'jpg', mime: 'image/jpeg' }
const WEBP: ShotType = { ext: 'webp', mime: 'image/webp' }

const ID = /^[0-9a-f]{32}$/

/** What a Content-Type header may say for a picture; the bytes still decide. */
export function isImageType(contentType: string | null): boolean {
  if (!contentType) return false
  const type = contentType.split(';')[0]?.trim().toLowerCase() ?? ''
  return type === 'image/png' || type === 'image/jpeg' || type === 'image/webp' || type === 'application/octet-stream'
}

function ascii(bytes: Uint8Array, at: number, text: string): boolean {
  if (at < 0 || at + text.length > bytes.length) return false
  for (let i = 0; i < text.length; i++) if (bytes[at + i] !== text.charCodeAt(i)) return false
  return true
}

function u32be(bytes: Uint8Array, at: number): number {
  return ((bytes[at]! << 24) | (bytes[at + 1]! << 16) | (bytes[at + 2]! << 8) | bytes[at + 3]!) >>> 0
}

function u32le(bytes: Uint8Array, at: number): number {
  return ((bytes[at + 3]! << 24) | (bytes[at + 2]! << 16) | (bytes[at + 1]! << 8) | bytes[at]!) >>> 0
}

/** The type the bytes are (by signature), or null when they are none of PNG, JPEG and WebP. */
export function sniffImage(bytes: Uint8Array): ShotType | null {
  if (bytes.length >= 8 && bytes[0] === 0x89 && ascii(bytes, 1, 'PNG') && bytes[4] === 0x0d && bytes[5] === 0x0a && bytes[6] === 0x1a && bytes[7] === 0x0a) return PNG
  if (bytes.length >= 4 && bytes[0] === 0xff && bytes[1] === 0xd8 && bytes[2] === 0xff) return JPEG
  if (bytes.length >= 12 && ascii(bytes, 0, 'RIFF') && ascii(bytes, 8, 'WEBP')) return WEBP
  return null
}

/** `ok`, `metadata` (EXIF, XMP or IPTC is in the file) or `malformed` (cut short or not built as its type says). */
export type Inspection = 'ok' | 'metadata' | 'malformed'

function inspectPng(b: Uint8Array): Inspection {
  let at = 8
  let first = true
  while (at + 12 <= b.length) {
    const length = u32be(b, at)
    const type = String.fromCharCode(b[at + 4]!, b[at + 5]!, b[at + 6]!, b[at + 7]!)
    if (first && type !== 'IHDR') return 'malformed'
    first = false
    const data = at + 8
    if (length > b.length - data - 4) return 'malformed'
    if (type === 'eXIf') return 'metadata'
    if (type === 'iTXt' && ascii(b, data, 'XML:com.adobe.xmp')) return 'metadata'
    if (type === 'IEND') return 'ok'
    at = data + length + 4
  }
  return 'malformed'
}

function inspectJpeg(b: Uint8Array): Inspection {
  let at = 2
  while (at < b.length) {
    if (b[at] !== 0xff) return 'malformed'
    while (b[at] === 0xff && at < b.length) at++ // fill bytes
    const marker = b[at++]
    if (marker === undefined) return 'malformed'
    if (marker === 0xd9) return 'ok'
    // Markers without a length.
    if (marker === 0x01 || (marker >= 0xd0 && marker <= 0xd8)) continue
    if (at + 2 > b.length) return 'malformed'
    const length = (b[at]! << 8) | b[at + 1]!
    if (length < 2 || at + length > b.length) return 'malformed'
    const data = at + 2
    if (marker === 0xe1 && (ascii(b, data, 'Exif\0') || ascii(b, data, 'http://ns.adobe.com/xap/'))) return 'metadata'
    if (marker === 0xed) return 'metadata' // Photoshop resources: IPTC
    // The scan follows its header; nothing after it is a segment any more (EXIF is always ahead).
    if (marker === 0xda) return 'ok'
    at += length
  }
  return 'malformed'
}

function inspectWebp(b: Uint8Array): Inspection {
  let at = 12
  let any = false
  while (at + 8 <= b.length) {
    const size = u32le(b, at + 4)
    const data = at + 8
    if (size > b.length - data) return 'malformed'
    if (ascii(b, at, 'EXIF') || ascii(b, at, 'XMP ')) return 'metadata'
    any = true
    at = data + size + (size & 1)
  }
  return any ? 'ok' : 'malformed'
}

/** Walks the file's own structure (bounded by its length, never throws) for what a picture must not carry. */
export function inspectImage(bytes: Uint8Array, type: ShotType): Inspection {
  try {
    if (type === PNG) return inspectPng(bytes)
    if (type === JPEG) return inspectJpeg(bytes)
    return inspectWebp(bytes)
  } catch {
    return 'malformed'
  }
}

export interface ShotAddress {
  id: string
  n: number
}

/** The `id` and `n` of the request address, or null when either is not what the app sends. */
export function parseShotAddress(url: URL): ShotAddress | null {
  const id = url.searchParams.get('id') ?? ''
  const raw = url.searchParams.get('n') ?? ''
  if (!ID.test(id) || !/^[1-9]$/.test(raw)) return null
  const n = Number(raw)
  if (n < 1 || n > MAX_SHOTS) return null
  return { id, n }
}

export type ShotStored =
  | { status: 201 | 200; code: string; n: number }
  | { status: 400 | 404 | 503; error: string }

/** Files [bytes] beside the report of [address]. 201 filed, 200 this picture was filed already, 404 no such report, 400 not a safe picture. */
export async function storeShot(bucket: Bucket, address: ShotAddress, bytes: Uint8Array): Promise<ShotStored> {
  const type = sniffImage(bytes)
  if (type === null) return { status: 400, error: 'not_an_image' }
  const seen = inspectImage(bytes, type)
  if (seen === 'malformed') return { status: 400, error: 'not_an_image' }
  if (seen === 'metadata') return { status: 400, error: 'metadata_present' }
  const code = await feedbackCode(address.id)
  const base = `${FEEDBACK_PREFIX}${code}-${address.id}.`
  try {
    const listed = await bucket.list({ prefix: base, limit: 20 })
    const keys = listed.objects.map((o) => o.key)
    if (!keys.includes(`${base}txt`)) return { status: 404, error: 'no_report' }
    if (keys.some((k) => k.startsWith(`${base}img${address.n}.`))) return { status: 200, code, n: address.n }
    const stored = await bucket.put(`${base}img${address.n}.${type.ext}`, bytes, {
      onlyIf: { etagDoesNotMatch: '*' },
      httpMetadata: { contentType: type.mime },
    })
    return { status: stored ? 201 : 200, code, n: address.n }
  } catch {
    return { status: 503, error: 'unavailable' }
  }
}
