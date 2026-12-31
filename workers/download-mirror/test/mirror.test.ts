// Download mirror path matching and paginated /total aggregation. Run with `pnpm test` (Node 22.6+, no install).
import assert from 'node:assert/strict'
import { test } from 'node:test'
import { HitCounter, PATH, countOrLast, githubDownloads } from '../src/index.ts'

test('PATH accepts standard releases, apple-v releases and .ipa assets', () => {
  const valid = [
    '/download/v1.28.3/TMPlayer-1.28.3-universal.apk',
    '/download/v1.30.0/TMPlayer-1.30.0-arm64-v8a.apkabi',
    '/download/v1.28.3-beta.1/TMPlayer-1.28.3-beta.1.dmg',
    '/download/apple-v1.29.0/TMPlayer-ios-1.29.0.ipa',
    '/download/apple-v1.28.5-2/TMPlayer-ios-1.28.5-2.ipa',
    '/download/apple-v1.28.6-beta.4/TMPlayer-ios-1.28.6-beta.4.ipa',
    '/download/apple-v1.29/TMPlayer-ios-1.29.ipa',
    '/download/v1.30.0/TMPlayer-1.30.0-x86_64.AppImage',
    '/download/v1.30.0/TMPlayer-1.30.0.msi',
    '/download/v1.30.0/TMPlayer-1.30.0.tar.xz',
    '/download/v1.30.0/TMPlayer-1.30.0.ipk',
    '/download/v1.30.0/TMPlayer-1.30.0.wgt',
  ]
  for (const p of valid) {
    assert.ok(PATH.test(p), `expected PATH to match ${p}`)
  }
})

test('PATH rejects invalid tags, extensions and traversal', () => {
  const invalid = [
    '/download/other-v1.29.0/TMPlayer-ios-1.29.0.ipa',
    '/download/apple-v1.28.6-rc.1/TMPlayer-ios-1.28.6.ipa',
    '/download/v1.28.3/TMPlayer-1.28.3.exe',
    '/download/v1.28.3/OtherApp-1.28.3.apk',
    '/download/v1.28.3/TMPlayer-1.28.3.apk?extra=1',
    '/download/../v1.28.3/TMPlayer-1.28.3.apk',
  ]
  for (const p of invalid) {
    assert.ok(!PATH.test(p), `expected PATH to reject ${p}`)
  }
})

test('githubDownloads aggregates across multiple pages and skips drafts and source archives', async () => {
  const seenUrls: string[] = []
  const page1 = Array.from({ length: 100 }, (_, i) => ({
    draft: i === 0,
    assets: [
      { name: `TMPlayer-1.0.${i}.apk`, download_count: 10 },
      { name: `TMPlayer-1.0.${i}-source.tar.gz`, download_count: 999 },
      { name: `TMPlayer-ios-1.0.${i}-dsyms.zip`, download_count: 888 },
    ],
  }))
  const page2 = [
    {
      draft: false,
      assets: [
        { name: 'TMPlayer-ios-1.29.0.ipa', download_count: 42 },
        { name: 'SHA256SUMS.txt', download_count: 500 },
      ],
    },
  ]
  const fetcher = (async (input: string | URL | Request) => {
    const url = String(input)
    seenUrls.push(url)
    const page = new URL(url).searchParams.get('page')
    if (page === '1') return new Response(JSON.stringify(page1), { status: 200 })
    if (page === '2') return new Response(JSON.stringify(page2), { status: 200 })
    return new Response('[]', { status: 200 })
  }) as typeof fetch

  const total = await githubDownloads(fetcher)
  assert.equal(seenUrls.length, 2)
  assert.ok(seenUrls[0].includes('per_page=100&page=1'))
  assert.ok(seenUrls[1].includes('per_page=100&page=2'))
  // 99 non-draft releases on page 1 * 10 + 42 on page 2
  assert.equal(total, 99 * 10 + 42)
})

test('githubDownloads returns null if a subsequent page fails', async () => {
  const page1 = Array.from({ length: 100 }, () => ({
    draft: false,
    assets: [{ name: 'TMPlayer-1.0.0.apk', download_count: 5 }],
  }))
  const fetcher = (async (input: string | URL | Request) => {
    const page = new URL(String(input)).searchParams.get('page')
    if (page === '1') return new Response(JSON.stringify(page1), { status: 200 })
    return new Response('rate limited', { status: 403 })
  }) as typeof fetch

  const total = await githubDownloads(fetcher)
  assert.equal(total, null)
})

function fakeCounter() {
  const kept = new Map<string, unknown>()
  const storage = { get: async (k: string) => kept.get(k), put: async (k: string, v: unknown) => void kept.set(k, v) }
  const object = new HitCounter({ storage } as unknown as DurableObjectState)
  return { fetch: (url: string, init?: RequestInit) => object.fetch(new Request(url, init)) }
}

test('the last good GitHub count is used when GitHub does not answer', async () => {
  const counter = fakeCounter()
  assert.deepEqual(await countOrLast(counter, 40_000), { count: 40_000, ttl: 900 })
  assert.deepEqual(await countOrLast(counter, null), { count: 40_000, ttl: 300 })
  assert.deepEqual(await countOrLast(counter, 0), { count: 40_000, ttl: 300 })
})

test('with no count kept yet there is no answer, and hits are counted apart', async () => {
  const counter = fakeCounter()
  await counter.fetch('https://counter/hit')
  assert.equal(await countOrLast(counter, null), null)
  await countOrLast(counter, 7)
  assert.equal(await (await counter.fetch('https://counter/get')).text(), '1')
})
