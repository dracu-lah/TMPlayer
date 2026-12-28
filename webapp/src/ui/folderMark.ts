// A folder's mark: a white glyph on the folder's own colour. The rules are core's FolderMarks.kt, checked against the
// same cases (core's folder-marks.json); the tile and the Change icon dialog only draw what this answers.
import {
    Airplane01Icon, AirplaneTakeOff01Icon, Book02Icon, Briefcase01Icon, BubbleChatNotificationIcon, CatIcon, ChartLineData01Icon, CheckListIcon, ChefHatIcon,
    ClapperboardIcon, CodeSquareIcon, CpuIcon, CrownIcon, Dumbbell01Icon, FavouriteIcon, FilmRoll02Icon, FlowerIcon, Folder01Icon, FootballIcon,
    GameController03Icon, Globe02Icon, GuitarIcon, HeadphonesIcon, Home03Icon, Idea01Icon, KidIcon, Leaf01Icon, MaskTheater01Icon, Megaphone02Icon,
    Mortarboard01Icon, MusicNote03Icon, News01Icon, Note01Icon, Notification01Icon, PaintBoardIcon, PartyIcon, PlayCircleIcon, Robot01Icon, SmartPhone01Icon,
    StarIcon, ThumbsUpIcon, TrophyIcon, Tv01Icon, UserGroupIcon, UserIcon, Video01Icon, Wallet01Icon,
} from '@hugeicons/core-free-icons'
import type { ChatFolder } from '../tg/folders'
import { CONCEPT_WORDS, EMOJI_GLYPHS, PLAIN_LETTERS } from './folderWords.ts'
import { initialOf } from './initial.ts'

/** The white glyphs, the first PICKABLE of them the Change icon grid in its order (FolderGlyph). */
export const GLYPHS = [
    'folder', 'video', 'clapper', 'reel', 'tv', 'music', 'news', 'phone', 'work', 'study', 'book', 'code', 'money', 'group', 'kids', 'home',
    'heart', 'star', 'sport', 'game', 'travel', 'food', 'nature', 'art',
    'idea', 'note', 'tasks', 'cat', 'crown', 'mask', 'party', 'guitar', 'like', 'chart', 'takeoff', 'flower', 'trophy', 'fitness', 'globe',
    'play', 'channel', 'person', 'bell', 'unread', 'bot', 'headphones', 'chip',
] as const
export type FolderGlyph = (typeof GLYPHS)[number]
export const PICKABLE = 24

/** The eight colours, the first seven in the order of Telegram's 0 to 6 (FolderHue). */
export const HUES = ['red', 'orange', 'violet', 'green', 'cyan', 'blue', 'pink', 'slate'] as const
export type FolderHue = (typeof HUES)[number]

export const GLYPH_ICONS: Record<FolderGlyph, typeof Folder01Icon> = {
    folder: Folder01Icon, video: Video01Icon, clapper: ClapperboardIcon, reel: FilmRoll02Icon, tv: Tv01Icon, music: MusicNote03Icon, news: News01Icon,
    phone: SmartPhone01Icon, work: Briefcase01Icon, study: Mortarboard01Icon, book: Book02Icon, code: CodeSquareIcon, money: Wallet01Icon,
    group: UserGroupIcon, kids: KidIcon, home: Home03Icon, heart: FavouriteIcon, star: StarIcon, sport: FootballIcon, game: GameController03Icon,
    travel: Airplane01Icon, food: ChefHatIcon, nature: Leaf01Icon, art: PaintBoardIcon, idea: Idea01Icon, note: Note01Icon, tasks: CheckListIcon,
    cat: CatIcon, crown: CrownIcon, mask: MaskTheater01Icon, party: PartyIcon, guitar: GuitarIcon, like: ThumbsUpIcon, chart: ChartLineData01Icon,
    takeoff: AirplaneTakeOff01Icon, flower: FlowerIcon, trophy: TrophyIcon, fitness: Dumbbell01Icon, globe: Globe02Icon, play: PlayCircleIcon,
    channel: Megaphone02Icon, person: UserIcon, bell: Notification01Icon, unread: BubbleChatNotificationIcon, bot: Robot01Icon,
    headphones: HeadphonesIcon, chip: CpuIcon,
}

export interface FolderMark { glyph: FolderGlyph; hue: FolderHue; emoji: string | null; letter: string | null }
export interface FolderChoice { glyph: FolderGlyph | null; hue: FolderHue | null }

/** Telegram's emoji for an icon a person picked (TDLib's names beside each). */
const CHOSEN = new Map<string, FolderGlyph>([
    ['\u{1F4CB}', 'tasks'], ['\u{1F431}', 'cat'], ['\u{1F451}', 'crown'], ['\u2B50', 'star'], ['\u{1F339}', 'flower'], ['\u{1F3AE}', 'game'],
    ['\u{1F3E0}', 'home'], ['\u2764', 'heart'], ['\u{1F3AD}', 'mask'], ['\u{1F378}', 'guitar'], ['\u26BD', 'sport'], ['\u{1F393}', 'study'],
    ['\u{1F4C8}', 'chart'], ['\u2708', 'travel'], ['\u{1F4BC}', 'work'], ['\u{1F6EB}', 'takeoff'], ['\u{1F4D5}', 'book'], ['\u{1F4A1}', 'idea'],
    ['\u{1F44D}', 'like'], ['\u{1F4B0}', 'money'], ['\u{1F3B5}', 'music'], ['\u{1F3A8}', 'art'],
])

/** The icons Telegram gives by itself from a folder's rules: they say less than its name. */
const RULE_ICONS = new Map<string, FolderGlyph>([
    ['\u{1F4E2}', 'channel'], ['\u{1F465}', 'group'], ['\u{1F464}', 'person'], ['\u{1F916}', 'bot'], ['\u2705', 'unread'], ['\u{1F514}', 'bell'],
])

const WALK: readonly FolderHue[] = ['blue', 'pink', 'orange', 'cyan', 'green', 'violet', 'red', 'slate']

type Concept = keyof typeof CONCEPT_WORDS
const FAMILIES: Record<Concept, readonly FolderGlyph[]> = {
    film: ['clapper', 'reel', 'video', 'tv', 'play'], video: ['video', 'play', 'tv', 'clapper'], tv: ['tv', 'play', 'video'],
    music: ['music', 'headphones', 'guitar'], news: ['news', 'globe', 'channel'], phone: ['phone', 'chip', 'code'], work: ['work', 'tasks', 'note'],
    study: ['study', 'book', 'note', 'idea'], book: ['book', 'note'], code: ['code', 'chip'], money: ['money', 'chart'],
    family: ['group', 'heart', 'home'], kids: ['kids', 'star'], home: ['home'], star: ['star'], love: ['heart'], sport: ['sport', 'trophy', 'fitness'],
    fitness: ['fitness', 'trophy'], game: ['game', 'trophy'], travel: ['travel', 'globe', 'takeoff'], food: ['food'], nature: ['nature', 'flower'],
    art: ['art', 'idea'],
}

const PLAIN = new Map(PLAIN_LETTERS.flatMap(([to, from]) => [...from].map((c): [string, string] => [c, to])))

/** Lower case without the locale, without accents and the Arabic vowel marks. */
export const fold = (text: string) =>
    [...text.toLowerCase().replace(/[\u0300-\u036F\u064B-\u0655]/g, '')].map((c) => PLAIN.get(c) ?? c).join('')

/** Japanese, Chinese and Korean are written without spaces: these are looked for inside the name. */
const unspaced = /[\u3040-\u30FF\u3400-\u9FFF\uAC00-\uD7AF]/
const spaced = new Map<string, Concept>()
const inside: [string, Concept][] = []
for (const [concept, words] of Object.entries(CONCEPT_WORDS) as [Concept, string][])
    for (const word of words.split(' ')) {
        const folded = fold(word)
        if (unspaced.test(folded)) inside.push([folded, concept])
        else if (!spaced.has(folded)) spaced.set(folded, concept)
    }

/** What the first word of `name` that says anything is about, or null. */
export function conceptOf(name: string): Concept | null {
    const folded = fold(name.slice(0, 200))
    let at = Infinity
    let found: Concept | null = null
    for (const m of folded.matchAll(/[\p{L}\p{N}\p{M}\u200C\u200D]+/gu)) {
        const concept = spaced.get(m[0])
        if (concept) {
            at = m.index
            found = concept
            break
        }
    }
    for (const [word, concept] of inside) {
        const i = folded.indexOf(word)
        if (i >= 0 && i < at) {
            at = i
            found = concept
        }
    }
    return found
}

/** An emoji without its variation selector and skin tone. */
const bare = (emoji: string) => emoji.replace(/\uFE0F|\p{Emoji_Modifier}/gu, '')
const EMOJI_MAP = new Map(EMOJI_GLYPHS.flatMap(([glyph, all]) => all.split(' ').map((e): [string, FolderGlyph] => [e, glyph as FolderGlyph])))

/** The longest emoji taken: a family is eleven UTF-16 units; past this it is a name of emoji. */
const MARK_MAX = 16

// Extended_Pictographic as a 2020 TV can read it (Chromium 68 throws on the name, and the app stayed at its logo): the
// Emoji characters but the digits, # and *, flag letters and skin tones. The same set on every assigned character.
const PICTURE = '(?![0-9#*\\p{Regional_Indicator}\\p{Emoji_Modifier}])\\p{Emoji}'
const EMOJI = `(?:\\p{Regional_Indicator}{2}|${PICTURE}[\\uFE0F\\u20E3]*\\p{Emoji_Modifier}?[\\uFE0F]?)`
// Joined ones: a family, a profession.
const LEADING = new RegExp(`^${EMOJI}(?:\\u200D${EMOJI})*`, 'u')

/**
 * The leading emoji of a folder's name, or null, and the name under it: the rest, or the whole name
 * where nothing but the emoji is there (core's FolderNames.split). The name is outside data.
 */
export function splitName(title: string): { emoji: string | null; name: string } {
    const emoji = LEADING.exec(title)?.[0]
    if (!emoji || emoji.length > MARK_MAX) return { emoji: null, name: title }
    return { emoji, name: title.slice(emoji.length).trim() || title }
}

interface Found { glyph: FolderGlyph; alike: string | null; concept?: Concept; emoji?: string; letter?: string | null }

function find(folder: ChatFolder, drawable: (emoji: string) => boolean): Found {
    const { emoji, name } = splitName(folder.title)
    const plain = (): Found => ({ glyph: 'folder', alike: `plain:${fold(name).trim()}`, letter: initialOf(name) || null })
    if (emoji) {
        const glyph = EMOJI_MAP.get(bare(emoji))
        if (glyph === 'folder') return plain()
        if (glyph) return { glyph, alike: null }
        if (drawable(emoji)) return { glyph: 'folder', alike: null, emoji }
    }
    const icon = bare(folder.icon)
    const chosen = CHOSEN.get(icon)
    if (chosen) return { glyph: chosen, alike: null }
    const concept = conceptOf(name)
    if (concept) return { glyph: FAMILIES[concept][0], alike: concept, concept }
    const rule = RULE_ICONS.get(icon)
    return rule ? { glyph: rule, alike: null } : plain()
}

const mod = (n: number, by: number) => ((n % by) + by) % by

/** The mark of every folder, by id (FolderMarks.of). Give it the whole list, so every place agrees. */
export function folderMarks(folders: readonly ChatFolder[], choices: ReadonlyMap<number, FolderChoice> = new Map(), drawable: (emoji: string) => boolean = () => true): Map<number, FolderMark> {
    const marks = new Map<number, FolderMark>()
    const glyphs = new Set<FolderGlyph>()
    const used = new Map<FolderHue, number>()
    const alikeOn = new Map<string, Map<FolderHue, number>>()
    const unique = new Map(folders.map((f) => [f.id, f]))
    for (const folder of [...unique.values()].sort((a, b) => a.id - b.id)) {
        const found = find(folder, drawable)
        const glyph = found.concept ? (FAMILIES[found.concept].find((g) => !glyphs.has(g)) ?? FAMILIES[found.concept][0]) : found.glyph
        if (!found.emoji) glyphs.add(glyph)
        let alike: Map<FolderHue, number> | undefined
        if (found.alike !== null) {
            alike = alikeOn.get(found.alike) ?? new Map()
            alikeOn.set(found.alike, alike)
        }
        let hue: FolderHue | undefined = HUES[folder.color]
        if (!hue || hue === 'slate') {
            const start = mod(mod(folder.id, WALK.length) - 2, WALK.length)
            // Fewest lookalikes, then fewest folders, then the nearest in the walk (the sort is stable).
            hue = WALK.map((_, i) => WALK[(start + i) % WALK.length]).sort(
                (a, b) => (alike?.get(a) ?? 0) - (alike?.get(b) ?? 0) || (used.get(a) ?? 0) - (used.get(b) ?? 0),
            )[0]
        }
        used.set(hue, (used.get(hue) ?? 0) + 1)
        alike?.set(hue, (alike.get(hue) ?? 0) + 1)
        marks.set(folder.id, { glyph, hue, emoji: found.emoji ?? null, letter: found.letter ?? null })
    }
    // Laid on top, so a choice never moves another folder's mark.
    for (const folder of unique.values()) {
        const choice = choices.get(folder.id)
        if (!choice) continue
        const mark = marks.get(folder.id)!
        marks.set(folder.id, {
            glyph: choice.glyph ?? mark.glyph,
            hue: choice.hue ?? mark.hue,
            emoji: choice.glyph ? null : mark.emoji,
            letter: !choice.glyph ? mark.letter : choice.glyph === 'folder' ? initialOf(splitName(folder.title).name) || null : null,
        })
    }
    return marks
}

const CHOICES_MAX = 200
const TEXT_MAX = 16_000

/** The stored text back: `id:glyph:hue` by commas. Anything that does not read is not chosen. */
export function parseChoices(text: string | null | undefined): Map<number, FolderChoice> {
    const out = new Map<number, FolderChoice>()
    for (const entry of (text ?? '').slice(0, TEXT_MAX).split(',')) {
        if (out.size >= CHOICES_MAX) break
        const parts = entry.split(':')
        if (parts.length !== 3 || !/^[+-]?\d{1,10}$/.test(parts[0])) continue
        const id = Number(parts[0])
        const glyph = GLYPHS.find((g) => g === parts[1]) ?? null
        const hue = HUES.find((h) => h === parts[2]) ?? null
        if ((glyph || hue) && !out.has(id)) out.set(id, { glyph, hue })
    }
    return out
}

export const encodeChoices = (choices: ReadonlyMap<number, FolderChoice>) =>
    [...choices].filter(([, c]) => c.glyph || c.hue).slice(0, CHOICES_MAX).map(([id, c]) => `${id}:${c.glyph ?? ''}:${c.hue ?? ''}`).join(',')
