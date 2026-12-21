const fs = require('fs'), D = __dirname + '/../lab/';
let s = fs.readFileSync(D + 'lab3.js', 'utf8');
const cut = (a, b, t) => { const i = s.indexOf(a), j = s.indexOf(b, i); if (i < 0 || j < 0) throw 'missing ' + a + ' .. ' + b; s = s.slice(0, i) + t + s.slice(j); };
const rep = (a, b) => { if (!s.includes(a)) throw 'missing ' + a; s = s.replace(a, () => b); };

rep("G = { scene: 'move'", "G = { scene: 'still'");
cut('const USUAL', 'const N =', `const ASK = [['AB', 'Amina B.', 1, 'Gwagwalada', true, 4.9], ['TK', 'Tosin K.', 2, 'Abaji', false, 4.6], ['EU', 'Emeka U.', 1, 'Jabi Park', true, null]];
const STEP = [['Pick up Amina', 'Gwagwalada junction', '12 min', '14 km', 'AB', 'Amina', .27], ['Pick up Chidi', 'Abaji motor park', '38 min', '52 km', 'CO', 'Chidi', .58], ['Drive to Lokoja', 'Ganaja Junction', '1 hr 20', '110 km', '', '', .95]];
`);
cut('const PH = {', 'const S = {}', `const PH = {
  driver: { t: 'Driver home', d: 'Upcoming Trip is a note stuck over the form. Swipe it sideways or tap Peel off, and it drops into its own place below.', opt: [['Trip', 'dr', { next: 'Upcoming', soon: 'Leaving soon', none: 'None' }], ['Location', 'gps', { on: 'On', off: 'Off' }]], n: ['Publish a ride stays visible under the note', 'The pin button sticks the note back on top', 'Riders waiting for an answer replace Your usual routes', 'Leaving soon turns the note into the way to start the trip'] },
  road: { t: 'On the road', d: 'A full screen of its own, made to be read at a glance. Play the whole trip: arrive, enter a code, end the trip.', opt: [['Location', 'gps', { on: 'On', off: 'Off' }]], n: ['Type any 4 digits as the code; 0000 shows a wrong one', 'One next step at a time, with one big button', 'Directions hands over to the phone\\'s own maps app', 'Swipe-proof: the arrow returns to Home without ending the trip'] },
  rider: { t: 'Rider home and calendar', d: 'Open Date and swipe. The days now follow each other like a snake, and the bottom-left day slips between the rows to the top right.', opt: [['Trips near you', 'near', { some: 'Found', none: 'None', off: 'Location off' }]], n: ['Your chosen still scene', 'The movement follows your finger, forwards and backwards', 'With reduced motion on, the days simply slide'] },
};
`);
rep("screen: k == 'pick' ? 'pick' : 'home', role: k == 'driver' ? 'drive' : 'ride', from: 'Abuja', to: k == 'pick' ? 'Lokoja' : '', date: 1, seats: k == 'driver' ? 4 : k == 'pick' ? 2 : 1",
  "screen: k == 'road' ? 'road' : 'home', role: k == 'rider' ? 'ride' : 'drive', from: 'Abuja', to: '', date: 1, seats: k == 'rider' ? 1 : 4, gps: 'on', stuck: true, asks: [0, 1, 2], i: 0, ph: 'go', code: '', tries: 5, at: .08");
cut('<div class="opt"><span>', '  <div class="ph">', "${v.opt.map(([l, key, o]) => `<div class=\"opt\"><span>${l}</span><div class=\"seg\" role=\"group\" aria-label=\"${l}\">${Object.entries(o).map(([x, t]) => `<button data-o=\"${key}\" data-x=\"${x}\">${t}</button>`).join('')}</div></div>`).join('')}\n");
rep('<div class="lay pk2"></div>', '<div class="lay pk2"></div><div class="lay rdz"></div>');

// ---- driver home: sticky note + requests
cut('const run = s =>', 'const body = k =>', `const who = s => \`<div class="who"><span>AM</span><span>CO</span>\${[1, 2].map(() => \`<span class="e">\${im('seat')}</span>\`).join('')}</div>\`;
const note = s => { const soon = s.dr == 'soon'; return \`<div class="note \${s.stuck ? 'on' : ''}"><i class="tape"></i>
  <div class="row sp"><b class="nt1">Upcoming Trip</b><button class="peel" data-a="stick">\${s.stuck ? ic('hand-swipe-right', 'bold') + 'Peel off' : ic('push-pin') + 'Stick on top'}</button></div>
  <h4>Abuja to Lokoja</h4><p>\${soon ? 'Leaves in 40 minutes, at 07:30' : 'Thursday at 07:30, in 3 days'}</p>
  <div class="row sp nb">\${who(s)}<button class="nbtn" data-a="\${soon ? 'start' : 'say'}" data-t="Ride details open here.">\${soon ? ic('steering-wheel') + 'Start trip' : 'Manage'}</button></div></div>\`; };
const asks = s => { const L = s.asks.map(i => [i, ASK[i]]); return \`<div><h4>\${L.length ? 'Waiting for your answer' : 'Requests'}</h4>\${L.length ? L.map(([i, [ini, n, c, p, ok, r]]) => \`<div class="ak" data-i="\${i}"><span class="av">\${ini}</span><span class="g"><b class="el">\${n} \${ok ? ic('seal-check') : ''}</b><small class="el">\${sl(c)}, joins at \${p}</small><small>\${r ? ic('star') + ' ' + r : 'New rider'}</small></span><button class="no" data-a="ans" data-n="\${i}" data-x="no" aria-label="Decline \${n}">\${ic('x', 'bold')}</button><button class="yes" data-a="ans" data-n="\${i}" data-x="yes" aria-label="Accept \${n}">\${ic('check', 'bold')}</button></div>\`).join('')
  : \`<div class="es">\${im('wait', '', 'style="width:170px"')}<h4>\${s.dr == 'none' ? 'Riders will show up here' : 'All answered'}</h4><small>\${s.dr == 'none' ? 'Publish a ride and people going your way can ask to join.' : 'We\\'ll tell you the moment someone else asks to join.'}</small></div>\`}</div>\`; };
const gpsCard = () => \`<div class="gps">\${im('pin')}<span class="g"><b>Your location is off</b><small>Riders can't see you coming, and you can't start a trip.</small></span><button data-a="gpson">Turn on</button></div>\`;
`);
rep("${form(s)}${d ? run(s) + usual() : ticket() + near(s)}", "${d && s.gps == 'off' ? gpsCard() : ''}<div class=\"fw\">${form(s)}${d && s.stuck && s.dr != 'none' ? note(s) : ''}</div>${d ? (!s.stuck && s.dr != 'none' ? note(s) : '') + asks({ ...s, asks: s.dr == 'none' ? [] : s.asks }) : ticket() + near(s)}");
rep("  const r = $(k, '.role');", "  if (d && s.stuck && s.dr != 'none') peelable(k);\n  const r = $(k, '.role');");

// ---- calendar: one line of days bending through two rows, moved cell by cell from the head
cut('// ---- two-row calendar', '// ---- seats', `// ---- snake calendar. Everything is a pure function of the scroll position, so it plays backwards too.
const slot = p => p < 5 ? [p, 0] : [p - 5, 1], ez = t => t * t * (3 - 2 * t), cl = t => Math.max(0, Math.min(1, t)), calm = matchMedia('(prefers-reduced-motion:reduce)').matches;
const LAG = 1.6; // how far the tail trails the head
const crawl = (i, o) => {
  const n = Math.floor(o + 1e-6), f = Math.max(0, o - n), p = i - n; if (p < 0 || p > 10) return null;
  const t = calm ? f : ez(cl(f * (1 + LAG) - LAG * p / 10));
  if (p == 5) { const y = 1 - .5 * ez(cl(t / .28)) - .5 * ez(cl((t - .72) / .28)), m = Math.sin(Math.PI * t); return { x: 4 * ez(cl((t - .06) / .88)), y, k: 1 - .52 * Math.min(1, m * 1.8), v: 1, z: t > 0 && t < 1 ? 3 : 1 }; }
  const [x, y] = slot(p), edge = p == 0 ? 1 - t : p == 10 ? t : 1;
  return { x: x - t, y: y + (calm ? 0 : Math.sin(Math.PI * t) * (y ? .07 : -.07)), k: .5 + .5 * edge, v: edge, z: 1 };
};
const calendar = (k, s) => {
  sheet(k, \`<div class="ch"><button data-a="calby" data-n="-5" aria-label="Earlier days">\${ic('caret-left', 'bold')}</button><h4 class="mo"></h4><button data-a="calby" data-n="5" aria-label="Later days">\${ic('caret-right', 'bold')}</button></div>
    <div class="cal" tabindex="0" aria-label="Days"><div class="trk2">\${Array.from({ length: 21 }, (_, i) => \`<i style="left:\${i * 4}%"></i>\`).join('')}<div class="win"><div class="snk">\${DAYS.map((d, j) => \`<div data-i="\${j}"><button data-a="day" data-n="\${j}" aria-pressed="\${j == s.date}" aria-label="\${d.w} \${d.n} \${d.M}"><small>\${j == 0 ? 'Today' : d.n == 1 ? d.m : d.w}</small>\${d.n}</button></div>\`).join('')}</div></div></div></div>
    <small style="display:block;text-align:center;margin-top:12px">Swipe for more days, up to 30 ahead</small>\`);
  const c = $(k, '.cal'), cell = () => c.clientWidth / 5, H = 86;
  const draw = () => {
    const o = Math.min(20, c.scrollLeft / cell());
    for (const e of $(k, '.snk').children) { const q = crawl(+e.dataset.i, o), on = q && q.v > .03; e.style.visibility = on ? 'visible' : 'hidden'; if (on) { e.style.transform = \`translate(\${q.x * 100}%,\${q.y * H}px) scale(\${q.k})\`; e.style.opacity = q.v; e.style.zIndex = q.z; } }
    const a = DAYS[Math.round(o)], z = DAYS[Math.min(29, Math.round(o) + 9)]; $(k, '.mo').textContent = a.M == z.M ? a.M : \`\${a.M.split(' ')[0]} to \${z.M}\`;
    const [p, n] = $(k, '.ch').querySelectorAll('button'); p.disabled = o < .5; n.disabled = o > 19.5;
  };
  // arrows and wheel move at a pace you can follow
  c.by = d => { clearInterval(c.tm); const from = c.scrollLeft, to = Math.max(0, Math.min(20, Math.round(from / cell()) + d)) * cell(), T = calm ? 1 : 260 + 190 * Math.abs(d), t0 = performance.now(); c.classList.add('drag');
    c.tm = setInterval(() => { if (!c.isConnected) return clearInterval(c.tm); const t = cl((performance.now() - t0) / T); c.scrollLeft = from + (to - from) * t; draw(); if (t == 1) { clearInterval(c.tm); c.classList.remove('drag'); } }, 16); };
  c.onscroll = draw; c.scrollLeft = Math.min(20, Math.max(0, s.date - 7)) * cell(); draw();
  c.onwheel = e => { if (Math.abs(e.deltaY) > Math.abs(e.deltaX)) { e.preventDefault(); if (!c.classList.contains('drag')) c.by(Math.sign(e.deltaY)); } };
  c.onkeydown = e => { const d = { ArrowRight: 1, ArrowLeft: -1 }[e.key]; if (d) { e.preventDefault(); c.by(d); } };
  c.onpointerdown = e => { clearInterval(c.tm); if (e.pointerType != 'mouse') return c.classList.remove('drag'); const x0 = e.clientX, l0 = c.scrollLeft; c.moved = false;
    const mv = e => { if (Math.abs(e.clientX - x0) > 6) { c.moved = true; c.classList.add('drag'); } if (c.moved) c.scrollLeft = l0 - (e.clientX - x0); };
    const up = () => { removeEventListener('pointermove', mv); removeEventListener('pointerup', up); if (c.moved) { c.by(0); setTimeout(() => c.moved = false, 60); } };
    addEventListener('pointermove', mv); addEventListener('pointerup', up); };
};
`);
rep("calby: (k, s, b) => { const c = $(k, '.cal'); c.scrollBy({ left: b.dataset.n * c.clientWidth / 5, behavior: 'smooth' }); }", "calby: (k, s, b) => $(k, '.cal').by(+b.dataset.n)");

// ---- peel gesture and the on-the-road screen
rep('// ---- interactions\n', `// ---- sticky note: same element in two places, flown between them
const stick = (k, from) => {
  const s = S[k], a = from || $(k, '.note').getBoundingClientRect(); s.stuck = !s.stuck; body(k);
  const n = $(k, '.note'), sc = $(k, '.scr'), b = n.getBoundingClientRect(), down = s.stuck ? -sc.scrollTop : Math.max(0, b.bottom - $(k, '.ph').getBoundingClientRect().bottom + 110);
  if (!calm) n.animate([{ transform: \`translate(\${a.left - b.left}px,\${a.top - b.top}px) rotate(\${s.stuck ? 0 : 5}deg)\`, zIndex: 9 }, { transform: \`translate(0,\${s.stuck ? -14 : 10}px) rotate(\${s.stuck ? -4 : 1.5}deg)\`, zIndex: 9, offset: .8 }, { transform: s.stuck ? 'rotate(-1.6deg)' : 'none', zIndex: 9 }], { duration: 620, easing: 'cubic-bezier(.3,.1,.2,1)' });
  sc.scrollBy({ top: down, behavior: calm ? 'instant' : 'smooth' });
};
const peelable = k => { const n = $(k, '.note'); n.onpointerdown = e => {
  if (e.target.closest('button')) return; const x0 = e.clientX; let dx = 0; n.setPointerCapture(e.pointerId);
  n.onpointermove = e => { dx = e.clientX - x0; n.style.transform = \`translate(\${dx}px,\${Math.abs(dx) * .12}px) rotate(\${-1.6 + dx * .05}deg)\`; };
  n.onpointerup = n.onpointercancel = e => { n.onpointermove = n.onpointerup = n.onpointercancel = null; if (e.type == 'pointerup' && Math.abs(dx) > 80) stick(k, n.getBoundingClientRect()); else { n.style.transition = 'transform .4s cubic-bezier(.34,1.56,.64,1)'; n.style.transform = ''; setTimeout(() => n.style.transition = '', 420); } };
}; };
// ---- on the road
const PATH = 'M200 1440C200 1330 90 1290 110 1180S290 1040 270 930 100 800 130 680 300 560 270 440 170 300 200 170';
const road = k => {
  $(k, '.rdz').innerHTML = \`<div class="wd"><svg width="400" height="1500"><path d="M-10 1180q70-90 60-260t60-230-120-330z" fill="#A9D3FA"/><path d="M410 1300q-120-60-90-220t100-160zM410 640q-90 0-70-150t80-110z" fill="#B4DBB8"/><g fill="none" stroke="#fff" stroke-width="7"><path d="M-10 1330 410 1240M110 1180 410 1110M-10 960 270 930 410 960M-10 640l140 40 280 60M270 440 410 380M-10 400l280 40"/></g><path d="\${PATH}" fill="none" stroke="#fff" stroke-width="30" stroke-linecap="round"/><path d="\${PATH}" fill="none" stroke="#1A5FE0" stroke-width="15" stroke-linecap="round"/><path class="gone" d="\${PATH}" fill="none" stroke="#A9B8D3" stroke-width="15" stroke-linecap="round"/></svg>
    \${im('abuja', 'lm', 'style="left:226px;top:1240px;width:170px"')}\${im('town', 'lm', 'style="left:4px;top:850px;width:150px"')}\${im('town', 'lm', 'style="left:250px;top:560px;width:140px"')}\${im('lokoja', 'lm', 'style="left:10px;top:120px;width:190px"')}
    <span class="pins"></span><i class="pu"></i>\${im('away', 'me2')}</div>
    <button class="rb r3" data-a="leave" aria-label="Back to Home, trip keeps running">\${ic('arrow-left', 'bold')}</button><div class="tp"></div><div class="bt"></div><div class="blk"></div>\`;
  const p = $(k, '.gone'), len = p.getTotalLength(); p.style.strokeDasharray = len;
  $(k, '.pins').innerHTML = STEP.map((x, i) => { const q = p.getPointAtLength(len * x[6]); return \`<span class="pn" data-i="\${i}" style="left:\${q.x}px;top:\${q.y}px">\${im(i == 2 ? 'pin_go' : 'pin')}<b>\${x[1].split(' ')[0]}</b></span>\`; }).join('');
  place(k, S[k].at); panel(k);
};
const place = (k, at) => { S[k].at = at; const p = $(k, '.gone'); if (!p) return; const len = p.getTotalLength(), q = p.getPointAtLength(len * at); p.style.strokeDashoffset = len * (1 - at); $(k, '.wd').style.transform = \`translate(-9px,\${Math.min(0, 400 - q.y)}px)\`; for (const e of ['.me2', '.pu']) $(k, e).style.translate = \`\${q.x}px \${q.y}px\`; };
const driveTo = (k, to, then) => { const a = S[k].at, t0 = performance.now(), T = calm ? 1 : 2200; clearInterval(S[k].tm); S[k].tm = setInterval(() => { const t = cl((performance.now() - t0) / T); place(k, a + (to - a) * ez(t)); if (t == 1) { clearInterval(S[k].tm); then && then(); } }, 16); };
const panel = k => {
  const s = S[k], x = STEP[s.i], here = s.ph != 'go', seated = s.i, L = ['AB', 'CO'];
  $(k, '.rdz').className = 'lay rdz p-' + s.ph; if (!$(k, '.tp')) return;
  $(k, '.pins').querySelectorAll('.pn').forEach((e, i) => e.classList.toggle('past', i < s.i));
  $(k, '.tp').innerHTML = s.ph == 'done' ? '' : \`<div class="g"><p>\${here ? 'You\\'re here' : 'Next'}</p><h3>\${x[0]}</h3><p>\${x[1]}</p></div>\${here ? '' : \`<div class="eta"><b>\${x[2]}</b><span>\${x[3]}</span></div>\`}\`;
  const seats = \`<div class="cab">\${[0, 1, 2, 3].map(i => \`<span class="\${i < seated ? 'in2' : ''} \${i == seated - 1 && s.pop ? 'new' : ''}">\${im('seat')}\${i < seated ? \`<b>\${L[i]}</b>\` : ''}</span>\`).join('')}<small>\${seated} of 2 riders on board</small></div>\`;
  $(k, '.bt').innerHTML = s.ph == 'done' ? \`<div class="fin">\${im('lokoja')}<h3>You made it to Lokoja</h3><p>2 riders shared the trip and paid \${N(15000)}. Your share goes to your bank.</p><button class="cta" data-a="again"><span>Done</span></button></div>\`
    : s.ph == 'code' ? \`<h4>Ask \${x[5]} for the 4-digit code</h4><div class="cd \${s.bad ? 'bad' : ''}">\${[0, 1, 2, 3].map(i => \`<span class="\${i == s.code.length ? 'cur' : ''}">\${s.code[i] || ''}</span>\`).join('')}</div><p class="msg" role="status">\${s.bad ? \`That code doesn't match. \${s.tries} \${s.tries == 1 ? 'try' : 'tries'} left.\` : 'It\\'s on their ticket.'}</p>
      <div class="kp">\${[1, 2, 3, 4, 5, 6, 7, 8, 9].map(n => \`<button data-a="key" data-n="\${n}">\${n}</button>\`).join('')}<button class="txt" data-a="say" data-t="You can report a no-show 10 minutes after the pick-up time.">Not here?</button><button data-a="key" data-n="0">0</button><button data-a="key" data-n="x" aria-label="Delete">\${ic('backspace')}</button></div>\`
    : \`\${seats}<div class="row" style="gap:10px"><button class="b3" data-a="say" data-t="Your maps app opens with directions.">\${ic('navigation-arrow')}Directions</button><button class="cta g" style="margin:0 0 6px" data-a="arrive"><span>\${s.i == 2 ? 'End trip' : 'I\\'m here'}</span></button></div>\`;
  $(k, '.blk').innerHTML = s.gps == 'off' && s.ph != 'done' ? \`<div>\${im('pin', 'fl')}<h3>Riders can't see you</h3><p>Your location is off. \${x[5] || 'Everyone on board'} is relying on it, and pick-ups won't work without it.</p><button class="cta" data-a="gpson"><span>Turn on location</span></button><button class="b4" data-a="leave">Back to Home</button></div>\` : ''; s.pop = 0;
};
const key = (k, s, n) => {
  s.bad = 0; s.code = n == 'x' ? s.code.slice(0, -1) : (s.code + n).slice(0, 4); panel(k); if (s.code.length < 4) return;
  setTimeout(() => { if (s.code.length < 4) return; if (s.code == '0000') { s.code = ''; s.bad = 1; s.tries = Math.max(0, s.tries - 1); if (!s.tries) { s.tries = 5; panel(k); return toast(k, 'Too many wrong codes. Support will help you sort this one out.'); } return panel(k); }
    const nm = STEP[s.i][5]; s.code = ''; s.tries = 5; s.i++; s.ph = 'go'; s.pop = 1; panel(k); toast(k, nm + ' is on board.'); driveTo(k, s.i == 1 ? .4 : .75); }, 260);
};
// ---- interactions
`);
rep("const go = (k, scr) => { S[k].screen = scr; if (scr == 'pick') pick2(k); $(k, '.ph').classList.toggle('pick2', scr == 'pick'); };", "const go = (k, scr) => { S[k].screen = scr; if (scr == 'pick') pick2(k); if (scr == 'road') road(k); $(k, '.ph').classList.toggle('pick2', scr == 'pick'); $(k, '.ph').classList.toggle('road2', scr == 'road'); };");
cut("  usual: (k, s, b)", "  role: (k, s, b)", `  stick: k => stick(k), ans: (k, s, b) => { const i = +b.dataset.n, y = b.dataset.x == 'yes', r = $(k, \`.ak[data-i="\${i}"]\`), nm = ASK[i][1].split(' ')[0]; r.classList.add(y ? 'gy' : 'gn'); setTimeout(() => { s.asks = s.asks.filter(x => x != i); body(k); toast(k, y ? \`Seat held for \${nm}. They have 30 minutes to pay.\` : \`\${nm}'s request was declined.\`); }, 330); },
  start: (k, s) => { if (s.gps == 'off') return toast(k, 'Turn on location to start the trip.'); Object.assign(s, { i: 0, ph: 'go', code: '', at: .08 }); go(k, 'road'); },
  gpson: (k, s) => { s.gps = 'on'; sync(k); }, leave: (k, s) => { s.dr = 'soon'; go(k, 'home'); sync(k); },
  arrive: (k, s) => { driveTo(k, STEP[s.i][6], () => { s.ph = s.i == 2 ? 'done' : 'code'; panel(k); }); }, key: (k, s, b) => key(k, s, b.dataset.n),
  again: (k, s) => { Object.assign(s, { i: 0, ph: 'go', code: '' }); if (k == 'road') { place(k, .08); panel(k); } else { s.dr = 'none'; go(k, 'home'); sync(k); } },
`);
rep("if (S[k].screen == 'pick') list(k);", "if (S[k].screen == 'pick') list(k); if (S[k].screen == 'road') panel(k);");
rep("if (k == 'pick' && S[k].screen != 'pick') go(k, 'pick');", "if (k == 'road' && S[k].screen != 'road') go(k, 'road'); if (o.dataset.o == 'dr') S[k].asks = [0, 1, 2];");
cut("for (const h of location.hash", "all();", "const H = location.hash.slice(1).split('-'); for (const h of H) { if (h == 'nt') G.time = 'nt'; if (h == 'off') { S.rider.near = 'off'; S.driver.gps = S.road.gps = 'off'; } if (h == 'none') S.driver.dr = 'none'; if (h == 'soon') S.driver.dr = 'soon'; if (h == 'flat') S.driver.stuck = false; if (h == 'code') Object.assign(S.road, { ph: 'code', code: '47', at: .27 }); if (h == 'done') Object.assign(S.road, { ph: 'done', i: 2, at: .95 }); if (h == 'two') Object.assign(S.road, { i: 1, at: .4 }); }\n");
cut("if (location.hash.includes('sheet'))", "// ---- feedback overlay", "for (const h of H) if (/^c\\d/.test(h)) { S.rider.date = 3; calendar('rider', S.rider); const c = $('rider', '.cal'); c.classList.add('drag'); c.scrollLeft = +h.slice(1) / 100 * c.clientWidth / 5; }\nif (H.includes('low')) for (const k of ['rider', 'driver']) $(k, '.scr').scrollTop = 330;\n\n");
rep("transporter-lab-fb2", "transporter-lab-fb3"); rep('round 2\\n', 'round 3\\n'); rep("DashboardScreen and SearchResultsScreen", "Driver home, On the road, calendar");
fs.writeFileSync(D + 'lab3.js', s);

let h = fs.readFileSync(D + 'round3.html', 'utf8');
h = h.replace(/content="Interactive[^"]*"/, 'content="Interactive phone mock-ups for the Transporter ride-sharing app: a driver home with a peel-off sticky note for the upcoming trip, a full-screen on-the-road view with boarding codes, and a rider home whose two-row calendar moves like a snake. Play through a trip and click any part to leave feedback. A design prototype page."')
  .replace(/<h1>.*<\/h1>\n<p>.*<\/p>/, '<h1>The open road, round three</h1>\n<p>Three new ideas: a sticky note for the upcoming trip, a full screen for being on the road, and a calendar that moves like a snake. Press Add feedback to comment on anything. Trips, names and prices are samples.</p>')
  .replace(/<div class="seg" role="group" aria-label="Header scene">.*<\/div>\n/, '');
fs.writeFileSync(D + 'round3.html', h);

fs.appendFileSync(D + 'lab3.css', `
/* ================= round 3 ================= */
.opt{margin-bottom:10px}.opt:last-of-type{margin-bottom:20px}.opt span{min-width:62px}
.v>p{min-height:4.5em}
.rdz{transform:translateY(100%);visibility:hidden;background:#CDE6D0;overflow:hidden}
.ph.road2 .rdz{transform:none;visibility:visible}.ph.road2 .hm{transform:scale(.94);visibility:hidden}
.ph.road2 .bar{color:var(--ink)!important;background:none!important}
/* snake */
.snk{position:relative;height:158px}
.snk>div{position:absolute;left:0;top:0;width:20%;height:72px;padding:0 4px;will-change:transform}
.ph .snk button{width:100%;height:100%;border-radius:18px;background:#EAF0F9;display:grid;place-content:center;text-align:center;font-weight:700;font-size:19px;line-height:1.2;user-select:none}
.snk small{font-weight:500}.ph .snk [aria-pressed=true]{background:var(--blue);color:#fff}.snk [aria-pressed=true] small{color:#fff}
/* sticky note */
.fw{position:relative;display:grid;grid-template-columns:minmax(0,1fr);gap:16px}
.note{position:relative;background:linear-gradient(172deg,#FFE98F,#FFDC63);border-radius:4px 4px 34px 4px;padding:16px 16px 14px;box-shadow:0 2px 3px #6b4b0026,0 10px 22px -10px #6b4b0066;touch-action:pan-y;user-select:none}
.note::after{content:"";position:absolute;right:0;bottom:0;width:34px;height:34px;background:linear-gradient(135deg,#F2C53D,#FFF0B0 55%);border-radius:14px 0 34px 0;box-shadow:-2px -2px 5px #6b4b0026}
.note.on{position:absolute;inset:-12px -4px auto;height:226px;padding-top:20px;transform:rotate(-1.6deg);z-index:3;cursor:grab;box-shadow:0 2px 3px #6b4b0026,0 18px 26px -12px #6b4b0080}
.tape{display:none}.on .tape{display:block;position:absolute;left:50%;top:-13px;width:104px;height:28px;margin-left:-52px;background:#9CC4FFb8;transform:rotate(1.5deg);border-radius:2px;box-shadow:0 1px 2px #0b1b3322}
.nt1{font-size:14px;color:#6A4C00}.ph .note h4{font-size:25px;letter-spacing:-.02em;margin-top:2px;color:#33260A}.note p{color:#5B430A;font-size:15px}
.nb{margin-top:16px;padding-right:22px}.note:not(.on) .nb{margin-top:14px}
.peel{min-height:44px;display:flex;align-items:center;gap:6px;font-weight:700;font-size:14px;color:#5B430A;padding:0 6px}.peel i{font-size:19px}
.nbtn{min-height:46px;border-radius:15px;background:#33260A;color:#fff;font-weight:700;padding:0 18px;display:flex;align-items:center;gap:7px}.nbtn i{font-size:20px}
.note .who .e{border-color:#B98F1D}
/* requests */
.ak{display:flex;align-items:center;gap:10px;background:var(--surf);border-radius:22px;padding:12px;margin-top:10px;transition:transform .33s cubic-bezier(.4,0,1,1),opacity .33s}
.ak.gy{transform:translateX(110%);opacity:0}.ak.gn{transform:translateX(-110%);opacity:0}
.av{width:46px;height:46px;border-radius:50%;display:grid;place-items:center;font-weight:700;background:#DCE8FF;color:#1450C4;flex:none}.ak:nth-of-type(2n) .av{background:#FFE3D0;color:#8A3B0B}
.ak b i{color:var(--blue)}.ak small{display:block}
.yes,.no{width:48px;height:48px;border-radius:50%;display:grid;place-items:center;font-size:21px;flex:none}.yes{background:#1C8A4E;color:#fff}.no{background:#fff;color:#A23131}
.gps{display:flex;align-items:center;gap:10px;background:#FFE8D9;border-radius:22px;padding:10px 12px}.gps img{width:44px;height:52px;object-fit:contain}.gps small{display:block;color:#6B3A1C!important}.gps b{color:#4A230B}.gps button{min-height:46px;padding:0 14px;border-radius:14px;background:#4A230B;color:#fff;font-weight:700;flex:none}
.gps+.fw .note.on{top:-6px}
/* on the road */
.wd{position:absolute;left:0;top:0;width:400px;height:1500px;will-change:transform}.wd svg{position:absolute;inset:0}
.lm{position:absolute}.me2{position:absolute;left:0;top:0;width:84px;margin:-58px 0 0 -42px;z-index:4}
.pu{position:absolute;left:0;top:0;width:96px;height:60px;margin:-34px 0 0 -48px;border-radius:50%;background:#1A5FE055;z-index:2;animation:pu 2s ease-out infinite}@keyframes pu{from{transform:scale(.6);opacity:1}to{transform:scale(1.9);opacity:0}}
.pn{position:absolute;z-index:3}.pn img{position:absolute;width:52px;max-width:none;left:-26px;top:-60px}.pn b{position:absolute;left:28px;top:-42px;background:#fff;border-radius:99px;padding:5px 11px;font-size:14px;white-space:nowrap;box-shadow:0 2px 8px #0b1b3326}.pn.past{opacity:.45}
.r3{top:46px;z-index:6}
.tp{position:absolute;z-index:5;left:76px;right:14px;top:46px;background:#0B1B33;color:#fff;border-radius:24px;padding:13px 16px;display:flex;align-items:center;gap:10px;box-shadow:0 10px 26px -8px #0b1b3399}.tp:empty{display:none}
.tp h3{font-size:23px!important}.tp p{font-size:14px;color:#C9D6EE}.eta{text-align:end;flex:none}.eta b{display:block;font-size:20px;color:#FFD250}.eta span{font-size:14px;color:#C9D6EE}
.bt{position:absolute;z-index:5;inset:auto 0 0;background:#fff;border-radius:32px 32px 0 0;padding:18px 18px 24px;box-shadow:0 -10px 30px #0b1b3326}
.p-code .bt,.p-done .bt{animation:up .42s cubic-bezier(.2,1,.4,1)}
.cab{display:flex;align-items:flex-end;gap:6px;margin-bottom:14px}.cab span{position:relative;width:52px;opacity:.28;filter:grayscale(1)}.cab .in2{opacity:1;filter:none}.cab img{width:52px;height:66px;object-fit:contain}.cab b{position:absolute;left:50%;top:22px;translate:-50% 0;background:#fff;border-radius:99px;font-size:13px;padding:2px 7px;box-shadow:0 1px 4px #0b1b3333}.cab small{flex:1;text-align:end;font-size:14px!important;align-self:center}.cab .new{animation:popin .6s var(--spring)}
.b3{min-height:56px;border-radius:18px;padding:0 16px;background:var(--skyT);color:#1450C4;font-weight:700;display:flex;align-items:center;gap:7px;margin-bottom:6px}
.cd{display:grid;grid-template-columns:repeat(4,58px);justify-content:center;gap:10px;margin:12px 0 6px}.cd span{height:62px;border-radius:18px;background:var(--surf);display:grid;place-items:center;font-size:30px;font-weight:800;border:2.5px solid #0000}.cd .cur{border-color:var(--blue)}
.cd.bad{animation:shk .4s}.cd.bad span{background:#FBE9E9}@keyframes shk{25%,75%{transform:translateX(-8px)}50%{transform:translateX(8px)}}
.msg{text-align:center;font-size:14px;color:var(--mut)}.bad+.msg{color:#A92626;font-weight:600}
.kp{display:grid;grid-template-columns:repeat(3,1fr);gap:8px;margin-top:12px}.kp button{height:54px;border-radius:17px;background:var(--surf);font-size:23px;font-weight:700;display:grid;place-items:center}.kp .txt{font-size:14px;background:none;color:#1450C4}
.fin{text-align:center;display:grid;justify-items:center;gap:8px}.fin img{width:250px}.fin p{color:var(--mut);max-width:32ch;margin-bottom:8px}
.blk:empty{display:none}.blk{position:absolute;inset:0;z-index:7;background:#0b1b33cc;display:flex;align-items:flex-end}.blk>div{background:#fff;border-radius:32px 32px 0 0;padding:26px 22px 22px;text-align:center;display:grid;justify-items:center;gap:8px;width:100%}.blk img{width:92px}.blk p{color:var(--mut);max-width:32ch;margin-bottom:8px}.b4{min-height:46px;padding:0 18px;font-weight:700;color:#1450C4}
`);
