// Worker only: turns Telegram messages into the page's plain items and remembers where each file's
// bytes are, so the page can ask for them by key.
import { _messageMediaFromTl, type FileLocation, type Message, type tl } from '@mtcute/web'
import type { PosterAsk, RawPhoto, RawVideo, Video } from '../rules'
import { restrictions, type Reasons } from './sensitive.ts'
import type { FileRef, Storyboard, VideoCopy, VideoItem } from './types'

/** Where a Telegram document's bytes are. */
export interface FileLoc {
    location: tl.TypeInputFileLocation
    dcId: number
    size: number
    /** The message it came in, to ask for it again when Telegram says its file reference expired. */
    chatId: number
    messageId: number
}

/** Every file the page has been told about, by key; refreshed each time a list names it again. */
export const files = new Map<string, FileLoc>()
/** Video thumbnails, chat pictures and sponsored messages' pictures, by key. */
export const thumbnails = new Map<string, FileLocation>()

function docRef(d: tl.RawDocument, msg: Message): FileRef {
    const key = `doc${d.id.toString()}`
    files.set(key, {
        location: { _: 'inputDocumentFileLocation', id: d.id, accessHash: d.accessHash, fileReference: d.fileReference, thumbSize: '' },
        dcId: d.dcId,
        size: d.size,
        chatId: msg.chat.id,
        messageId: msg.id,
    })
    return { key, size: d.size }
}

/** The copies and storyboard Telegram made for a video posted as a video (its `alt_documents`). */
function alternatives(msg: Message, media: tl.TypeMessageMedia | undefined): { copies: VideoCopy[]; storyboard: Storyboard | null } {
    const alts = media?._ === 'messageMediaDocument' ? (media.altDocuments ?? []) : []
    const copies: VideoCopy[] = []
    let sprite: FileRef | null = null
    let map: FileRef | null = null
    for (const a of alts) {
        if (a._ !== 'document') continue
        if (a.mimeType === 'video/mp4') {
            const v = a.attributes.find((t): t is tl.RawDocumentAttributeVideo => t._ === 'documentAttributeVideo')
            copies.push({ ...docRef(a, msg), width: v?.w ?? 0, height: v?.h ?? 0, codec: v?.videoCodec ?? null })
        } else if (a.mimeType === 'application/x-tgstoryboard') sprite = docRef(a, msg)
        else if (a.mimeType === 'application/x-tgstoryboardmap') map = docRef(a, msg)
    }
    copies.sort((a, b) => b.height - a.height || (a.codec === 'avc1' ? -1 : 1))
    return { copies, storyboard: sprite && map ? { sprite, map } : null }
}

/** A ZIP's or a RAR's name, or one piece of a split one ("Name.1080p.zip.001"). A RAR set's volume ("Name.part1.rar") is not: its set is told by its own headers (mountZip). */
const ZIP_NAME = /\.(?:zip|rar)(?:\.[^.]{0,8})?$/i
const RAR_VOLUME = /\.part\d{1,4}\.rar$/i

const VIDEO_NAME = /\.(mkv|mp4|m4v|mov|webm|avi|ts|m2ts|wmv|flv|3gp)$/i

/** How deep a rich message's blocks are followed: what a person writes is a few levels, the rest is noise. */
const MAX_BLOCK_DEPTH = 16

/** The first video block's document id in reading order, or null. The blocks come from anyone: nothing here throws. */
function firstBlockVideo(block: unknown, documents: Map<string, tl.RawDocument>, depth: number): tl.RawDocument | null {
    if (!block || typeof block !== 'object' || depth > MAX_BLOCK_DEPTH) return null
    const b = block as { _?: string; videoId?: { toString(): string }; cover?: unknown; blocks?: unknown; items?: unknown }
    if (b._ === 'pageBlockVideo') return documents.get(String(b.videoId)) ?? null
    for (const inner of [b.cover, ...(Array.isArray(b.blocks) ? b.blocks : []), ...(Array.isArray(b.items) ? b.items : [])]) {
        const found = firstBlockVideo(inner, documents, depth + 1)
        if (found) return found
    }
    return null
}

/** A document that is a video to play, as Telegram's apps post one inside a poll: not a file, a GIF or a round one. */
function videoDocument(media: unknown): tl.RawDocument | null {
    const m = media as tl.TypeMessageMedia | undefined
    if (m?._ !== 'messageMediaDocument' || m.document?._ !== 'document') return null
    const attrs = m.document.attributes
    const video = attrs.find((a): a is tl.RawDocumentAttributeVideo => a._ === 'documentAttributeVideo')
    return video && !video.roundMessage && !attrs.some((a) => a._ === 'documentAttributeAnimated') ? m.document : null
}

/** The first video a rich message or a poll carries inside it, or null. */
function innerVideo(msg: Message): tl.RawDocument | null {
    const raw = msg.raw._ === 'message' ? msg.raw : null
    if (!raw) return null
    const rich = (raw as { richMessage?: { blocks?: unknown; documents?: unknown } }).richMessage
    if (rich && Array.isArray(rich.blocks) && Array.isArray(rich.documents)) {
        const documents = new Map(rich.documents.filter((d): d is tl.RawDocument => d?._ === 'document').map((d) => [d.id.toString(), d]))
        return firstBlockVideo({ blocks: rich.blocks }, documents, 0)
    }
    const media = raw.media as { _?: string; attachedMedia?: unknown; poll?: { answers?: unknown } } | undefined
    if (media?._ !== 'messageMediaPoll') return null
    const answers = Array.isArray(media.poll?.answers) ? (media.poll.answers as { media?: unknown }[]) : []
    for (const inner of [media.attachedMedia, ...answers.map((a) => a?.media)]) {
        const document = videoDocument(inner)
        if (document) return document
    }
    return null
}

/** A message's video or file: its own media, or the first video inside a rich message or a poll. */
export function mediaOf(msg: Message) {
    const own = msg.media
    if (own && (own.type === 'video' || own.type === 'document')) return own
    const inner = innerVideo(msg)
    const made = inner && _messageMediaFromTl(null, { _: 'messageMediaDocument', document: inner })
    return made && (made.type === 'video' || made.type === 'document') ? made : null
}

/** A message's video, posted as a video or as a file, or null. Restricted messages are skipped. */
export function toItem(msg: Message): VideoItem | null {
    if (restrictions((msg.raw as { restrictionReason?: Reasons }).restrictionReason).withheld) return null
    const m = mediaOf(msg)
    if (!m) return null
    if (m.type === 'video' && (m.isRound || m.isAnimation)) return null
    if (m.type === 'document' && !m.mimeType.startsWith('video/') && !VIDEO_NAME.test(m.fileName ?? '')) return null
    const name = m.fileName?.replace(/\.[^.]+$/, '').replace(/[._]+/g, ' ').trim()
    const caption = msg.text.split('\n')[0]?.trim()
    return itemOf(msg, name || caption || 'Video', null)
}

/**
 * A hash of the video's inline preview (Telegram's tiny stripped JPEG, the apps' miniThumbnail):
 * identical bytes for an identical cover. Two FNV-1a lanes of 32 bits, as 16 hex digits. Null
 * where the message has no preview.
 */
export function coverKey(m: { getThumbnail(type: string): { raw: unknown } | null }): string | null {
    const raw = m.getThumbnail('i')?.raw as { bytes?: Uint8Array } | undefined
    const bytes = raw?.bytes
    if (!bytes || !bytes.length) return null
    let a = 0x811c9dc5
    let b = 0x01000193
    for (const byte of bytes) {
        a = Math.imul(a ^ byte, 0x01000193)
        b = Math.imul(b ^ byte, 0x85ebca6b) ^ (b >>> 15)
    }
    return (a >>> 0).toString(16).padStart(8, '0') + (b >>> 0).toString(16).padStart(8, '0')
}

/** The page's item for a message already known to hold a video, under [title], its file noted. */
export function itemOf(
    msg: Message,
    title: string,
    poster: PosterAsk | null | undefined,
    name?: string,
    /** The album's photo message, when the rules say it is this video's picture (an uploader's own cover is not read here, so a photo beats Telegram's frame). */
    albumPhoto?: Message | null,
    /** The poster tile's resolution pill (the rules' tileTag), or null for none. */
    tile?: string | null,
): VideoItem | null {
    const m = mediaOf(msg)
    if (!m) return null
    const key = m.uniqueFileId
    const size = m.fileSize ?? 0
    files.set(key, {
        location: (typeof m.location === 'function' ? m.location() : m.location) as tl.TypeInputFileLocation,
        dcId: m.dcId ?? 2,
        size,
        chatId: msg.chat.id,
        messageId: msg.id,
    })
    const own = m.getThumbnail('m') ?? m.thumbnails[0] ?? null
    const photo = albumPhoto ? photoThumb(albumPhoto) : null
    const thumb = photo ?? own
    if (thumb) thumbnails.set(thumb.uniqueFileId, thumb)
    const raw = msg.raw._ === 'message' ? msg.raw : null
    return {
        key,
        size,
        dc: m.dcId && m.dcId >= 1 && m.dcId <= 5 ? m.dcId : undefined,
        chatId: msg.chat.id,
        messageId: msg.id,
        duration: m.type === 'video' ? m.duration : 0,
        title,
        name: name || title,
        chat: msg.chat.displayName,
        date: msg.date.getTime(),
        thumb: thumb?.uniqueFileId ?? null,
        cover: coverKey(m),
        fileName: m.fileName ?? undefined,
        zip: (ZIP_NAME.test(m.fileName ?? '') && !RAR_VOLUME.test(m.fileName ?? '')) || undefined,
        ...alternatives(msg, raw?.media),
        canBeSaved: !raw?.noforwards && !chatProtects(msg),
        ...(sensitiveOf(msg) ? { sensitive: true } : {}),
        poster: poster ?? null,
        ...(tile ? { tile } : {}),
    }
}

/** Telegram's 18+ mark on the post or on its chat: the page blurs the video's pictures until the viewer shows them. */
export function sensitiveOf(msg: Message): boolean {
    const raw = msg.raw._ === 'message' ? msg.raw : null
    return restrictions(raw?.restrictionReason).sensitive || restrictions((msg.chat.raw as { restrictionReason?: Reasons } | undefined)?.restrictionReason).sensitive
}

/** The forum topic a message was posted in, 0 for a chat with no topics or a message in General. */
export function topicOf(msg: Message): number {
    const raw = msg.raw._ === 'message' ? msg.raw : null
    const reply = raw?.replyTo?._ === 'messageReplyHeader' ? raw.replyTo : null
    return reply?.forumTopic ? (reply.replyToTopId ?? reply.replyToMsgId ?? 0) : 0
}

/**
 * A message as the app's rules read one (WebRules' RawVideo), or null when it holds no video or
 * file. `chatProtected` is the chat's "restrict saving content".
 */
export function rawOf(msg: Message, chatProtected: boolean): RawVideo | null {
    const m = mediaOf(msg)
    if (!m) return null
    const raw = msg.raw._ === 'message' ? msg.raw : null
    const media = raw?.media?._ === 'messageMediaDocument' ? raw.media : null
    return {
        chatId: msg.chat.id,
        messageId: msg.id,
        kind: m.type === 'video' ? (m.isRound ? 'round' : m.isAnimation ? 'animation' : 'video') : 'document',
        fileName: m.fileName ?? null,
        mimeType: m.mimeType ?? null,
        caption: msg.text || null,
        size: m.fileSize ?? 0,
        duration: m.type === 'video' ? m.duration : 0,
        width: m.type === 'video' ? m.width : 0,
        height: m.type === 'video' ? m.height : 0,
        date: Math.floor(msg.date.getTime() / 1000),
        topicId: topicOf(msg),
        albumId: msg.groupedId ? msg.groupedId.toString() : null,
        senderId: msg.sender?.id ?? 0,
        canBeSaved: !chatProtected && !raw?.noforwards,
        selfDestructs: !!media?.ttlSeconds,
        withheld: restrictions(raw?.restrictionReason).withheld || !!raw?.fromScheduled,
    }
}

/** The picture a photo message offers a card: its medium size, else its first. Null for a message that is not a photo. */
function photoThumb(msg: Message) {
    const m = msg.media
    if (!m || m.type !== 'photo') return null
    return m.getThumbnail('m') ?? m.thumbnails[0] ?? null
}

/**
 * A photo of an album as the rules read one (WebRules' RawPhoto), or null for anything else: not a
 * photo, not in an album, or withheld. Nothing is saved: the photo is drawn as a card's picture only.
 */
export function rawPhotoOf(msg: Message): RawPhoto | null {
    const m = msg.media
    if (!m || m.type !== 'photo' || !msg.groupedId) return null
    const raw = msg.raw._ === 'message' ? msg.raw : null
    if (restrictions(raw?.restrictionReason).withheld || raw?.fromScheduled) return null
    return {
        chatId: msg.chat.id,
        messageId: msg.id,
        albumId: msg.groupedId.toString(),
        caption: msg.text || null,
        hasPicture: !!photoThumb(msg),
    }
}

/** The photos among `messages` for the rules, and the first photo message of each album (by album id) to draw as its videos' picture. */
export function photosAmong(messages: Message[]): { photos: RawPhoto[]; byAlbum: Map<string, Message> } {
    const photos: RawPhoto[] = []
    const byAlbum = new Map<string, Message>()
    for (const msg of messages) {
        const raw = rawPhotoOf(msg)
        if (!raw) continue
        photos.push(raw)
        const have = byAlbum.get(raw.albumId!)
        if (raw.hasPicture && (!have || msg.id < have.id)) byAlbum.set(raw.albumId!, msg)
    }
    return { photos, byAlbum }
}

/** The message's chat has "restrict saving content" on. */
export const chatProtects = (msg: Message) => !!(msg.chat.raw as { noforwards?: boolean }).noforwards

/** Two videos are the same file listed twice: the page keys its items by message. */
export const videoId = (v: Pick<Video, 'chatId' | 'messageId'>) => `${v.chatId}:${v.messageId}`
