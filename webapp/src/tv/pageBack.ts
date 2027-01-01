// A page's own first use of the remote's Back, before it leaves: it answers true when it took it.
let first: (() => boolean) | null = null

export function onPageBack(handler: () => boolean): () => void {
    first = handler
    return () => {
        if (first === handler) first = null
    }
}

export const pageTookBack = () => first?.() ?? false
