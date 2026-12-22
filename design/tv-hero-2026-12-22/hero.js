/* One Home hero at 960 x 540 dp, drawn from a stance (how) and a page (what). 1 px is 1 dp. */
(() => {
const ICON = {
  play:'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"><path d="M7 4.5v15l12-7.5z"/></svg>',
  info:'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><circle cx="12" cy="12" r="9"/><path d="M12 11v5M12 8v.01"/></svg>',
  search:'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><circle cx="11" cy="11" r="7"/><path d="M16 16l5 5"/></svg>',
  home:'<svg viewBox="0 0 24 24" fill="currentColor"><path d="M4 11l8-7 8 7v9h-6v-6h-4v6H4z"/></svg>',
  chat:'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linejoin="round"><path d="M12 4a8 8 0 11-4 15l-4 1 1-4a8 8 0 017-12zM9 10h6M9 14h4"/></svg>',
  down:'<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 4v11M8 11l4 4 4-4M5 20h14"/></svg>',
  star:'<svg class="star" viewBox="0 0 24 24" fill="currentColor"><path d="M12 2.5l2.9 6.2 6.8.8-5 4.6 1.3 6.7-6-3.3-6 3.3 1.3-6.7-5-4.6 6.8-.8z"/></svg>' };
const BASE = location.pathname.replace(/[^/]*$/, '');
const P = window.PAGES = {
  tide:{name:'Tidewater Clerks',logo:'tidewater',art:'harbour',year:2019,genre:'Drama, Mystery',len:'2h 04m',rate:'8.0',dom:'#0f3a4c',desc:'Two night clerks at a harbour office notice that the same ferry has been signed in every evening for eleven years, and nobody has ever seen it leave.'},
  marigold:{name:'Marigold Engine',logo:'marigold',art:'market',year:2024,genre:'Comedy, Music',len:'1h 48m',rate:'7.1',dom:'#5a1f78',desc:'A street band rebuilds a steam organ out of parts from three broken scooters, one week before the largest night market of the year.'},
  monsoon:{name:'Velvet Monsoon',logo:'monsoon',art:'salt',year:2016,genre:'Romance',len:'2h 31m',rate:'7.4',dom:'#8fa6b5',desc:'After a hard year in the city, a young photographer goes home to the salt flats and starts talking to an old weather man who answers with questions.'},
  quiet:{name:'The Quiet Cartographers of the North',logo:'quiet',art:'lantern',year:2021,genre:'Adventure, History',len:'2h 12m',rate:'8.6',dom:'#5a3214',desc:'Three map makers winter in a hut that is on none of their maps.'},
  orbit:{name:'Orbit Nine',logo:'orbit',art:'dusk',year:2026,genre:'Science fiction',len:'1h 39m',rate:'6.9',dom:'#8a3a52',desc:'The ninth crew of a small station learns why the first eight all asked to stay for one more month, and why the lights stay on after they leave.'},
  comet:{name:'Paper Comet',logo:'comet',art:'faceleft',year:2011,genre:'Family',len:'1h 27m',rate:'7.8',dom:'#9a5a38',desc:'A girl posts a letter to a comet and gets an answer with a stamp from a town that closed in 1961.'},
  kite:{name:'Kitewright',logo:'kite',art:'kite',upright:true,year:2018,genre:'Drama',len:'1h 55m',rate:'7.2',dom:'#2b6a94',desc:'The last kite maker of a windy island takes on an apprentice who is afraid of heights.'},
  padded:{name:'Orbit Nine',logo:'padded',art:'dusk',year:2026,genre:'Science fiction',len:'1h 39m',rate:'6.9',dom:'#8a3a52',desc:'The ninth crew of a small station learns why the first eight all asked to stay for one more month.'},
  lowres:{name:'Harvest of Small Bells',art:'lowres',low:true,year:2009,genre:'Drama',len:'1h 41m',rate:'6.4',dom:'#8a3a52',desc:'A village choir with only four singers left enters a contest meant for forty.'},
  show:{name:'The Lamp Post Society',art:'dusk',show:true,year:2023,genre:'Crime',left:'24 min left',seen:.46,play:'Resume S2 E4',rate:'8.3',dom:'#8a3a52',desc:'Neighbours who only ever meet during power cuts begin to compare what each of them has seen from the window.'},
  none:{name:'Family trip evening walk',art:null,len:'12m',dom:'#2b4a5c'},
  nologo:{name:'Tidewater Clerks',art:'harbour',year:2019,genre:'Drama, Mystery',len:'2h 04m',dom:'#0f3a4c',desc:'Two night clerks at a harbour office notice that the same ferry has been signed in every evening for eleven years, and nobody has ever seen it leave.'},
  long:{name:'The Remarkably Patient and Occasionally Mistaken Travels of Two Lighthouse Inspectors and Their Goat',art:'harbour',year:2014,genre:'Comedy, Adventure',len:'1h 58m',rate:'7.0',dom:'#0f3a4c',desc:'An inspection that should take a week takes four years, and the goat keeps the only honest log book of the whole coast.'},
  word:{name:'Unterseekabelverlegungsschiffskapitaen',art:'lantern',year:2012,genre:'Documentary',len:'52m',rate:'7.7',dom:'#5a3214',desc:'A portrait of the man who laid the last cable across a cold and very quiet sea.'},
  ml:{name:'കടലാസ് തോണിക്കാരന്റെ മഴക്കാല കത്തുകൾ',lang:'ml',art:'salt',year:2022,genre:'നാടകം',len:'2 മണി 18 മി',rate:'8.1',dom:'#8fa6b5',desc:'മഴക്കാലത്ത് പുഴ കടക്കാൻ കഴിയാത്ത ഒരു ഗ്രാമത്തിലേക്ക് കടലാസ് തോണികളിൽ കത്തുകൾ എത്തിക്കുന്ന ഒരാളുടെ കഥ.'},
  ar:{name:'حارس المنارة الورقية',lang:'ar',rtl:true,art:'market',year:2020,genre:'دراما، مغامرة',len:'ساعتان و5 د',rate:'7.9',dom:'#5a1f78',play:'تشغيل',more:'التفاصيل',desc:'حارس عجوز يبني منارة من الورق كل شتاء، وتصل السفن إليها كل مرة رغم أن أحدا لا يعرف من أين يأتي ضوؤها.'},
  ja:{name:'紙の灯台守と十一月の船',lang:'ja',art:'harbour',year:2017,genre:'ドラマ',len:'2時間 6分',rate:'8.2',dom:'#0f3a4c',desc:'毎年十一月になると同じ船が港に入ってくる。古い灯台を守る兄弟は、その船がどこから来たのかを確かめるために海図を描き始める。'},
  hi:{name:'काग़ज़ की नाव और ग्यारहवीं बारिश',lang:'hi',art:'faceleft',year:2015,genre:'नाटक',len:'2 घं 9 मि',rate:'7.5',dom:'#9a5a38',desc:'हर बरसात में एक लड़की नदी में काग़ज़ की नाव छोड़ती है, और ग्यारहवीं बारिश में पहली बार जवाब आता है।'},
};
const DEF = {
  heroPic:{w:816,h:459}, across:[[0,1],[.10,.98],[.28,.93],[.42,.80],[.52,.60],[.64,.34],[.78,.12],[.92,.04],[1,.04]],
  foot:[[0,0],[.50,0],[.62,.18],[.74,.55],[.86,.88],[1,1]], ambient:.20, topA:[[0,.80],[.40,.66],[.62,.34],[.82,.10],[1,0]], topH:160,
  logo:{area:26000,maxW:448,maxH:120,minH:36,old:false}, step:18, btnY:296, btnH:52, btnMin:148, btnPad:24, btnGap:12, btnFont:20, icon:22,
  facts:'one', descLines:3, descW:448, factsCol:'#f2f4f5', descCol:'#d3d8db', dots:'pill', rowGap:28, bar:'new', layout:'stack', names:[[14,44,1],[34,38,2],[52,30,2],[999,24,3]], nameW:448, roomTop:90 };
const cv = document.createElement('canvas').getContext('2d');
const el = (cls, css, html='') => { const e = document.createElement('div'); e.className = cls; Object.assign(e.style, css); e.innerHTML = html; return e; };
const px = o => Object.fromEntries(Object.entries(o).map(([k, v]) => [k, typeof v === 'number' && !/pacity|zIndex|weight/i.test(k) ? v + 'px' : v]));
/* Where the ink of a text block stands inside its box: the first line's cap top and the last line's baseline. */
function ink(e, lines) {
  const s = getComputedStyle(e); cv.font = `${s.fontWeight} ${s.fontSize} ${s.fontFamily}`;
  const m = cv.measureText('H'), lh = parseFloat(s.lineHeight), base = (lh - m.fontBoundingBoxAscent - m.fontBoundingBoxDescent) / 2 + m.fontBoundingBoxAscent;
  const tall = /ml|hi|ar/.test(e.dataset.lang || '') ? .10 * parseFloat(s.fontSize) : 0;
  return { top: base - m.actualBoundingBoxAscent - tall, bottom: lh * (lines - 1) + base + tall, lh };
}
const grad = (dir, col, stops) => `linear-gradient(${dir},${stops.map(([p, a]) => `rgb(from ${col} r g b / ${a}) ${p * 100}%`).join(',')})`;
function mix(a, b, t) { const h = c => [1, 3, 5].map(i => parseInt(c.slice(i, i + 2), 16)); const x = h(a), y = h(b); return '#' + x.map((v, i) => Math.round(v + (y[i] - v) * t).toString(16).padStart(2, '0')).join(''); }
window.logoSize = (id, L) => {
  const g = LOGOS[id];
  if (L.old) { const [, , w, h] = g.old, k = Math.min(L.maxW / w, L.maxH / h); return { w: w * k, h: h * k, k, dx: -g.old[0] * k, dy: -g.old[1] * k }; }
  const [x, y, w, h] = g.ink, r = w / h; let H = Math.sqrt(L.area / r); H = Math.min(H, L.maxH, L.maxW / r); const k = H / h, hang = o => Math.min(o, 2.5 / k);
  return { w: w * k, h: H, k, dx: -(x + hang(g.optL)) * k, dy: -y * k, dxR: -(g.w - x - w + hang(g.optR)) * k };
};
window.hero = function (how = {}, what = 'tide', opt = {}) {
  const c = { ...DEF, ...how, logo: { ...DEF.logo, ...(how.logo || {}) } }, p = typeof what === 'string' ? P[what] : what, rtl = !!p.rtl, f = Math.min(opt.font || 1, 1.3);
  const G = '#0c0e10', S = rtl ? 'right' : 'left', E = rtl ? 'left' : 'right', to = rtl ? 'to left' : 'to right';
  const tv = document.createElement('div'); tv.className = 'tv'; tv.lang = p.lang || 'en'; if (rtl) tv.dir = 'rtl';
  const add = (cls, css, html) => { const e = el(cls, px(css), html); tv.append(e); return e; };
  document.body.append(tv);
  const lum = h => { const v = [1, 3, 5].map(i => { const x = parseInt(h.slice(i, i + 2), 16) / 255; return x <= .04045 ? x / 12.92 : ((x + .055) / 1.055) ** 2.4; }); return .2126 * v[0] + .7152 * v[1] + .0722 * v[2]; };
  let at = c.ambient; while (at > .02 && lum(mix(G, p.dom, at)) > .018) at -= .01;
  const amb = c.ambient ? mix(G, p.dom, at) : G, W = c.heroPic.w, H = c.heroPic.h, bottom = c.btnY + c.btnH, marks = [];
  const picH = c.heroPic.frame || H;
  if (c.ambient) add('amb', { left: 0, top: 0, width: 960, height: picH, background: amb });
  // The picture at the end.
  const pic = add('pic', { [E]: c.heroPic.e || 0, top: c.heroPic.y || 0, width: W, height: picH, borderRadius: c.heroPic.round || 0 });
  if (p.art) {
    const src = `${opt.base || ''}art/${p.art}.jpg`;
    if (p.upright && !how.today) pic.innerHTML = `<img src="${src}" style="${E}:0;top:0;height:${picH}px;width:${Math.round(picH * .667)}px">`;
    else if (p.low && !how.today) { pic.innerHTML = ''; add('', { [E]: 48, top: c.roomTop, width: Math.round((c.btnY - c.step - c.roomTop) * 16 / 9), height: c.btnY - c.step - c.roomTop, borderRadius: 12, background: `url(${src}) center/cover`, boxShadow: `inset 0 0 0 1px #f2f4f51f` }); }
    else pic.innerHTML = `<img src="${src}" style="left:0;top:0;width:${W}px;height:${H}px;object-position:center ${c.heroPic.cy ?? 0}%">`;
    if (p.upright && !how.today) { const w = Math.round(picH * .667), h = picH;
      const o = el('', px({ position: 'absolute', [E]: 0, top: 0, width: w, height: h })); o.style.background = `${grad(to, amb, [[0, 1], [.12, .88], [.36, .4], [.62, .08], [1, .04]])}`; pic.append(o); }
  } else pic.innerHTML = `<div style="position:absolute;inset:0;background:radial-gradient(circle at ${rtl ? 26 : 74}% 40%,${mix(G, p.dom, .95)},${mix(G, p.dom, .25)} 70%)"></div>`;
  if (c.across && !(p.upright || p.low) || (c.across && how.today)) add('', { [E]: c.heroPic.e || 0, top: c.heroPic.y || 0, width: W + (c.ambient ? 1 : 0), height: picH, borderRadius: c.heroPic.round || 0, background: grad(to, c.ambient ? amb : G, c.across) });
  if (c.foot) add('', { left: 0, top: c.heroPic.y || 0, width: 960, height: picH, background: grad('to bottom', G, c.foot) });
  if (c.topA) add('', { left: 0, top: 0, width: 960, height: c.topH, background: grad('to bottom', c.ambient ? amb : G, c.topA) });
  if (c.panel) add('', { left: 0, top: 0, width: 960, height: 540, background: c.panel });
  // The bar.
  const off = c.bar === 'new' ? 48 : 53, offE = c.bar === 'new' ? 48 : 57;
  add('bar', {}, `<div class="ava" style="${S}:${off}px">K</div>` + [['search', 'Search', 129], ['home', 'Home', 247], ['chat', 'Chats', 358], ['down', 'Downloads', 468]].map(([i, t, x]) => `<div class="tab ${i === 'home' ? 'on' : ''}" style="${S}:${x}px">${ICON[i]}${t}</div>`).join('')
    + `<div class="app" style="${E}:${offE}px"><svg viewBox="0 0 40 40"><path d="M16 9v13l11-6.500z" fill="#fff"/><path d="M8 30h16" stroke="#38a7f5" stroke-width="2.500" stroke-linecap="round"/><circle cx="25" cy="30" r="3" fill="#fff"/><path d="M28 30h4" stroke="#555" stroke-width="2.500" stroke-linecap="round"/></svg></div>`);
  // Buttons: they never move.
  const one = opt.one, start = c.layout === 'center' ? null : (c.start || 48);
  const mk = (i, t, foc, calm) => `<div class="btn ${foc ? 'foc' : calm ? 'calm' : ''}" style="height:${c.btnH}px;min-width:${c.btnMin}px;padding:0 ${c.btnPad}px;gap:${c.btnTextGap || 8}px;font-size:${c.btnFont * f}px"><span style="width:${c.icon}px;height:${c.icon}px;margin-inline-start:-2px">${ICON[i]}</span>${t}</div>`;
  const b = add('btns', { [S]: start ?? 0, ...(start == null ? { width: 960, justifyContent: 'center' } : {}), top: c.btnY, gap: c.btnGap }, mk('play', p.play || 'Play', opt.focus !== 'more' && opt.focus !== 'none', true) + mk('info', p.more || 'Details', opt.focus === 'more'));
  marks.push(['Play', c.btnY, bottom]);
  // Dots at the end of the buttons' line.
  if (!one && c.dots !== 'none') { const n = 5, at = opt.at || 0, d = c.dots;
    const s = d === 'old' ? [10, 36, 6] : d === 'bar' ? [18, 34, 6, 4] : d === 'ring' ? [8, 8, 10] : [8, 28, 8];
    const dt = add('dots', { [E]: d === 'old' ? 59 : c.dotsE ?? 48, top: c.btnY, height: c.btnH, gap: s[2], ...(c.layout === 'center' ? { left: 0, right: 0, justifyContent: 'center', top: c.btnY + c.btnH + 14, height: 8 } : {}) }, Array.from({ length: n }, (_, i) => `<b style="width:${i === at ? s[1] : s[0]}px;height:${s[3] || s[0]}px;${d === 'old' ? `opacity:${i === at ? 1 : .5}` : `background:rgb(242 244 245 / ${i === at ? 1 : .55});box-shadow:0 0 0 2px #0c0e1059`}"></b>`).join('')); }
  // The words, from the buttons up, one step between the ink of each pair.
  let y = c.btnY - c.step; const col = { [S]: start ?? 0, ...(start == null ? { width: 960, textAlign: 'center' } : {}) };
  const up = (e, lines, label) => { const i = ink(e, lines); const top = y - i.bottom; e.style.top = top + 'px'; marks.push([label, top + i.top, y]); y = top + i.top - c.step; };
  const room = c.roomTop, small = /ml|hi|ar/.test(p.lang || '');
  const full = p.logo && !c.logo.old ? logoSize(p.logo, c.logo).h : 0, factsH = 11 + c.step;
  if (!c.logo.old && c.descLines === 3 && !c.descAt) { const need = (p.logo ? full : 76 * Math.min(f, 1.15)) + factsH * f + c.step + (small ? 26 : 24) * f * 3; if (c.btnY - c.step - need < c.roomTop) c.descLines = 2; }
  if (p.desc && c.descLines) { const words = f * (small ? 26 : 24);
    const e = add('desc w', { ...col, width: start == null ? 960 : c.descW, padding: start == null ? '0 230px' : 0, fontSize: 16 * f, lineHeight: words, color: c.descCol, ...(c.descCss || {}) }); e.dataset.lang = p.lang || ''; e.textContent = p.desc; e.style.webkitLineClamp = opt.descLines || c.descLines;
    if (c.descAt) { e.style.top = c.descAt.top + 'px'; } else up(e, Math.min(c.descLines, Math.round(e.offsetHeight / words)), 'Description'); }
  const sep = c.facts === 'chips' ? '' : '<i></i>', bits = [p.show ? 'Series' : null, p.year, p.genre, p.left ? `<span class="trk"><b style="width:${p.seen * 100}%"></b></span>${p.left}` : p.len, p.rate && c.facts !== 'norate' ? ICON.star + p.rate : null].filter(Boolean);
  if (bits.length && c.facts !== 'none') { const e = add('facts w', { ...col, fontSize: 16 * f, lineHeight: 24 * f, color: c.factsCol, fontWeight: c.factsW || 500, ...(start == null ? { justifyContent: 'center' } : {}) }, c.facts === 'chips' ? bits.map(b => `<u>${b}</u>`).join('') : bits.join(sep)); e.dataset.lang = p.lang || ''; up(e, 1, 'Facts'); }
  const max = Math.min(c.logo.maxH, y - room), L = { ...c.logo, maxH: c.logo.old ? c.logo.maxH : max };
  if (p.logo && !opt.held) { const z = logoSize(p.logo, L), g = LOGOS[p.logo]; const sunk = g.sunk > .6 && !c.logo.old;
    const x = start == null ? (960 - z.w) / 2 : start; y = c.logoAt ?? y;
    const e = document.createElement('img'); e.src = `${opt.base || ''}logos/${p.logo}.png`; Object.assign(e.style, px({ [S]: x + (rtl ? z.dxR : z.dx), top: y - z.h + z.dy, width: g.w * z.k, height: g.h * z.k }));
    if (sunk) e.style.filter = 'url(#lift)'; else if (c.logo.old && g.mean < .15 && g.mean < .02) e.style.filter = 'brightness(0) invert(.95)';
    e.className = 'logo w'; e.style.position = 'absolute'; tv.append(e); marks.push(['Logo', y - z.h, y]); tv.logo = z;
  } else if (opt.held) { add('', { [S]: start, top: y - 56, width: 260, height: 56, borderRadius: 12, background: '#1a1d20' }); }
  else { const n = [...p.name].reduce((a, ch) => a + (/[\u2E80-\u9FFF\u3040-\u30FF]/.test(ch) ? 2 : 1), 0); let st = c.names.findIndex(s => n <= s[0]); let e, z, lines;
    for (; st < c.names.length; st = Math.min(st + 1, c.names.length) ) { z = c.names[st]; e?.remove(); const fs = z[1] * Math.min(f, 1.15) * (small ? .86 : 1), lh = Math.round(fs * (small ? 1.38 : 1.14));
      e = add('name w', { ...col, width: start == null ? 960 : c.nameW, padding: start == null ? '0 200px' : 0, fontSize: fs, lineHeight: lh, letterSpacing: small || rtl || p.lang ? 0 : fs * -.012 }); e.dataset.lang = p.lang || ''; e.textContent = p.name; e.style.webkitLineClamp = 9; e.style.fontWeight = c.nameWeight || 700; lines = Math.round(e.offsetHeight / lh); cv.font = `${c.nameWeight || 700} ${fs}px Mark`; const wide = Math.max(...p.name.split(' ').map(w => cv.measureText(w).width)); if ((wide <= c.nameW || opt.anyword) && lines <= z[2] && lines * lh <= max + 14) break; }
    let k = 1; cv.font = `700 24px Mark`; const long1 = Math.max(...p.name.split(' ').map(w => cv.measureText(w).width)); if (long1 > c.nameW) { k = Math.max(20, 23 * c.nameW / long1); e.style.fontSize = k + 'px'; e.style.lineHeight = Math.round(k * 1.14) + 'px'; lines = Math.round(e.offsetHeight / parseFloat(e.style.lineHeight)); }
    lines = Math.min(lines, z[2], Math.max(1, Math.floor((max + 14) / parseFloat(e.style.lineHeight)))); e.style.webkitLineClamp = lines; e.style.paddingBottom = '.17em'; e.style.boxSizing = 'content-box'; y -= !small && /[gjpqy]/.test(p.name.split(' ').slice(-2).join('')) ? parseFloat(e.style.fontSize) * .1 : 0; if (start != null && !small) { cv.font = `700 ${e.style.fontSize} Mark, 'Noto Sans CJK JP'`; e.style[rtl ? 'marginRight' : 'marginLeft'] = cv.measureText(p.name[0]).actualBoundingBoxLeft + 'px'; }; if (c.logoAt) y = c.logoAt; up(e, lines, 'Name'); }
  // The first row, standing still and peeking.
  const rh = add('rowh', { [S]: 48, top: 0 }, p.lang === 'ar' ? 'أضيف حديثا' : 'Recently added'), ri = ink(rh, 1), hy = bottom + c.rowGap - ri.top; rh.style.top = hy + 'px'; marks.push(['Row heading', bottom + c.rowGap, hy + ri.bottom]);
  const cy = hy + ri.bottom + (c.headGap || 20);
  ['harbour:Tidewater Clerks', 'market:Marigold Engine', 'salt:Velvet Monsoon', 'lantern:Quiet North', 'dusk:Orbit Nine', 'faceleft:Paper Comet', 'kite:Kitewright'].forEach((s, i) => { const [a, t] = s.split(':'); add('card', { [S]: 48 + i * 138, top: cy, backgroundImage: `linear-gradient(transparent 45%,#000b),url(${opt.base || ''}art/${a}.jpg)` }); });
  marks.push(['Cards', cy, cy + 189]); tv.marks = marks; tv.ground = amb; tv.cardsTop = cy;
  if (opt.guides) { const w = (l, t, ww, h) => add('gl', { left: l, top: t, width: ww, height: h });
    w(48, 0, .75, 540); w(911.25, 0, .75, 540); w(0, c.btnY + c.btnH / 2, 960, .75); const m = [['Bar', 31, 71], ...marks.slice().sort((a, b) => a[1] - b[1])];
    m.forEach(([n, a, z], i) => { if (n !== 'Cards') w(0, z, 520, .5); w(0, a, 520, .5); if (i) { const g = a - m[i - 1][2]; add('gt', { left: 524, top: (a + m[i - 1][2]) / 2 - 6 }, `${m[i - 1][0]} to ${n}: ${g.toFixed(1)} dp`); } }); }
  if (how.today) tv.querySelectorAll('.btn:not(.foc)').forEach((e, i) => e.style.background = e.classList.contains('calm') ? '#4c5053' : '#23272a');
  if (opt.bare) tv.querySelectorAll('.name,.desc,.facts,.tab,.dots,.btns,.rowh').forEach(e => e.style.opacity = 0), tv.querySelector('.logo')?.remove();
  tv.remove(); return tv;
};
/* The stances. "today" is the app as it is on main. */
window.STANCES = {
  today:{today:true,descLines:2,nameWeight:800,step:12,heroPic:{w:960,h:540,frame:437},across:[[0,.78],[.06,.76],[.12,.70],[.18,.61],[.24,.51],[.30,.39],[.36,.27],[.42,.17],[.48,.08],[.54,.02],[.6,0]],foot:[[0,.1],[.42,.1],[.6,.4],[.8,.82],[1,1]],ambient:0,topA:[[0,.85],[.6,.35],[1,0]],topH:105,logo:{old:true,maxW:340,maxH:40},btnY:247,btnH:56,btnMin:180,btnPad:28,btnFont:22,icon:26,descW:528,descCol:'#aeb5bb',dots:'old',rowGap:41,bar:'old',names:[[14,36,1],[28,30,1],[48,26,1],[999,22,1]],nameW:340,roomTop:80},
  marquee:{ambient:0,heroPic:{w:960,h:540,frame:459},across:[[0,.96],[.2,.92],[.38,.82],[.5,.62],[.62,.34],[.76,.08],[.88,0]]},
  ambient:{},
  lowline:{descAt:{top:292},descCss:{left:'400px',width:'330px'},logo:{area:34000,maxH:128},across:[[0,.7],[.3,.5],[.6,.12],[1,0]],foot:[[0,0],[.3,.1],[.5,.62],[.66,.9],[1,1]],heroPic:{w:960,h:540,frame:459},ambient:0},
  poster:{descLines:0,logo:{area:48000,maxW:520,maxH:150},ambient:0,heroPic:{w:960,h:540,frame:459},across:[[0,.88],[.3,.72],[.5,.36],[.7,.05],[1,0]]},
  card:{heroPic:{w:864,h:486,frame:288,e:48,y:84,round:20,cy:20},ambient:0,topA:null,foot:null,across:[[0,.95],[.3,.86],[.5,.6],[.7,.2],[1,0]],start:76,btnY:300,btnH:48,rowGap:26,roomTop:108,dotsE:76,logo:{area:20000,maxH:84},descW:410},
  split:{heroPic:{w:520,h:360,frame:360,cy:30},ambient:.34,foot:[[0,0],[.75,0],[.98,1],[1,1]],across:[[0,1],[.02,.9],[.22,.18],[.4,0],[1,0]],topA:null},
  centre:{layout:'center',heroPic:{w:960,h:540,frame:459},ambient:0,across:null,panel:'radial-gradient(ellipse 60% 46% at 50% 46%,#0c0e10d8,#0c0e1099 55%,#0c0e1000)',btnY:272,rowGap:42},
};
window.FINAL = {};
/* One part changed at a time, the rest as chosen. */
window.PARTS = {
  'Logo': [['Fit in 340 x 40 (today)', {logo:{old:true,maxW:340,maxH:40}}], ['Same width, 300 dp', {logo:{area:1e9,maxW:300,maxH:200}}], ['Same area, 17,000 dp2', {logo:{area:17000}}], ['Same area, 26,000 dp2 (chosen)', {}], ['Same area, 40,000 dp2', {logo:{area:40000,maxW:560,maxH:170},roomTop:40}]],
  'Facts': [['One line, drawn dots (chosen)', {}], ['Boxes', {facts:'chips'}], ['Muted', {factsCol:'#aeb5bb'}], ['Heavy', {factsW:700}]],
  'Description': [['Up to three lines, 448 dp (chosen)', {}], ['One line', {descLines:1}], ['Wide, 640 dp', {descW:640}], ['Muted ink', {descCol:'#8a9297'}], ['None', {descLines:0}]],
  'Buttons': [['52 dp, 20 sp (chosen)', {}], ['56 dp, 22 sp, 180 wide (today)', {btnH:56,btnMin:180,btnPad:28,btnFont:22,icon:26,btnY:292}], ['44 dp, 16 sp', {btnH:44,btnMin:120,btnPad:18,btnFont:16,icon:20,btnY:300}], ['As wide as the word', {btnMin:0}]],
  'Dots': [['Pill and dots with a dark edge (chosen)', {}], ['Today', {dots:'old'}], ['Bars', {dots:'bar'}], ['Equal dots', {dots:'ring'}]],
  'Picture and scrim': [['85% wide, page colour from the picture (chosen)', {}], ['Full width, today\'s fade', {ambient:0,heroPic:{w:960,h:540,frame:459},across:[[0,.78],[.12,.70],[.24,.51],[.36,.27],[.48,.08],[.6,0]]}], ['Full width, deeper fade', {ambient:0,heroPic:{w:960,h:540,frame:459},across:[[0,.96],[.2,.92],[.38,.82],[.5,.62],[.62,.34],[.76,.08],[.88,0]]}], ['Hard panel', {ambient:0,heroPic:{w:960,h:540,frame:459},across:[[0,.94],[.52,.94],[.56,0],[1,0]]}]],
  'The next row': [['28 dp gap, two thirds of a poster (chosen)', {}], ['Heading only', {btnY:380,roomTop:150}], ['Whole posters', {btnY:236,roomTop:84,descLines:1}]],
};
document.addEventListener('DOMContentLoaded', () => document.body.insertAdjacentHTML('beforeend', '<svg width="0" height="0" style="position:absolute"><filter id="lift" color-interpolation-filters="sRGB"><feColorMatrix values=".16 0 0 0 .84 0 .16 0 0 .85 0 0 .16 0 .86 0 0 0 1 0"/></filter></svg>'));
})();
