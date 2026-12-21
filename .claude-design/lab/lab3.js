{
// ---- sample data
const P = { Abuja: ['abuja', 'Jabi Park'], Lokoja: ['lokoja', 'Ganaja Junction'], Lagos: ['lagos', 'Ojota Terminal'], Kaduna: ['town', 'Kawo Park'], Minna: ['town', 'Kpakungu'] };
// car art, driver, rating, leaves, arrives, km from rider, naira, seats left, instant, how far along the route the pickup sits
const RIDES = [
  ['car', 'Adebayo O.', 4.9, '07:30', '10:15', 1.2, 7500, 3, true, 6], ['bus', 'Musa I.', 4.7, '08:00', '11:05', 3.4, 6000, 11, false, 16],
  ['car_blue', 'Chioma N.', 4.8, '09:15', '12:00', 5.1, 8000, 2, false, 24], ['bus', 'Grace A.', 4.6, '13:00', '16:10', 2.0, 5500, 8, true, 10],
].map(([art, who, star, at, to, km, n, left, auto, p]) => ({ art, who, star, at, to, km, n, left, auto, p }));
const NEAR = [['car_blue', 'Abuja', 'Kaduna', 'Today, 14:00', '3 km', 6000, 2], ['bus', 'Abuja', 'Lokoja', 'Tomorrow, 08:00', '5 km', 6000, 11], ['car', 'Abuja', 'Minna', 'Wed 23, 09:30', '8 km', 5000, 3]];
const ASK = [['ZB', 'Zainab B.', 1, 'Gwagwalada', true, 4.9], ['TK', 'Tosin K.', 2, 'Abaji', false, 4.6], ['EU', 'Emeka U.', 1, 'Jabi Park', true, null]];
const STEP = [['Pick up Amina', 'Gwagwalada junction', '12 min', '14 km', 'AB', 'Amina', .27], ['Pick up Chidi', 'Abaji motor park', '38 min', '52 km', 'CO', 'Chidi', .58], ['Drive to Lokoja', 'Ganaja Junction', '1 hr 20', '110 km', '', '', .95]];
const N = n => '₦' + n.toLocaleString('en-NG'), im = (n, c = '', a = '') => `<img src="img/${n}.webp" class="${c}" alt="" draggable="false" ${a}>`, ic = (n, w = 'fill') => `<i class="ph-${w} ph-${n}" aria-hidden="true"></i>`;
const DAYS = Array.from({ length: 30 }, (_, i) => { const d = new Date(Date.UTC(2026, 11, 21 + i)), f = o => d.toLocaleDateString('en-GB', { timeZone: 'UTC', ...o }); return { w: f({ weekday: 'short' }), n: d.getUTCDate(), m: f({ month: 'short' }), M: f({ month: 'long', year: 'numeric' }) }; });
const dl = i => i == 0 ? 'Today' : i == 1 ? 'Tomorrow' : `${DAYS[i].w} ${DAYS[i].n} ${DAYS[i].m}`, sl = n => n + (n > 1 ? ' seats' : ' seat');
const G = { scene: 'still', time: 'day' };

const PH = {
  driver: { t: 'Driver home', d: 'Upcoming Trip is a note stuck over the form. Swipe it sideways or tap Peel off, and it drops into its own place below.', opt: [['Trip', 'dr', { next: 'Upcoming', soon: 'Leaving soon', none: 'None' }], ['Location', 'gps', { on: 'On', off: 'Off' }]], n: ['Publish a ride stays visible under the note', 'The pin button sticks the note back on top', 'Riders waiting for an answer replace Your usual routes', 'Leaving soon turns the note into the way to start the trip'] },
  road: { t: 'On the road', d: 'A full screen of its own, made to be read at a glance. Play the whole trip: arrive, enter a code, end the trip.', opt: [['Location', 'gps', { on: 'On', off: 'Off' }]], n: ['Type any 4 digits as the code; 0000 shows a wrong one', 'One next step at a time, with one big button', 'Directions hands over to the phone\'s own maps app', 'Swipe-proof: the arrow returns to Home without ending the trip'] },
  rider: { t: 'Rider home and calendar', d: 'Open Date and swipe. The days now follow each other like a snake, and the bottom-left day slips between the rows to the top right.', opt: [['Trips near you', 'near', { some: 'Found', none: 'None', off: 'Location off' }]], n: ['Your chosen still scene', 'The movement follows your finger, forwards and backwards', 'With reduced motion on, the days simply slide'] },
};
const S = {}, lab = document.getElementById('lab');
for (const k in PH) S[k] = { screen: k == 'road' ? 'road' : 'home', role: k == 'rider' ? 'ride' : 'drive', from: 'Abuja', to: '', date: 1, seats: k == 'rider' ? 1 : 4, gps: 'on', stuck: true, asks: [0, 1, 2], i: 0, ph: 'go', code: '', tries: 5, at: .13, near: 'some', res: 'some', dr: 'next', sort: 0, sel: 0, turn: 0 };
lab.innerHTML = Object.entries(PH).map(([k, v]) => `<section class="v" data-variant="${k}"><h2>${v.t}</h2><p>${v.d}</p>
  <div class="opts">${v.opt.map(([l, key, o]) => `<div class="opt"><span>${l}</span><div class="seg" role="group" aria-label="${l}">${Object.entries(o).map(([x, t]) => `<button data-o="${key}" data-x="${x}">${t}</button>`).join('')}</div></div>`).join('')}</div>
  <div class="ph"><div class="bar"><span>9:41</span><span class="row" style="gap:5px">${ic('cell-signal-full')}${ic('wifi-high')}${ic('battery-full')}</span></div>
  <div class="lay hm"><div class="scr"><div class="sc"></div><div class="bd"></div></div><nav class="nav" aria-label="App"></nav></div><div class="lay pk2"></div><div class="lay rdz"></div><div class="ov"></div></div>
  <ul>${v.n.map(x => `<li>${x}</li>`).join('')}</ul></section>`).join('');
const $ = (k, q) => lab.querySelector(`[data-variant=${k}] ${q}`);

// ---- home
const scene = s => `<div class="road ${G.scene}"><i class="st" style="left:40px;top:180px"></i><i class="st" style="left:200px;top:120px;animation-delay:-1s"></i><i class="st" style="left:345px;top:60px;animation-delay:-.6s"></i>
  <div class="sun"></div><div class="cl" style="top:190px;animation-delay:-9s"></div><div class="cl" style="top:176px;scale:.7;animation-delay:-26s"></div>
  ${G.scene == 'still' ? `<div class="gr"></div>${im('home', 'full')}` : `${im('side_rock', 'rk')}<div class="gr"></div><div class="tr">${[1, 1].map(() => im('side_trees') + im('side_town')).join('')}</div><div class="asph"></div><i class="pf"></i><i class="pf" style="animation-delay:-.6s"></i>${im('side_car', 'cr')}`}
  <div class="tx"><div class="role" role="group" aria-label="Riding or driving"><button data-a="role" data-x="ride">${im('suitcase')}Ride</button><button data-a="role" data-x="drive">${im('wheel')}Drive</button></div><div class="say"></div></div></div>`;
const form = s => { const d = s.role == 'drive'; return `<div class="ft">
  <button data-a="from">${im('pin', 'i3')}<span class="g"><small>From</small><b class="el">${s.from}</b></span></button>
  <button data-a="to">${im('pin_go', 'i3')}<span class="g"><small>To</small><b class="el ${s.to ? '' : 'ph0'}">${s.to || (d ? 'Where are you driving?' : 'Where are you going?')}</b></span></button>
  <button class="sw" data-a="swap" aria-label="Swap from and to"><i class="ph-bold ph-arrows-clockwise" style="transform:rotate(${s.turn * 180}deg)"></i></button></div>
  <div class="two"><button class="pk" data-a="date">${im('calendar', 'i3')}<span><small>Date</small><b class="el">${dl(s.date)}</b></span></button>
  <button class="pk" data-a="seats">${im('seat', 'i3')}<span><small>${d ? 'Seats to offer' : 'Seats'}</small><b class="el">${sl(s.seats)}</b></span></button></div>
  <button class="cta ${s.to ? '' : 'off'}" data-a="go">${ic(d ? 'megaphone-simple' : 'magnifying-glass', 'bold')}<span>${d ? 'Publish a ride' : 'Find my ride'}</span></button>`; };
const ticket = () => `<div><h4 style="margin-bottom:10px">Your next trip</h4><button class="tk" data-a="say" data-t="Trip details open here."><div class="hd"><div class="g"><small>Thu 24 Dec, 07:30</small><h4 style="font-size:21px">Abuja to Lokoja</h4><small>Meet at Jabi Park</small></div>${im('lokoja')}</div>
  <div class="ftr"><span class="row" style="gap:8px"><span class="ro" style="width:34px;height:34px;background:#1A5FE0;color:#fff;font-size:18px">${ic('user')}</span><b>Adebayo O.</b></span><span class="ok">${ic('check-circle')}Confirmed</span></div></button></div>`;
const near = s => `<div><h4>Trips near you</h4>${s.near == 'some' ? NEAR.map(([a, f, t, at, km, n, l]) => `<button class="nr" data-a="near" data-f="${f}" data-to="${t}">${im(a)}<span class="g"><b class="el">${f} to ${t}</b><small class="el">${at}</small><small class="el">Passes ${km} from you</small></span><span class="p"><b>${N(n)}</b><small>${l} left</small></span></button>`).join('')
  : s.near == 'none' ? `<div class="es">${im('quiet')}<h4>Quiet around here</h4><small>Nobody is driving past you this week. Try a bigger area, or search a route above.</small><button class="b2" data-a="wide">Look further away</button></div>`
  : `<div class="es">${im('pin', '', 'style="width:84px;margin:6px"')}<h4>Who's driving past you?</h4><small>Turn on location to see rides that pass close by.</small><button class="b2" data-a="loc">Turn on location</button></div>`}</div>`;
const who = s => `<div class="who"><span>AM</span><span>CO</span>${[1, 2].map(() => `<span class="e">${im('seat')}</span>`).join('')}</div>`;
const note = s => { const soon = s.dr == 'soon'; return `<div class="note ${s.stuck ? 'on' : ''}"><i class="tape"></i>
  <div class="row sp"><b class="nt1">Upcoming Trip</b><button class="peel" data-a="stick">${s.stuck ? ic('hand-swipe-right', 'bold') + 'Peel off' : ic('push-pin') + 'Stick on top'}</button></div>
  <h4>Abuja to Lokoja</h4><p>${soon ? 'Leaves in 40 minutes, at 07:30' : 'Thursday at 07:30, in 3 days'}</p>
  <div class="row sp nb">${who(s)}<button class="nbtn" data-a="${soon ? 'start' : 'say'}" data-t="Ride details open here.">${soon ? ic('steering-wheel') + 'Start trip' : 'Manage'}</button></div></div>`; };
const asks = s => { const L = s.asks.map(i => [i, ASK[i]]); return `<div><h4>${L.length ? 'Waiting for your answer' : 'Requests'}</h4>${L.length ? L.map(([i, [ini, n, c, p, ok, r]]) => `<div class="ak" data-i="${i}"><span class="av">${ini}</span><span class="g"><b class="el">${n} ${ok ? ic('seal-check') : ''}</b><small>${sl(c)} from ${p}</small><small>${r ? ic('star') + ' ' + r : 'New rider'}</small></span><button class="no" data-a="ans" data-n="${i}" data-x="no" aria-label="Decline ${n}">${ic('x', 'bold')}</button><button class="yes" data-a="ans" data-n="${i}" data-x="yes" aria-label="Accept ${n}">${ic('check', 'bold')}</button></div>`).join('')
  : `<div class="es">${im('wait', '', 'style="width:170px"')}<h4>${s.dr == 'none' ? 'Riders will show up here' : 'All answered'}</h4><small>${s.dr == 'none' ? 'Publish a ride and people going your way can ask to join.' : 'We\'ll tell you the moment someone else asks to join.'}</small></div>`}</div>`; };
const gpsCard = () => `<div class="gps">${im('pin')}<span class="g"><b>Your location is off</b><small>Riders can't see you coming, and you can't start a trip.</small></span><button data-a="gpson">Turn on</button></div>`;
const body = k => {
  const s = S[k], d = s.role == 'drive';
  $(k, '.bd').innerHTML = `<div class="up1 col">${d && s.gps == 'off' ? gpsCard() : ''}<div class="fw">${form(s)}${d && s.stuck && s.dr != 'none' ? note(s) : ''}</div>${d ? (!s.stuck && s.dr != 'none' ? note(s) : '') + asks({ ...s, asks: s.dr == 'none' ? [] : s.asks }) : ticket() + near(s)}</div>`;
  if (d && s.stuck && s.dr != 'none') peelable(k);
  const r = $(k, '.role'); r.classList.toggle('d', d); r.querySelectorAll('button').forEach(b => b.setAttribute('aria-pressed', b.dataset.x == s.role));
};
const say = k => { const d = S[k].role == 'drive'; $(k, '.say').innerHTML = `<div class="swap"><p>${G.time == 'day' ? 'Good morning' : 'Good evening'}, Tunde</p><h3>${d ? 'Where are you driving?' : 'Where to today?'}</h3></div>`; };

// ---- choose a ride
const SORT = ['Earliest', 'Cheapest', 'Closest'];
const rides = s => s.res == 'none' ? [] : RIDES.filter(r => r.left >= s.seats).sort((a, b) => s.sort == 0 ? a.at.localeCompare(b.at) : s.sort == 1 ? a.n - b.n : a.km - b.km);
const pick2 = k => {
  const s = S[k]; $(k, '.pk2').innerHTML = `<div class="mp"><div class="mpi"><svg width="400" height="350"><path d="M270-10q50 60 140 50v90q-90 10-120-30t-20-110" fill="#A9D3FA"/><path d="M-10 190q90-40 140 20t50 150H-10" fill="#B4DBB8"/><path d="M300 180q60-20 110 0v90h-90z" fill="#BFE2C2"/><g fill="none" stroke="#fff" stroke-width="7"><path d="M130-10l40 170-70 200M330-10l-68 222 20 150M-10 130l178 28M262 212l150-70M-10 40l76 52 60-100"/></g><path d="M112 100C150 108 130 150 172 158S246 176 262 212 300 246 336 250" fill="none" stroke="#fff" stroke-width="16" stroke-linecap="round"/><path class="rl" d="M112 100C150 108 130 150 172 158S246 176 262 212 300 246 336 250" fill="none" stroke="#1A5FE0" stroke-width="7" stroke-linecap="round"/></svg>
    ${im('pin_go', 'on1 mk', 'style="offset-distance:100%"')}<span class="cars"></span>${im('pin', 'on1 mk me')}</div></div>
    <button class="rb" data-a="back" aria-label="Back">${ic('arrow-left', 'bold')}</button><div class="sh2"></div>`; list(k);
};
const list = k => {
  const s = S[k], L = rides(s), r = L[s.sel = Math.min(s.sel, Math.max(0, L.length - 1))], keep = $(k, '.sr')?.scrollTop || 0;
  $(k, '.sh2').innerHTML = `<div style="padding:16px 18px 0"><h3 style="font-size:24px">${s.from} to ${s.to}</h3><small style="font-size:14px">${dl(s.date)}, ${sl(s.seats)}${L.length ? `, ${L.length} ride${L.length > 1 ? 's' : ''} going your way` : ''}</small></div>
    ${L.length ? `<div class="tabs">${SORT.map((x, i) => `<button data-a="sort" data-n="${i}" aria-pressed="${i == s.sort}">${x}</button>`).join('')}</div>` : ''}
    <div class="sr">${L.length ? L.map((x, i) => `<button class="rd" data-a="sel" data-n="${i}" aria-pressed="${i == s.sel}">${im(x.art)}<span class="g"><span class="t1">${x.at} to ${x.to}</span><small class="el" style="color:#33415A">${x.who} ${ic('star')} ${x.star}</small><small class="el">Pick-up ${x.km} km away</small></span><span class="p"><b>${N(x.n)}</b>${x.auto ? `<span class="ok">${ic('lightning')}Instant</span>` : `<small>${x.left} left</small>`}</span></button>`).join('')
      : `<div class="es" style="background:#fff">${im('quiet')}<h4>No rides on this day yet</h4><small>${s.seats > 4 ? 'Groups this size need a minibus, and those fill up early.' : 'Drivers often publish a day or two before they leave.'}</small><button class="b2" style="background:#E3EEFF" data-a="nextday">Try ${dl(Math.min(29, s.date + 1)).toLowerCase() == 'tomorrow' ? 'tomorrow' : dl(Math.min(29, s.date + 1))}</button></div>`}</div>
    ${r ? `<div class="ft2"><button class="cta" style="margin:0 0 6px" data-a="say" data-t="${r.auto ? 'Payment opens here.' : 'Request sent. ' + r.who + ' will answer soon.'}"><span>${r.auto ? 'Book' : 'Ask for'} ${sl(s.seats)}, ${N(r.n * s.seats)}</span></button></div>` : ''}`;
  $(k, '.sr').scrollTop = keep; $(k, '.me').style.offsetDistance = (r ? r.p : 0) + '%';
  const c = $(k, '.cars'); if (c.dataset.art != (r?.art || '')) { c.dataset.art = r?.art || ''; c.innerHTML = r ? im(r.art, 'on1 go1') : ''; }
};

// ---- snake calendar. Everything is a pure function of the scroll position, so it plays backwards too.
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
  sheet(k, `<div class="ch"><button data-a="calby" data-n="-5" aria-label="Earlier days">${ic('caret-left', 'bold')}</button><h4 class="mo"></h4><button data-a="calby" data-n="5" aria-label="Later days">${ic('caret-right', 'bold')}</button></div>
    <div class="cal" tabindex="0" aria-label="Days"><div class="trk2">${Array.from({ length: 21 }, (_, i) => `<i style="left:${i * 4}%"></i>`).join('')}<div class="win"><div class="snk">${DAYS.map((d, j) => `<div data-i="${j}"><button data-a="day" data-n="${j}" aria-pressed="${j == s.date}" aria-label="${d.w} ${d.n} ${d.M}"><small>${j == 0 ? 'Today' : d.n == 1 ? d.m : d.w}</small>${d.n}</button></div>`).join('')}</div></div></div></div>
    <small style="display:block;text-align:center;margin-top:12px">Swipe for more days, up to 30 ahead</small>`);
  const c = $(k, '.cal'), cell = () => c.clientWidth / 5, H = 86;
  const draw = () => {
    const o = Math.min(20, c.scrollLeft / cell());
    for (const e of $(k, '.snk').children) { const q = crawl(+e.dataset.i, o), on = q && q.v > .03; e.style.visibility = on ? 'visible' : 'hidden'; if (on) { e.style.transform = `translate(${q.x * 100}%,${q.y * H}px) scale(${q.k})`; e.style.opacity = q.v; e.style.zIndex = q.z; } }
    const a = DAYS[Math.round(o)], z = DAYS[Math.min(29, Math.round(o) + 9)]; $(k, '.mo').textContent = a.M == z.M ? a.M : `${a.M.split(' ')[0]} to ${z.M}`;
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
// ---- seats
const seatMax = s => s.role == 'drive' ? 6 : 14;
const seatDraw = (k, s, was) => {
  const m = seatMax(s), n = s.seats, w = n <= 4 ? 68 : n <= 8 ? 58 : 44, box = $(k, '.sg');
  box.style.setProperty('--w', w + 'px'); box.innerHTML = Array.from({ length: n }, (_, i) => `<button data-a="seatn" data-n="${i + 1}" class="${i >= was ? 'new' : ''}" aria-label="${sl(i + 1)}">${im('seat')}</button>`).join('');
  $(k, '.stp b').textContent = n; $(k, '.stp small').textContent = n > 1 ? 'seats' : 'seat'; const [a, , b] = $(k, '.stp').children; a.disabled = n <= 1; b.disabled = n >= m;
  $(k, '.hint').innerHTML = s.role == 'drive' ? `${im('car')}<span>Your Sienna has 6 passenger seats.</span>` : n > 4 ? `${im('bus')}<span>A group of ${n}. We'll look for minibuses with room for everyone.</span>` : `${im('car')}<span>Fits in an ordinary car.</span>`;
};

// ---- sticky note: same element in two places, flown between them
const stick = (k, from) => {
  const s = S[k], a = from || $(k, '.note').getBoundingClientRect(); s.stuck = !s.stuck; body(k);
  const n = $(k, '.note'), sc = $(k, '.scr'), b = n.getBoundingClientRect(), down = s.stuck ? -sc.scrollTop : Math.max(0, b.bottom - $(k, '.ph').getBoundingClientRect().bottom + 110);
  if (!calm) n.animate([{ transform: `translate(${a.left - b.left}px,${a.top - b.top}px) rotate(${s.stuck ? 0 : 5}deg)`, zIndex: 9 }, { transform: `translate(0,${s.stuck ? -14 : 10}px) rotate(${s.stuck ? -4 : 1.5}deg)`, zIndex: 9, offset: .8 }, { transform: s.stuck ? 'rotate(-1.6deg)' : 'none', zIndex: 9 }], { duration: 620, easing: 'cubic-bezier(.3,.1,.2,1)' });
  sc.scrollBy({ top: down, behavior: calm ? 'instant' : 'smooth' });
};
const peelable = k => { const n = $(k, '.note'); n.onpointerdown = e => {
  if (e.target.closest('button')) return; const x0 = e.clientX; let dx = 0; n.setPointerCapture(e.pointerId);
  n.onpointermove = e => { dx = e.clientX - x0; n.style.transform = `translate(${dx}px,${Math.abs(dx) * .12}px) rotate(${-1.6 + dx * .05}deg)`; };
  n.onpointerup = n.onpointercancel = e => { n.onpointermove = n.onpointerup = n.onpointercancel = null; if (e.type == 'pointerup' && Math.abs(dx) > 80) stick(k, n.getBoundingClientRect()); else { n.style.transition = 'transform .4s cubic-bezier(.34,1.56,.64,1)'; n.style.transform = ''; setTimeout(() => n.style.transition = '', 420); } };
}; };
// ---- on the road
const PATH = 'M200 1440C200 1330 90 1290 110 1180S290 1040 270 930 100 800 130 680 300 560 270 440 170 300 200 170';
const road = k => {
  $(k, '.rdz').innerHTML = `<div class="wd"><svg width="400" height="1500"><path d="M-10 1180q70-90 60-260t60-230-120-330z" fill="#A9D3FA"/><path d="M410 1300q-120-60-90-220t100-160zM410 640q-90 0-70-150t80-110z" fill="#B4DBB8"/><g fill="none" stroke="#fff" stroke-width="7"><path d="M-10 1330 410 1240M110 1180 410 1110M-10 960 270 930 410 960M-10 640l140 40 280 60M270 440 410 380M-10 400l280 40"/></g><path d="${PATH}" fill="none" stroke="#fff" stroke-width="30" stroke-linecap="round"/><path d="${PATH}" fill="none" stroke="#1A5FE0" stroke-width="15" stroke-linecap="round"/><path class="gone" d="${PATH}" fill="none" stroke="#A9B8D3" stroke-width="15" stroke-linecap="round"/></svg>
    ${im('abuja', 'lm', 'style="left:226px;top:1240px;width:170px"')}${im('town', 'lm', 'style="left:4px;top:850px;width:150px"')}${im('town', 'lm', 'style="left:250px;top:560px;width:140px"')}${im('lokoja', 'lm', 'style="left:10px;top:120px;width:190px"')}
    <span class="pins"></span><i class="pu"></i>${im('away', 'me2')}</div>
    <button class="rb r3" data-a="leave" aria-label="Back to Home, trip keeps running">${ic('arrow-left', 'bold')}</button><div class="tp"></div><div class="bt"></div><div class="blk"></div>`;
  const p = $(k, '.gone'), len = p.getTotalLength(); p.style.strokeDasharray = len;
  $(k, '.pins').innerHTML = STEP.map((x, i) => { const q = p.getPointAtLength(len * x[6]); return `<span class="pn" data-i="${i}" style="left:${q.x}px;top:${q.y}px">${im(i == 2 ? 'pin_go' : 'pin')}<b>${x[1].split(' ')[0]}</b></span>`; }).join('');
  place(k, S[k].at); panel(k);
};
const place = (k, at, cam = S[k].cam ?? (S[k].ph == 'go' ? 400 : 290)) => { S[k].at = at; S[k].cam = cam; const p = $(k, '.gone'); if (!p) return; const len = p.getTotalLength(), q = p.getPointAtLength(len * at); p.style.strokeDashoffset = len * (1 - at); $(k, '.wd').style.transform = `translate(-9px,${cam - q.y}px)`; for (const e of ['.me2', '.pu']) $(k, e).style.translate = `${q.x}px ${q.y}px`; };
const driveTo = (k, to, then, cam = 400) => { const a = S[k].at, c0 = S[k].cam ?? 400, t0 = performance.now(), T = calm ? 1 : 2200; clearInterval(S[k].tm); S[k].tm = setInterval(() => { const t = cl((performance.now() - t0) / T); place(k, a + (to - a) * ez(t), c0 + (cam - c0) * ez(t)); if (t == 1) { clearInterval(S[k].tm); then && then(); } }, 16); };
const panel = k => {
  const s = S[k], x = STEP[s.i], here = s.ph != 'go', seated = s.i, L = ['AM', 'CO'];
  $(k, '.rdz').className = 'lay rdz p-' + s.ph; if (!$(k, '.tp')) return;
  $(k, '.pins').querySelectorAll('.pn').forEach((e, i) => e.classList.toggle('past', i < s.i));
  $(k, '.tp').innerHTML = s.ph == 'done' ? '' : `<div class="g"><p>${here ? 'You\'re here' : 'Next'}</p><h3>${x[0]}</h3><p>${x[1]}</p></div>${here ? '' : `<div class="eta"><b>${x[2]}</b><span>${x[3]}</span></div>`}`;
  const seats = `<div class="cab">${[0, 1, 2, 3].map(i => `<span class="${i < seated ? 'in2' : ''} ${i == seated - 1 && s.pop ? 'new' : ''}">${im('seat')}${i < seated ? `<b>${L[i]}</b>` : ''}</span>`).join('')}<small>${seated} of 2 riders on board</small></div>`;
  $(k, '.bt').innerHTML = s.ph == 'done' ? `<div class="fin">${im('lokoja')}<h3>You made it to Lokoja</h3><p>2 riders shared the trip and paid ${N(15000)}. Your share goes to your bank.</p><button class="cta" data-a="again"><span>Done</span></button></div>`
    : s.ph == 'code' ? `<h4>Ask ${x[5]} for the 4-digit code</h4><div class="cd ${s.bad ? 'bad' : ''}">${[0, 1, 2, 3].map(i => `<span class="${i == s.code.length ? 'cur' : ''}">${s.code[i] || ''}</span>`).join('')}</div><p class="msg" role="status">${s.bad ? `That code doesn't match. ${s.tries} ${s.tries == 1 ? 'try' : 'tries'} left.` : 'It\'s on their ticket.'}</p>
      <div class="kp">${[1, 2, 3, 4, 5, 6, 7, 8, 9].map(n => `<button data-a="key" data-n="${n}">${n}</button>`).join('')}<button class="txt" data-a="say" data-t="You can report a no-show 10 minutes after the pick-up time.">Not here?</button><button data-a="key" data-n="0">0</button><button data-a="key" data-n="x" aria-label="Delete">${ic('backspace')}</button></div>`
    : `${seats}<div class="row" style="gap:10px"><button class="b3" data-a="say" data-t="Your maps app opens with directions.">${ic('navigation-arrow')}Directions</button><button class="cta g" style="margin:0 0 6px" data-a="arrive"><span>${s.i == 2 ? 'End trip' : 'I\'m here'}</span></button></div>`;
  $(k, '.blk').innerHTML = s.gps == 'off' && s.ph != 'done' ? `<div>${im('pin', 'fl')}<h3>Riders can't see you</h3><p>Your location is off. ${x[5] || 'Everyone on board'} is relying on it, and pick-ups won't work without it.</p><button class="cta" data-a="gpson"><span>Turn on location</span></button><button class="b4" data-a="leave">Back to Home</button></div>` : ''; s.pop = 0;
};
const key = (k, s, n) => {
  s.bad = 0; s.code = n == 'x' ? s.code.slice(0, -1) : (s.code + n).slice(0, 4); panel(k); if (s.code.length < 4) return;
  setTimeout(() => { if (s.code.length < 4) return; if (s.code == '0000') { s.code = ''; s.bad = 1; s.tries = Math.max(0, s.tries - 1); if (!s.tries) { s.tries = 5; panel(k); return toast(k, 'Too many wrong codes. Support will help you sort this one out.'); } return panel(k); }
    const nm = STEP[s.i][5]; s.code = ''; s.tries = 5; s.i++; s.ph = 'go'; s.pop = 1; panel(k); toast(k, nm + ' is on board.'); driveTo(k, s.i == 1 ? .4 : .75); }, 260);
};
// ---- interactions
const clear = k => $(k, '.ov').innerHTML = '';
const toast = (k, t) => { const o = $(k, '.ov'); o.innerHTML = `<div class="toast" role="status">${t}</div>`; const me = o.firstChild; setTimeout(() => me.remove(), 2600); };
const sheet = (k, h) => $(k, '.ov').innerHTML = `<div class="shade" data-a="close"></div><div class="sheet" role="dialog" aria-label="Choose">${h}</div>`;
const go = (k, scr) => { S[k].screen = scr; if (scr == 'pick') pick2(k); if (scr == 'road') road(k); $(k, '.ph').classList.toggle('pick2', scr == 'pick'); $(k, '.ph').classList.toggle('road2', scr == 'road'); };
const places = (k, s, w) => sheet(k, `<h4 style="margin-bottom:8px">${w == 'from' ? 'Where from?' : 'Where to?'}</h4>` + Object.keys(P).filter(x => x != (w == 'from' ? s.to : s.from)).map(x => `<button class="pl" data-a="pick" data-w="${w}" data-x="${x}">${im(P[x][0])}<span><b class="el" style="font-size:17px">${x}</b><small>${P[x][1]}</small></span></button>`).join(''));
const setSeats = (k, s, n) => { const was = s.seats; s.seats = Math.max(1, Math.min(seatMax(s), n)); seatDraw(k, s, was); body(k); };
const ACT = {
  from: (k, s) => places(k, s, 'from'), to: (k, s) => places(k, s, 'to'), pick: (k, s, b) => { s[b.dataset.w] = b.dataset.x; clear(k); body(k); },
  swap: (k, s, b) => { if (!s.to) return toast(k, 'Pick where you\'re going first.'); [s.from, s.to] = [s.to, s.from]; s.turn++; b.querySelector('i').style.transform = `rotate(${s.turn * 180}deg)`; setTimeout(() => body(k), 380); },
  date: (k, s) => calendar(k, s), calby: (k, s, b) => $(k, '.cal').by(+b.dataset.n),
  day: (k, s, b) => { if ($(k, '.cal').moved) return; s.date = +b.dataset.n; clear(k); body(k); },
  seats: (k, s) => { sheet(k, `<h4>${s.role == 'drive' ? 'How many seats are free?' : 'How many of you?'}</h4><div class="sg"></div><div class="stp"><button data-a="seatby" data-n="-1" aria-label="One less">${ic('minus', 'bold')}</button><div><b></b><br><small></small></div><button data-a="seatby" data-n="1" aria-label="One more">${ic('plus', 'bold')}</button></div><div class="hint"></div><button class="cta" data-a="close"><span>Done</span></button>`); seatDraw(k, s, s.seats); },
  seatby: (k, s, b) => setSeats(k, s, s.seats + +b.dataset.n), seatn: (k, s, b) => setSeats(k, s, +b.dataset.n), close: k => clear(k),
  go: (k, s, b) => { if (!s.to) return toast(k, 'Pick where you\'re going first.'); b.classList.add('go'); setTimeout(() => { b.classList.remove('go'); if (s.role == 'drive') toast(k, 'Next step: your route, time and price per seat.'); else { s.sel = 0; go(k, 'pick'); } }, 850); },
  near: (k, s, b) => { s.from = b.dataset.f; s.to = b.dataset.to; s.sel = 0; body(k); go(k, 'pick'); }, wide: (k, s) => { s.near = 'some'; sync(k); }, loc: (k, s) => { s.near = 'some'; sync(k); },
  stick: k => stick(k), ans: (k, s, b) => { const i = +b.dataset.n, y = b.dataset.x == 'yes', r = $(k, `.ak[data-i="${i}"]`), nm = ASK[i][1].split(' ')[0]; r.classList.add(y ? 'gy' : 'gn'); setTimeout(() => { s.asks = s.asks.filter(x => x != i); body(k); toast(k, y ? `Seat held for ${nm}. They have 30 minutes to pay.` : `${nm}'s request was declined.`); }, 330); },
  start: (k, s) => { if (s.gps == 'off') return toast(k, 'Turn on location to start the trip.'); Object.assign(s, { cam: 400, i: 0, ph: 'go', code: '', at: .13 }); go(k, 'road'); },
  gpson: (k, s) => { s.gps = 'on'; sync(k); }, leave: (k, s) => { s.dr = 'soon'; go(k, 'home'); sync(k); },
  arrive: (k, s) => { driveTo(k, STEP[s.i][6], () => { s.ph = s.i == 2 ? 'done' : 'code'; panel(k); }, 290); }, key: (k, s, b) => key(k, s, b.dataset.n),
  again: (k, s) => { Object.assign(s, { cam: 400, i: 0, ph: 'go', code: '' }); if (k == 'road') { place(k, .13); panel(k); } else { s.dr = 'none'; go(k, 'home'); sync(k); } },
  role: (k, s, b) => { if (s.role == b.dataset.x) return; s.role = b.dataset.x; s.seats = s.role == 'drive' ? 4 : 1; s.to = ''; body(k); say(k); $(k, '.up1').classList.add('swap'); },
  back: k => go(k, 'home'), sort: (k, s, b) => { s.sort = +b.dataset.n; s.sel = 0; list(k); }, sel: (k, s, b) => { s.sel = +b.dataset.n; list(k); },
  nextday: (k, s) => { s.date = Math.min(29, s.date + 1); s.res = 'some'; sync(k); }, say: (k, s, b) => toast(k, b.dataset.t),
  nav: (k, s, b) => { if (+b.dataset.n) toast(k, 'This round covers Home and choosing a ride.'); },
};
const sync = k => { body(k); if (S[k].screen == 'pick') list(k); if (S[k].screen == 'road') panel(k); lab.querySelectorAll(`[data-variant=${k}] [data-o]`).forEach(b => b.setAttribute('aria-pressed', S[k][b.dataset.o] == b.dataset.x)); };
const eye = new IntersectionObserver(es => es.forEach(e => e.target.classList.toggle('off', !e.isIntersecting)));
const all = () => {
  for (const k in PH) { const p = $(k, '.ph'); $(k, '.scr').onscroll = e => p.classList.toggle('low', e.target.scrollTop > 330); p.classList.remove('day', 'nt'); p.classList.add(G.time); $(k, '.sc').innerHTML = scene(S[k]); eye.observe($(k, '.road')); say(k); $(k, '.nav').innerHTML = [['house', 'Home'], ['ticket', 'Trips'], ['smiley', 'Profile']].map(([i, l], n) => `<button data-a="nav" data-n="${n}" ${n ? '' : 'aria-current="page"'}>${ic(i, n ? 'bold' : 'fill')}${l}</button>`).join(''); go(k, S[k].screen); sync(k); }
  document.querySelectorAll('[data-g]').forEach(b => b.setAttribute('aria-pressed', G[b.dataset.g] == b.dataset.x));
};
const picking = () => document.body.classList.contains('pick');
document.addEventListener('click', e => {
  if (picking()) return; const g = e.target.closest('[data-g]'), o = e.target.closest('[data-o].seg button,[data-o]:not(.cr2)'), b = e.target.closest('[data-a]');
  if (g) { G[g.dataset.g] = g.dataset.x; all(); } else if (b && lab.contains(b)) { const k = b.closest('[data-variant]').dataset.variant; ACT[b.dataset.a](k, S[k], b); }
  else if (o && o.tagName == 'BUTTON') { const k = o.closest('[data-variant]').dataset.variant; S[k][o.dataset.o] = o.dataset.x; S[k].sel = 0; if (k == 'road' && S[k].screen != 'road') go(k, 'road'); if (o.dataset.o == 'dr') S[k].asks = [0, 1, 2]; sync(k); }
});
const H = location.hash.slice(1).split('-'); for (const h of H) { if (h == 'nt') G.time = 'nt'; if (h == 'off') { S.rider.near = 'off'; S.driver.gps = S.road.gps = 'off'; } if (h == 'none') S.driver.dr = 'none'; if (h == 'soon') S.driver.dr = 'soon'; if (h == 'flat') S.driver.stuck = false; if (h == 'code') Object.assign(S.road, { ph: 'code', code: '47', at: .27 }); if (h == 'done') Object.assign(S.road, { ph: 'done', i: 2, at: .95 }); if (h == 'two') Object.assign(S.road, { i: 1, at: .4 }); }
all();
for (const h of H) if (/^c\d/.test(h)) { S.rider.date = 3; calendar('rider', S.rider); const c = $('rider', '.cal'); c.classList.add('drag'); c.scrollLeft = +h.slice(1) / 100 * c.clientWidth / 5; }
if (H.includes('low')) for (const k of ['rider', 'driver']) $(k, '.scr').scrollTop = 330;

// ---- feedback overlay
const KEY = 'transporter-lab-fb3'; let F = { c: [], o: '' };
try { F = JSON.parse(localStorage.getItem(KEY)) || F; } catch {}
const id = x => document.getElementById(x), fba = id('fba'), fbl = id('fbl'), fp = id('fp');
const esc = t => t.replace(/[&<>"]/g, c => '&#' + c.charCodeAt(0) + ';'); let hot;
const sv = () => { try { localStorage.setItem(KEY, JSON.stringify(F)); } catch {} fbl.hidden = !F.c.length && !F.o; fbl.textContent = `Review ${F.c.length} comment${F.c.length == 1 ? '' : 's'}`; };
const pick = on => { document.body.classList.toggle('pick', on); fba.textContent = on ? 'Cancel' : 'Add feedback'; hot?.classList.remove('hl'); };
const sel = el => { const p = []; while (el && !el.classList.contains('ph')) { const c = [...el.classList].find(x => x != 'hl'); p.unshift(el.dataset.a ? `[data-a=${el.dataset.a}]` : el.tagName.toLowerCase() + (c ? '.' + c : '')); el = el.parentElement; } return p.slice(-3).join(' > '); };
fba.onclick = () => { fp.hidden = true; pick(!picking()); };
document.addEventListener('pointerover', e => { if (!picking()) return; hot?.classList.remove('hl'); hot = e.target.closest('.ph *'); hot?.classList.add('hl'); });
document.addEventListener('click', e => {
  if (!picking()) return; const el = e.target.closest('.ph *'); if (!el) return; e.preventDefault(); e.stopPropagation();
  const c = { v: el.closest('[data-variant]').dataset.variant, s: sel(el), d: (el.textContent.trim().replace(/\s+/g, ' ') || el.getAttribute('src') || 'area').slice(0, 50), m: G.scene + ', ' + G.time }; pick(false);
  fp.hidden = false; fp.innerHTML = `<label for="fbt"><b>${PH[c.v].t}</b>: ${esc(c.d)}</label><textarea id="fbt" rows="3" placeholder="What do you think of this?"></textarea><button id="fbs">Save</button>`;
  const t = id('fbt'); t.focus(); id('fbs').onclick = () => { if (t.value.trim()) { c.t = t.value.trim(); F.c.push(c); sv(); } fp.hidden = true; };
}, true);
const md = () => `## Design Lab Feedback, round 3\n\n**Target:** Driver home, On the road, calendar\n**Comments:** ${F.c.length}\n\n` + Object.keys(PH).map(k => { const l = F.c.filter(c => c.v == k); return l.length ? `### ${PH[k].t}\n` + l.map((c, i) => `${i + 1}. **${c.d}** (\`${c.s}\`, ${c.m})\n   "${c.t}"`).join('\n') + '\n\n' : ''; }).join('') + `### Overall Direction\n${F.o}`;
const review = () => {
  fp.hidden = false;
  fp.innerHTML = `<b>Your comments</b><ol>${F.c.map((c, i) => `<li>${PH[c.v]?.t}: ${esc(c.t)}<button data-d="${i}">Remove</button></li>`).join('')}</ol><label for="fbo"><b>Overall direction</b></label><textarea id="fbo" rows="3" placeholder="Ready to build, or what should change first?">${esc(F.o)}</textarea><p class="err" id="fbe" role="status"></p><button id="fbc">Copy all feedback</button>`;
  const o = id('fbo'), er = id('fbe'); o.oninput = () => { F.o = o.value; sv(); };
  fp.querySelectorAll('[data-d]').forEach(b => b.onclick = () => { F.c.splice(+b.dataset.d, 1); sv(); review(); });
  id('fbc').onclick = async () => {
    if (!F.o.trim()) { er.textContent = 'Add an overall direction first.'; o.focus(); return; }
    try { await navigator.clipboard.writeText(md()); er.textContent = 'Copied. Paste it into Claude Code.'; }
    catch { er.textContent = 'Copying was blocked. Copy this text instead:'; const t = document.createElement('textarea'); t.rows = 8; t.value = md(); er.after(t); t.select(); }
  };
};
fbl.onclick = () => { if (fp.hidden) review(); else fp.hidden = true; }; sv();
}
