// The clay cut-outs the sponsor sheet and its cards draw (public/clay, copied from the site's own set): a still picture that floats gently (sponsor.css, off under Reduce motion).
/** The sheet's art: a still picture that floats gently (CSS, off under Reduce motion). */
export function ClayArt(props: { name: 'sponsor' | 'scan' | 'medal'; size: number }) {
    return <img class="sponsor-art" src={`/clay/${props.name}.webp`} alt="" width={props.size} height={props.size} decoding="async" />
}

