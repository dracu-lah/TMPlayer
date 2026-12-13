// The JSON-LD of an English-only article: a breadcrumb through its hub, the Article (or
// TechArticle) whose dateModified is the page's lastmod, the FAQPage of its questions and, when a
// section has numbered steps, a HowTo whose steps link to their anchors.
import { breadcrumb } from '../breadcrumb';
import { lastmod } from '../../lib/lastmod';
import type { Article, Block } from './types';

const ORIGIN = 'https://tmplayer.org';

/** Inline markup out, entities back, for JSON-LD text. */
export function plain(html: string): string {
  return html
    .replace(/<[^>]+>/g, '')
    .replace(/&nbsp;/g, ' ')
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>')
    .replace(/&quot;/g, '"')
    .replace(/&#39;/g, "'")
    .replace(/\s+/g, ' ')
    .trim();
}

export function articleLd(a: Article): object[] {
  const url = ORIGIN + a.path;
  const blocks: object[] = [
    breadcrumb([a.hub.name, a.hub.path], [a.crumb, a.path]),
    {
      '@context': 'https://schema.org',
      '@type': a.kind ?? 'Article',
      headline: a.h1,
      description: a.description,
      url,
      mainEntityOfPage: url,
      image: `${ORIGIN}/clay/cutout/${a.art}-640w.webp`,
      inLanguage: 'en',
      datePublished: a.datePublished,
      dateModified: lastmod(a.path),
      author: { '@type': 'Organization', name: 'TMPlayer', url: `${ORIGIN}/` },
      publisher: {
        '@type': 'Organization',
        name: 'TMPlayer',
        url: `${ORIGIN}/`,
        logo: { '@type': 'ImageObject', url: `${ORIGIN}/icon-512.png` },
      },
      about: { '@type': 'SoftwareApplication', name: 'TMPlayer', url: `${ORIGIN}/` },
    },
  ];
  if (a.faq.length) {
    blocks.push({
      '@context': 'https://schema.org',
      '@type': 'FAQPage',
      mainEntity: a.faq.map((f) => ({
        '@type': 'Question',
        name: plain(f.q),
        acceptedAnswer: { '@type': 'Answer', text: plain(f.a) },
      })),
    });
  }
  const howTo = a.howTo;
  const howSection = howTo && a.sections.find((s) => s.id === howTo.section);
  const steps = howSection?.blocks.find((b): b is Extract<Block, { steps: unknown }> => 'steps' in b)?.steps;
  if (howSection && steps) {
    blocks.push({
      '@context': 'https://schema.org',
      '@type': 'HowTo',
      name: plain(howSection.h),
      description: a.description,
      inLanguage: 'en',
      ...(howTo?.totalTime ? { totalTime: howTo.totalTime } : {}),
      step: steps.map((s, i) => ({
        '@type': 'HowToStep',
        position: i + 1,
        name: plain(s.h),
        url: `${url}#${howSection.id}-${i + 1}`,
        text: plain(s.p),
      })),
    });
  }
  return blocks;
}
