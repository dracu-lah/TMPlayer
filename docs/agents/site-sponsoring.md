# Site rules: sponsoring

Moved out of `site/AGENTS.md` unchanged. Read it before: anything about the support ask, sponsor sheet, Buy Me a Coffee, the support page.

## Sponsoring

- One quiet sponsor ask per page (user, 2026-12-10): the slim support card (`SupportSlim`, through
  `GiveBand`) near the end of a content page, with no heading, so a page's outline is only its own
  topics; plus the footer's "Keep TMPlayer going" link. No floating coffee card (CoffeeCard, retired)
  and no star band partway down a page (`StarBand` draws nothing unless `inset`). Dialog and sheet
  titles are styled paragraphs that the dialog's `aria-labelledby` names, never headings.
- The line about ads (`home.support_no_ads`) and the landscape offer cards (`StarLCard`, `GiveLCard`)
  stay for the support page and the changelog's list; elsewhere the slim card is the ask.
- Buy Me a Coffee is the primary way to chip in (user, 2026-10-18): wherever it stands beside
  GitHub Sponsors it is the larger button in their own brand (`CoffeeButton`: `#FFDD00`, their
  near-black text and their official cup from `public/brand/`, never redrawn or recoloured), and
  GitHub Sponsors is the quieter link under it. Links live in `src/lib/support.ts`; the page is
  `buymeacoffee.com/nevil.dev` (`/nevil` is somebody else).
- Every Buy Me a Coffee link (`data-bmc`) opens their widget in `CoffeeDialog`, a native
  `<dialog>` whose iframe app.js loads ahead of the click on the visitor's first scroll, touch, key
  or pointing at a support link (never for a runner that does not touch the page, nor with
  Save-Data), and stays a real link for a middle click or without scripting (user, 2026-10-20).
  `vercel.json`'s Permissions-Policy lets that frame use `payment`.
- The support sheet (`components/support/`, 2026-12-07) is the apps' sponsor sheet on the site:
  `SupportSheet` (amount slider 0, 49, 99, 199, 499 with 99 preselected and Pay by UPI in India,
  Buy Me a Coffee only elsewhere, "Did it go through?", the thank-you) is the /support/ page's
  first card and the body of `SupportDialog`; `SupportSlim` is the slim card on Home, the download
  page and the changelog; the footer has a "Keep TMPlayer going" link. The notches and the 7, 14,
  30 day ladder live in `src/lib/support.ts`, kept in step by hand with core's `SponsorPrompt`, and
  the words (`sponsor.*` in `i18n/en.json`) with core's `support` strings.
- The dialog opens only from a reader's press: a download (the file goes ahead first, nothing is
  prevented) or a slim card's Sponsor. Skip is as large as the pay button and has the focus; Esc,
  the backdrop and Skip close it. Once per visitor per ladder step (app.js, `tm-support` in
  localStorage), never on a timer, never without scripting or for a crawler. No countdown, nothing
  disabled, no fake urgency: declining never makes a download harder.
- It stays an offer: no popup that opens by itself, no nag, nothing locked.
- No payment app's mark (Google Pay or other) on the site (user, 2026-12-15): Pay by UPI is text, plus the QR. The price line is "Free. Optional support for the developer."
