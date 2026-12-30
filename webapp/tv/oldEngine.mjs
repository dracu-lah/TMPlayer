// What the oldest TVs cannot read: V8 6.8 (Chromium 68, webOS 5; Tizen 5.5 runs 69). The TV build lowers syntax,
// but no build step lowers a regular expression, and a worker file from public/ is not lowered at all. One thing
// such an engine cannot read, in a file it loads, stops that file whole: the app stayed at the start's logo.
// `node tv/oldEngine.mjs dist-tv` reads every built script and inline script; CI runs it after the TV build.
import { readdirSync, readFileSync } from 'node:fs'
import { join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { RegExpValidator } from '@eslint-community/regexpp'
import { parse } from 'acorn'

// ES2018 is what V8 6.8 has, down to the Unicode properties a pattern may name.
const REGEX = new RegExpValidator({ ecmaVersion: 2018 })
const FLAGS = /^[gimsuy]*$/

/** Why the engine refuses this pattern, or null. */
function regexFault(pattern, flags) {
    if (!FLAGS.test(flags)) return `regex flags "${flags}"`
    try {
        REGEX.validatePattern(pattern, 0, pattern.length, { unicode: flags.includes('u') })
        return null
    } catch (e) {
        return e.message
    }
}

/** A string that may become a pattern later (`new RegExp(a + b)`): its Unicode properties are read too. */
function propertyFaults(text) {
    const out = []
    for (const m of text.matchAll(/\\[pP]\{[\w=]+\}/g)) {
        const why = regexFault(m[0], 'u')
        if (why) out.push(why)
    }
    return out
}

/** Syntax newer than Chromium 68, by the node that carries it. */
function syntaxFault(node, source) {
    switch (node.type) {
        case 'ChainExpression': return 'optional chaining ?.'
        case 'LogicalExpression': return node.operator === '??' ? 'nullish coalescing ??' : null
        case 'AssignmentExpression': return /^(\|\||&&|\?\?)=$/.test(node.operator) ? `logical assignment ${node.operator}` : null
        case 'PropertyDefinition': return 'class field'
        case 'PrivateIdentifier': return 'private name #'
        case 'StaticBlock': return 'class static block'
        case 'ExportAllDeclaration': return node.exported ? 'export * as' : null
        case 'ImportExpression': return node.options ? 'import() options' : null
        case 'Literal': return /^\.?\d/.test(source.slice(node.start, node.start + 2)) && source.slice(node.start, node.end).includes('_') ? 'numeric separator' : null
        default: return null
    }
}

/**
 * A module that hands a global in or out: Chromium 68 refuses the whole module for a mutable one (Chromium 74 allows
 * it), and no build of ours needs any global across, so every one is a fault. That kept sign in from ever answering.
 */
export function wasmFaults(bytes) {
    const module = new WebAssembly.Module(bytes)
    const out = [...WebAssembly.Module.imports(module), ...WebAssembly.Module.exports(module)].filter((e) => e.kind === 'global').map((e) => `wasm global "${e.name}" crosses the module`)
    // call_indirect (0x11), its type, then table 0 padded to five bytes as the linker writes it: that is reference
    // types (Chromium 96). Chromium 91 to 95 has SIMD without them and refuses the whole module.
    if (/\x11[\x80-\xff]{0,4}[\x00-\x7f]\x80\x80\x80\x80\x00/.test(Buffer.from(bytes).toString('latin1'))) out.push('wasm call_indirect with a long table index (reference types)')
    return out
}

/** Every fault of one script, as `line: why`. */
export function oldEngineFaults(source) {
    const out = []
    let tree
    try {
        // As a script or as a module: the build has both.
        const options = { ecmaVersion: 'latest', locations: true }
        try {
            tree = parse(source, { ...options, sourceType: 'script' })
        } catch {
            tree = parse(source, { ...options, sourceType: 'module' })
        }
    } catch (e) {
        return [`does not parse: ${e.message}`]
    }
    const stack = [{ node: tree, inFunction: false }]
    while (stack.length) {
        const { node, inFunction } = stack.pop()
        const say = (why) => why && out.push(`${node.loc.start.line}: ${why}`)
        say(syntaxFault(node, source))
        if (!inFunction && (node.type === 'AwaitExpression' || (node.type === 'ForOfStatement' && node.await))) say('top level await')
        if (node.type === 'Literal' && node.regex) say(regexFault(node.regex.pattern, node.regex.flags))
        if (node.type === 'Literal' && typeof node.value === 'string') propertyFaults(node.value).forEach(say)
        if (node.type === 'TemplateElement') propertyFaults(node.value.cooked ?? '').forEach(say)
        if ((node.type === 'NewExpression' || node.type === 'CallExpression') && node.callee.name === 'RegExp') {
            const [pattern, flags] = node.arguments
            const text = (arg) => (arg?.type === 'Literal' && typeof arg.value === 'string' ? arg.value : null)
            if (text(flags) !== null && !FLAGS.test(text(flags))) say(`regex flags "${text(flags)}"`)
            else if (text(pattern) !== null) say(regexFault(text(pattern), text(flags) ?? ''))
        }
        const inside = inFunction || /Function/.test(node.type)
        for (const value of Object.values(node)) {
            for (const child of Array.isArray(value) ? value : [value]) {
                if (child && typeof child.type === 'string') stack.push({ node: child, inFunction: inside })
            }
        }
    }
    return out
}

/**
 * Built files a TV's start never runs, so what is in them costs no start:
 * libav's `.mjs` builds are for node's tests (player/libavload.ts loads the classic ones);
 * hevc.js's decoder glue is fetched only for a video in a browser without an HEVC decoder, and a failure
 * there reaches the player as an error. Lowering it would add imports its eval cannot resolve.
 */
const NEVER_AT_START = /^libav\/[^/]+\.mjs$|^assets\/hevc-decode-[\w-]+\.(js|wasm)$/

/** Every fault under a built folder, as `file:line: why`. */
export function folderFaults(dir) {
    const out = []
    for (const file of readdirSync(dir, { recursive: true, encoding: 'utf8' })) {
        if (!/\.(m?js|html|wasm)$/.test(file) || NEVER_AT_START.test(file.replace(/\\/g, '/'))) continue
        if (file.endsWith('.wasm')) {
            for (const fault of wasmFaults(readFileSync(join(dir, file)))) out.push(`${file}: ${fault}`)
            continue
        }
        const text = readFileSync(join(dir, file), 'utf8')
        const scripts = file.endsWith('.html') ? [...text.matchAll(/<script(?![^>]*\bsrc=)[^>]*>([\s\S]*?)<\/script>/g)].map((m) => m[1]) : [text]
        for (const script of scripts) for (const fault of oldEngineFaults(script)) out.push(`${file}:${fault}`)
    }
    return out
}

if (process.argv[1] && resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
    const dir = process.argv[2] ?? 'dist-tv'
    const faults = folderFaults(dir)
    if (faults.length) {
        console.error(`Chromium 68 cannot read these (${faults.length}):\n${faults.slice(0, 40).join('\n')}`)
        process.exit(1)
    }
    console.log(`${dir}: nothing Chromium 68 cannot read`)
}
