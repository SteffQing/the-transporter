{
// ---- sample data
const P = { Abuja: ['abuja', 'Jabi Park'], Lokoja: ['lokoja', 'Ganaja Junction'], Lagos: ['lagos', 'Ojota Terminal'], Kaduna: ['town', 'Kawo Park'], Minna: ['town', 'Kpakungu'] };
// car art, driver, rating, leaves, arrives, km from rider, naira, seats left, instant, how far along the route the pickup sits
const RIDES = [
  ['car', 'Adebayo O.', 4.9, '07:30', '10:15', 1.2, 7500, 3, true, 6], ['bus', 'Musa I.', 4.7, '08:00', '11:05', 3.4, 6000, 11, false, 16],
  ['car_blue', 'Chioma N.', 4.8, '09:15', '12:00', 5.1, 8000, 2, false, 24], ['bus', 'Grace A.', 4.6, '13:00', '16:10', 2.0, 5500, 8, true, 10],
].map(([art, who, star, at, to, km, n, left, auto, p]) => ({ art, who, star, at, to, km, n, left, auto, p }));
const NEAR = [['car_blue', 'Abuja', 'Kaduna', 'Today, 14:00', '3 km', 6000, 2], ['bus', 'Abuja', 'Lokoja', 'Tomorrow, 08:00', '5 km', 6000, 11], ['car', 'Abuja', 'Minna', 'Wed 23, 09:30', '8 km', 5000, 3]];
const USUAL = [['Abuja', 'Lokoja', '12 Dec', 7500], ['Lokoja', 'Abuja', '14 Dec', 7500]];
const N = n => '₦' + n.toLocaleString('en-NG'), im = (n, c = '', a = '') => `<img src="img/${n}.webp" class="${c}" alt="" draggable="false" ${a}>`, ic = (n, w = 'fill') => `<i class="ph-${w} ph-${n}" aria-hidden="true"></i>`;
const DAYS = Array.from({ length: 30 }, (_, i) => { const d = new Date(Date.UTC(2026, 11, 21 + i)), f = o => d.toLocaleDateString('en-GB', { timeZone: 'UTC', ...o }); return { w: f({ weekday: 'short' }), n: d.getUTCDate(), m: f({ month: 'short' }), M: f({ month: 'long', year: 'numeric' }) }; });
const dl = i => i == 0 ? 'Today' : i == 1 ? 'Tomorrow' : `${DAYS[i].w} ${DAYS[i].n} ${DAYS[i].m}`, sl = n => n + (n > 1 ? ' seats' : ' seat');
const G = { scene: 'move', time: 'day' };

const PH = {
  rider: { t: 'Rider home', d: 'The open road, with your changes. Find my ride leads straight into the map.', opt: ['Trips near you', 'near', { some: 'Found', none: 'None', off: 'Location off' }], n: ['Swap is now a circular arrow that spins', 'The Ride and Drive switch replaces the mystery steering wheel', 'Drag the calendar sideways, or use its arrows', 'Seats go up to 14, with minibuses suggested for bigger groups'] },
  pick: { t: 'Choose a ride', d: 'The living map, now the screen after Find my ride. Tap a ride and its pick-up point moves on the map.', opt: ['Results', 'res', { some: 'Found', none: 'None' }], n: ['Rides without enough seats for your group are left out', 'The big button always says what you pay in total', 'In the app this uses your real map, tinted green'] },
  driver: { t: 'Driver home', d: 'The same home, turned around. Your own ride is a stretch of road with your car on it, never a ticket.', opt: ['Your ride', 'dr', { next: 'Coming up', live: 'On the road', none: 'None' }], n: ['Same form as riders, but it says Publish a ride', 'Filled circles are passengers; dashed circles are empty seats', 'Your usual routes fills the form from rides you have driven before'] },
};
const S = {}, lab = document.getElementById('lab');
for (const k in PH) S[k] = { screen: k == 'pick' ? 'pick' : 'home', role: k == 'driver' ? 'drive' : 'ride', from: 'Abuja', to: k == 'pick' ? 'Lokoja' : '', date: 1, seats: k == 'driver' ? 4 : k == 'pick' ? 2 : 1, near: 'some', res: 'some', dr: 'next', sort: 0, sel: 0, turn: 0 };
lab.innerHTML = Object.entries(PH).map(([k, v]) => `<section class="v" data-variant="${k}"><h2>${v.t}</h2><p>${v.d}</p>
  <div class="opt"><span>${v.opt[0]}</span><div class="seg" role="group" aria-label="${v.opt[0]}">${Object.entries(v.opt[2]).map(([x, l]) => `<button data-o="${v.opt[1]}" data-x="${x}">${l}</button>`).join('')}</div></div>
  <div class="ph"><div class="bar"><span>9:41</span><span class="row" style="gap:5px">${ic('cell-signal-full')}${ic('wifi-high')}${ic('battery-full')}</span></div>
  <div class="lay hm"><div class="scr"><div class="sc"></div><div class="bd"></div></div><nav class="nav" aria-label="App"></nav></div><div class="lay pk2"></div><div class="ov"></div></div>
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
const run = s => { if (s.dr == 'none') return ''; const live = s.dr == 'live'; return `<div><h4 style="margin-bottom:10px">Your ride</h4><div class="run ${live ? 'live' : ''}"><div class="lane">${im('pin', 'a')}${im('pin_go', 'z')}${im('side_car', 'c')}</div><div class="in">
  <div><h4 style="font-size:20px">${live ? '<i class="dot"></i>On the road' : 'Leaves in 3 days'}</h4><small style="font-size:14px">Abuja to Lokoja, ${live ? 'arriving about 10:15' : 'Thu 24 Dec at 07:30'}</small></div>
  ${live ? `<div class="nx">${ic('map-pin')}<span class="g"><b class="el">Next: pick up Amina</b><small style="color:#33523E">Gwagwalada, in 12 min</small></span></div>` : ''}
  <div class="row sp"><div class="who"><span>AM</span><span>CO</span>${[1, 2].map(() => `<span class="e">${im('seat')}</span>`).join('')}</div><div style="text-align:end"><b>${N(15000)}</b><br><small>from 2 riders</small></div></div>
  <div class="acts">${live ? `<button data-a="say" data-t="The list of riders opens here.">${ic('users', 'bold')}Riders</button><button class="y" data-a="say" data-t="The live trip map opens here.">${ic('navigation-arrow')}Open map</button>` : `<button data-a="say" data-t="Ride details open here.">Manage</button><button class="y" data-a="say" data-t="The three requests open here.">${ic('hand-waving')}3 requests</button>`}</div></div></div></div>`; };
const usual = () => `<div><h4>Your usual routes</h4>${USUAL.map(([f, t, d, n]) => `<button class="nr" data-a="usual" data-f="${f}" data-to="${t}">${im(P[t][0])}<span class="g"><b class="el">${f} to ${t}</b><small>Last driven ${d}</small></span><span class="p"><b>${N(n)}</b><small>per seat</small></span></button>`).join('')}</div>`;
const body = k => {
  const s = S[k], d = s.role == 'drive';
  $(k, '.bd').innerHTML = `<div class="up1 col">${form(s)}${d ? run(s) + usual() : ticket() + near(s)}</div>`;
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

// ---- two-row calendar: both rows are windows onto one strip of days, five apart,
//      so a day leaving bottom left grows back in at top right
const calendar = (k, s) => {
  sheet(k, `<div class="ch"><button data-a="calby" data-n="-5" aria-label="Earlier days">${ic('caret-left', 'bold')}</button><h4 class="mo"></h4><button data-a="calby" data-n="5" aria-label="Later days">${ic('caret-right', 'bold')}</button></div>
    <div class="cal" tabindex="0" aria-label="Days"><div class="trk2">${Array.from({ length: 21 }, (_, i) => `<i style="left:${i * 4}%"></i>`).join('')}<div class="win">${[0, 5].map(o => `<div class="cr2" data-o="${o}">${DAYS.slice(o, o + 25).map((d, j) => `<div data-i="${j + o}"><button data-a="day" data-n="${j + o}" aria-pressed="${j + o == s.date}" aria-label="${d.w} ${d.n} ${d.M}"><small>${j + o == 0 ? 'Today' : d.n == 1 ? d.m : d.w}</small>${d.n}</button></div>`).join('')}</div>`).join('')}</div></div></div>
    <small style="display:block;text-align:center;margin-top:12px">Swipe for more days, up to 30 ahead</small>`);
  const c = $(k, '.cal'), cell = () => c.clientWidth / 5;
  const draw = () => {
    const o = c.scrollLeft / cell();
    c.querySelectorAll('.cr2').forEach(r => { for (const e of r.children) { const x = e.dataset.i - r.dataset.o - o, v = Math.max(0, Math.min(1, x < 0 ? 1 + x : x > 4 ? 5 - x : 1)); e.style.transform = `translateX(${x * 100}%) scale(${.4 + .6 * v})`; e.style.opacity = v; e.style.visibility = v > .03 ? 'visible' : 'hidden'; } });
    const a = DAYS[Math.round(o)], z = DAYS[Math.min(29, Math.round(o) + 9)]; $(k, '.mo').textContent = a.M == z.M ? a.M : `${a.M.split(' ')[0]} to ${z.M}`;
    const [p, n] = $(k, '.ch').querySelectorAll('button'); p.disabled = o < .5; n.disabled = o > 19.5;
  };
  c.onscroll = draw; c.scrollLeft = Math.min(20, Math.max(0, s.date - 7)) * cell(); draw();
  c.onwheel = e => { if (Math.abs(e.deltaY) > Math.abs(e.deltaX)) { e.preventDefault(); c.scrollBy({ left: Math.sign(e.deltaY) * cell(), behavior: 'smooth' }); } };
  c.onkeydown = e => { const d = { ArrowRight: 1, ArrowLeft: -1 }[e.key]; if (d) { e.preventDefault(); c.scrollBy({ left: d * cell(), behavior: 'smooth' }); } };
  c.onpointerdown = e => { if (e.pointerType != 'mouse') return; const x0 = e.clientX, l0 = c.scrollLeft; c.moved = false;
    const mv = e => { if (Math.abs(e.clientX - x0) > 6) { c.moved = true; c.classList.add('drag'); } if (c.moved) c.scrollLeft = l0 - (e.clientX - x0); };
    const up = () => { removeEventListener('pointermove', mv); removeEventListener('pointerup', up); if (c.moved) { c.scrollTo({ left: Math.round(c.scrollLeft / cell()) * cell(), behavior: 'smooth' }); setTimeout(() => { c.classList.remove('drag'); c.moved = false; }, 320); } };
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

// ---- interactions
const clear = k => $(k, '.ov').innerHTML = '';
const toast = (k, t) => { const o = $(k, '.ov'); o.innerHTML = `<div class="toast" role="status">${t}</div>`; const me = o.firstChild; setTimeout(() => me.remove(), 2600); };
const sheet = (k, h) => $(k, '.ov').innerHTML = `<div class="shade" data-a="close"></div><div class="sheet" role="dialog" aria-label="Choose">${h}</div>`;
const go = (k, scr) => { S[k].screen = scr; if (scr == 'pick') pick2(k); $(k, '.ph').classList.toggle('pick2', scr == 'pick'); };
const places = (k, s, w) => sheet(k, `<h4 style="margin-bottom:8px">${w == 'from' ? 'Where from?' : 'Where to?'}</h4>` + Object.keys(P).filter(x => x != (w == 'from' ? s.to : s.from)).map(x => `<button class="pl" data-a="pick" data-w="${w}" data-x="${x}">${im(P[x][0])}<span><b class="el" style="font-size:17px">${x}</b><small>${P[x][1]}</small></span></button>`).join(''));
const setSeats = (k, s, n) => { const was = s.seats; s.seats = Math.max(1, Math.min(seatMax(s), n)); seatDraw(k, s, was); body(k); };
const ACT = {
  from: (k, s) => places(k, s, 'from'), to: (k, s) => places(k, s, 'to'), pick: (k, s, b) => { s[b.dataset.w] = b.dataset.x; clear(k); body(k); },
  swap: (k, s, b) => { if (!s.to) return toast(k, 'Pick where you\'re going first.'); [s.from, s.to] = [s.to, s.from]; s.turn++; b.querySelector('i').style.transform = `rotate(${s.turn * 180}deg)`; setTimeout(() => body(k), 380); },
  date: (k, s) => calendar(k, s), calby: (k, s, b) => { const c = $(k, '.cal'); c.scrollBy({ left: b.dataset.n * c.clientWidth / 5, behavior: 'smooth' }); },
  day: (k, s, b) => { if ($(k, '.cal').moved) return; s.date = +b.dataset.n; clear(k); body(k); },
  seats: (k, s) => { sheet(k, `<h4>${s.role == 'drive' ? 'How many seats are free?' : 'How many of you?'}</h4><div class="sg"></div><div class="stp"><button data-a="seatby" data-n="-1" aria-label="One less">${ic('minus', 'bold')}</button><div><b></b><br><small></small></div><button data-a="seatby" data-n="1" aria-label="One more">${ic('plus', 'bold')}</button></div><div class="hint"></div><button class="cta" data-a="close"><span>Done</span></button>`); seatDraw(k, s, s.seats); },
  seatby: (k, s, b) => setSeats(k, s, s.seats + +b.dataset.n), seatn: (k, s, b) => setSeats(k, s, +b.dataset.n), close: k => clear(k),
  go: (k, s, b) => { if (!s.to) return toast(k, 'Pick where you\'re going first.'); b.classList.add('go'); setTimeout(() => { b.classList.remove('go'); if (s.role == 'drive') toast(k, 'Next step: your route, time and price per seat.'); else { s.sel = 0; go(k, 'pick'); } }, 850); },
  near: (k, s, b) => { s.from = b.dataset.f; s.to = b.dataset.to; s.sel = 0; body(k); go(k, 'pick'); }, wide: (k, s) => { s.near = 'some'; sync(k); }, loc: (k, s) => { s.near = 'some'; sync(k); },
  usual: (k, s, b) => { s.from = b.dataset.f; s.to = b.dataset.to; body(k); $(k, '.scr').scrollTo({ top: 0, behavior: 'smooth' }); },
  role: (k, s, b) => { if (s.role == b.dataset.x) return; s.role = b.dataset.x; s.seats = s.role == 'drive' ? 4 : 1; s.to = ''; body(k); say(k); $(k, '.up1').classList.add('swap'); },
  back: k => go(k, 'home'), sort: (k, s, b) => { s.sort = +b.dataset.n; s.sel = 0; list(k); }, sel: (k, s, b) => { s.sel = +b.dataset.n; list(k); },
  nextday: (k, s) => { s.date = Math.min(29, s.date + 1); s.res = 'some'; sync(k); }, say: (k, s, b) => toast(k, b.dataset.t),
  nav: (k, s, b) => { if (+b.dataset.n) toast(k, 'This round covers Home and choosing a ride.'); },
};
const sync = k => { body(k); if (S[k].screen == 'pick') list(k); lab.querySelectorAll(`[data-variant=${k}] [data-o]`).forEach(b => b.setAttribute('aria-pressed', S[k][b.dataset.o] == b.dataset.x)); };
const eye = new IntersectionObserver(es => es.forEach(e => e.target.classList.toggle('off', !e.isIntersecting)));
const all = () => {
  for (const k in PH) { const p = $(k, '.ph'); $(k, '.scr').onscroll = e => p.classList.toggle('low', e.target.scrollTop > 330); p.classList.remove('day', 'nt'); p.classList.add(G.time); $(k, '.sc').innerHTML = scene(S[k]); eye.observe($(k, '.road')); say(k); $(k, '.nav').innerHTML = [['house', 'Home'], ['ticket', 'Trips'], ['smiley', 'Profile']].map(([i, l], n) => `<button data-a="nav" data-n="${n}" ${n ? '' : 'aria-current="page"'}>${ic(i, n ? 'bold' : 'fill')}${l}</button>`).join(''); go(k, S[k].screen); sync(k); }
  document.querySelectorAll('[data-g]').forEach(b => b.setAttribute('aria-pressed', G[b.dataset.g] == b.dataset.x));
};
const picking = () => document.body.classList.contains('pick');
document.addEventListener('click', e => {
  if (picking()) return; const g = e.target.closest('[data-g]'), o = e.target.closest('[data-o].seg button,[data-o]:not(.cr2)'), b = e.target.closest('[data-a]');
  if (g) { G[g.dataset.g] = g.dataset.x; all(); } else if (b && lab.contains(b)) { const k = b.closest('[data-variant]').dataset.variant; ACT[b.dataset.a](k, S[k], b); }
  else if (o && o.tagName == 'BUTTON') { const k = o.closest('[data-variant]').dataset.variant; S[k][o.dataset.o] = o.dataset.x; S[k].sel = 0; if (k == 'pick' && S[k].screen != 'pick') go(k, 'pick'); sync(k); }
});
for (const h of location.hash.slice(1).split('-')) { if (h == 'still') G.scene = 'still'; if (h == 'nt') G.time = 'nt'; if (h == 'none') { S.rider.near = 'none'; S.pick.res = 'none'; S.driver.dr = 'none'; } if (h == 'alt') { S.rider.near = 'off'; S.driver.dr = 'live'; S.pick.seats = 6; } }
all();
if (location.hash.includes('sheet')) { S.rider.date = 12; calendar('rider', S.rider); S.pick.seats = 9; ACT.seats('pick', S.pick); }
if (location.hash.includes('low')) for (const k of ['rider', 'driver']) $(k, '.scr').scrollTop = 620;

// ---- feedback overlay
const KEY = 'transporter-lab-fb2'; let F = { c: [], o: '' };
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
const md = () => `## Design Lab Feedback, round 2\n\n**Target:** DashboardScreen and SearchResultsScreen\n**Comments:** ${F.c.length}\n\n` + Object.keys(PH).map(k => { const l = F.c.filter(c => c.v == k); return l.length ? `### ${PH[k].t}\n` + l.map((c, i) => `${i + 1}. **${c.d}** (\`${c.s}\`, ${c.m})\n   "${c.t}"`).join('\n') + '\n\n' : ''; }).join('') + `### Overall Direction\n${F.o}`;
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
