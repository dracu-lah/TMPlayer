// Worker only: the chat list, and each opened chat's videos paged in from Telegram and arranged
// by the app's own rules (WebRules' screen and shelf) once per change, the answer kept until the
// chat, the order, the size limits or the words change. The page asks again on every scroll and
// gets the kept answer.
import type { Message, TelegramClient } from '@mtcute/web'
import { rules, type Rules, type Shelf, type ShelfTile, type Video } from '../rules'
import { chatProtects, itemOf, mediaOf, photosAmong, rawOf, thumbnails, videoId } from './media'
import { forgetChatTitles, noteChatTitle } from './hints'
import { forgetSponsored, loadSponsored } from './sponsored'
import { tally } from '../ui/searchTally'
import { SPELLINGS_MAX, streamAddedChats } from './addedSearch'
import { createSearchGate, type SearchRun } from './searchGate'
import { cleanContext, correctionLines, NO_COPY_CONTEXT, type CopyContext } from './copyFit'
import { copyRows, groupRefs, playCopy } from './copyPick'
import { claimFill, clearShows, forgetShowFiles, joinShow, mayJoin, rememberShow, showPool } from './showGroups'
import { versionsOf } from './episodeVersions'
import { fillShow, readOn, showFill, type ShowFill } from './readOn'
import { touchesFor } from './touchCache'
import { createVideoCounter } from './counts'
import { createGoneCheck, type Ref } from './goneCheck'
import { cutSet } from './cutSet.ts'
import { HEAD_BYTES, readHeads } from './pieceHeads.ts'
import { forgetDialogs } from './dialogs'
import { forgetRecent } from './recent'
import { forgetFolderPages } from './folderPage'
import { firstThenSpelled } from './spelled'
import { arrangedFor, listedOf, missingOf, newestFirst, readPage, readPast, readRound, type PageFeed } from './chatFeed.ts'
import { createFollow, unheard } from './followChats'
import { ALBUM_READS, keptOrder, readTyped, searchFeeds, tileIds, trustedIds, type SearchFeed } from './searchKeep'
import type { ArchiveRow, Browsed, CopyRef, ChatPage, ChatView, Found, GenreChoice, GenreRow, ListView, SponsoredItem, Tile, VideoItem, WatchInfo } from './types'

export const PAGE = 100
export const VIDEO_FILTER = { _: 'inputMessagesFilterVideo' } as const
export const DOC_FILTER = { _: 'inputMessagesFilterDocument' } as const
const PHOTO_FILTER = { _: 'inputMessagesFilterPhotos' } as const
/** Albums read back: [ALBUM_READS] a page, three at once, one history window each. */
const ALBUM_AT_ONCE = 3
const ALBUM_MEMBERS = 10
/** The longest FLOOD_WAIT one album read sits out, once. */
const ALBUM_FLOOD_MAX_S = 30
/** Chats kept arranged at once; the oldest opened goes first. */
const KEEP_CHATS = 6

/**
 * The chats a list may draw from, as the page's view carries it (HX27, `ListView.added`): the
 * worker holds no settings of its own, so every cross-chat list reads this out of its own call's
 * view rather than asking the page again.
 */
export const addedSetOf = (view: Pick<ListView, 'added'>): Set<number> | null => (view.added ? new Set(view.added) : null)

// What the page says of the viewer's copies (HX38, copyFit.ts): the device, the picture kinds the
// browser cannot play natively, the files kept apart, the copies chosen, the usual quality. A change
// bumps the epoch, so every kept arrangement and watch answer is built again with it.
let copyCtx: CopyContext = NO_COPY_CONTEXT
let copyEpoch = 0

/** The page's copy context (copies.ts), cleaned: the device the copies suit, "Not the same video" and the rest. */
export async function setCopyContext(raw: unknown): Promise<void> {
    const r = await rules()
    const next = cleanContext(raw)
    if (JSON.stringify(next) === JSON.stringify(copyCtx)) return
    copyCtx = next
    r.setCopyDevice(next.device)
    const lines = correctionLines(next, r.correctionSet)
    r.setCorrections(lines.ids, lines.texts)
    copyEpoch++
    watchKept.clear()
    // A file kept apart or grouped again: the cards remember their groups afresh.
    groups.clear()
    clearShows()
}

type Feed = SearchFeed<typeof VIDEO_FILTER | typeof DOC_FILTER>
type AnyFeed = SearchFeed<typeof VIDEO_FILTER | typeof DOC_FILTER | typeof PHOTO_FILTER>

/** The searches one spelling is asked with: videos, files, and photos whose caption names an album. */
const searchFeedsOf = (): AnyFeed[] => [VIDEO_FILTER, DOC_FILTER, PHOTO_FILTER].map((filter) => ({ filter, next: undefined, done: false }))

/** One query's search of a chat: the spelling Telegram answered (null until one did) and where its pages go on. */
interface ChatSearch {
    spelling: string | null
    feeds: AnyFeed[]
    /** Videos the typed spelling found: listed under these words whatever their kept text says (searchKeep.ts). */
    trusted: Set<string>
    /** Every spelling was asked and none answered, or the pages ran out. */
    done: boolean
    loading: Promise<void> | null
    /** The release spellings' first pages (HX98), asked after the first answer and not waited for by it; null once they came back. */
    later: Promise<void> | null
}

interface ChatState {
    id: number
    title: string
    self: boolean
    photo: string | null
    protected: boolean
    /** A channel, which carries Telegram's sponsored messages. */
    channel: boolean
    feeds: (Feed & PageFeed)[]
    videos: Map<string, Video>
    items: Map<string, VideoItem>
    /**
     * Videos Telegram's search of the chat found that its pages have not reached yet, listed only
     * under words (a search inside the chat is no longer a filter over the pages loaded so far).
     */
    hits: Map<string, Video>
    /** Telegram's search of the chat, per query (lower case): the spelling that answered and its pages. */
    searches: Map<string, ChatSearch>
    archives: Map<number, ArchiveRow>
    /** The first photo message of each album met so far (by album id), drawn as its videos' picture; bounded. */
    albumPhotos: Map<string, Message>
    /** When each album read for a chat page found no photo (by album id), so paging and a refresh do not read it again soon; bounded. */
    albumsWithout: Map<string, number>
    selfDestructing: number
    /** A forum chat read through one of its topics (`ChatView.topic`): its pages are the topic's own, by thread. */
    topic: { id: number; name: string } | null
    /** Bumped each time videos come in, so a kept arrangement knows it is stale. */
    version: number
    /** The searches for each show a video page asked about ([fillShowFor]), with where they stopped. */
    fills: Map<string, ShowFill>
    /** Videos a search or an address brought in that the chat's pages have not reached: Home's reading of the chat leaves them out. */
    found: Set<string>
    loading: Promise<void> | null
    kept: { version: number; view: string; page: ChatPage } | null
    sponsored: SponsoredItem[]
    sponsoredBetween: number
    /** When it was read from its newest message, for Home's reuse. */
    time: number
}

const chats = new Map<number, ChatState>()
/** Forum chats held to one topic, by "chat:topic": a few at a time, apart from the chat's own state. */
const topicChats = new Map<string, ChatState>()
const KEEP_TOPIC_CHATS = 3

export function forgetAll() {
    stopFillShow()
    chats.clear()
    topicChats.clear()
    forgetDialogs()
    homeStates.clear()
    genreOf.clear()
    genreEpoch++
    rulesNow?.forgetItems()
    searches.clear()
    followed.clear()
    answeredRequests.clear()
    watchKept.clear()
    groups.clear()
    clearShows()
    // The files kept apart and the copies chosen were the account's: the next one starts with none (the device stays).
    if (copyCtx.apart.length || copyCtx.chosen.length || copyCtx.habit || copyCtx.titles.length) {
        copyCtx = { ...copyCtx, apart: [], chosen: [], habit: null, titles: [] }
        copyEpoch++
        rulesNow?.setCorrections([], [])
    }
    forgetRecent()
    forgetFolderPages()
    videoCounter.forget()
    forgetSponsored()
    forgetChatTitles()
}

/** The added chats changed: the watch answers are made again. The groups stay, as each ask takes only added chats from them ([mayJoin]). */
export function forgetWatched() {
    watchKept.clear()
}

/** Videos deleted from Telegram leave every listed state: no list or pick offers them again. */
export function forgetVideos(refs: readonly Ref[]) {
    for (const s of [...chats.values(), ...topicChats.values(), ...homeStates.values()]) {
        for (const r of refs) {
            if (r.chatId !== s.id) continue
            const id = `${r.chatId}:${r.messageId}`
            const had = s.videos.delete(id)
            if (s.items.delete(id) || had) s.version++
        }
    }
    forgetShowFiles(refs.map((r) => `${r.chatId}:${r.messageId}`))
    watchKept.clear()
}

let goneClient: TelegramClient | null = null
const goneCheck = createGoneCheck((chatId, ids) => goneClient!.getMessages(chatId, ids), forgetVideos)

/** The "chatId:messageId" of `items` deleted from Telegram, already dropped from the lists. */
export function goneAmong(tg: TelegramClient, items: readonly VideoItem[]): Promise<Set<string>> {
    goneClient = tg
    return goneCheck(items)
}

/** A topic's name, or '' when it cannot be read (the grid still lists its videos). */
async function topicName(tg: TelegramClient, chatId: number, topic: number): Promise<string> {
    try {
        const found = await tg.getForumTopicsById(chatId, [topic])
        const t = found[0]
        return t && !t.titleMissing ? String(t.title ?? '').slice(0, 200) : ''
    } catch {
        return ''
    }
}

async function openState(tg: TelegramClient, chatId: number, topic = 0): Promise<ChatState> {
    const peer = await tg.getPeer(chatId)
    const small = peer.photo?.small ?? null
    if (small) thumbnails.set(small.uniqueFileId, small)
    noteChatTitle(chatId, peer.displayName)
    return {
        photo: small?.uniqueFileId ?? null,
        id: chatId,
        title: peer.displayName,
        self: peer.type === 'user' && peer.isSelf,
        protected: !!(peer.raw as { noforwards?: boolean }).noforwards,
        feeds: [VIDEO_FILTER, DOC_FILTER].map((filter) => ({ filter, next: undefined, done: false })),
        videos: new Map(),
        items: new Map(),
        hits: new Map(),
        searches: new Map(),
        archives: new Map(),
        albumPhotos: new Map(),
        albumsWithout: new Map(),
        selfDestructing: 0,
        topic: topic ? { id: topic, name: await topicName(tg, chatId, topic) } : null,
        version: 0,
        fills: new Map(),
        found: new Set(),
        loading: null,
        kept: null,
        sponsored: [],
        sponsoredBetween: 0,
        time: Date.now(),
        channel: peer.type === 'chat' && peer.chatType === 'channel',
    }
}

/** A topic's reads go through its thread: only its messages come. */
const threadOf = (s: ChatState) => (s.topic ? { threadId: s.topic.id } : {})

/** The chat's next page: the next hundred of the kinds (videos, files) that hold its listing back ([readRound]), through the rules. */
async function loadPage(tg: TelegramClient, s: ChatState): Promise<void> {
    const r = await rules()
    await readPage(s.feeds, () => listedOf(r, s.videos.values(), s.feeds).length, (skip) => loadRound(tg, r, s, skip))
}

async function loadRound(tg: TelegramClient, r: Rules, s: ChatState, skip: Set<PageFeed>): Promise<boolean> {
    try {
        const asked = await readRound<Feed & PageFeed, Message>(
            r,
            s.feeds,
            async (f) => {
                const res = await tg.searchMessages({ chatId: s.id, filter: f.filter, limit: PAGE, offset: f.next, ...threadOf(s) })
                return { messages: res as Message[], next: res.next }
            },
            async (messages) => {
                for (const m of messages) s.found.delete(`${s.id}:${m.id}`)
                absorb(r, s, [...messages, ...(await albumPhotosFor(tg, r, s, messages))], s.videos)
            },
            skip,
        )
        await readPieceHeads(tg, r, [...s.videos.values()])
        return asked
    } finally {
        s.version++
    }
}

/** Reads the heads that tell whole videos named as split parts from byte pieces (pieceHeads.ts). */
export function readPieceHeads(tg: TelegramClient, r: Rules, videos: readonly Video[]): Promise<void> {
    return readHeads(r, videos, async (v) => {
        const [msg] = (await tg.getMessages(v.chatId, v.messageId)) as (Message | null)[]
        const media = msg && mediaOf(msg)
        return media ? tg.downloadAsBuffer(media, { limit: HEAD_BYTES }) : null
    })
}

/**
 * The photos of the albums a page of the chat holds (AlbumPosts.complete in core): those already
 * read, and a history window for each album whose video would list as nothing (no name and no
 * caption, or no picture: a captionless video posted under a captioned poster), newest first, six a
 * page and three at once. A window often holds the albums posted around it too, which then need no
 * read of their own. An album read with no photo found is not read again for ten minutes (its photo
 * may still be on its way). Photos only: the album's other videos come with their own page.
 */
async function albumPhotosFor(tg: TelegramClient, r: Rules, s: ChatState, messages: Message[]): Promise<Message[]> {
    const out: Message[] = []
    const settled = new Set<string>()
    const anchors = new Map<string, Message>()
    for (const msg of [...messages].sort((a, b) => b.id - a.id)) {
        const album = msg.groupedId?.toString()
        if (!album || settled.has(album) || anchors.has(album)) continue
        const known = s.albumPhotos.get(album)
        if (known) {
            settled.add(album)
            out.push(known)
            continue
        }
        if (Date.now() - (s.albumsWithout.get(album) ?? -Infinity) < ALBUM_RETRY_MS) continue
        const raw = rawOf(msg, s.protected)
        const v = raw ? r.video(raw) : null
        const m = mediaOf(msg)
        const framed = !!m && m.thumbnails.length > 0
        if (v && r.wantsAlbum(v, framed)) anchors.set(album, msg)
    }
    let reads = 0
    while (reads < ALBUM_READS) {
        const round = [...anchors].filter(([album]) => !settled.has(album)).slice(0, Math.min(ALBUM_AT_ONCE, ALBUM_READS - reads))
        if (!round.length) break
        reads += round.length
        const found = await Promise.all(round.map(([, anchor]) => albumWindow(tg, anchor, true)))
        const pictured = new Set<string>()
        for (const m of found.flatMap((members) => members ?? [])) {
            if (m.media?.type !== 'photo' || !m.groupedId) continue
            pictured.add(m.groupedId.toString())
            out.push(m)
        }
        for (const album of pictured) settled.add(album)
        for (const [index, [album]] of round.entries()) {
            settled.add(album)
            // A failed read is asked again on a later page; one that found no photo waits a while.
            if (found[index] && !pictured.has(album)) s.albumsWithout.set(album, Date.now())
        }
        while (s.albumsWithout.size > KEEP_ALBUM_PHOTOS) s.albumsWithout.delete(s.albumsWithout.keys().next().value!)
    }
    return out
}

/** How long an album read with no photo is taken at its word (AlbumMemo.PARTIAL_MS in core). */
const ALBUM_RETRY_MS = 10 * 60 * 1000

/** Messages found ahead of the chat's pages, into its videos: those new to it are marked as such ([ChatState.found]). */
function absorbAhead(r: Awaited<ReturnType<typeof rules>>, s: ChatState, messages: Message[]) {
    const known = new Set(s.videos.keys())
    for (const v of absorb(r, s, messages, s.videos)) if (!known.has(v.id)) s.found.add(v.id)
}

/**
 * Messages Telegram sent for the chat, through the rules, into `into` (and their items into the chat's). Returns the videos added.
 * Photos among them (an album's, from a search hit or a window read) give the album's videos a caption and a picture.
 */
function absorb(r: Awaited<ReturnType<typeof rules>>, s: ChatState, messages: Message[], into: Map<string, Video>): Video[] {
    const byId = new Map<number, Message>()
    for (const msg of messages) byId.set(msg.id, msg)
    const { photos, byAlbum } = photosAmong(messages)
    for (const [album, msg] of byAlbum) {
        s.albumPhotos.delete(album)
        s.albumPhotos.set(album, msg)
    }
    while (s.albumPhotos.size > KEEP_ALBUM_PHOTOS) s.albumPhotos.delete(s.albumPhotos.keys().next().value!)
    const raws = []
    for (const msg of byId.values()) {
        const raw = rawOf(msg, s.protected)
        if (!raw) continue
        if (raw.kind === 'document' && raw.fileName && !raw.withheld) {
            // A release-named zip (or one piece of a split one) is a video kept in a box: listed, and played out of the archive.
            const archive = r.looksLikeVideoArchive(raw.fileName, raw.size) ? null : r.archive(raw.fileName, raw.mimeType)
            if (archive) {
                s.archives.set(msg.id, { name: raw.fileName, badge: archive.badge ?? null, reason: archive.reason })
                continue
            }
        }
        raws.push(raw)
    }
    const screened = r.screenAlbums(raws, photos)
    if (into === s.videos) s.selfDestructing += screened.selfDestructing
    const added: Video[] = []
    for (const v of screened.videos) {
        const msg = byId.get(v.messageId)
        const item = msg && itemOf(msg, v.title, r.posterAsk(v), r.continueTitle(v), v.albumPhoto && v.albumId ? s.albumPhotos.get(v.albumId) : null, r.tileTag(v))
        if (!item) continue
        into.set(v.id, v)
        s.items.set(v.id, item)
        added.push(v)
    }
    return added
}

/** Albums' photos kept per chat. */
const KEEP_ALBUM_PHOTOS = 300

/**
 * The messages around the albums that `hits` belong to: one history window per album (a photo hit
 * first, then an album's video hit), at most six a page and three at once, never one per item. A read
 * that fails leaves its album as the hit showed it, and a flood wait is waited out by that read alone.
 */
export async function albumNeighbours(tg: TelegramClient, photoHits: Message[], hits: Message[]): Promise<Message[]> {
    const anchors = new Map<string, Message>()
    for (const m of [...photoHits, ...hits]) {
        if (!m.groupedId || !m.chat) continue
        const key = `${m.chat.id}:${m.groupedId.toString()}`
        if (!anchors.has(key)) anchors.set(key, m)
    }
    const reads = [...anchors.values()].slice(0, ALBUM_READS)
    const out: Message[] = []
    for (let i = 0; i < reads.length; i += ALBUM_AT_ONCE) {
        const chunk = await Promise.all(reads.slice(i, i + ALBUM_AT_ONCE).map((m) => albumWindow(tg, m)))
        for (const members of chunk) out.push(...(members ?? []))
    }
    return out
}

/** One album's members around `anchor`: the ten before and after it, kept to its own album (or, with `everyAlbum`, to any album); null when the read failed. */
async function albumWindow(tg: TelegramClient, anchor: Message, everyAlbum = false): Promise<Message[] | null> {
    for (let attempt = 0; attempt < 2; attempt++) {
        try {
            const around = await tg.getHistory(anchor.chat.id, {
                offset: { id: anchor.id, date: Math.floor(anchor.date.getTime() / 1000) },
                addOffset: -ALBUM_MEMBERS,
                limit: ALBUM_MEMBERS * 2 + 1,
            })
            if (everyAlbum) return around.filter((m) => m.groupedId)
            const album = anchor.groupedId!.toString()
            return around.filter((m) => m.groupedId?.toString() === album).slice(0, ALBUM_MEMBERS)
        } catch (e) {
            const seconds = floodSeconds(e)
            if (seconds === null || seconds > ALBUM_FLOOD_MAX_S || attempt > 0) return null
            await new Promise((resolve) => setTimeout(resolve, seconds * 1000 + 250))
        }
    }
    return null
}

/** The seconds a FLOOD_WAIT asks for, or null for any other failure. */
function floodSeconds(e: unknown): number | null {
    const seconds = (e as { seconds?: unknown })?.seconds
    if (typeof seconds === 'number' && Number.isFinite(seconds)) return seconds
    const m = /FLOOD_WAIT_(\d+)/.exec(String((e as { message?: unknown })?.message ?? e))
    return m ? Number(m[1]) : null
}

/**
 * Telegram's own search of the chat for `query`, a page at a time. Telegram matches the words of a
 * file name as it parts them, and `Resident.Evil.2021.mkv` is one word to it, so the first page
 * tries each spelling the rules give (as typed, as words, with underscores, with dots, the longest
 * words) until one finds a video that answers the words. A failure (a flood wait, the connection)
 * leaves the search to be asked again on the next view, with the loaded pages still matched.
 */
async function searchChat(tg: TelegramClient, s: ChatState, query: string): Promise<void> {
    const key = query.toLowerCase()
    let state = s.searches.get(key)
    if (!state) {
        state = { spelling: null, feeds: [], trusted: new Set(), done: false, loading: null, later: null }
        s.searches.set(key, state)
        // Each chat keeps a handful of queries' searches; the oldest goes first.
        while (s.searches.size > KEEP_SEARCHES) s.searches.delete(s.searches.keys().next().value!)
    }
    if (state.done) return
    const st = state
    st.loading ??= (async () => {
        const r = await rules()
        // `typed`: the words as typed, whose finds are trusted. Answers the videos added, and whether any is trusted.
        const pageOf = async (spelling: string, feeds: AnyFeed[], typed: boolean) => {
            const { hits, photos } = await searchFeeds(feeds, PHOTO_FILTER, async (f, limit) => {
                const res = await tg.searchMessages({ chatId: s.id, query: spelling, filter: f.filter, limit, offset: f.next, ...threadOf(s) })
                return res as Message[] & { next?: number }
            })
            // A photo whose caption names the title leads to its album's videos: one read of each hit's album.
            const neighbours = await albumNeighbours(tg, photos, hits)
            const added = absorb(r, s, [...hits, ...photos, ...neighbours], s.hits)
            await readPieceHeads(tg, r, [...s.videos.values(), ...s.hits.values()])
            if (!typed) return { added, trusted: false }
            const found = trustedIds(hits, photos, neighbours)
            for (const id of found) st.trusted.add(id)
            const listed = new Set(found)
            return { added, trusted: added.some((v) => listed.has(v.id)) }
        }
        if (st.spelling === null) {
            const spellings = r.chatSearchSpellings(query)
            for (const [index, spelling] of spellings.entries()) {
                const feeds = searchFeedsOf()
                const answers = async () => {
                    const { added, trusted } = await pageOf(spelling, feeds, index === 0)
                    return trusted || r.rank(added.map((v) => `${v.title} ${v.fileName} ${v.caption}`), query).length > 0
                }
                const answered = index === 0 ? await readTyped(answers, () => feeds.every((f) => f.done)) : await answers()
                if (!answered) continue
                st.spelling = spelling
                st.feeds = feeds
                st.done = feeds.every((f) => f.done)
                // The release spellings still to come, their first page once (HX98): the words as
                // typed find the captioned small copies, and "Harbour.Notes.2160p.mkv" answers only
                // the dotted spelling. Asked after this answer and not waited for by it (as the
                // apps do), so the first cards show at once; the page asks for them with the
                // 'later' mode. A failure of one leaves what was found standing.
                const later = new Set(spellings.slice(index + 1))
                const release = r.chatSearchReleaseSpellings(query).filter((other) => later.has(other))
                if (release.length) {
                    st.later = (async () => {
                        for (const other of release) {
                            await pageOf(other, searchFeedsOf(), false).catch(() => undefined)
                        }
                    })().finally(() => {
                        st.later = null
                        s.version++
                    })
                }
                return
            }
            st.done = true
            return
        }
        await pageOf(st.spelling, st.feeds, st.spelling === r.chatSearchSpellings(query)[0])
        st.done = st.feeds.every((f) => f.done)
    })()
        .catch(() => undefined)
        .finally(() => {
            st.loading = null
            s.version++
        })
    await st.loading
}

/** Runs one load at a time per chat: a second Refresh or scroll while one runs waits for it. */
function load(s: ChatState, run: () => Promise<void>): Promise<void> {
    s.loading ??= run().finally(() => (s.loading = null))
    return s.loading
}

const done = (s: ChatState) => s.feeds.every((f) => f.done)

/** Queries whose search a chat keeps. */
const KEEP_SEARCHES = 8

/** Under words: the chat's pages are read to the end and Telegram's search has no more. */
const searchDone = (s: ChatState, query: string) => done(s) && (s.searches.get(query.toLowerCase())?.done ?? false)

/** The episode a show's card plays: the one started, else the first not watched, else the first. */
function upNext(tile: ShelfTile, watched: Set<string>, started: Set<string>): Video | null {
    const episodes = tile.seasons.flatMap((season) => season.episodes.map((e) => e.video))
    return episodes.find((v) => started.has(v.id)) ?? episodes.find((v) => !watched.has(v.id)) ?? episodes[0] ?? tile.video ?? null
}

/**
 * The item a tile plays. A set of pieces (a video cut up, or a ZIP split up) plays as one stream of
 * every piece from the first up to the first gap, its size the pieces added up; anything else
 * plays the item as it is.
 */
export function joinedItem(t: Pick<ShelfTile, 'pieces' | 'piecesTotal' | 'piecesFirstMissing' | 'piecesPlayable'>, item: VideoItem, items: Map<string, VideoItem>): VideoItem {
    if (!t.pieces.length) return item
    const found: VideoItem[] = []
    for (const id of t.pieces) {
        const piece = items.get(id)
        if (piece) found.push(piece)
    }
    // A piece the page does not know (it left the list part way): the lead plays as it is, never half a set.
    if (found.length !== t.pieces.length) return item
    const playable = found.slice(0, Math.max(0, t.piecesPlayable || found.length))
    return {
        ...item,
        size: found.reduce((n, p) => n + Math.max(0, p.size), 0),
        zip: item.zip || found.some((p) => p.zip) || undefined,
        joined: { files: playable.map((p) => ({ key: p.key, size: p.size })), total: t.piecesTotal || found.length, firstMissing: t.piecesFirstMissing },
    }
}

/** The page's cards for the rules' tiles, each playing an item `items` holds; a show plays its episode up next. */
export function tilesOf(
    shelf: Pick<Shelf, 'tiles'>,
    items: Map<string, VideoItem>,
    view: Pick<ListView, 'watched' | 'started'>,
    /** The rules and the videos the copies are read from, for the copy each card plays (HX38). */
    copies?: { r: Rules; videoOf: (id: string) => Video | undefined },
): Tile[] {
    const watched = new Set(view.watched)
    const started = new Set(view.started)
    const tiles: Tile[] = []
    for (const t of shelf.tiles) {
        const video = t.kind === 'show' ? upNext(t, watched, started) : t.video
        const lead = video && items.get(video.id)
        if (!lead) continue
        if (t.kind === 'show' && copies) rememberShow(t, items, copies.videoOf)
        // A video posted more than once plays, and wears the badge of, the copy its page recommends
        // (HX38): the viewer's choice, the one started, else the best this browser plays natively.
        const played = t.kind === 'file' && t.copies.length > 1 && copies ? pickedItem(t, items, started, copies.r, copies.videoOf) : null
        const item = t.kind === 'show' ? lead : (played ?? joinedItem(t, lead, items))
        tiles.push({
            key: t.key,
            kind: t.kind === 'show' ? 'show' : 'file',
            title: t.title,
            item,
            seasons: t.seasons.length,
            episodes: t.seasons.reduce((n, season) => n + season.episodes.length, 0),
            copies: Math.max(0, t.copies.length - 1),
            versions: t.kind === 'show' ? 1 : Math.max(1, t.versions),
            parts: t.parts.length,
            pieces: t.pieces.length,
            extra: t.extra ?? null,
            badge: t.badge ?? null,
        })
    }
    return tiles
}

/** `videos` by id, the map made only when a card with copies first asks. */
export function lookup(videos: Iterable<Video>): (id: string) => Video | undefined {
    let byId: Map<string, Video> | null = null
    return (id) => {
        if (!byId) {
            byId = new Map()
            for (const v of videos) byId.set(v.id, v)
        }
        return byId.get(id)
    }
}

/** The item of the copy `t` plays when it is not its lead; null to play the lead as it is. */
function pickedItem(t: ShelfTile, items: Map<string, VideoItem>, started: ReadonlySet<string>, r: Rules, videoOf: (id: string) => Video | undefined): VideoItem | null {
    const copies = t.copies.flatMap((id) => videoOf(id) ?? [])
    rememberGroup(copies, items)
    const id = playCopy(r, copies, copyCtx, started)
    return id && id !== t.video?.id ? (items.get(id) ?? null) : null
}

/**
 * The copies a card counted, by each copy's id, so its page lists the very same group (HX38): a
 * card in Search or Home's Recently added folds copies from several chats, which the page's own
 * chat cannot regroup. Bounded: the oldest groups go first.
 */
const groups = new Map<string, { videos: Video[]; items: Map<string, VideoItem> }>()
const GROUPS_MAX = 4_000

function rememberGroup(videos: Video[], items: Map<string, VideoItem>) {
    if (videos.length < 2 || !videos.some((v, i) => i > 0 && v.chatId !== videos[0].chatId)) return
    const group = { videos, items: new Map(videos.flatMap((v) => (items.has(v.id) ? [[v.id, items.get(v.id)!] as const] : []))) }
    for (const v of videos) {
        groups.delete(v.id)
        groups.set(v.id, group)
    }
    while (groups.size > GROUPS_MAX) groups.delete(groups.keys().next().value!)
}

/** The group of copies across chats a card counted for `id`, if one did; for tests too. */
export function groupOf(id: string): { videos: Video[]; items: Map<string, VideoItem> } | undefined {
    return groups.get(id)
}

/** `everything` lists what lies past the pages too (the player's neighbours of a video found there). */
function arrange(s: ChatState, view: ChatView, everything = false): ChatPage {
    const key = `${everything}|${copyEpoch}|${genreEpoch}|${rulesNow!.wholePartsCount()}|${JSON.stringify(view)}`
    if (s.kept && s.kept.version === s.version && s.kept.view === key) return s.kept.page
    const r = rulesNow!
    const query = view.query.trim()
    // The Last played order's times, by the version the view names (held once, not posted with every view).
    const lastPlayed = touchesFor(view.touches)
    // Newest message first, and only as far back as the pages have read both kinds (chatFeed.ts). Words list
    // everything, what Telegram's search found beyond the loaded pages with them.
    const videos = query || everything ? [...s.videos.values()] : listedOf(r, s.videos.values(), s.feeds)
    if (query) for (const [id, v] of s.hits) if (!s.videos.has(id)) videos.push(v)
    if (query || everything) newestFirst(videos)
    // Words list what Telegram found, whatever the chat's filters say: a filter would hide the very thing looked for.
    const shelf = r.shelfView(
        videos,
        view.sort,
        query ? 'All' : (view.filter ?? 'All'),
        query ? null : (view.facets ?? '').slice(0, 200),
        view.minBytes,
        view.maxBytes,
        view.watched,
        view.started,
        lastPlayed.ids,
        lastPlayed.times,
        Math.floor(Date.now() / 1000),
        ...genresOf(videos),
    )
    let tiles = tilesOf(shelf, s.items, view, { r, videoOf: (id) => s.videos.get(id) ?? s.hits.get(id) })
    if (query) {
        const texts = tiles.map((t) => {
            if (t.kind === 'show') return t.title
            const v = s.videos.get(videoId(t.item)) ?? s.hits.get(videoId(t.item))
            return `${t.title} ${v?.fileName ?? ''} ${v?.caption ?? ''}`
        })
        // Ranked against the words, then what Telegram found by them in text that is not kept.
        const trusted = s.searches.get(query.toLowerCase())?.trusted
        const byKey = new Map(shelf.tiles.map((t) => [t.key, t]))
        const order = keptOrder(r.rank(texts, query), tiles.length, (i) => tileIds(byKey.get(tiles[i].key)!).some((id) => trusted?.has(id)))
        tiles = order.map((i) => tiles[i])
    }
    const page: ChatPage = {
        title: s.title,
        self: s.self,
        photo: s.photo,
        tiles,
        hiddenBySize: shelf.hiddenBySize,
        total: shelf.total,
        hiddenByFilter: shelf.hiddenByFilter,
        unknown: shelf.unknown,
        languages: shelf.languages.slice(0, 40),
        years: shelf.years,
        genres: choicesOf(r, shelf.genres),
        loaded: query ? s.videos.size : videos.length,
        lengths: { videos: shelf.videos, seconds: shelf.seconds, unlengthed: shelf.unlengthed },
        done: query ? searchDone(s, query) : done(s),
        ...(!query && readPast(s.feeds, r.addedSince(view.facets ?? '', Math.floor(Date.now() / 1000))) ? { ended: true } : {}),
        archives: [...s.archives.entries()].sort((a, b) => b[0] - a[0]).map(([, row]) => row),
        selfDestructing: s.selfDestructing,
        protected: s.protected,
        sponsored: s.sponsored,
        sponsoredBetween: s.sponsoredBetween,
        ...(s.topic ? { topic: s.topic } : {}),
    }
    s.kept = { version: s.version, view: key, page }
    return page
}

const opening = new Map<number | string, Promise<ChatState>>()

/** A chat read again from its newest message; a second open or Refresh while one runs waits for it. */
function fresh(tg: TelegramClient, chatId: number, topic = 0): Promise<ChatState> {
    const key = topic ? `${chatId}:${topic}` : chatId
    let p = opening.get(key)
    if (!p) {
        p = (async () => {
            const s = await openState(tg, chatId, topic)
            const [, ads] = await Promise.all([loadPage(tg, s), s.channel && !topic ? loadSponsored(tg, chatId) : null])
            if (ads) {
                s.sponsored = ads.items
                s.sponsoredBetween = ads.between
            }
            return s
        })().finally(() => opening.delete(key))
        opening.set(key, p)
    }
    return p
}

let rulesNow: Awaited<ReturnType<typeof rules>> | null = null

/**
 * A chat's grid. `open` loads its first page if it has none yet, `more` the next one, `refresh`
 * starts over from Telegram, `view` only arranges again (another order, size limits or words).
 */
export async function chatPage(tg: TelegramClient, chatId: number, view: ChatView, mode: 'open' | 'more' | 'refresh' | 'view' | 'later', signal?: AbortSignal): Promise<ChatPage> {
    rulesNow = await rules()
    // A topic of a forum chat (the apps' topic tab): its own state, read through the topic's thread.
    const topic = Number.isSafeInteger(view.topic) && view.topic! > 0 ? view.topic! : 0
    const topicKey = `${chatId}:${topic}`
    let s = mode === 'refresh' ? undefined : topic ? topicChats.get(topicKey) : chats.get(chatId)
    const opened = !s
    if (!s) s = await fresh(tg, chatId, topic)
    const query = view.query.trim()
    const st = s
    if (query && mode === 'later') {
        // The release spellings asked after the first answer (searchChat): their cards join it once they are in.
        const later = st.searches.get(query.toLowerCase())?.later
        if (later) await later
    } else if (query && mode !== 'more') {
        // Words: Telegram's search of the whole chat, not only the pages loaded so far.
        await searchChat(tg, st, query)
    } else if (query && mode === 'more' && !(st.searches.get(query.toLowerCase())?.done ?? false)) {
        await searchChat(tg, st, query)
    } else if (mode === 'more' && !opened && !done(st)) {
        // Past Telegram's answer the chat's own pages go on, matched here: the release names its search cannot see.
        await load(st, () => loadPage(tg, st))
    } else if (st.loading) await st.loading
    // Most recently used last, so the oldest is the one let go.
    if (topic) {
        topicChats.delete(topicKey)
        topicChats.set(topicKey, s)
        while (topicChats.size > KEEP_TOPIC_CHATS) topicChats.delete(topicChats.keys().next().value!)
    } else {
        chats.delete(chatId)
        chats.set(chatId, s)
        while (chats.size > KEEP_CHATS) chats.delete(chats.keys().next().value!)
    }
    const arranged = arrangedFor(signal, () => arrange(s!, view))
    // Not part of the kept page: a wait's seconds run down.
    const missing = query ? undefined : missingOf(s.feeds)
    if (query && s.searches.get(query.toLowerCase())?.later) return { ...arranged, spellingsPending: true }
    return missing ? { ...arranged, missing } : arranged
}

/** Home's chats, read from their newest message and kept a few minutes; an opened chat's own state is reused. */
const homeStates = new Map<number, ChatState>()
const HOME_KEEP_MS = 3 * 60_000

/** A chat's newest videos for Home: what its first page brought, and whether that was all of it. */
export async function newestOf(tg: TelegramClient, chatId: number): Promise<{ videos: Video[]; items: Map<string, VideoItem>; complete: boolean }> {
    let s = chats.get(chatId) ?? homeStates.get(chatId)
    if (!s || Date.now() - s.time > HOME_KEEP_MS) {
        s = await fresh(tg, chatId)
        homeStates.set(chatId, s)
        for (const [id, held] of homeStates) if (Date.now() - held.time > HOME_KEEP_MS) homeStates.delete(id)
    } else if (s.loading) await s.loading
    // An old video found ahead of the pages would date the chat as read back to it, which weakens the holdback of issue 44.
    const videos = [...s.videos.values()].filter((v) => done(s) || !s.found.has(v.id))
    return { videos, items: s.items, complete: done(s) }
}

// Search across chats, within the size limits

/** Kept for two minutes, so a change of size limits arranges again without asking Telegram. */
const searches = new Map<string, { time: number; signal?: AbortSignal; messages: Promise<Message[]>; slow: number; spelled: Promise<Message[]> | null; follow?: (run: SearchRun, progress: SearchProgress) => Promise<Message[]>; flooded: () => unknown }>()

/** Holds back the requests of a given up search, and all of them while a flood wait runs (searchGate.ts). */
export const searchGate = createSearchGate()
/** Each search's answered requests, kept as long as its result, so a run cut short asks only what is missing. */
const answeredRequests = new Map<string, { time: number; map: Map<string, unknown> }>()

function answeredFor(key: string): Map<string, unknown> {
    for (const [k, v] of answeredRequests) if (Date.now() - v.time > 120_000) answeredRequests.delete(k)
    let held = answeredRequests.get(key)
    if (!held) answeredRequests.set(key, (held = { time: Date.now(), map: new Map() }))
    return held.map
}

type Filter = typeof VIDEO_FILTER | typeof DOC_FILTER | typeof PHOTO_FILTER
/** Telegram has no one filter for videos and video files: a chat is searched without one, and what is no video drops out. */
const ANY_FILTER = { _: 'inputMessagesFilterEmpty' } as const
/** What each chat answered for some words. */
const followed = createFollow<Message>()

/** A search of one chat (`chatId`) or across the account (null), through `run` where one is given. */
function ask(tg: TelegramClient, run: SearchRun | null, chatId: number | null, query: string, filter: Filter | typeof ANY_FILTER, limit: number): Promise<Message[]> {
    const request = async () => (chatId === null ? await tg.searchGlobal({ query, filter: filter as Filter, limit }) : await tg.searchMessages({ chatId, query, filter, limit })) as Message[]
    if (!run) return request()
    // Refused for a flood wait: what the other requests found still stands, and the run says it was cut short.
    return run.send(JSON.stringify([chatId, query, filter._, limit]), request).catch((e: unknown) => {
        if (floodSeconds(e)) return []
        throw e
    })
}

/** Added chats searched side by side, as the apps' CHATS_AT_ONCE: more at once is what Telegram tells to slow down. */
const ADDED_AT_ONCE = 3
/** Telegram's most in one page of its search across the account. */
const ACROSS_LIMIT = 100
/** Chats a search with words asks by themselves (one request each), of those the search across the account showed nothing of. */
const CHATS_ASKED = 30
/** Requests a search that found nothing anywhere may spend on other spellings, chat by chat. */
const SPELLED_BUDGET = 24
/** Messages after which a search of the added chats stops reading further chats: enough to fill the page, however many were chosen. */
const ADDED_ENOUGH = 400

/**
 * The newest videos and files of the viewer's added chats (HX62) for Home's listing (no words), each
 * chat read on its own, a few at a time. A chat that refuses is skipped and the rest are listed; when
 * every chat refuses the listing fails. Words are searched across the account first ([across]).
 */
async function inAddedChats(tg: TelegramClient, chats: readonly number[], progress: SearchProgress = {}): Promise<{ messages: Message[]; slow: number }> {
    const read = await streamAddedChats(
        chats,
        async (chatId) => (await Promise.all([ask(tg, null, chatId, '', VIDEO_FILTER, 60), ask(tg, null, chatId, '', DOC_FILTER, 60)])).flat(),
        {
            atOnce: ADDED_AT_ONCE,
            enough: (got) => got.reduce((n, m) => n + m.length, 0) >= ADDED_ENOUGH,
            onProgress: progress.onProgress,
            signal: progress.signal,
        },
    )
    if (read.failed > 0 && read.answered === 0 && read.slow === 0) throw read.firstError
    return { messages: read.answers.flat(), slow: read.slow }
}

/** What a search tells the page while it reads the added chats one by one, and what stops it. */
export interface SearchProgress {
    onProgress?: (read: number, total: number) => void
    signal?: AbortSignal
}

/**
 * The newest videos across every chat for [query] (all of them for a blank one), through the
 * rules, with their items. `added` leaves out chats not in the viewer's choice (HX27), null for
 * every chat. `pending`: the release spellings are still to be asked, by a second call with
 * `withSpellings` (see spelled.ts).
 */
export async function across(
    tg: TelegramClient,
    query: string,
    added: Set<number> | null = null,
    everyChat = false,
    progress: SearchProgress = {},
    withSpellings = false,
): Promise<{ videos: Video[]; items: Map<string, VideoItem>; slow: number; pending: boolean; floodWait: number }> {
    const r = await rules()
    // The viewer's added chats are read one by one; every chat (nothing added, or the one-off "Search my other chats") in one search across the account.
    const own = added && !everyChat ? added : null
    const key = `${own ? [...own].join() : '*'}\n${query}`
    let hit = searches.get(key)
    // A read given up part way is not waited on again: the same words start over, from the requests already answered.
    if (!hit || hit.signal?.aborted || Date.now() - hit.time > 120_000) {
        // Blank words are Home's listing of everything: not a search the viewer is typing, sent as before.
        const run = query ? searchGate.run(answeredFor(key), progress.signal) : null
        const limit = query ? 60 : 100
        let slow = 0
        const answers = (messages: Message[]) =>
            r.rank(
                messages.flatMap((m) => {
                    const raw = rawOf(m, chatProtects(m))
                    if (raw) return [`${raw.fileName ?? ''} ${raw.caption ?? ''}`]
                    return m.media?.type === 'photo' ? [m.text] : []
                }),
                query,
            ).length > 0
        const spellings = query ? r.chatSearchSpellings(query).slice(0, SPELLINGS_MAX) : ['']
        // Telegram matches whole words and `Resident.Evil.2021.mkv` is one word to it: a query that
        // answers nothing is asked again as release names spell it, the page held to the typed words.
        // The added chats take every spelling in one read, chat by chat ([inAddedChats]).
        const across = (spelling: string, most: number) =>
            Promise.all([
                ask(tg, run, null, spelling, VIDEO_FILTER, most),
                ask(tg, run, null, spelling, DOC_FILTER, most),
                // A photo whose caption names the title leads to its album's videos; beside a query
                // only, and a failure of this search leaves the others' answer standing.
                spelling ? ask(tg, run, null, spelling, PHOTO_FILTER, ALBUM_READS).catch(() => []) : Promise.resolve([]),
            ])
        // What was found, with the albums its hits sit in.
        const gather = (...found: Message[][]): Promise<Message[]> =>
            Promise.resolve(found).then(async ([a = [], b = [], c = []]) => {
                // The added chats' photo hits come with their other finds; across the account, on their own.
                const both = [...a, ...b] as Message[]
                const found = both.filter((m) => m.media?.type !== 'photo')
                const photoHits = [...both.filter((m) => m.media?.type === 'photo'), ...c] as Message[]
                // One read of each hit's album, six a page: the search is kept two minutes, so it is read once.
                progress.signal?.throwIfAborted()
                const neighbours = query ? await albumNeighbours(tg, photoHits, found) : []
                // Of a video hit's album only the photo is wanted (its caption and picture); the other
                // videos are listed when a photo hit named the album, as the answer to the words.
                const named = new Set(photoHits.filter((m) => m.groupedId).map((m) => `${m.chat?.id}:${m.groupedId!.toString()}`))
                const kept = neighbours.filter((m) => m.media?.type === 'photo' || named.has(`${m.chat?.id}:${m.groupedId?.toString()}`))
                return [...found, ...photoHits, ...kept]
            })
        const tries = spellings.length ? spellings : [query]
        // The ticked chats `shown` has nothing of, each asked once as typed. Only when that and the
        // search across the account found nothing at all are they asked the release spellings too.
        const chatByChat = async (shown: Message[], asked: SearchRun | null, told: SearchProgress): Promise<Message[]> => {
            const chats = unheard(own!, shown.map((m) => m.chat?.id), CHATS_ASKED)
            const round = (words: string, of: readonly number[]) =>
                followed.chats(of, words, (chatId) => ask(tg, asked, chatId, words, ANY_FILTER, ACROSS_LIMIT), {
                    waiting: () => !!asked?.flooded() || searchGate.left() > 0,
                    signal: told.signal,
                    onProgress: told.onProgress,
                })
            let got = await round(tries[0], chats)
            let spare = SPELLED_BUDGET
            for (const words of shown.length || answers(got.messages) ? [] : tries.slice(1)) {
                const some = chats.slice(0, spare)
                if (!some.length) break
                spare -= some.length
                const more = await round(words, some)
                got = { messages: [...got.messages, ...more.messages], slow: got.slow + more.slow }
                if (answers(got.messages)) break
            }
            slow = got.slow
            // An answer short of some chats is not kept.
            if (slow > 0 || asked?.flooded()) searches.delete(key)
            return gather(got.messages.filter((m) => m.media))
        }
        // Every chat: one spelling across the account.
        const everywhere = async (spelling: string) => gather(...(await across(spelling, limit)))
        let follow: NonNullable<typeof hit>['follow']
        const made: NonNullable<typeof hit> = {
            time: Date.now(),
            signal: progress.signal,
            flooded: () => run?.flooded(),
            get follow() {
                return follow
            },
            // Read once the messages are in: the chats of this read that were slow.
            get slow() {
                return slow
            },
            messages: (async () => {
                // The added chats. With words, what one search across the account finds in them is listed at
                // once and their own searches follow in the second call; with nothing to list they are asked now.
                // Chats that were slow are said on the page, and such an answer is not kept.
                if (own) {
                    if (!query) {
                        const got = await inAddedChats(tg, [...own], progress)
                        slow = got.slow
                        if (slow > 0) searches.delete(key)
                        return gather(got.messages)
                    }
                    // A failure here leaves the chats' own searches to answer, or to fail.
                    const found = await across(tries[0], ACROSS_LIMIT).catch((): Message[][] => [])
                    const shown = await gather(...found.map((list) => list.filter((m) => own.has(m.chat?.id))))
                    if (run?.flooded()) searches.delete(key)
                    if (!shown.length) return chatByChat([], run, progress)
                    follow = (asked, told) => chatByChat(shown, asked, told)
                    return shown
                }
                let first: Message[] | null = null
                for (const spelling of tries) {
                    const messages = await everywhere(spelling)
                    first ??= messages
                    // Cut short by a flood wait: not kept, and no further spelling is tried.
                    if (run?.flooded()) searches.delete(key)
                    if (!query || answers(messages)) return messages
                    if (run?.flooded()) break
                }
                return first ?? []
            })(),
            spelled: null,
        }
        made.messages.catch(() => searches.get(key) === made && searches.delete(key))
        searches.set(key, (hit = made))
        for (const [k, v] of searches) if (Date.now() - v.time > 120_000) searches.delete(k)
    }
    const held = hit
    await held.messages
    const releaseSpellings = query && !held.flooded() ? r.chatSearchReleaseSpellings(query) : []
    // The release spellings ("harbour.notes", "harbour_notes", HX98) after the first answer: a second
    // call (`withSpellings`) asks them, so the words' answer is on screen without waiting for them.
    let refused: unknown = null
    const spell = () => {
        const run = searchGate.run(answeredFor(key), progress.signal)
        return Promise.all([
            held.flooded() ? [] : (held.follow?.(run, { signal: progress.signal }) ?? []),
            spelledAcross(tg, r, query, releaseSpellings, own, query ? 60 : 100, run, progress.signal),
        ]).then(
            ([asked, spelled]) => {
                const found = [...asked, ...spelled]
                // Short of some: listed this once, asked again next time.
                refused = run.flooded()
                if (refused) held.spelled = null
                return found
            },
            (e: unknown) => {
                held.spelled = null
                throw e
            },
        )
    }
    const { messages, pending } = await firstThenSpelled({
        first: held.messages,
        spelled: () => (held.spelled ??= spell()),
        spellings: releaseSpellings.length + (held.follow && !held.flooded() ? 1 : 0),
        withSpellings,
        key: messageKey,
    })
    const byId = new Map<string, Message>()
    const raws = []
    const inChats = messages.filter((msg) => !own || own.has(msg.chat?.id))
    const { photos, byAlbum } = photosAmong(inChats)
    for (const msg of inChats) {
        const raw = rawOf(msg, chatProtects(msg))
        if (!raw) continue
        byId.set(videoId(raw), msg)
        raws.push(raw)
    }
    const videos: Video[] = []
    const items = new Map<string, VideoItem>()
    for (const v of r.screenAlbums(raws, photos).videos) {
        const item = itemOf(byId.get(v.id)!, v.title, r.posterAsk(v), r.continueTitle(v), v.albumPhoto && v.albumId ? byAlbum.get(v.albumId) : null, r.tileTag(v))
        if (!item || items.has(v.id)) continue
        items.set(v.id, item)
        videos.push(v)
    }
    await readPieceHeads(tg, r, videos)
    const flooded = held.flooded() || refused
    // Nothing at all to list: the wait is the whole answer, not "Nothing found".
    if (flooded && !videos.length) throw flooded
    return { videos, items, slow: held.slow, pending, floodWait: flooded ? Math.max(1, searchGate.left()) : 0 }
}

const messageKey = (m: Message) => `${m.chat?.id}:${m.id}`

/**
 * The first page of each release spelling of `query` across the chats (every chat, or `own`), each
 * hit kept only when its own name or caption has the words (a spelling is looser than they are), with
 * the photos of the albums they sit in. A failure of one spelling leaves the rest standing.
 */
async function spelledAcross(
    tg: TelegramClient,
    r: Awaited<ReturnType<typeof rules>>,
    query: string,
    spellings: string[],
    own: Set<number> | null,
    limit: number,
    run: SearchRun,
    signal?: AbortSignal,
): Promise<Message[]> {
    const answers = await Promise.all(
        spellings.map((spelling) =>
            Promise.all([ask(tg, run, null, spelling, VIDEO_FILTER, own ? ACROSS_LIMIT : limit), ask(tg, run, null, spelling, DOC_FILTER, own ? ACROSS_LIMIT : limit)])
                .then(([v, d]) => [...v, ...d].filter((m) => !own || own.has(m.chat?.id)))
                .catch(() => [] as Message[]),
        ),
    )
    // Given up, so not to be kept: asked again later, from what did answer.
    signal?.throwIfAborted()
    const found = answers.flat().filter((msg) => {
        const name = mediaOf(msg)?.fileName ?? ''
        return r.chatSearchMatches(`${name} ${msg.text ?? ''}`, query)
    })
    // Of a video hit's album only the photo is wanted (its caption and picture).
    const neighbours = found.length ? await albumNeighbours(tg, [], found).catch(() => [] as Message[]) : []
    return [...found, ...neighbours.filter((m) => m.media?.type === 'photo')]
}

/**
 * A named list's cards (HX43), from the videos the page keeps (nothing is asked of Telegram):
 * grouped into shows, copies and pieces as a chat's grid is, a show saved whole as one card, each
 * card where its first line stands, in the order the lines were added.
 */
export async function listTiles(lines: { item: VideoItem; show?: string }[]): Promise<Tile[]> {
    const r = await rules()
    const videos: Video[] = []
    const items = new Map<string, VideoItem>()
    const order = new Map<string, number>()
    const out: { at: number; tile: Tile }[] = []
    lines.slice(0, 20_000).forEach((line, at) => {
        const item = line.item
        if (!item || typeof item.chatId !== 'number' || typeof item.messageId !== 'number') return
        if (line.show) {
            out.push({ at, tile: { key: `show-${item.chatId}-${line.show}`, kind: 'show', title: item.title, item, seasons: 0, episodes: 0, copies: 0, versions: 1, parts: 0, pieces: 0, extra: null } })
            return
        }
        const v = r.video({
            chatId: item.chatId, messageId: item.messageId, kind: 'video', fileName: item.fileName ?? item.title, mimeType: null, caption: null,
            size: item.size ?? 0, duration: item.duration ?? 0, width: 0, height: 0, date: Math.floor((item.date ?? 0) / 1000), topicId: 0, albumId: null,
            canBeSaved: item.canBeSaved !== false, selfDestructs: false, withheld: false,
        })
        if (!v || items.has(v.id)) return
        items.set(v.id, item)
        order.set(v.id, at)
        videos.push(v)
    })
    const shelf = r.shelf(videos, 'Newest', 0, r.sizeLimits().ceiling, [], [])
    for (const tile of tilesOf(shelf, items, { watched: [], started: [] })) {
        out.push({ at: order.get(`${tile.item.chatId}:${tile.item.messageId}`) ?? Number.MAX_SAFE_INTEGER, tile })
    }
    return out.sort((a, b) => a.at - b.at).map((o) => o.tile)
}

/**
 * Videos across every chat within the size limits, grouped into shows, copies and pieces as a chat's
 * are, newest first. `spellingsPending` asks for a second call with `withSpellings` (the large
 * release-named files, HX98), made by the page once the first answer is on screen.
 */
export async function searchAll(tg: TelegramClient, query: string, view: ListView, everyChat = false, progress: SearchProgress = {}, withSpellings = false): Promise<Found> {
    const r = await rules()
    const added = addedSetOf(view)
    const { videos, items, slow, pending, floodWait } = await across(tg, query, added, everyChat, progress, withSpellings)
    const shelf = r.shelf(videos, 'Newest', view.minBytes, view.maxBytes, view.watched, view.started)
    const tiles = tilesOf(shelf, items, view, { r, videoOf: lookup(videos) })
    return { tiles, hiddenBySize: shelf.hiddenBySize, ...tally(tiles), addedOnly: !!added, slowChats: slow, ...(pending ? { spellingsPending: true } : {}), ...(floodWait ? { floodWait } : {}) }
}

// Genres of the viewer's videos (DSC): the page reads them from the poster answers it keeps (never
// asked for here), and the rules turn them into bits. Held in memory only.
const genreOf = new Map<string, number>()
const GENRES_MAX = 20_000
let genreEpoch = 0

/** The page's genres for some videos, or null to drop every one (Posters and details off). True when anything changed. */
export async function noteGenres(rows: GenreRow[] | null): Promise<boolean> {
    const r = await rules()
    let changed = false
    if (rows === null) {
        changed = genreOf.size > 0
        genreOf.clear()
    }
    for (const row of rows?.slice(0, GENRES_MAX) ?? []) {
        const mask = r.genreMaskOfTmdb(row.ids) | r.genreMaskOfNames(row.names)
        if ((genreOf.get(row.id) ?? 0) === mask) continue
        changed = true
        if (mask) genreOf.set(row.id, mask)
        else genreOf.delete(row.id)
    }
    while (genreOf.size > GENRES_MAX) genreOf.delete(genreOf.keys().next().value!)
    if (changed) genreEpoch++
    return changed
}

/** shelfView's two genre lists over `videos`: the ids with a known genre, and beside each its mask. */
function genresOf(videos: Video[]): [string[], number[]] {
    const ids = videos.map((v) => v.id).filter((id) => genreOf.has(id))
    return [ids, ids.map((id) => genreOf.get(id)!)]
}

function choicesOf(r: Rules, bits: number[]): GenreChoice[] {
    const keys = r.genreKeys()
    return bits.map((bit) => ({ bit, key: keys[bit] }))
}

/**
 * Every video this session has listed, across chats, or one chat's (`chatId`): from the chat pages,
 * the topics and Home's rows. Nothing is asked of Telegram and nothing is kept: a reload starts
 * empty. Chats not added are left out at each ask (an opened chat's own list is its own).
 */
function listed(added: Set<number> | null, chatId: number | null): { videos: Map<string, Video>; items: Map<string, VideoItem> } {
    const videos = new Map<string, Video>()
    const items = new Map<string, VideoItem>()
    for (const s of [...chats.values(), ...topicChats.values(), ...homeStates.values()]) {
        if (chatId !== null && s.id !== chatId) continue
        for (const [id, v] of s.videos) {
            const item = s.items.get(id)
            if (!item || (chatId === null && added && !added.has(item.chatId))) continue
            videos.set(id, v)
            items.set(id, item)
        }
    }
    return { videos, items }
}

/** Cards asked of the library for Home's Unwatched row, before the rules cut them to a row. */
const UNWATCHED_POOL = 60

/**
 * Videos nobody has started, newest first, one per show and never 18+, for Home's Unwatched row
 * (core HomeRow.Unwatched): those listed this session and Home's own [more]. Their items are put
 * into [into], for the row's cards.
 */
export function unwatchedVideos(r: Rules, view: ListView, more: Video[], into: Map<string, VideoItem>): Video[] {
    const added = addedSetOf(view)
    const { videos, items } = listed(added, null)
    for (const v of more) {
        const item = into.get(v.id)
        if (!item || (added && !added.has(item.chatId))) continue
        videos.set(v.id, v)
        items.set(v.id, item)
    }
    const pool = [...videos.values()]
    const shelf = r.shelfView(pool, 'Newest', 'Unwatched', '', 0, r.sizeLimits().ceiling, view.watched, view.started, [], [], Math.floor(Date.now() / 1000))
    return tilesOf(shelf, items, view)
        .filter((tile) => !tile.item.sensitive)
        .slice(0, UNWATCHED_POOL)
        .flatMap((tile) => {
            const id = videoId(tile.item)
            const video = videos.get(id)
            if (!video) return []
            into.set(id, items.get(id)!)
            return [video]
        })
}

/** The videos whose genres the page may look up in the answers it keeps. */
export function libraryItems(view: Pick<ListView, 'added'>, chatId: number | null): VideoItem[] {
    return [...listed(addedSetOf(view), chatId).items.values()]
}

/**
 * "Your videos" on Search (discovery-2026-12-22): every video listed this session ([listed]),
 * through the chat's own pipeline (shelfView), newest first. [known] counts every video before
 * the chips.
 */
export async function browse(tg: TelegramClient, view: ListView, unwatched: boolean, facets: string): Promise<Browsed> {
    const r = await rules()
    const { videos, items } = listed(addedSetOf(view), null)
    const pool = [...videos.values()]
    const genres = genresOf(pool)
    const shelf = r.shelfView(pool, 'Newest', unwatched ? 'Unwatched' : 'All', facets.slice(0, 200), 0, r.sizeLimits().ceiling, view.watched, view.started, [], [], Math.floor(Date.now() / 1000), ...genres)
    const tiles = tilesOf(shelf, items, view, { r, videoOf: lookup(pool) })
    // Unwatched never offers a deleted video: its first cards are asked for, then arranged again without the gone ones.
    if (unwatched && (await goneAmong(tg, tiles.slice(0, 100).map((tile) => tile.item))).size) return browse(tg, view, unwatched, facets)
    return {
        tiles,
        known: pool.length,
        min: r.libraryMinKnown(),
        languages: shelf.languages.slice(0, 40),
        years: shelf.years,
        genres: choicesOf(r, shelf.genres),
        withGenre: genres[0].length,
    }
}

// The chats the viewer added (HX27): a rough video count, without reading or screening any of
// them, three chats at a time so the picker never floods Telegram (tg/counts.ts holds the budget: kept for a
// while, never for a failure, a flood wait waited out once and then refused), as the apps' ChatVideoCount does.

/** A chat's rough video count: the two filters' totals Telegram's search already carries, summed. */
async function oneVideoCount(tg: TelegramClient, chatId: number): Promise<number> {
    const [videos, docs] = await Promise.all([
        tg.searchMessages({ chatId, filter: VIDEO_FILTER, limit: 1 }),
        tg.searchMessages({ chatId, filter: DOC_FILTER, limit: 1 }),
    ])
    return videos.total + docs.total
}

let counterClient: TelegramClient | null = null
const videoCounter = createVideoCounter((id) => oneVideoCount(counterClient!, id))

/** `chatIds`' rough video counts, by id; -1 for one Telegram could not answer, -2 once it refused (a flood wait). */
export function videoCounts(tg: TelegramClient, chatIds: readonly number[], signal?: AbortSignal): Promise<Record<number, number>> {
    counterClient = tg
    return videoCounter.counts(chatIds, signal)
}

// The watch page

/** A chat's state for the watch page: the opened chat's, Home's, else its first page read now. */
async function stateFor(tg: TelegramClient, chatId: number): Promise<ChatState> {
    let s = chats.get(chatId) ?? homeStates.get(chatId)
    if (!s) {
        s = await fresh(tg, chatId)
        chats.set(chatId, s)
        while (chats.size > KEEP_CHATS) chats.delete(chats.keys().next().value!)
    } else if (s.loading) await s.loading
    return s
}

/** A message beyond the pages read so far (opened by its address), added through the rules; null when it is gone or not a video. */
async function addMessage(tg: TelegramClient, s: ChatState, messageId: number): Promise<Video | null> {
    const r = await rules()
    const [msg] = (await tg.getMessages(s.id, messageId)) as (Message | null)[]
    const raw = msg && rawOf(msg, s.protected)
    if (!msg || !raw) return null
    const [v] = r.screen([raw]).videos
    const item = v && itemOf(msg, v.title, r.posterAsk(v), r.continueTitle(v), undefined, r.tileTag(v))
    if (!v || !item) return null
    if (!done(s)) s.found.add(v.id)
    s.videos.set(v.id, v)
    s.items.set(v.id, item)
    s.version++
    return v
}

/** Pages of a chat read further to find the rest of a set of pieces that has a gap, before it counts as missing. */
const MORE_PAGES = 4

/**
 * The item for one message of a video cut into pieces (or a split ZIP), with every piece of it in
 * the chat: for a player opened on one message (Continue watching, an address) that was not handed
 * the set. A gap in the numbers reads a few more pages of the chat first, as the apps' lookUp
 * does. Null when the message is not one piece of a set.
 */
export async function joinedFor(tg: TelegramClient, chatId: number, messageId: number): Promise<VideoItem | null> {
    const r = await rules()
    rulesNow = r
    const s = await stateFor(tg, chatId)
    const id = `${chatId}:${messageId}`
    if (!s.videos.get(id) && !(await addMessage(tg, s, messageId))) return null
    for (let round = 0; ; round++) {
        const shelf = r.shelf([...s.videos.values()], 'Newest', 0, r.sizeLimits().ceiling, [], [])
        const tile = shelf.tiles.find((t) => t.kind === 'file' && t.pieces.includes(id))
        const own = s.items.get(id)
        if (!tile || !own) return cutRarSet(tg, s, id)
        if (!tile.piecesFirstMissing || done(s) || round >= MORE_PAGES) return joinedItem(tile, own, s.items)
        await load(s, () => loadPage(tg, s))
    }
}

/** A RAR whose name Telegram may have cut the part number out of (core's SplitPieces.maybeCutRar). */
const CUT_RAR = /^.{56,}\.rar$/i

/**
 * The item for one file of a RAR set of one cut name, its parts numbered by their own headers
 * (core's SplitPieces.provenSet), never by their place in the chat. Null when fewer than two prove
 * a number, this one among them, or two sizes claim one number.
 */
async function cutRarSet(tg: TelegramClient, s: ChatState, id: string): Promise<VideoItem | null> {
    const asked = s.videos.get(id)
    const own = s.items.get(id)
    const name = asked?.fileName.trim()
    if (!asked || !own || !name || !CUT_RAR.test(name) || /[._ -]part\s?\d+\.rar$/i.test(name)) return null
    // The message behind each file, fetched once; a failure ends the lookup (cutSet).
    const messages = new Map<string, Message | null>()
    const byNumber = await cutSet(
        { id, size: asked.size },
        {
            files: () => [...s.videos.values()].filter((v) => v.fileName.trim().toLowerCase() === name.toLowerCase() && s.items.has(v.id)).map((v) => ({ id: v.id, size: v.size })),
            done: () => done(s),
            more: () => load(s, () => loadPage(tg, s)),
            head: async (file) => {
                if (!messages.has(file.id)) {
                    const [msg] = (await tg.getMessages(s.id, s.videos.get(file.id)!.messageId)) as (Message | null)[]
                    messages.set(file.id, msg)
                }
                const msg = messages.get(file.id)
                if (!msg?.media || msg.media.type !== 'document') return null
                return tg.downloadAsBuffer(msg.media, { limit: 4096 }).catch(() => null)
            },
        },
    )
    if (!byNumber) return null
    const numbers = [...byNumber.keys()].sort((a, b) => a - b)
    const total = numbers[numbers.length - 1]
    // From part 1 up to the first gap plays.
    let playable = 0
    while (byNumber.has(playable + 1)) playable++
    const files = Array.from({ length: playable }, (_, i) => s.items.get(byNumber.get(i + 1)!.id)!)
    return {
        ...own,
        fileName: `${name.slice(0, -4)}.part${numbers[0]}.rar`,
        size: [...byNumber.values()].reduce((n, p) => n + Math.max(0, p.size), 0),
        joined: { files: files.map((p) => ({ key: p.key, size: p.size })), total, firstMissing: playable < total ? playable + 1 : 0 },
    }
}

/**
 * The cards either side of a video in the chat's grid, in the order the grid is sorted in (the apps'
 * ChatOrder, here the grid itself): size limits skip a card as they hide it, and when the video is the
 * last card loaded and the chat has more pages, the next page is read (up to MORE_PAGES) before saying
 * there is no next one. Null for a video that is no card of its own (another copy of one).
 */
async function chatOrderAround(tg: TelegramClient, s: ChatState, view: ChatView, id: string): Promise<{ previous: VideoItem | null; next: VideoItem | null } | null> {
    for (let round = 0; ; round++) {
        const order = { ...view, query: '', chatOrder: undefined }
        let tiles = arrange(s, order).tiles
        let at = tiles.findIndex((tile) => videoId(tile.item) === id)
        // One found past the pages (a show page, an address) has its neighbours among everything held.
        if (at < 0) {
            tiles = arrange(s, order, true).tiles
            at = tiles.findIndex((tile) => videoId(tile.item) === id)
        }
        if (at < 0) return null
        if (at < tiles.length - 1 || done(s) || round >= MORE_PAGES) return { previous: tiles[at - 1]?.item ?? null, next: tiles[at + 1]?.item ?? null }
        try {
            await load(s, () => loadPage(tg, s))
        } catch {
            // The chat could not be asked: what is loaded is the answer.
            return { previous: tiles[at - 1]?.item ?? null, next: null }
        }
    }
}

const watchKept = new Map<string, { version: number; view: string; info: WatchInfo }>()

/** Bumped by each [readOnForNext] and by [stopReadOn]: an older one asks nothing more. */
let readOnTurn = 0

export function stopReadOn() {
    readOnTurn++
}

/**
 * For the watch page only: reads on for an episode whose next one is not loaded ([readOn]). True when
 * videos came in, so [watchInfo] has something new to say.
 */
export async function readOnForNext(tg: TelegramClient, chatId: number, messageId: number): Promise<boolean> {
    const turn = ++readOnTurn
    const r = await rules()
    rulesNow = r
    const s = await stateFor(tg, chatId)
    const current = s.videos.get(`${chatId}:${messageId}`)
    if (!current || done(s)) return false
    const before = s.videos.size
    await readOn(
        r,
        current,
        {
            videos: () => [...s.videos.values()],
            search: async (query) => {
                const answers = await Promise.all(
                    [VIDEO_FILTER, DOC_FILTER].map((filter) => tg.searchMessages({ chatId, query, filter, limit: PAGE, ...threadOf(s) })),
                )
                const had = s.videos.size
                absorbAhead(r, s, answers.flat() as Message[])
                await readPieceHeads(tg, r, [...s.videos.values()])
                if (s.videos.size !== had) s.version++
            },
            more: async () => {
                if (done(s)) return false
                await load(s, () => loadPage(tg, s))
                return true
            },
            open: () => turn === readOnTurn,
        },
        MORE_PAGES,
    )
    return s.videos.size !== before
}

/** Bumped by each [fillShowFor] and by [stopFillShow]; apart from the player's, which a closing video page must not end. */
let fillTurn = 0

export function stopFillShow() {
    fillTurn++
}

/** Pages [fillShowFor] reads at most for one show, of each kind: a browser meets flood waits sooner than the apps. */
const FILL_PAGES = 10

/**
 * For the video page: the chat searched for an episode's show ([fillShow]), so the seasons list more
 * than the pages loaded hold. `added` when [watchInfo] has something new to say.
 */
export async function fillShowFor(tg: TelegramClient, chatId: number, messageId: number): Promise<{ added: boolean; failed: boolean }> {
    const turn = ++fillTurn
    const r = await rules()
    rulesNow = r
    const s = await stateFor(tg, chatId)
    const current = s.videos.get(`${chatId}:${messageId}`)
    const show = current && r.steps(current, [...s.videos.values()]).current?.show
    if (!current || !show || done(s) || turn !== fillTurn) return { added: false, failed: false }
    // A show listed from several chats is searched for in one of them: the request total stays one show's.
    if (!claimFill(current.id, chatId)) return { added: false, failed: false }
    let fill = s.fills.get(show)
    if (!fill) {
        const search = (query: string) => {
            let feeds = [VIDEO_FILTER, DOC_FILTER].map((filter) => ({ filter, offset: undefined as number | undefined }))
            return async () => {
                // Through the search's gate: nothing is sent while a flood wait runs, and one refused here holds the others.
                const gate = searchGate.run(new Map())
                const answers = await Promise.all(
                    feeds.map(async (f) => {
                        const res = await gate.send(f.filter._, () => tg.searchMessages({ chatId, query, filter: f.filter, limit: PAGE, offset: f.offset, ...threadOf(s) }))
                        return { filter: f.filter, offset: res.next, messages: res as Message[] }
                    }),
                )
                feeds = answers.filter((a) => a.offset !== undefined && a.messages.length > 0)
                const had = s.videos.size
                absorbAhead(r, s, answers.flatMap((a) => a.messages))
                await readPieceHeads(tg, r, [...s.videos.values()])
                if (s.videos.size !== had) s.version++
                return feeds.length > 0
            }
        }
        s.fills.set(show, (fill = showFill(r, show, search, FILL_PAGES)))
    }
    return fillShow({ videos: () => [...s.videos.values()], open: () => turn === fillTurn }, fill)
}

/**
 * The watch page's parts for one video: its episodes and the ones either side (the app's
 * EpisodeNeighbours, through WebRules' `steps`), or the chat's other cards when it is not an
 * episode. `steps` arranges the whole chat, so the answer is kept until the chat or the view changes.
 */
/** The player's title line for a video (the apps' PlayerTitle); null when the message is gone. */
export async function playerTitle(tg: TelegramClient, chatId: number, messageId: number, showName: string | null, renamed: string | null, matchTitle: string | null, matchYear: number | null): Promise<string | null> {
    const r = await rules()
    const s = await stateFor(tg, chatId)
    const current = s.videos.get(`${chatId}:${messageId}`) ?? (await addMessage(tg, s, messageId))
    return current ? r.playerTitle(current, showName, renamed, matchTitle, matchYear) : null
}

/** "Use the caption" for a video ([captionTitle] of the rules); "" when it has none or the message is gone. */
export async function captionTitle(tg: TelegramClient, chatId: number, messageId: number): Promise<string> {
    const r = await rules()
    const s = await stateFor(tg, chatId)
    const current = s.videos.get(`${chatId}:${messageId}`) ?? (await addMessage(tg, s, messageId))
    return current ? r.captionTitle(current) : ''
}

export async function watchInfo(tg: TelegramClient, chatId: number, messageId: number, view: ChatView): Promise<WatchInfo | null> {
    const r = await rules()
    rulesNow = r
    const s = await stateFor(tg, chatId)
    const id = `${chatId}:${messageId}`
    const current = s.videos.get(id) ?? (await addMessage(tg, s, messageId))
    if (!current) return null
    const added = addedSetOf(view)
    const pool = showPool(s, id, added, (chat) => chats.get(chat) ?? homeStates.get(chat))
    // The group a card across chats counted is part of the answer: a card that counts another one asks again.
    const viewKey = `${copyEpoch}|${pool.key}|${r.wholePartsCount()}|${groupOf(id)?.videos.map((v) => v.id).join(',') ?? ''}|${JSON.stringify(view)}`
    const kept = watchKept.get(id)
    if (kept && kept.version === s.version && kept.view === viewKey) return kept.info
    const steps = r.steps(current, [...pool.videos.values()])
    const series = steps.series
    if (series) joinShow(id, [...series.seasons.flatMap((season) => season.episodes.flatMap((e) => [e.video.id, ...e.copies])), ...series.packs.map((p) => p.video.id)], pool.videos, pool.items)
    const item = (v: Video | null | undefined) => (v ? (pool.items.get(v.id) ?? null) : null)
    const seasons = (steps.series?.seasons ?? []).map((season) => ({
        number: season.number,
        covered: Array.from(season.covered ?? []),
        episodes: season.episodes.flatMap((e) => {
            const it = pool.items.get(e.video.id)
            return it ? [{ code: e.code, name: e.video.id === id ? (steps.current?.name ?? null) : null, item: it, versions: versionsOf(r, pool.videos, pool.items, e) }] : []
        }),
    }))
    // A season, or a span, posted as one file; a season the chat holds only so is a season of the page too.
    const packs = (steps.series?.packs ?? []).flatMap((p) => {
        const it = pool.items.get(p.video.id)
        return it ? [{ season: p.season, seasonEnd: p.seasonEnd > p.season ? p.seasonEnd : null, item: it }] : []
    })
    for (const n of new Set(packs.map((p) => p.season))) {
        if (!seasons.some((season) => season.number === n)) seasons.push({ number: n, covered: [], episodes: [] })
    }
    if (packs.length) seasons.sort((a, b) => a.number - b.number)
    let more: Tile[] = []
    // A film's page lists twelve; the last episode of a show has the end screen's rows to fill (HX107), from more than twelve, as its own show's card is left out there.
    if (!seasons.length || !steps.next) {
        more = arrange(s, { ...view, sort: 'Newest', query: '' })
            .tiles.filter((t) => videoId(t.item) !== id)
            .slice(0, seasons.length ? 40 : 12)
    }
    // One read of the picture for the badge, the copies list and the order (QualityRead, HX38).
    const read = r.qualityRead(current)
    // Every copy of it in the chat, found by the shelf's own grouping (the size limits left open, as the apps' copy list ignores them).
    const wholeShelf = r.shelf([...pool.videos.values()], 'Newest', 0, r.sizeLimits().ceiling, [], [])
    const copyIds = new Set<string>()
    for (const t of wholeShelf.tiles) {
        if (t.kind === 'show') {
            for (const season of t.seasons) for (const e of season.episodes) if (e.video.id === id || e.copies.includes(id)) e.copies.forEach((c) => copyIds.add(c))
        } else if (t.video?.id === id || t.copies.includes(id)) t.copies.forEach((c) => copyIds.add(c))
    }
    // In the order the list shows them, recommended first, the same file posted twice once (copyPick.ts): its length is the count.
    // A card that folded copies from several chats (Search, Recently added) handed its group on: the page lists the same one, so the count and the list agree.
    const across = groupOf(id)
    const copyVideos = across ? across.videos.filter((v) => mayJoin(v.chatId, s.id, added)) : [...copyIds].flatMap((cid) => pool.videos.get(cid) ?? [])
    const copies: CopyRef[] = copyRows(r, copyVideos, id, copyCtx, view.started).flatMap((row) => {
        const it = pool.items.get(row.video.id) ?? across?.items.get(row.video.id)
        const chat = row.video.chatId === s.id ? s.title : (it?.chat ?? pool.titles.get(row.video.chatId) ?? '')
        return it ? [{ item: it, facts: r.copyFacts(row.video), fileName: row.video.fileName, date: row.video.date, chat, best: row.best, fit: row.fit, started: row.started, mismatch: row.mismatch }] : []
    })
    // After a video that is not an episode (the apps' ChatOrder): the chat's own list goes on, in the grid's sort.
    const around = view.chatOrder && !steps.next && !steps.previous && !seasons.length ? await chatOrderAround(tg, s, view, id) : null
    const info: WatchInfo = {
        title: steps.current?.show ?? r.tileTitle(current),
        episode: steps.current ? { code: steps.current.code, name: steps.current.name ?? null, show: steps.current.show } : null,
        previous: item(steps.previous) ?? around?.previous ?? null,
        previousCode: steps.previousLabel?.code ?? null,
        next: item(steps.next) ?? around?.next ?? null,
        nextCode: steps.nextLabel?.code ?? null,
        seasons,
        partial: !done(s),
        packs,
        more,
        fileName: current.fileName,
        width: current.width,
        height: current.height,
        chatTitle: s.title,
        protected: s.protected,
        quality: read.label ?? null,
        qualityHeight: read.height ?? null,
        copies: copies.length > 1 ? copies : [],
        group: copyVideos.length > 1 ? groupRefs(copyVideos) : [],
        overview: r.overviewOf(current) ?? null,
    }
    watchKept.set(id, { version: s.version, view: viewKey, info })
    while (watchKept.size > 20) watchKept.delete(watchKept.keys().next().value!)
    return info
}
