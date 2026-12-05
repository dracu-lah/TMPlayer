// Screenshots on feedback (T3). Run with `npm test` (Node 22.6 or newer, no install).
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { KEEP_DAYS, handle, sweep, type Bucket, type Deps, type Env } from '../src/inbox.ts'
import { FEEDBACK_PATH, FEEDBACK_PREFIX, feedbackCode, parseFeedback } from '../src/feedback.ts'
import { MAX_SHOT_BYTES, SHOT_PATH, inspectImage, parseShotAddress, sniffImage } from '../src/shots.ts'

class FakeBucket implements Bucket {
  objects = new Map<string, { bytes: Uint8Array; uploaded: Date; type?: string }>()
  async put(key: string, value: Uint8Array, options?: { onlyIf?: { etagDoesNotMatch?: string }; httpMetadata?: { contentType?: string } }) {
    if (options?.onlyIf?.etagDoesNotMatch === '*' && this.objects.has(key)) return null
    this.objects.set(key, { bytes: value, uploaded: new Date(), type: options?.httpMetadata?.contentType })
    return { key }
  }
  async list(options?: { prefix?: string; cursor?: string; limit?: number }) {
    const objects = [...this.objects.entries()]
      .filter(([k]) => k.startsWith(options?.prefix ?? '') && k > (options?.cursor ?? ''))
      .sort(([a], [b]) => (a < b ? -1 : 1))
      .map(([key, v]) => ({ key, uploaded: v.uploaded }))
    return { objects, truncated: false }
  }
  async delete(keys: string[]) {
    for (const k of keys) this.objects.delete(k)
  }
}

function env(overrides: Partial<Env> = {}): Env & { bucket: FakeBucket } {
  const bucket = new FakeBucket()
  return {
    bucket,
    REPORTS: bucket,
    LIMITER: { limit: async () => ({ success: true }) },
    GLOBAL: { limit: async () => ({ success: true }) },
    ...overrides,
  }
}

const deps: Deps = { random: (n) => new Uint8Array(n), now: () => 0 }
const ID = '0123456789abcdef0123456789abcdef'
const OTHER = 'fedcba9876543210fedcba9876543210'

// ---- tiny but correctly built files ----

const bytes = (...parts: (number[] | string | Uint8Array)[]): Uint8Array => {
  const chunks = parts.map((p) => (typeof p === 'string' ? Uint8Array.from(p, (c) => c.charCodeAt(0)) : Uint8Array.from(p)))
  const out = new Uint8Array(chunks.reduce((n, c) => n + c.length, 0))
  let at = 0
  for (const c of chunks) {
    out.set(c, at)
    at += c.length
  }
  return out
}
const be32 = (n: number) => [(n >>> 24) & 255, (n >>> 16) & 255, (n >>> 8) & 255, n & 255]
const le32 = (n: number) => [n & 255, (n >>> 8) & 255, (n >>> 16) & 255, (n >>> 24) & 255]
const pngChunk = (type: string, data: number[] | string) => {
  const d = typeof data === 'string' ? [...data].map((c) => c.charCodeAt(0)) : data
  return bytes(be32(d.length), type, d, [0, 0, 0, 0])
}
const PNG_SIG = [0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]
const png = (...extra: Uint8Array[]) =>
  bytes(PNG_SIG, pngChunk('IHDR', [0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0]), ...extra, pngChunk('IDAT', [1, 2, 3]), pngChunk('IEND', []))
const jpegSegment = (marker: number, data: number[] | string) => {
  const d = typeof data === 'string' ? [...data].map((c) => c.charCodeAt(0)) : data
  return bytes([0xff, marker], [(d.length + 2) >> 8, (d.length + 2) & 255], d)
}
const jpeg = (...extra: Uint8Array[]) =>
  bytes([0xff, 0xd8], jpegSegment(0xe0, 'JFIF\0\x01\x01\0\0\x01\0\x01\0\0'), ...extra, jpegSegment(0xda, [1, 1, 0, 0, 63, 0]), [1, 2, 3], [0xff, 0xd9])
const webpChunk = (type: string, data: number[]) => bytes(type, le32(data.length), data, data.length % 2 ? [0] : [])
const webp = (...extra: Uint8Array[]) => {
  const body = bytes('WEBP', webpChunk('VP8L', [1, 2, 3, 4]), ...extra)
  return bytes('RIFF', le32(body.length), body)
}

const reportBody = (id = ID, extra: Record<string, unknown> = {}) =>
  JSON.stringify({ v: 1, id, kind: 'problem', message: 'The video stops.', app: { version: '1.40.0', platform: 'Phone', device: 'x', language: 'en' }, ...extra })
const postReport = (text: string) =>
  new Request(`https://inbox.example${FEEDBACK_PATH}`, { method: 'POST', body: text, headers: { 'Content-Type': 'text/plain; charset=utf-8' } })
const postShot = (body: BodyInit | null, query = `id=${ID}&n=1`, type = 'image/png') =>
  new Request(`https://inbox.example${SHOT_PATH}?${query}`, { method: 'POST', body, headers: { 'Content-Type': type } })

async function filed(e: ReturnType<typeof env>, id = ID, extra: Record<string, unknown> = {}) {
  const res = await handle(postReport(reportBody(id, extra)), e, deps)
  assert.equal(res.status, 201)
}

// ---- the types come from the bytes ----

test('PNG, JPEG and WebP are told by their bytes, nothing else is', () => {
  assert.equal(sniffImage(png())?.ext, 'png')
  assert.equal(sniffImage(jpeg())?.ext, 'jpg')
  assert.equal(sniffImage(webp())?.ext, 'webp')
  assert.equal(sniffImage(bytes('GIF89a....')), null)
  assert.equal(sniffImage(bytes('<svg xmlns="http://www.w3.org/2000/svg"/>')), null)
  assert.equal(sniffImage(bytes('RIFF', le32(4), 'WAVE')), null)
  assert.equal(sniffImage(new Uint8Array(0)), null)
})

test('a clean picture of each type is filed beside its report under its code', async () => {
  const e = env()
  await filed(e)
  const code = await feedbackCode(ID)
  for (const [n, file, ext, mime] of [
    [1, png(), 'png', 'image/png'],
    [2, jpeg(), 'jpg', 'image/jpeg'],
    [3, webp(), 'webp', 'image/webp'],
  ] as const) {
    // The header says PNG for all three: it is not believed, the bytes decide.
    const res = await handle(postShot(file, `id=${ID}&n=${n}`), e, deps)
    assert.equal(res.status, 201)
    const answer = (await res.json()) as { code: string; n: number; duplicate: boolean; keepDays: number }
    assert.deepEqual(answer, { code, n, duplicate: false, keepDays: KEEP_DAYS })
    const stored = e.bucket.objects.get(`${FEEDBACK_PREFIX}${code}-${ID}.img${n}.${ext}`)
    assert.ok(stored, `img${n}.${ext} stored`)
    assert.equal(stored.type, mime)
    assert.deepEqual(stored.bytes, file)
  }
})

test('the header is only a hint: an octet-stream post of a real picture is filed, a wrong header over other bytes is not', async () => {
  const e = env()
  await filed(e)
  assert.equal((await handle(postShot(png(), `id=${ID}&n=1`, 'application/octet-stream'), e, deps)).status, 201)
  const lie = await handle(postShot(bytes('MZ\x90\0 this is a program'), `id=${ID}&n=2`, 'image/png'), e, deps)
  assert.equal(lie.status, 400)
  assert.deepEqual(await lie.json(), { error: 'not_an_image' })
  assert.equal(e.bucket.objects.size, 2)
})

test('the same picture twice is one object (a retry after a lost answer)', async () => {
  const e = env()
  await filed(e)
  assert.equal((await handle(postShot(png()), e, deps)).status, 201)
  const again = await handle(postShot(png()), e, deps)
  assert.equal(again.status, 200)
  assert.equal(((await again.json()) as { duplicate: boolean }).duplicate, true)
  assert.equal(e.bucket.objects.size, 2)
})

test('a picture needs a filed report: for an id nobody sent it is 404 and nothing is kept', async () => {
  const e = env()
  const res = await handle(postShot(png(), `id=${OTHER}&n=1`), e, deps)
  assert.equal(res.status, 404)
  assert.deepEqual(await res.json(), { error: 'no_report' })
  assert.equal(e.bucket.objects.size, 0)
  // Another draft's report does not stand in for it.
  await filed(e)
  assert.equal((await handle(postShot(png(), `id=${OTHER}&n=1`), e, deps)).status, 404)
})

test('the count is capped at three: a fourth, a zero and a letter are refused before the body is read', async () => {
  const e = env()
  await filed(e)
  for (const q of ['n=4', 'n=0', 'n=a', 'n=10', 'n=-1', 'n=1.5', 'n=', '']) {
    const res = await handle(postShot(png(), `id=${ID}&${q}`), e, deps)
    assert.equal(res.status, 400, q)
    assert.deepEqual(await res.json(), { error: 'bad_address' })
  }
  assert.equal(e.bucket.objects.size, 1)
})

test('a bad or missing id is refused', async () => {
  const e = env()
  await filed(e)
  for (const q of ['n=1', 'id=&n=1', 'id=XYZ&n=1', `id=${ID.toUpperCase()}&n=1`, `id=${ID}0&n=1`, 'id=../../etc&n=1']) {
    assert.equal((await handle(postShot(png(), q), e, deps)).status, 400, q)
  }
})

// ---- size ----

test('over 2 MB is refused, by its header and by what really arrives', async () => {
  const e = env()
  await filed(e)
  const big = new Uint8Array(MAX_SHOT_BYTES + 1)
  big.set(png())
  assert.equal((await handle(postShot(big), e, deps)).status, 413)
  // A body that lies about its length in the header: counted as it comes.
  const lying = new Request(`https://inbox.example${SHOT_PATH}?id=${ID}&n=1`, {
    method: 'POST',
    body: big,
    headers: { 'Content-Type': 'image/png', 'Content-Length': '100' },
  })
  assert.equal((await handle(lying, e, deps)).status, 413)
  assert.equal(e.bucket.objects.size, 1)
})

test('exactly 2 MB is accepted when it is a picture', async () => {
  const e = env()
  await filed(e)
  const filler = new Uint8Array(MAX_SHOT_BYTES - png().length - 12)
  const exact = bytes(PNG_SIG, pngChunk('IHDR', [0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0]), bytes(be32(filler.length), 'IDAT', filler, [0, 0, 0, 0]), pngChunk('IEND', []))
  assert.ok(exact.length <= MAX_SHOT_BYTES)
  assert.equal((await handle(postShot(exact), e, deps)).status, 201)
})

test('an empty body is refused', async () => {
  const e = env()
  await filed(e)
  assert.equal((await handle(postShot(new Uint8Array(0)), e, deps)).status, 400)
})

// ---- what a picture may not carry ----

test('EXIF and XMP (where a location lives) are refused in each type; the clean one beside them passes', async () => {
  const exifJpeg = jpeg(jpegSegment(0xe1, 'Exif\0\0MM\0*GPS...'))
  const xmpJpeg = jpeg(jpegSegment(0xe1, 'http://ns.adobe.com/xap/1.0/\0<x:xmpmeta/>'))
  const iptcJpeg = jpeg(jpegSegment(0xed, 'Photoshop 3.0\0'))
  const exifPng = png(pngChunk('eXIf', [0x4d, 0x4d, 0, 0x2a]))
  const xmpPng = png(pngChunk('iTXt', 'XML:com.adobe.xmp\0\0\0\0\0<x:xmpmeta/>'))
  const exifWebp = webp(webpChunk('EXIF', [0x4d, 0x4d, 0, 0x2a]))
  const xmpWebp = webp(webpChunk('XMP ', [60, 120]))
  for (const [name, file] of Object.entries({ exifJpeg, xmpJpeg, iptcJpeg, exifPng, xmpPng, exifWebp, xmpWebp })) {
    const e = env()
    await filed(e)
    const res = await handle(postShot(file), e, deps)
    assert.equal(res.status, 400, name)
    assert.deepEqual(await res.json(), { error: 'metadata_present' }, name)
    assert.equal(e.bucket.objects.size, 1, `${name} kept nothing`)
  }
  // Harmless chunks and comments are not metadata.
  const e = env()
  await filed(e)
  assert.equal((await handle(postShot(png(pngChunk('tEXt', 'Title\0hello'), pngChunk('pHYs', [0, 0, 0, 1, 0, 0, 0, 1, 1]))), e, deps)).status, 201)
  assert.equal((await handle(postShot(jpeg(jpegSegment(0xfe, 'a comment')), `id=${ID}&n=2`), e, deps)).status, 201)
})

test('cut short or mis-built files are not pictures', async () => {
  const e = env()
  await filed(e)
  const whole = png()
  const cases: Record<string, Uint8Array> = {
    pngSignatureOnly: bytes(PNG_SIG),
    pngCut: whole.slice(0, whole.length - 5),
    pngNoIhdr: bytes(PNG_SIG, pngChunk('IDAT', [1]), pngChunk('IEND', [])),
    pngHugeChunk: bytes(PNG_SIG, be32(0xffffffff), 'IHDR', [1, 2, 3]),
    jpegStart: bytes([0xff, 0xd8, 0xff]),
    jpegCut: jpeg().slice(0, 12),
    jpegSegmentTooLong: bytes([0xff, 0xd8], [0xff, 0xe0, 0xff, 0xff, 1, 2]),
    jpegNotAMarker: bytes([0xff, 0xd8, 0xff, 0xe0, 0, 4, 1, 2], [9, 9, 9, 9]),
    webpHeaderOnly: bytes('RIFF', le32(4), 'WEBP'),
    webpChunkTooLong: bytes('RIFF', le32(20), 'WEBP', 'VP8L', le32(9999), [1, 2]),
  }
  for (const [name, file] of Object.entries(cases)) {
    const res = await handle(postShot(file), e, deps)
    assert.equal(res.status, 400, name)
    assert.deepEqual(await res.json(), { error: 'not_an_image' }, name)
  }
  assert.equal(e.bucket.objects.size, 1)
})

test('random garbage and truncations of real files never throw and never file', async () => {
  const e = env()
  await filed(e)
  let seed = 7
  const next = () => (seed = (seed * 1103515245 + 12345) & 0x7fffffff)
  for (let i = 0; i < 300; i++) {
    const garbage = new Uint8Array(16 + (next() % 400))
    for (let j = 0; j < garbage.length; j++) garbage[j] = next() & 255
    // Half of them start like a real picture, so the structure walk runs on rubbish.
    if (i % 2 === 0) garbage.set([[0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a], [0xff, 0xd8, 0xff, 0xe1], [82, 73, 70, 70, 0, 0, 0, 0, 87, 69, 66, 80]][i % 3]!)
    const type = sniffImage(garbage)
    if (type) assert.ok(['ok', 'metadata', 'malformed'].includes(inspectImage(garbage, type)))
    const res = await handle(postShot(garbage, `id=${ID}&n=${1 + (i % 3)}`), e, deps)
    assert.ok([201, 200, 400].includes(res.status), String(res.status))
  }
  for (const whole of [png(), jpeg(), webp()]) {
    for (let cut = 0; cut < whole.length; cut++) {
      const part = whole.slice(0, cut)
      const type = sniffImage(part)
      if (type) assert.ok(['ok', 'metadata', 'malformed'].includes(inspectImage(part, type)))
    }
  }
})

test('an SVG, a script and a GIF with an image header are refused', async () => {
  const e = env()
  await filed(e)
  for (const body of ['<svg onload="alert(1)"/>', '<script>alert(1)</script>', 'GIF89a\x01\0\x01\0']) {
    assert.equal((await handle(postShot(bytes(body)), e, deps)).status, 400)
  }
  assert.equal((await handle(postShot(png(), `id=${ID}&n=1`, 'image/svg+xml'), e, deps)).status, 415)
  assert.equal((await handle(postShot(png(), `id=${ID}&n=1`, 'text/plain'), e, deps)).status, 415)
})

// ---- the same doors as the rest ----

test('POST only, and the same limits: 6 a minute per address and a shared ceiling', async () => {
  const e = env()
  await filed(e)
  const get = await handle(new Request(`https://inbox.example${SHOT_PATH}?id=${ID}&n=1`, { method: 'GET' }), e, deps)
  assert.equal(get.status, 405)
  const slow = env({ LIMITER: { limit: async () => ({ success: false }) } })
  const res = await handle(postShot(png()), slow, deps)
  assert.equal(res.status, 429)
  assert.equal(res.headers.get('Retry-After'), '60')
  const full = env({ GLOBAL: { limit: async () => ({ success: false }) } })
  assert.equal((await handle(postShot(png()), full, deps)).status, 429)
  assert.equal(slow.bucket.objects.size + full.bucket.objects.size, 0)
})

test('a limit reached stores nothing, and a report that is not filed yet is 404 even for a good picture', async () => {
  const calls: string[] = []
  const e = env({ LIMITER: { limit: async ({ key }) => (calls.push(key), { success: true }) } })
  assert.equal((await handle(postShot(png()), e, deps)).status, 404)
  assert.equal(calls.length, 1)
  assert.equal(calls[0]!.length, 24, 'the address reaches the limiter only as a hash')
})

test('storage that fails is a 503', async () => {
  const e = env()
  await filed(e)
  e.bucket.put = async () => {
    throw new Error('r2 down')
  }
  assert.equal((await handle(postShot(png()), e, deps)).status, 503)
  const noList = env()
  await filed(noList)
  noList.bucket.list = async () => {
    throw new Error('r2 down')
  }
  assert.equal((await handle(postShot(png()), noList, deps)).status, 503)
})

test('a picture keeps no address, user agent or header', async () => {
  const e = env()
  await filed(e)
  const req = new Request(`https://inbox.example${SHOT_PATH}?id=${ID}&n=1`, {
    method: 'POST',
    body: png(),
    headers: { 'Content-Type': 'image/png', 'CF-Connecting-IP': '203.0.113.9', 'User-Agent': 'Secret/1.0', Cookie: 'a=b' },
  })
  await handle(req, e, deps)
  for (const [, v] of e.bucket.objects) {
    const text = new TextDecoder().decode(v.bytes)
    for (const secret of ['203.0.113.9', 'Secret/1.0', 'a=b']) assert.ok(!text.includes(secret))
  }
})

// ---- the report that announces them, and the sweep ----

test('the report says how many pictures follow; older apps send none; nonsense counts as none', async () => {
  const e = env()
  await filed(e, ID, { shots: 2 })
  const text = new TextDecoder().decode([...e.bucket.objects.values()][0]!.bytes)
  assert.ok(text.includes('Screenshots: 2 (separate files under this code)'))
  const plain = env()
  await filed(plain)
  assert.ok(new TextDecoder().decode([...plain.bucket.objects.values()][0]!.bytes).includes('Screenshots: none'))
  for (const bad of [4, -1, 1.5, '2', null, [], {}, 1e9]) {
    const parsed = parseFeedback(reportBody(ID, { shots: bad }))
    assert.ok(parsed.ok && parsed.feedback.shots === 0, JSON.stringify(bad))
  }
})

test('the old text route is unchanged: a report without shots is filed exactly as before', async () => {
  const e = env()
  const res = await handle(postReport(reportBody()), e, deps)
  assert.equal(res.status, 201)
  assert.equal(e.bucket.objects.size, 1)
})

test('the 30 day sweep removes the pictures with their report, and only the old ones', async () => {
  const e = env()
  await filed(e)
  await handle(postShot(png(), `id=${ID}&n=1`), e, deps)
  await handle(postShot(jpeg(), `id=${ID}&n=2`), e, deps)
  await filed(e, OTHER)
  const old = new Date(Date.now() - 31 * 86_400_000)
  const code = await feedbackCode(ID)
  for (const [k, v] of e.bucket.objects) if (k.includes(code)) v.uploaded = old
  assert.equal(await sweep(e.bucket, Date.now()), 3)
  assert.deepEqual([...e.bucket.objects.keys()].filter((k) => k.includes(code)), [])
  assert.equal(e.bucket.objects.size, 1)
})

test('the address check is exact', () => {
  assert.deepEqual(parseShotAddress(new URL(`https://x/v1/feedback/image?id=${ID}&n=3`)), { id: ID, n: 3 })
  assert.equal(parseShotAddress(new URL(`https://x/v1/feedback/image?id=${ID}&n=03`)), null)
  assert.equal(parseShotAddress(new URL(`https://x/v1/feedback/image?id=${ID}`)), null)
})

test('the web app may post pictures and read the answer; another page may not', async () => {
  const worker = (await import('../src/index.ts')).default
  const e = env()
  await filed(e)
  const pre = await worker.fetch(
    new Request(`https://inbox.example${SHOT_PATH}?id=${ID}&n=1`, { method: 'OPTIONS', headers: { Origin: 'https://web.tmplayer.org' } }),
    e,
  )
  assert.equal(pre.status, 204)
  assert.equal(pre.headers.get('Access-Control-Allow-Origin'), 'https://web.tmplayer.org')
  const evil = await worker.fetch(new Request(`https://inbox.example${SHOT_PATH}`, { method: 'OPTIONS', headers: { Origin: 'https://evil.example' } }), e)
  assert.equal(evil.status, 403)
  const post = await worker.fetch(
    new Request(`https://inbox.example${SHOT_PATH}?id=${ID}&n=1`, { method: 'POST', body: png(), headers: { 'Content-Type': 'image/png', Origin: 'https://web.tmplayer.org' } }),
    e,
  )
  assert.equal(post.status, 201)
  assert.equal(post.headers.get('Access-Control-Allow-Origin'), 'https://web.tmplayer.org')
})
