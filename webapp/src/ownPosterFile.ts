// "Choose your own picture" on the web: a file the viewer picked, checked and cut to a stored
// poster. The checks (size, real type, animation, pixel count) run on the file's bytes before the
// browser decodes anything; `draw` is the browser's part (decode, cut, scale, write a JPEG), passed
// in so the checks are tested with garbage files and no canvas. Nothing leaves the browser.
import { cropFor, GROUND, MAX_FILE_BYTES, probe, QUALITY, type Refusal } from './ownPoster.ts'

export type Prepared = { ok: true; jpeg: Blob } | { ok: false; why: Refusal }

/** Decodes `file` (its EXIF turn applied by the browser), cuts the centre to two by three, scales it down and writes a JPEG. Throws when it cannot. */
export type Draw = (file: Blob) => Promise<Blob>

/** The browser's own decode and canvas. A transparent picture is laid over the app's dark ground first. */
export const browserDraw: Draw = async (file) => {
    const bitmap = await createImageBitmap(file)
    try {
        const crop = cropFor(bitmap.width, bitmap.height)
        if (!crop) throw new Error('too small')
        const canvas = document.createElement('canvas')
        canvas.width = crop.outWidth
        canvas.height = crop.outHeight
        const context = canvas.getContext('2d')
        if (!context) throw new Error('no canvas')
        context.fillStyle = GROUND
        context.fillRect(0, 0, crop.outWidth, crop.outHeight)
        context.imageSmoothingQuality = 'high'
        context.drawImage(bitmap, crop.x, crop.y, crop.width, crop.height, 0, 0, crop.outWidth, crop.outHeight)
        const jpeg = await new Promise<Blob | null>((done) => canvas.toBlob(done, 'image/jpeg', QUALITY))
        if (!jpeg || jpeg.size === 0) throw new Error('no picture written')
        return jpeg
    } finally {
        bitmap.close()
    }
}

/** Checks `file` by its bytes and, if it is a still JPEG, PNG or WebP of a sane size, cuts it. Never throws. */
export async function prepare(file: Blob, draw: Draw = browserDraw): Promise<Prepared> {
    if (!file || file.size === 0) return { ok: false, why: 'empty' }
    if (file.size > MAX_FILE_BYTES) return { ok: false, why: 'big' }
    let bytes: Uint8Array
    try {
        bytes = new Uint8Array(await file.arrayBuffer())
    } catch {
        return { ok: false, why: 'read' }
    }
    const checked = probe(bytes, file.size)
    if (!checked.ok) return checked
    try {
        return { ok: true, jpeg: await draw(file) }
    } catch {
        // Out of memory, a decoder that would not, a picture damaged past its header.
        return { ok: false, why: 'damaged' }
    }
}
