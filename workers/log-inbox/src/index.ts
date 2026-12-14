/* TMPlayer's log inbox: the receiving end of "Send to developer". Not deployed by anyone but the
   maintainer: see README.md. All the rules are in inbox.ts. */

import { FEEDBACK_PATH, preflight, withCors } from './feedback.ts'
import { SHOT_PATH } from './shots.ts'
import { TITLES_PATH } from './titles.ts'
import { REPORT_PATH, handle, sweep, type Env } from './inbox.ts'

const CORS_PATHS: readonly string[] = [FEEDBACK_PATH, SHOT_PATH, REPORT_PATH, TITLES_PATH]

export default {
  async fetch(request: Request, env: Env): Promise<Response> {
    // Feedback, screenshots, log reports and title reports are also posted by the web app (web.tmplayer.org), whose browser must be allowed to read the answer.
    const path = new URL(request.url).pathname
    const cors = CORS_PATHS.includes(path)
    if (cors && request.method === 'OPTIONS') return preflight(request.headers.get('Origin'))
    try {
      const answer = await handle(request, env)
      return cors ? withCors(request, answer) : answer
    } catch {
      // Nothing about the request is logged: a failure is only a failure.
      const failed = new Response(JSON.stringify({ error: 'unavailable' }), {
        status: 503,
        headers: { 'Content-Type': 'application/json', 'Cache-Control': 'no-store' },
      })
      return cors ? withCors(request, failed) : failed
    }
  },

  // Daily, see wrangler.jsonc: the 30 day retention, in code as well as in the bucket's lifecycle rule.
  async scheduled(_event: unknown, env: Env): Promise<void> {
    await sweep(env.REPORTS, Date.now())
  },
}
