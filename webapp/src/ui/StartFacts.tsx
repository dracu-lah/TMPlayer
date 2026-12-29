/** What a photo of a failed start must tell us, as index.html's own line does: the step, the error, the build and the browser. */
export function StartFacts() {
    return <p class="boot-facts">{[window.tmStep ?? 'page', window.tmBootFault ?? '', __APP_BUILD__, navigator.userAgent].join(' / ')}</p>
}
