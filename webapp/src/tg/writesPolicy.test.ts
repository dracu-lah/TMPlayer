// `node --test src/tg/writesPolicy.test.ts` (pnpm test:tg): the web player's Telegram writes policy (user, 2026-12-05).
// The same rule as the apps' TelegramWritesPolicyTest in core: TMPlayer does not manipulate the viewer's Telegram. It never
// sends, forwards, joins, leaves, reports, marks read or changes chats, and writes only the short list below. A new write
// call, to mtcute's client or as a raw TL method, fails here until somebody lists it on purpose, and then the privacy page
// (site/src/pages/privacy/index.astro, "What TMPlayer does to your Telegram") and docs/agents/telegram-terms.md name it.
import assert from 'node:assert/strict'
import { readdirSync, readFileSync, statSync } from 'node:fs'
import { join, relative, sep } from 'node:path'
import { test } from 'node:test'

const root = new URL('../..', import.meta.url).pathname // webapp/
const SCANNED = ['src', 'shared', 'tv']
const SKIPPED_DIRS = new Set(['node_modules', 'dist', 'build', 'test', 'fixtures', 'tizen', 'webos'])

/** mtcute client methods that only read, or only touch this device or the sign in. */
const CLIENT_READS = new Set([
    'call', 'searchMessages', 'searchGlobal', 'getMessages', 'getPeer', 'getChat', 'getHistory', 'getMe', 'getFullUser', 'getFullChat',
    'getForumTopics', 'getForumTopicsById', 'getPasswordHint', 'getApiCredentials', 'resolvePeer', 'iterDialogs',
    'downloadAsBuffer', 'prepare', 'notifyLoggedIn', 'notifyLoggedOut', 'checkPassword', 'signInQr',
])

/** File (path suffix from webapp/) to the client methods it may call that change Telegram. */
const CLIENT_WRITES: Record<string, string[]> = {
    // The opt in sync file in the viewer's own Saved Messages, and only that file's messages.
    'src/tg/syncfile.ts': ['sendMedia', 'pinMessage', 'editMessage', 'deleteMessagesById'],
    // Sign out, ending this device's own session.
    'src/tg/worker.ts': ['logOut'],
}

/** Raw TL methods that read when their name starts with one of these. */
const TL_READ = /^(get|search|check)[A-Z]/

/** Raw TL methods allowed beyond reads, per file. */
const TL_WRITES: Record<string, string[]> = {
    // Telegram's sponsored message signals, which its terms require (3.3).
    'src/tg/sponsored.ts': ['messages.viewSponsoredMessage', 'messages.clickSponsoredMessage', 'messages.reportSponsoredMessage'],
    // The steps of signing in: Telegram needs them to let anybody in.
    'src/tg/worker.ts': ['auth.sendCode', 'auth.resendCode', 'auth.cancelCode', 'auth.signIn', 'account.sendVerifyEmailCode', 'account.verifyEmail'],
}

/**
 * Whatever the file, these are never allowed: they message, join, report or mark read. (`sendMedia` is how the sync file
 * is posted; it is held to src/tg/syncfile.ts by the last tests.)
 */
const NEVER = [
    'sendText', 'sendMediaGroup', 'sendCopy', 'sendReaction', 'sendTyping', 'forwardMessages', 'joinChat', 'leaveChat',
    'readHistory', 'readReactions', 'markChatUnread', 'reportChat', 'createChannel', 'createGroup', 'addContact', 'archiveChats',
    'messages.sendMessage', 'messages.sendMedia', 'messages.forwardMessages', 'messages.readHistory', 'messages.readMentions',
    'messages.reportSpam', 'messages.report', 'channels.readHistory', 'channels.joinChannel', 'channels.leaveChannel',
    'channels.reportSpam', 'messages.setTyping', 'messages.markDialogUnread', 'contacts.addContact', 'contacts.block',
    'messages.editChatFolder', 'messages.updateDialogFilter', 'phone.createGroupCall', 'phone.joinGroupCall',
]

/** The file's code without comments, so a comment that names a call is not a call. */
export function code(text: string): string {
    return text
        .replace(/\/\*[\s\S]*?\*\//g, ' ')
        .split('\n')
        .map((line) => line.replace(/(^|\s)\/\/.*$/, ''))
        .join('\n')
}

/** Names called on the client (`tg.name(`), raw TL methods named in `_: 'x.y'`, and any dynamic `tg[...]` use. */
export function scan(text: string): { client: Set<string>; tl: Set<string>; dynamic: boolean } {
    const src = code(text)
    const client = new Set<string>()
    for (const m of src.matchAll(/\b(?:tg|base)\s*\??\.\s*(\w+)\s*\(/g)) client.add(m[1]!)
    const tl = new Set<string>()
    for (const m of src.matchAll(/\b_\s*:\s*['"`]([A-Za-z]+\.[A-Za-z]+)['"`]/g)) tl.add(m[1]!)
    return { client, tl, dynamic: /\b(?:tg|base)\s*\??\.?\s*\[/.test(src) }
}

function walk(dir: string, out: string[] = []): string[] {
    for (const name of readdirSync(dir)) {
        const full = join(dir, name)
        if (statSync(full).isDirectory()) {
            if (!SKIPPED_DIRS.has(name)) walk(full, out)
        } else if (/\.(ts|tsx)$/.test(name) && !/\.test\.tsx?$/.test(name) && !name.endsWith('.d.ts')) out.push(full)
    }
    return out
}

const files = SCANNED.flatMap((d) => {
    try {
        return walk(join(root, d))
    } catch {
        return []
    }
}).map((full) => ({ path: relative(root, full).split(sep).join('/'), text: readFileSync(full, 'utf8') }))

/** Only files that import mtcute can hold a client: `tg` is also a language tag and a variable elsewhere. */
const usesMtcute = (text: string) => /from\s+['"]@mtcute\//.test(text)
const found = files.map((f) => ({ path: f.path, ...(usesMtcute(f.text) ? scan(f.text) : { client: new Set<string>(), tl: new Set<string>(), dynamic: false }) }))
const allowedFor = (table: Record<string, string[]>, path: string) =>
    Object.entries(table).find(([suffix]) => path.endsWith(suffix))?.[1] ?? []

test('the scan sees the real sources', () => {
    assert.ok(files.length > 100, `only ${files.length} files found`)
    const worker = found.find((f) => f.path === 'src/tg/worker.ts')
    assert.ok(worker && worker.client.has('call') && worker.client.has('logOut'), 'worker.ts calls were not seen')
    assert.ok(found.find((f) => f.path === 'src/tg/syncfile.ts')?.client.has('sendMedia'), 'syncfile.ts sendMedia was not seen')
    assert.ok(found.find((f) => f.path === 'src/tg/sponsored.ts')?.tl.has('messages.viewSponsoredMessage'), 'sponsored.ts was not seen')
})

test('the scan finds a send, a forward, a join and a read mark, and ignores comments and garbage', () => {
    const bad = scan(`await tg.sendText(me, 'x'); tg?.forwardMessages({}); tg.call({ _: 'channels.joinChannel' }); tg.call({\n _: 'messages.readHistory' })`)
    assert.deepEqual([...bad.client].sort(), ['call', 'forwardMessages', 'sendText'])
    assert.deepEqual([...bad.tl].sort(), ['channels.joinChannel', 'messages.readHistory'])
    assert.equal(scan(`const m = tg['sendText']`).dynamic, true)
    const quiet = scan(`// tg.sendText(1)\n/* tg.joinChat(2) { _: 'messages.readHistory' } */\nconst url = 'https://x.y/tg.sendText'`)
    assert.equal(quiet.client.size, 0)
    assert.equal(quiet.tl.size, 0)
    for (const garbage of ['', '\u0000�{{{', 'tg.', 'tg.(', "_: 'a.'", '`'.repeat(5000), 'tg.' + 'a'.repeat(100000) + '(']) {
        assert.doesNotThrow(() => scan(garbage))
    }
})

test('no source calls the client through a computed name', () => {
    assert.deepEqual(found.filter((f) => f.dynamic).map((f) => f.path), [])
})

test('only the listed files call mtcute methods that write, and every call is known', () => {
    const problems: string[] = []
    for (const f of found) {
        const writes = allowedFor(CLIENT_WRITES, f.path)
        for (const name of f.client) {
            if (CLIENT_READS.has(name) || writes.includes(name)) continue
            problems.push(`${f.path} calls tg.${name}(`)
        }
    }
    assert.deepEqual(
        problems,
        [],
        'A Telegram call that is not listed. If it only reads, add it to CLIENT_READS; if it writes, TMPlayer must not do it ' +
            'beyond the allow list (privacy page, "What TMPlayer does to your Telegram"). Add it to CLIENT_WRITES only on purpose.',
    )
})

test('only the listed files send raw TL methods that write', () => {
    const problems: string[] = []
    for (const f of found) {
        const writes = allowedFor(TL_WRITES, f.path)
        for (const name of f.tl) {
            if (!name.includes('.')) continue
            const method = name.split('.')[1]!
            if (TL_READ.test(method) || writes.includes(name)) continue
            problems.push(`${f.path} sends ${name}`)
        }
    }
    assert.deepEqual(problems, [], 'A raw TL method that is not a read and not listed in TL_WRITES.')
})

test('nothing that sends, forwards, joins, reports or marks read is ever allowed', () => {
    const listed = [...Object.values(CLIENT_WRITES).flat(), ...Object.values(TL_WRITES).flat(), ...CLIENT_READS]
    assert.deepEqual(NEVER.filter((n) => listed.includes(n)), [])
    for (const f of found) {
        const hit = [...f.client, ...f.tl].filter((n) => NEVER.includes(n))
        assert.deepEqual(hit, [], `${f.path} uses a forbidden call`)
    }
})

test('only the sponsored file sends sponsored message signals, and only the sync file writes messages', () => {
    for (const f of found) {
        if (!f.path.endsWith('src/tg/sponsored.ts')) {
            assert.deepEqual([...f.tl].filter((n) => /SponsoredMessage$/.test(n) && !n.startsWith('messages.get')), [], f.path)
        }
        if (!f.path.endsWith('src/tg/syncfile.ts')) {
            assert.deepEqual([...f.client].filter((n) => /^(sendMedia|editMessage|pinMessage|deleteMessagesById)$/.test(n)), [], f.path)
        }
    }
})

test('the allow list has no entry that is no longer used', () => {
    const stale: string[] = []
    for (const [suffix, names] of Object.entries(CLIENT_WRITES)) {
        const used = new Set(found.filter((f) => f.path.endsWith(suffix)).flatMap((f) => [...f.client]))
        for (const n of names) if (!used.has(n)) stale.push(`${suffix} no longer calls tg.${n}`)
    }
    for (const [suffix, names] of Object.entries(TL_WRITES)) {
        const used = new Set(found.filter((f) => f.path.endsWith(suffix)).flatMap((f) => [...f.tl]))
        for (const n of names) if (!used.has(n)) stale.push(`${suffix} no longer sends ${n}`)
    }
    assert.deepEqual(stale, [], 'Remove from the allow list (and from the privacy page if it is gone).')
})
