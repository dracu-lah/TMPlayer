/** The separator between the facts of a line: "2019  ·  1h 40m  ·  1.2 GB". */
export const dot = '  ·  '

/**
 * A line of facts for the direction the page is drawn in (the apps' factsLine, ui Bidi.kt). Right to
 * left, each piece is isolated (first strong isolate), so a number never changes sides with its unit;
 * left to right the words are left as they are.
 */
export const factsLine = (line: string, rtl = typeof document !== 'undefined' && document.documentElement.dir === 'rtl'): string =>
    rtl ? line.split(dot).map((piece) => `\u2068${piece}\u2069`).join(dot) : line
