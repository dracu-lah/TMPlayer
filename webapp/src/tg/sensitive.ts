// Telegram's 18+ mark on the web. MTProto carries it as a restriction reason "sensitive" on the
// message or its chat (the apps' RestrictionInfo.hasSensitiveContent). Any other reason (a country,
// a platform, a copyright claim) still withholds the video; a sensitive one only blurs it (LG8).

export type Reasons = readonly { reason?: string }[] | undefined | null

/** What a message or chat says of restrictions: the ones that withhold the video and whether one is the 18+ mark. */
export function restrictions(reasons: Reasons): { withheld: boolean; sensitive: boolean } {
    const list = Array.isArray(reasons) ? reasons : []
    const sensitive = list.some((r) => r?.reason === 'sensitive')
    return { withheld: list.some((r) => r?.reason !== 'sensitive'), sensitive }
}
