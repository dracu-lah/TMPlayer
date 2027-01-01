// Recently added's See all filters as the address keeps them (the apps' SeeAllPicks), so Back from a
// video returns to the same page. Pure, so it runs under node --test. The address is outside data:
// anything that is not one of ours reads as off; the facets line is read again by core's VideoFacets.

export interface SeeAllPicks {
    fresh: boolean
    unwatched: boolean
    type: '' | 'Shows' | 'Singles'
    /** 0 for every chat. */
    chat: number
    /** VideoFacets' encoded line. */
    facets: string
}

export const NO_PICKS: SeeAllPicks = { fresh: false, unwatched: false, type: '', chat: 0, facets: '' }

export type SeeAllParams = { new?: string; un?: string; type?: string; chat?: string; f?: string }

export function picksOf(p: Partial<Record<keyof SeeAllParams, unknown>>): SeeAllPicks {
    const chat = typeof p.chat === 'string' && /^-?\d{1,16}$/.test(p.chat) ? Number(p.chat) : 0
    return {
        fresh: p.new === '1',
        unwatched: p.un === '1',
        type: p.type === 'shows' ? 'Shows' : p.type === 'singles' ? 'Singles' : '',
        chat: Number.isSafeInteger(chat) ? chat : 0,
        facets: typeof p.f === 'string' && p.f.length <= 200 && /^[\w=;,.|&:-]*$/.test(p.f) ? p.f : '',
    }
}

export const paramsOf = (p: SeeAllPicks): SeeAllParams => ({
    new: p.fresh ? '1' : undefined,
    un: p.unwatched ? '1' : undefined,
    type: p.type ? p.type.toLowerCase() : undefined,
    chat: p.chat ? String(p.chat) : undefined,
    f: p.facets || undefined,
})
