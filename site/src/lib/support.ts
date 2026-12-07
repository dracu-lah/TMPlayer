// Where the site's support links go. One place, so the floating card, the support offer, the
// footers and the support page cannot drift apart. nevil.dev is the Buy Me a Coffee page the app's
// About screen links too (buymeacoffee.com/nevil is somebody else's).
export const BMC_URL = 'https://buymeacoffee.com/nevil.dev';
export const SPONSORS_URL = 'https://github.com/sponsors/dracu-lah';

// Buy Me a Coffee takes cards and PayPal, neither of which most of TMPlayer's readers use: they
// are in India and pay by UPI (user, 2026-11-01). The pay link is what a UPI app reads, and what
// /brand/upi-qr.svg encodes, so GPay, PhonePe, Paytm, BHIM or a bank app all take it. On a phone
// the link opens the app; a computer or a television gets the QR and the ID to copy, since there
// is nothing there to open and a phone cannot scan its own screen.
export const UPI_ID = 'nevilnicks4321@okaxis';
export const UPI_LINK = `upi://pay?pa=${UPI_ID}&pn=TMPlayer&cu=INR&tn=${encodeURIComponent('TMPlayer support')}`;
export const UPI_QR = '/brand/upi-qr.svg';

// The amount slider and the snooze ladder, kept in step by hand with core's SponsorPrompt
// (core/src/commonMain/kotlin/com/tmplayer/data/SponsorPrompt.kt: NOTCHES, DEFAULT_NOTCH) and
// SponsorSnooze (DAYS): the same notches and the same 7, 14, 30 days on the site as in the apps.
// Rupees, for UPI only: outside India the sheet has no slider and Buy Me a Coffee picks the amount.
// app.js reads them from the sheet's data attributes, so this is the one copy on the site.
export const NOTCHES = [0, 49, 99, 199, 499];
export const DEFAULT_NOTCH = 99;
export const SNOOZE_DAYS = [7, 14, 30];
