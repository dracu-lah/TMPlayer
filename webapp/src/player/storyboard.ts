import { TgFile } from '../stream/reader'
import type { FileRef, Storyboard } from '../tg/types'
import { fitTiles, jpegSize, MAX_MAP_BYTES, MAX_SPRITE_BYTES, type Tile } from './previewFrames'
import { parseStoryboardMap } from './seekpreview'

async function readWhole(f: FileRef, max: number): Promise<Uint8Array> {
    // A size Telegram says is absurd is not read at all: a storyboard is a few hundred KB.
    if (!(f.size > 0) || f.size > max) throw new Error('Storyboard file of no size or too large')
    const file = new TgFile(f.key, f.size, 0)
    file.wantAhead = false
    try {
        return await file.read(0, f.size)
    } finally {
        file.close()
    }
}

/** Telegram's storyboard, ready to draw: the sprite, one frame's size, and where each frame starts. */
export interface Frames {
    url: string
    /** One frame's size in the sprite. */
    width: number
    height: number
    /** The whole sprite's size, for scaling it as a background. */
    spriteWidth: number
    spriteHeight: number
    /** Only the tiles wholly inside the sprite, sorted by time ([fitTiles]). */
    frames: Tile[]
}

/**
 * Telegram's storyboard: a JPEG sprite and a map, `file=`, `frame_width=`, `frame_height=` and then
 * one `seconds,x,y` line per frame (or a WebVTT map, see [parseStoryboardMap]). Only its two small
 * files are read, never the video's bytes. The sprite's real size comes from its JPEG header, so a
 * map from another grid never cuts a picture from outside it. Throws where nothing usable is in them.
 */
export async function storyboardFrames(sb: Storyboard): Promise<Frames> {
    const [sprite, map] = await Promise.all([readWhole(sb.sprite, MAX_SPRITE_BYTES), readWhole(sb.map, MAX_MAP_BYTES)])
    const parsed = parseStoryboardMap(new TextDecoder().decode(map))
    const image = jpegSize(sprite)
    if (!parsed || !image) throw new Error('Unreadable storyboard')
    const { width, height } = parsed
    const frames = fitTiles(parsed.frames, width, height, image.width, image.height)
    if (!frames.length) throw new Error('Storyboard map does not fit its sprite')
    const url = URL.createObjectURL(new Blob([sprite as BlobPart], { type: 'image/jpeg' }))
    return { url, width, height, spriteWidth: image.width, spriteHeight: image.height, frames }
}
