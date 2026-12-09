// The shape of an English-only article (a guide, a format page, a comparison, the about page):
// literal English in src/data/articles/*.ts, like the troubleshooting guides, so a new page never
// lowers a language's share of the catalog. Strings may hold inline markup (a link, <strong>,
// <code>); it is ours, written in this repository, and rendered as is. Every claim about TMPlayer
// names a menu or setting the app has (check core/src/commonMain/resources/i18n/en.json).

/** One block of an article section. */
export type Block =
  | { p: string }
  | { h3: string }
  | { ul: string[] }
  | { ol: string[] }
  /** numbered steps; the article's HowTo JSON-LD is built from the section that has them */
  | { steps: { h: string; p: string }[] }
  | { table: { caption?: string; head: string[]; rows: string[][] } }
  /** what you see, why, and where the fix is: a link to the page or section that has the steps */
  | { symptoms: { see: string; why: string; fix: string; href: string }[] }
  /** a callout: a fact worth stopping for */
  | { note: string };

export interface Section {
  /** the anchor, such as black-screen */
  id: string;
  h: string;
  blocks: Block[];
}

export interface Hub {
  /** the hub's name in the breadcrumb, such as Guides */
  name: string;
  path: string;
}

export interface Card {
  href: string;
  title: string;
  body: string;
  /** a clay cut-out name under /clay/cutout/ */
  art: string;
}

export interface Article {
  /** the page's path, such as /guides/telegram-video-not-playing/ */
  path: string;
  hub: Hub;
  /** the breadcrumb's name for the page */
  crumb: string;
  /** the <title>, keyword first, under about 60 characters */
  title: string;
  /** the meta description, 120 to 160 characters */
  description: string;
  /** the h1; `em` is the part drawn in the accent colour */
  h1: string;
  em?: string;
  lede: string;
  /** the clay cut-out in the head and on the page's hub card */
  art: string;
  datePublished: string;
  /** schema.org type of the article block */
  kind?: 'Article' | 'TechArticle';
  sections: Section[];
  /** one mid-page call to action, after the section with this id */
  cta?: { after: string; title: string; body: string; href: string; label: string };
  faq: { q: string; a: string }[];
  /** three cards under the article */
  more: Card[];
  /** a HowTo from the steps block of this section */
  howTo?: { section: string; totalTime?: string };
}
