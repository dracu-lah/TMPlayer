// The view-transition name a page's picture carries, on its hub card and in its own head, so the
// one picture morphs from the card into the page. Derived from the path: /guides/x/ gives art-guides-x.
export function artName(path: string): string {
  return 'art' + path.replace(/\/+$/, '').replace(/[^a-z0-9]+/gi, '-');
}
