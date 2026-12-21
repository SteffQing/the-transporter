{
// ---- sample data: name -> [picture, tint, meeting point, price]
const P = {
  Abuja: ['abuja', '#DDF1DD', 'Jabi Park', '₦7,500'],
  Lokoja: ['lokoja', '#D9ECFF', 'Ganaja Junction', '₦7,500'],
  Lagos: ['lagos', '#FFEFC4', 'Ojota Terminal', '₦18,000'],
  Kaduna: ['town', '#FFE4D3', 'Kawo Park', '₦6,000'],
};
const ROUTES = [['Abuja', 'Lokoja'], ['Lokoja', 'Lagos'], ['Abuja', 'Kaduna']];
const DAYS = ['Mon 21', 'Tue 22', 'Wed 23', 'Thu 24', 'Fri 25', 'Sat 26', 'Sun 27', 'Mon 28', 'Tue 29', 'Wed 30'];
const im = (n, c = '', a = '') => `<img src="img/${n}.webp" class="${c}" alt="" ${a}>`;
const ic = (n, w = 'fill') => `<i class="ph-${w} ph-${n}" aria-hidden="true"></i>`;
const dl = i => i == 0 ? 'Today' : i == 1 ? 'Tomorrow' : DAYS[i] + ' Dec';
const sl = n => n + (n > 1 ? ' seats' : ' seat');
let mode = 'trip', time = 'day';
const hi = () => time == 'day' ? 'Good morning, Tunde' : 'Good evening, Tunde';
const drv = () => mode == 'driver';

// ---- shared pieces
const wheel = () => `<button class="wheel ${drv() ? 'on' : ''}" data-a="role" aria-label="${drv() ? 'Switch to riding' : 'Switch to driving'}">${im('wheel')}</button>`;
const cta = (s, t = 'Search trips') => `<button class="cta ${s.from && s.to ? '' : 'off'}" data-a="go">${ic('magnifying-glass', 'bold')}<span>${t}</span></button>`;
const form = s => `<div class="ft">
  <button data-a="from">${im('pin', 'i3')}<span class="g"><small>From</small><b class="el">${s.from}</b></span></button>
  <button data-a="to">${im('pin_go', 'i3')}<span class="g"><small>To</small><b class="el ${s.to ? '' : 'ph0'}">${s.to || 'Where to?'}</b></span></button>
  <button class="sw" data-a="swap" aria-label="Swap from and to"><i class="ph-bold ph-arrows-down-up" style="transform:rotate(${s.turn * 180}deg)"></i></button></div>
  <div class="two"><button class="pk" data-a="date">${im('calendar', 'i3')}<span><small>Date</small><b class="el">${dl(s.date)}</b></span></button>
  <button class="pk" data-a="seats">${im('seat', 'i3')}<span><small>Seats</small><b class="el">${sl(s.seats)}</b></span></button></div>`;
const ticket = () => `<button class="tk" data-a="trip"><div class="hd"><div class="g"><small>Thu 24 Dec, 07:30</small><h4 style="font-size:21px">Abuja to Lokoja</h4><small>Meet at Jabi Park</small></div>${im('lokoja')}</div>
  <div class="ftr"><span class="row" style="gap:8px"><span class="ro" style="width:34px;height:34px;background:#1A5FE0;color:#fff;font-size:18px">${ic('user')}</span><b>Adebayo O.</b></span><span class="ok">${ic('check-circle')}Confirmed</span></div></button>`;
const drive = () => `<button class="ban" data-a="role"><div class="g"><h4>Driving somewhere?</h4><small>Fill your empty seats and split the fuel.</small></div>${im('driver')}</button>`;
const pop = () => `<div><h4>Popular routes</h4>${ROUTES.map(([a, b]) => `<button class="ur" data-a="set" data-f="${a}" data-to="${b}">${im(P[b][0])}<span class="g"><b class="el">${a} to ${b}</b><small>from ${P[b][3]}</small></span><span class="ro" style="width:36px;height:36px;font-size:17px;background:#F3F6FA">${ic('arrow-right', 'bold')}</span></button>`).join('')}</div>`;
const empty = () => `<div class="tk" style="background:#FFF1C9"><div class="hd"><div class="g"><h4>No trips yet</h4><small style="color:#4A3A08">Pick a place and we'll find someone already going there.</small></div>${im('wait', 'wv')}</div></div>`;
const driverB = () => `<div class="tk"><div class="hd"><div class="g"><small>Your journey, Thu 24 Dec</small><h4 style="font-size:21px">Abuja to Lokoja</h4><small>₦7,500 per seat</small></div>${im('car_blue')}</div>
  <div class="ftr"><span><span class="seats">${im('seat') + im('seat') + im('seat', 'no') + im('seat', 'no')}</span><small>2 of 4 seats filled</small></span><button class="ok" style="background:#FFC32B;color:#3A2C00;min-height:44px;padding:0 14px" data-a="trip">${ic('hand-waving')}3 requests</button></div></div>
  <button class="cta" data-a="pub">${ic('plus', 'bold')}<span>Publish a journey</span></button>`;

// ---- variants: [name, why, notes, scene(), body(state)]
const V = {
A: ['The open road', 'Closest to today\'s layout. The flat blue header becomes a little world that never stops moving.',
  ['The sky follows the time of day', 'Pins, calendar and seats become 3D objects', 'Safest to build: every existing feature stays in place'],
  () => `<div class="road"><i class="st" style="left:40px;top:130px"></i><i class="st" style="left:150px;top:150px;animation-delay:-1s"></i><i class="st" style="left:330px;top:44px;animation-delay:-.6s"></i>
    <div class="sun"></div><div class="cl" style="top:140px;animation-delay:-9s"></div><div class="cl" style="top:122px;scale:.7;animation-delay:-26s"></div>
    ${im('side_rock', 'rk')}<div class="gr"></div><div class="tr">${[1, 1].map(() => im('side_trees') + im('side_town')).join('')}</div>
    <div class="asph"></div><i class="pf"></i><i class="pf" style="animation-delay:-.6s"></i>${im('side_car', 'cr')}
    <div class="tx row sp"><div><p>${hi()}</p><h3>${drv() ? 'Ready to share a journey?' : 'Where to today?'}</h3></div>${wheel()}</div></div>`,
  s => `<div class="up1 col">${drv() ? driverB() : form(s) + cta(s) + (mode == 'trip' ? `<h4>Your next trip</h4>${ticket()}` : empty()) + drive() + pop()}</div>`],

B: ['The living map', 'Follows your iPhone mock: soft green map, frosted sheet, one search pill, then a white card led by an illustration.',
  ['Search collapses to one tap', 'Date, seats and start sit in a row of chips', 'Popular routes need a small new backend endpoint'],
  () => `<div class="map"><svg viewBox="0 0 390 270" preserveAspectRatio="xMidYMid slice"><path d="M250-10q60 60 150 50v110q-90 10-130-40t-20-120" fill="#A9D3FA"/><path d="M-10 150q90-40 150 10t60 130H-10" fill="#B4DBB8"/><g fill="none" stroke="#fff" stroke-width="13"><path d="M-10 20 400 285M60-10q20 120-70 190M190 145Q260 90 400 170"/></g><g fill="none" stroke="#fff" stroke-width="6"><path d="M120-10l60 150-90 140M300-10l-40 200M-10 90l150 20"/></g></svg>
    ${im('car_blue', 'mc', 'style="left:70px;top:44px"')}${im('car', 'mc', 'style="left:150px;top:98px;animation-delay:-6s"')}</div>`,
  s => `<div class="bs"><div class="hn"></div><div class="row sp" style="margin-bottom:14px"><div><small>${hi()}</small><h3>${drv() ? 'Share your journey' : 'Where to?'}</h3></div>${wheel()}</div>
    ${drv() ? `<div class="col">${driverB()}</div>` : `<button class="pill" data-a="to">${im('search', 'i3')}<span class="el g">${s.to ? `${s.from} <span style="font-weight:400">to</span> ${s.to}` : 'Search a town or city'}</span></button>
    <div class="tabs"><button aria-pressed="true" data-a="date">${dl(s.date)}<span>Date</span></button><button data-a="seats">${sl(s.seats)}<span>Seats</span></button><button data-a="from">${s.from}<span>From</span></button></div>
    <div class="wc"><div class="hh"><div class="g"><h4 style="font-size:21px">Shared ride</h4><small>Take a seat with someone already going your way</small></div>${im('group')}</div>${s.to ? cta(s) : ''}
    ${mode == 'trip' ? `<button class="sl" data-a="trip">${im('ticket')}<span class="g"><b class="el">Abuja to Lokoja</b><small>Thu 24 Dec, 07:30</small></span><span class="ok">Booked</span></button>` : ''}
    ${ROUTES.map(([a, b]) => `<button class="sl" data-a="set" data-f="${a}" data-to="${b}">${im(P[b][0])}<span class="g"><b class="el">${a} to ${b}</b><small>Popular route</small></span><b>${P[b][3]}</b></button>`).join('')}</div>`}</div>`],

C: ['Toy box', 'The compact one. Everything on a single screen as chunky, colourful tiles.',
  ['Little or no scrolling', 'Each job gets its own colour and object', 'Busiest of the five'],
  () => `<div class="pad row sp" style="padding-top:54px;padding-bottom:14px"><div><small>${hi()}</small><h3>${drv() ? 'Let\'s drive' : 'Let\'s go places'}</h3></div>${wheel()}</div>`,
  s => `<div class="pad">${drv() ? `<div class="col">${driverB()}</div>` : `<div class="tl"><div class="t w" style="background:#CFE2FF;padding-bottom:16px">${im('group', 'a fl', 'style="width:172px;right:0;top:8px"')}<h4 style="font-size:22px;width:140px">Find a shared ride</h4>
    <div style="display:grid;gap:8px;margin:16px 0 14px;justify-items:start"><button class="chip" data-a="from">${im('pin')}<span class="el">${s.from}</span></button><button class="chip" data-a="to">${im('pin_go')}<span class="el">${s.to || 'Where to?'}</span></button>
    <div class="row" style="gap:8px"><button class="chip" data-a="date">${im('calendar')}${dl(s.date)}</button><button class="chip" data-a="seats">${im('seat')}${sl(s.seats)}</button></div></div>${cta(s)}</div>
    ${mode == 'trip' ? `<button class="t" data-a="trip" style="background:#D8F0DA;height:182px"><small style="color:#2C5A3A">In 3 days, 07:30</small><h4>Off to Lokoja</h4>${im('lokoja', 'a', 'style="width:150px;right:2px;bottom:2px"')}</button>`
      : `<div class="t" style="background:#D8F0DA;height:182px"><h4>Your first trip starts here</h4>${im('wait', 'a wv', 'style="width:120px;right:12px;bottom:0"')}</div>`}
    <button class="t" data-a="role" style="background:#FFC32B;height:182px"><small style="color:#4A3A08">Got a car?</small><h4>Share the drive</h4>${im('car', 'a', 'style="width:150px;right:2px;bottom:4px"')}</button></div>`}</div>`],

D: ['Postcards', 'Starts from the destination. Swipe through places, then finish one plain sentence.',
  ['The most playful interaction', 'Background colour changes with each city', 'Any other town is one tap away and uses a generic picture'],
  () => `<div class="pad row sp" style="padding-top:54px;padding-bottom:8px"><div><p>${hi()}</p><h3 style="font-size:23px">${drv() ? 'Your next journey' : 'Where are you off to?'}</h3></div>${wheel()}</div>
    ${drv() ? `<div style="padding:0 60px 14px">${im('driver', 'wv')}</div>` : `<div class="car" tabindex="0" aria-label="Destinations">${Object.keys(P).map(k => `<button data-a="card" data-to="${k}">${im(P[k][0])}<b>${k}</b><small style="color:#33415A;font-size:15px">Seats from ${P[k][3]}</small></button>`).join('')}</div>`}`,
  s => `${drv() ? '' : `<div class="dots">${Object.keys(P).map(k => `<i class="${k == s.to ? 'on' : ''}"></i>`).join('')}</div>`}<div class="dp col">
    ${drv() ? driverB() : `<p class="sent">From <button data-a="from">${im('pin')}${s.from}</button> to <button data-a="to">${im('pin_go')}${s.to}</button> <button data-a="date">${im('calendar')}${dl(s.date)}</button> with <button data-a="seats">${im('seat')}${sl(s.seats)}</button></p>${cta(s, 'Find my ride')}${mode == 'trip' ? `<h4>Already booked</h4>${ticket()}` : ''}${drive()}`}</div>`],

E: ['Trip companion', 'The bold one. Home is about your next journey, with search in the drawer beneath.',
  ['Best when a trip is booked; the empty state invites one', 'Rounder lettering (Nunito) for a softer voice', 'Search sits lower on the screen, a real cost for new riders'],
  () => `<div class="ee"><i class="st" style="left:50px;top:90px"></i><i class="st" style="left:320px;top:170px;animation-delay:-1s"></i><div class="ring" style="width:430px;height:430px;top:130px"></div><div class="ring" style="width:310px;height:310px;top:190px"></div>
    <div style="position:absolute;right:16px;top:46px;z-index:3">${wheel()}</div><p>${hi()}</p><h3 style="padding:4px 72px 0">${drv() ? '3 people want to join' : mode == 'trip' ? 'Lokoja in 3 days' : 'Where shall we go?'}</h3>
    <div style="position:relative">${im(drv() ? 'driver' : mode == 'trip' ? 'lokoja' : 'wait', 'is fl', mode == 'none' ? 'style="width:250px;margin-top:10px"' : '')}</div>
    ${mode == 'trip' ? `<div class="trk">${im('side_car')}</div><div class="row sp" style="padding:2px 34px 0;font-weight:800"><span>Abuja</span><span>Lokoja</span></div>` : ''}</div>`,
  s => `<div class="ed col">${drv() ? driverB() : (mode == 'trip' ? `<button class="row" data-a="trip" style="width:100%">${im('ticket', '', 'style="width:62px"')}<span class="g"><b class="el" style="font-size:18px">Thursday, 07:30</b><small>Jabi Park with Adebayo O.</small></span><span class="ok">${ic('check-circle')}Confirmed</span></button><h4>Plan another</h4>` : '') + form(s) + cta(s) + drive()}</div>`],
};

// ---- rendering: scenes are drawn once per mode so their loops never restart mid-use
const S = {}, lab = document.getElementById('lab');
lab.innerHTML = Object.entries(V).map(([k, v]) => `<section class="v" data-variant="${k}"><h2>${k}. ${v[0]}</h2><p>${v[1]}</p><div class="ph"><div class="bar"><span>9:41</span><span class="row" style="gap:5px">${ic('cell-signal-full')}${ic('wifi-high')}${ic('battery-full')}</span></div><div class="scr"><div class="dd"><div class="sc"></div><div class="bd"></div></div></div><nav class="nav" aria-label="App"></nav><div class="ov"></div></div><ul>${v[2].map(x => `<li>${x}</li>`).join('')}</ul></section>`).join('');
const $ = (k, q) => lab.querySelector(`[data-variant=${k}] ${q}`);
const other = t => Object.keys(P).find(x => x != t);
const body = k => {
  $(k, '.bd').innerHTML = V[k][4](S[k]);
  $(k, '.dd').style.setProperty('--tint', k == 'D' ? (drv() ? '#FFF1C9' : P[S[k].to][1]) : '#fff');
  const c = $(k, '.car'); if (c) [...c.children].forEach(b => b.classList.toggle('on', b.dataset.to == S[k].to));
};
const nav = (k, t = 0) => $(k, '.nav').innerHTML = [['house', 'Home'], ['ticket', 'Trips'], ['smiley', 'Profile']].map(([i, l], n) => `<button data-a="nav" data-n="${n}" ${n == t ? 'aria-current="page"' : ''}>${ic(i, n == t ? 'fill' : 'bold')}${l}</button>`).join('');
const glide = (k, how = 'smooth') => { const c = $(k, '.car'), i = c ? Object.keys(P).indexOf(S[k].to) : -1; if (i >= 0) c.scrollTo({ left: i * c.children[0].offsetWidth, behavior: how }); };
const all = () => {
  for (const k in V) {
    $(k, '.ph').className = 'ph ' + time; $(k, '.sc').innerHTML = V[k][3](); $(k, '.ov').innerHTML = ''; body(k);
    const c = $(k, '.car');
    if (c) {
      glide(k, 'instant');
      c.onscroll = () => { clearTimeout(c.t); c.t = setTimeout(() => { const t = Object.keys(P)[Math.round(c.scrollLeft / c.children[0].offsetWidth)]; if (t && t != S[k].to) { S[k].to = t; if (S[k].from == t) S[k].from = other(t); body(k); } }, 90); };
      c.onkeydown = e => { const d = { ArrowRight: 1, ArrowLeft: -1 }[e.key]; if (d) { e.preventDefault(); c.scrollBy({ left: d * c.children[0].offsetWidth, behavior: 'smooth' }); } };
    }
  }
  document.querySelectorAll('#mode button').forEach(b => b.setAttribute('aria-pressed', b.dataset.m == mode));
  document.querySelectorAll('#time button').forEach(b => b.setAttribute('aria-pressed', b.dataset.t == time));
};
for (const k in V) { S[k] = { from: k == 'D' ? 'Lokoja' : 'Abuja', to: k == 'D' ? 'Abuja' : '', date: 1, seats: 1, turn: 0 }; nav(k); }

// ---- phone interactions
const clear = k => $(k, '.ov').innerHTML = '';
const toast = (k, t) => { $(k, '.ov').innerHTML = `<div class="toast" role="status">${t}</div>`; setTimeout(() => $(k, '.toast')?.remove(), 2600); };
const sheet = (k, h) => $(k, '.ov').innerHTML = `<div class="shade" data-a="close"></div><div class="sheet" role="dialog" aria-label="Choose">${h}</div>`;
const ACT = {
  from: (k, s) => places(k, s, 'from'), to: (k, s) => places(k, s, 'to'),
  pick: (k, s, b) => { s[b.dataset.w] = b.dataset.x; clear(k); body(k); glide(k); },
  swap: (k, s, b) => {
    if (!s.to) return toast(k, 'Pick where you\'re going first.');
    [s.from, s.to] = [s.to, s.from]; s.turn++; b.querySelector('i').style.transform = `rotate(${s.turn * 180}deg)`; setTimeout(() => body(k), 300);
  },
  date: (k, s) => sheet(k, `<h4>When are you going?</h4><div class="days">${DAYS.map((d, i) => `<button data-a="day" data-n="${i}" aria-pressed="${i == s.date}"><small>${d.slice(0, 3)}</small>${d.slice(4)}</button>`).join('')}</div>`),
  day: (k, s, b) => { s.date = +b.dataset.n; clear(k); body(k); },
  seats: (k, s) => sheet(k, `<h4>How many of you?</h4><div class="sts">${[1, 2, 3, 4].map(n => `<button data-a="seat" data-n="${n}" class="${n <= s.seats ? 'on' : ''}" aria-label="${sl(n)}">${im('seat')}</button>`).join('')}</div><button class="cta" data-a="close"><span>${sl(s.seats)}, done</span></button>`),
  seat: (k, s, b) => { s.seats = +b.dataset.n; const w = $(k, '.sheet'); w.querySelectorAll('.sts button').forEach((x, i) => x.classList.toggle('on', i < s.seats)); w.querySelector('.cta span').textContent = sl(s.seats) + ', done'; body(k); },
  close: k => clear(k),
  set: (k, s, b) => { s.from = b.dataset.f; s.to = b.dataset.to; body(k); $(k, '.scr').scrollTo({ top: 0, behavior: 'smooth' }); },
  card: (k, s, b) => { s.to = b.dataset.to; if (s.from == s.to) s.from = other(s.to); body(k); glide(k); },
  go: (k, s, b) => { if (!s.to) return toast(k, 'Pick where you\'re going first.'); b.classList.add('go'); setTimeout(() => { b.classList.remove('go'); toast(k, `Trip results for ${s.from} to ${s.to} open here.`); }, 950); },
  role: () => { mode = drv() ? 'trip' : 'driver'; all(); },
  nav: (k, s, b) => { nav(k, +b.dataset.n); if (+b.dataset.n) toast(k, 'Only Home is designed in this round.'); },
  trip: k => toast(k, 'Trip details open here.'), pub: k => toast(k, 'The publishing steps open here.'),
};
const places = (k, s, w) => sheet(k, `<h4 style="margin-bottom:8px">${w == 'from' ? 'Where from?' : 'Where to?'}</h4>` + Object.keys(P).filter(x => x != (w == 'from' ? s.to : s.from)).map(x => `<button class="pl" data-a="pick" data-w="${w}" data-x="${x}">${im(P[x][0])}<span><b class="el" style="font-size:17px">${x}</b><small>${P[x][2]}</small></span></button>`).join(''));
const picking = () => document.body.classList.contains('pick');
lab.addEventListener('click', e => { const b = e.target.closest('[data-a]'); if (!b || picking()) return; const k = b.closest('[data-variant]').dataset.variant; ACT[b.dataset.a](k, S[k], b); });
document.getElementById('mode').onclick = e => { if (e.target.dataset.m) { mode = e.target.dataset.m; all(); } };
document.getElementById('time').onclick = e => { if (e.target.dataset.t) { time = e.target.dataset.t; all(); } };
const h = location.hash.slice(1).split('-'); if (['trip', 'none', 'driver'].includes(h[0])) mode = h[0]; if (h[1] == 'nt') time = 'nt';
all();

// ---- feedback overlay
const KEY = 'transporter-lab-fb'; let F = { c: [], o: '' };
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
  const c = { v: el.closest('[data-variant]').dataset.variant, s: sel(el), d: (el.textContent.trim().replace(/\s+/g, ' ') || el.getAttribute('src') || 'area').slice(0, 50), m: mode + ', ' + time }; pick(false);
  fp.hidden = false; fp.innerHTML = `<label for="fbt"><b>Variant ${c.v}</b>: ${esc(c.d)}</label><textarea id="fbt" rows="3" placeholder="What do you think of this?"></textarea><button id="fbs">Save</button>`;
  const t = id('fbt'); t.focus(); id('fbs').onclick = () => { if (t.value.trim()) { c.t = t.value.trim(); F.c.push(c); sv(); } fp.hidden = true; };
}, true);
const md = () => `## Design Lab Feedback\n\n**Target:** DashboardScreen (Home)\n**Comments:** ${F.c.length}\n\n` + Object.keys(V).map(k => { const l = F.c.filter(c => c.v == k); return l.length ? `### Variant ${k}\n` + l.map((c, i) => `${i + 1}. **${c.d}** (\`${c.s}\`, ${c.m})\n   "${c.t}"`).join('\n') + '\n\n' : ''; }).join('') + `### Overall Direction\n${F.o}`;
const review = () => {
  fp.hidden = false;
  fp.innerHTML = `<b>Your comments</b><ol>${F.c.map((c, i) => `<li>${c.v}: ${esc(c.t)}<button data-d="${i}">Remove</button></li>`).join('')}</ol><label for="fbo"><b>Overall direction</b></label><textarea id="fbo" rows="3" placeholder="Which one wins, and what should it borrow from the others?">${esc(F.o)}</textarea><p class="err" id="fbe" role="status"></p><button id="fbc">Copy all feedback</button>`;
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
