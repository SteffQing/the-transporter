{
// ---------------- helpers and sample data
const im = (n, c = '', a = '') => `<img src="img/${n}.webp" class="${c}" alt="" draggable="false" ${a}>`, ic = (n, w = 'fill') => `<i class="ph-${w} ph-${n}" aria-hidden="true"></i>`;
const N = n => '₦' + n.toLocaleString('en-NG'), esc = t => String(t).replace(/[&<>"]/g, c => '&#' + c.charCodeAt(0) + ';'), calm = matchMedia('(prefers-reduced-motion:reduce)').matches;
const LOGO = `<svg class="mark" viewBox="0 0 100 100" aria-hidden="true"><rect x="12" y="12" width="76" height="11" rx="5.5"/><path d="M30 30H70L93 90H7Z"/><path class="ds" d="M50 28V96"/></svg>`;
const PL = [ // name, where, kind, art, lon, lat, minutes away
  ['Abuja', 'FCT', 'City', 'abuja', 7.49, 9.06], ['Jabi Park', 'Abuja', 'Bus station', 'station', 7.42, 9.07], ['Utako Park', 'Abuja', 'Bus station', 'station', 7.44, 9.06], ['Zuba Market', 'Abuja', 'Market', 'market', 7.21, 9.1],
  ['Gwagwalada', 'FCT', 'Town', 'town', 7.08, 8.94], ['Abaji', 'FCT', 'Town', 'town', 6.94, 8.47], ['Lokoja', 'Kogi', 'City', 'lokoja', 6.74, 7.8], ['Ganaja Junction', 'Lokoja', 'Junction', 'junction', 6.73, 7.74], ['Lokoja Market', 'Lokoja', 'Market', 'market', 6.75, 7.81],
  ['Lagos', 'Lagos State', 'City', 'lagos', 3.38, 6.52], ['Ojota', 'Lagos', 'Bus station', 'station', 3.38, 6.58], ['Kaduna', 'Kaduna State', 'City', 'town', 7.44, 10.52], ['Kawo Park', 'Kaduna', 'Bus station', 'station', 7.45, 10.58],
  ['Minna', 'Niger State', 'City', 'town', 6.55, 9.61], ['Kpakungu Junction', 'Minna', 'Junction', 'junction', 6.52, 9.59], ['Ibadan', 'Oyo', 'City', 'town', 3.95, 7.38], ['Ilorin', 'Kwara', 'City', 'town', 4.55, 8.5], ['Jos', 'Plateau', 'City', 'town', 8.86, 9.9], ['Kano', 'Kano State', 'City', 'town', 8.52, 12.0],
].map(([n, w, k, art, x, y]) => ({ n, w, k, art, x, y })), pl = n => PL.find(p => p.n == n);
const TR = [['car_blue', 'Kaduna', 'Today, 14:00', '3 km', 6000, 'Chioma N.', 4.8], ['bus', 'Lokoja', 'Tomorrow, 08:00', '5 km', 6000, 'Musa I.', 4.7], ['car', 'Lokoja', 'Thu 24 Dec, 07:30', '1 km', 7500, 'Adebayo O.', 4.9], ['car', 'Minna', 'Wed 23 Dec, 09:30', '8 km', 5000, 'Grace A.', 4.6], ['bus', 'Lagos', 'Sat 26 Dec, 06:00', '5 km', 18000, 'Bala S.', 4.5]].map(([art, to, at, km, p, who, r]) => ({ art, to, at, km, p, who, r }));

const LOC = ['Location', 'loc', { on: 'On', off: 'Off' }], OPEN = ['Open as', 'who', { new: 'New', back: 'Returning' }];
const TOP = { go: 'First launch', find: 'Search' };
const PH = {
  'go-a': { t: 'A. Where to first?', d: 'You land on real trips straight after sign up. Tap one, ask for a seat, and your first trip is under way.', opt: [OPEN], n: ['My pick: the best part of Look first, with no backend change, because you are signed in by then', 'Drivers get a short list of what is left before they can publish', 'Needs booking to work in the app, which is not built yet'] },
  'go-b': { t: 'B. Straight to Home', d: 'No last screen at all. The car drives off and your approved Home rises up, saying welcome.', opt: [OPEN], n: ['The quickest way in, and the least to build', 'Drivers find their checklist on Home, where it stays until it is done', 'Less of a moment than A'] },
  'go-c': { t: 'C. Look around first', d: 'The road trip, with a way to see trips before joining. Pick one and it stays with you through sign up.', opt: [OPEN], n: ['Your two favourites joined together', 'People who are ready can still go straight to sign up', 'Needs a backend change: today trips can only be read by signed-in people'] },
  'find-a': { t: 'Rider', d: 'Starts on Home. Tap To, find a place on the map, and the button brings you back to Home to pick the date and seats, then search.', opt: [LOC], n: ['The search has places only: no date, no seats, no vehicles', 'Date and Seats give a small hop when you return, so it is clear what comes next', 'Going back without finishing leaves your old route as it was'] },
  'find-b': { t: 'Driver', d: 'The same trip through the map, but it returns to Publish a ride.', opt: [LOC], n: ['One search to learn, whichever way you travel', 'Seats means seats to offer here', 'Your route, time and price come after Publish a ride'] },
};
const fresh = k => ({ step: 'home', role: k == 'find-b' ? 'drive' : 'ride', seats: k == 'find-b' ? 4 : 1 }), S = {}, lab = document.getElementById('lab'), base = () => ({ who: 'new', role: 'ride', step: 'splash', name: '', email: '', phone: '', code: '', dest: 0, trip: 2, idst: 0, ok: 0, make: '', model: '', color: '', plate: '', seats: 4, date: 1, pap: [0, 0], picked: 0, from: 'cur', to: null, act: 'to', q: '', loc: 'on', show: 'ride', px: 0, py: 0 });
for (const k in PH) { S[k] = base(); if (!k.startsWith('go')) Object.assign(S[k], fresh(k)); }
lab.innerHTML = Object.entries(PH).map(([k, v]) => `<section class="v" data-variant="${k}" data-tp="${k.split('-')[0]}" hidden><h2>${v.t}</h2><p>${v.d}</p><div class="opts">${v.opt.map(([l, key, o]) => `<div class="opt"><span>${l}</span><div class="seg" role="group" aria-label="${l}">${Object.entries(o).map(([x, t]) => `<button data-o="${key}" data-x="${x}">${t}</button>`).join('')}</div></div>`).join('')}
  ${k.startsWith('go') ? `<div class="opt lb"><button data-l="again">${ic('arrow-counter-clockwise', 'bold')}Replay</button><button data-l="fill">${ic('fast-forward')}Fill this step for me</button></div>` : k.startsWith('find') ? `<div class="opt lb"><button data-l="again">${ic('arrow-counter-clockwise', 'bold')}Start again</button></div>` : ''}</div>
  <div class="ph"><div class="bar"><span>9:41</span><span class="row" style="gap:5px">${ic('cell-signal-full')}${ic('wifi-high')}${ic('battery-full')}</span></div><div class="stg"></div><div class="ov"></div></div>
  <ul>${v.n.map(x => `<li>${x}</li>`).join('')}</ul></section>`).join('');
const $ = (k, q) => lab.querySelector(`[data-variant=${k}] ${q}`);
const say = (k, t) => { $(k, '.toast')?.remove(); const e = document.createElement('div'); e.className = 'toast'; e.setAttribute('role', 'status'); e.textContent = t; $(k, '.ph').append(e); setTimeout(() => e.remove(), 3200); };
const cta = (t, a = 'next', c = '', i = '') => `<button class="cta ${c}" data-a="${a}">${i}<span>${t}</span></button>`;

// ---------------- first launch: the content of every step, laid out three ways
const seq = (k, s) => s.who == 'back' ? ['splash', 'back', 'code', 'home'] : s.picked && k == 'go-c' ? ['splash', 'look', 'form', 'code', 'key', 'asked', 'home'] : ['splash', 'i0', 'i1', 'i2', 'form', 'code', 'key', ...(s.role == 'drive' ? ['id', 'car'] : []), ...(k == 'go-a' ? s.role == 'drive' ? ['ready'] : ['first', 'asked'] : []), 'home'];
const FL = { name: ['Full name', 'text', 'name', 'Tunde Bakare', 'As it is on your ID'], email: ['Email address', 'email', 'email', 'tunde@example.com', "We'll send your code here"], phone: ['Phone number', 'tel', 'tel', '0803 123 4567', 'A Nigerian number'], make: ['Vehicle make', 'text', 'off', 'Toyota'], model: ['Model', 'text', 'off', 'Camry'], color: ['Colour', 'text', 'off', 'Blue'], plate: ['Plate number', 'text', 'off', 'ABC 123 XY'] };
const fld = (k, s, f, big = '') => { const [l, t, ac, ph, h] = FL[f]; return `<div class="fd ${big}"><label for="${k}-${f}">${l}</label><input id="${k}-${f}" data-f="${f}" type="${t}" autocomplete="${ac}" placeholder="${ph}" value="${esc(s[f])}" ${h ? `aria-describedby="${k}-${f}-h"` : ''}>${h ? `<small id="${k}-${f}-h">${h}</small>` : ''}<p class="er" role="alert"></p></div>`; };
const NEED = { form: ['name', 'email', 'phone'], name: ['name'], email: ['email'], phone: ['phone'], whom: ['name', 'phone'], car: ['make', 'model', 'color', 'plate'], back: ['email'] };
const bad = (f, v) => { v = v.trim(); if (f == 'name') return v.length < 2 ? 'Enter your full name.' : ''; if (f == 'email') return /^\S+@\S+\.\S+$/.test(v) ? '' : 'Enter an email like tunde@example.com.'; if (f == 'phone') return /^(0|\+?234)[789]\d{9}$/.test(v.replace(/[\s-]/g, '')) ? '' : 'Enter a Nigerian number like 0803 123 4567.'; return v ? '' : `Enter the ${FL[f][0].toLowerCase()}.`; };
const pol = `<p class="pol">By continuing, you agree to our <button data-a="say" data-t="The Privacy Policy opens here.">Privacy Policy</button>.</p>`;
const roles = s => `<div class="rls">${[['ride', 'suitcase', 'I need a ride', 'Find a trip and book a seat'], ['drive', 'driver', "I'm driving", 'Fill empty seats and split the cost']].map(([r, a, t, d]) => `<button data-a="role" data-r="${r}" aria-pressed="${s.role == r && !!s.ok}">${im(a)}<span class="g"><b>${t}</b><small>${d}</small></span></button>`).join('')}</div>`;
const step = (k, s) => {
  const first = esc((s.name.trim() || 'Tunde').split(/\s+/)[0]), B = k == 'go-b', C = k == 'go-c', dr = s.role == 'drive';
  return {
    i0: () => ({ t: 'Share the journey', d: 'Find a ride going your way across Nigeria, or fill your empty seats and split the cost.', b: '', c: cta('Continue') }),
    i1: () => ({ t: 'Travel with people you can trust', d: '', b: `<ul class="tr3"><li>${ic('identification-card')}<span><b>Checked drivers</b>ID, licence and vehicle approved first</span></li><li>${ic('star')}<span><b>Rated after every trip</b>Drivers and riders rate each other</span></li><li>${ic('arrow-u-up-left', 'bold')}<span><b>Not picked up?</b>You get your money back</span></li></ul>`, c: cta('Continue') }),
    i2: () => ({ t: 'How will you travel?', d: 'You can switch any time.', b: roles(s), c: cta('Get started', 'next', s.ok ? '' : 'off') }),
    role: () => ({ t: 'Will you ride or drive?', d: 'You can switch any time.', b: roles(s), c: cta('Continue', 'next', s.ok ? '' : 'off') }),
    form: () => ({ t: 'Create your account', d: '', b: (s.picked ? strip(s) : '') + fld(k, s, 'name') + fld(k, s, 'email') + fld(k, s, 'phone') + pol, c: cta('Email me a code') }),
    first: () => ({ t: `Where to first, ${first}?`, d: 'Trips leaving Abuja this week', b: picks(s), c: '<button class="b5" data-a="tohome">Go to Home</button>' }),
    look: () => ({ t: 'Where are you off to?', d: 'Trips leaving Abuja this week', b: picks(s), c: '<button class="b5" data-a="join">Create my account</button>' }),
    asked: () => ({ t: `${TR[s.trip].who.split(' ')[0]} has your request`, d: "We'll tell you as soon as there's an answer.", b: `${strip(s)}<ol class="rq">${im('side_car')}<li class="on"><b>Asked</b><small>Just now</small></li><li><b>Approved</b><small>By the driver</small></li><li><b>Paid</b><small>Seat is yours</small></li></ol><p class="okb">${ic('shield-check')}You pay nothing until it's approved</p>`, c: cta('Go to Home', 'tohome') }),
    ready: () => ({ t: `Nearly ready to drive, ${first}`, d: 'We check these before you can publish a trip.', b: papers(s), c: cta(s.pap[0] ? s.pap[1] ? 'Go to Home' : 'Add my vehicle papers' : 'Add my licence', s.pap[0] && s.pap[1] ? 'tohome' : 'paper') + (s.pap[0] && s.pap[1] ? '' : '<button class="b4" data-a="tohome">Do it later</button>') }),
    name: () => ({ a: 'group', t: "What's your name?", d: 'So people know who they are travelling with.', b: fld(k, s, 'name', 'big'), c: cta('Continue') }),
    email: () => ({ a: 'mail', t: B ? `Nice to meet you, ${first}. Where should we send your code?` : dr ? "First, what's your email?" : "What's your email?", d: C ? 'We send a 6-digit code. No password to remember.' : 'No password to remember.', b: fld(k, s, 'email', 'big') + pol, c: cta('Email me a code') }),
    phone: () => ({ a: 'pin', t: "What's your phone number?", d: '', b: fld(k, s, 'phone', 'big'), c: cta('Continue') }),
    whom: () => ({ t: 'Last bit about you', d: '', b: fld(k, s, 'name') + fld(k, s, 'phone'), c: cta('Continue') }),
    code: () => ({ a: 'mail', t: 'Check your email', d: `Enter the 6 digits we sent to <b>${esc(s.email || 'you')}</b>`, b: `<label class="cd6"><input inputmode="numeric" maxlength="6" autocomplete="one-time-code" aria-label="6-digit code"><span class="cs">${'<i></i>'.repeat(6)}</span></label><p class="msg4" role="status"></p><p class="pol"><span class="rsd">Send again in 1:00</span><button data-a="prev">Change email</button></p>`, c: '' }),
    key: () => ({ a: 'passkey', t: 'Sign in faster next time', d: 'Use your fingerprint, face or screen lock instead of waiting for a code.', b: '', c: cta('Create a passkey', 'mkkey') + `<button class="b4" data-a="next">Not now</button>` }),
    id: () => [() => ({ a: 'idcard', t: "Let's check your ID", d: 'We check every driver before their first trip. Have your NIN ready. You will also take a quick selfie.', b: '', c: cta('Verify my ID', 'idgo') + '<button class="b4" data-a="next">Do it later</button>' }), () => ({ a: 'idcard', t: 'Finish in your browser', d: "We opened a secure page for your NIN and selfie. Come back here when you're done.", b: '', c: cta('Check status', 'idgo') + '<button class="b4" data-a="next">Do it later</button>' }), () => ({ a: 'idcard', t: 'ID verified', d: "That's the hard part done.", b: `<p class="okb">${ic('seal-check')}Your badge now shows to riders</p>`, c: cta('Continue') })][s.idst](),
    car: () => ({ t: 'What do you drive?', d: '', b: `<div class="plate"><small>Your plate</small><b>${esc(s.plate || 'ABC 123 XY')}</b></div><div class="two">${fld(k, s, 'make')}${fld(k, s, 'model')}</div><div class="two">${fld(k, s, 'color')}${fld(k, s, 'plate')}</div><div class="stp"><button data-a="seat" data-n="-1" aria-label="Fewer seats">${ic('minus', 'bold')}</button><div><b>${s.seats}</b><br><small>seats for riders</small></div><button data-a="seat" data-n="1" aria-label="More seats">${ic('plus', 'bold')}</button></div>`, c: cta('Continue') }),
    back: () => ({ a: 'passkey', t: 'Welcome back', d: 'Use your fingerprint, face or screen lock.', b: '', c: cta('Sign in with a passkey', 'sys', '', ic('fingerprint', 'bold')) + `<p class="or">or get a code by email</p>${fld(k, s, 'email')}<button class="b5" data-a="next">Email me a code</button>` }),
  }[s.step]?.();
};
const canBack = (k, s) => { const q = seq(k, s), i = q.indexOf(s.step), c = q.indexOf('code'); return s.step == 'look' || i > 1 && i <= c; };
const DEST = ['', 'Lokoja', 'Kaduna', 'Lagos', 'Minna', 'Jos'];
const tcard = (t, i) => `<button class="nr" data-a="trip" data-n="${i}">${im(t.art)}<span class="g"><b class="el">Abuja to ${t.to}</b><small>${t.at}</small></span><span class="p"><b>${N(t.p)}</b><small>per seat</small></span></button>`;
const picks = s => { const L = TR.map((t, i) => [t, i]).filter(([t]) => !s.dest || t.to == DEST[s.dest]); return `<div class="pcs">${DEST.map((c, i) => `<button data-a="dest" data-n="${i}" aria-pressed="${s.dest == i}">${im(c ? pl(c).art : 'quiet')}<b>${c || 'Anywhere'}</b></button>`).join('')}</div>${L.length ? L.map(([t, i]) => tcard(t, i)).join('') : `<div class="es">${im('quiet')}<h4>No trips to ${DEST[s.dest]} yet</h4><small>Drivers often publish a day or two before they leave.</small><button class="b2" data-a="dest" data-n="0">See every trip</button></div>`}`; };
const papers = s => `<ul class="ppr">${[['envelope-simple', 'Email', 1, 'Confirmed'], ['identification-card', 'Your ID', s.idst == 2, s.idst == 2 ? 'Verified' : 'NIN and a selfie', 'id'], ['car-profile', 'Your car', !!s.plate, s.plate ? esc(`${s.make} ${s.model}`) : 'Make, model and plate', 'car'], ['steering-wheel', "Driver's licence", s.pap[0] && 2, s.pap[0] ? 'Being checked' : 'A clear photo', 0], ['file-text', 'Vehicle papers', s.pap[1] && 2, s.pap[1] ? 'Being checked' : 'Photos of your documents', 1]].map(([i, t, ok, d, a]) => `<li class="${ok ? 'ok4' : ''}">${ic(i)}<span class="g"><b>${t}</b><small>${d}</small></span>${ok ? `<em>${ic(ok == 2 ? 'clock' : 'check', 'bold')}</em>` : `<button data-a="paper" data-n="${a}" aria-label="Add ${t}">Add</button>`}</li>`).join('')}</ul>`;
const strip = s => { const t = TR[s.trip]; return s.role == 'drive' ? '' : `<div class="strip">${im(t.art)}<span class="g"><b class="el">Abuja to ${t.to}</b><small>${t.at}</small></span><b>${N(t.p)}</b></div>`; };
const tripd = s => { const t = TR[s.trip]; return `<div class="td">${im(pl(t.to).art)}<h3>Abuja to ${t.to}</h3><p class="mu">${t.at}, picks up ${t.km} from you</p><div class="row dc">${im(t.art)}<span class="g"><b>${t.who} ${ic('seal-check')}</b><small>${ic('star')} ${t.r}, ID and vehicle checked</small></span><b>${N(t.p)}</b></div>${cta('Ask for a seat', 'ask')}<p class="pol">You pay only after the driver approves.</p></div>`; };
const go = k => {
  const s = S[k], st = $(k, '.stg');
  if (!st.firstChild) { st.innerHTML = `<div class="pgs"><div class="wld"><i class="sun"></i>${im('trip', 'pan')}${im('trip_car', 'ctr')}</div><span class="ab"></span><div class="shA"></div><div class="hom"></div></div><div class="spl"><span class="lg">${LOGO}</span><b>THE TRANSPORTER</b></div>`; s.was = ''; }
  const pg = { i0: 0, i1: 1, i2: 2, back: 1, look: 0 }[s.step] ?? 2, intro = /^i\d/.test(s.step), v = k[3], moved = s.was != s.step; s.was = s.step;
  st.className = `stg go4 ga e${v} s-${s.step} ${intro || s.step == 'splash' ? '' : 'low4'}`; if (s.step == 'splash') return; st.style.setProperty('--pg', pg);
  if (s.step == 'home') { if (moved) s.seats = s.role == 'ride' ? 1 : Math.min(4, s.seats); return home(k, $(k, '.hom'), moved); } $(k, '.hom').innerHTML = '';
  const c = step(k, s), f = document.activeElement, keep = f && st.contains(f), sc = $(k, '.shA').scrollTop, px = $(k, '.pcs')?.scrollLeft;
  $(k, '.ab').innerHTML = canBack(k, s) ? `<button class="bk" data-a="prev" aria-label="Back">${ic('arrow-left', 'bold')}</button>` : '';
  $(k, '.shA').innerHTML = `<div class="${moved ? 'swap' : 'swp'}">${intro && pg < 2 ? '<button class="skp" data-a="skip">Skip</button>' : ''}${c.a && !intro ? im(c.a, 'ar') : ''}<h3>${c.t}</h3>${c.d ? `<p class="mu">${c.d}</p>` : ''}${c.b}</div><div class="ft4">${intro ? `<div class="dots" aria-label="Page ${pg + 1} of 3">${[0, 1, 2].map(n => `<i class="${n == pg ? 'on' : ''}"></i>`).join('')}</div>` : ''}${c.c}${s.step == 'i0' && v == 'c' ? '<button class="b5" data-a="look">Look around first</button>' : ''}${intro ? '<button class="b4" data-a="signin">I already have an account</button>' : ''}</div>`;
  $(k, '.shA').scrollTop = moved ? 0 : sc; if (!moved && px) $(k, '.pcs').scrollLeft = px;
  if (keep) st.querySelector('.shA input')?.focus({ preventScroll: true });
};
// ---------------- Home, as approved in round three
const DAYS = Array.from({ length: 30 }, (_, i) => { const d = new Date(Date.UTC(2026, 11, 21 + i)), f = o => d.toLocaleDateString('en-GB', { timeZone: 'UTC', ...o }); return { w: f({ weekday: 'short' }), n: d.getUTCDate(), m: f({ month: 'short' }), M: f({ month: 'long', year: 'numeric' }) }; });
const dl = i => i == 0 ? 'Today' : i == 1 ? 'Tomorrow' : `${DAYS[i].w} ${DAYS[i].n} ${DAYS[i].m}`, sl = n => n + (n > 1 ? ' seats' : ' seat'), body = k => draw(k);
const sheet = (k, h) => $(k, '.ov').innerHTML = `<div class="shade" data-a="close"></div><div class="sheet" role="dialog" aria-label="Choose">${h}</div>`;
// ---- snake calendar. Everything is a pure function of the scroll position, so it plays backwards too.
const slot = p => p < 5 ? [p, 0] : [p - 5, 1], ez = t => t * t * (3 - 2 * t), cl = t => Math.max(0, Math.min(1, t));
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
const seatMax = s => s.role == 'drive' ? 4 : 8;
const seatDraw = (k, s, was) => {
  const m = seatMax(s), n = s.seats, w = n <= 4 ? 68 : n <= 8 ? 58 : 44, box = $(k, '.sg');
  box.style.setProperty('--w', w + 'px'); box.innerHTML = Array.from({ length: n }, (_, i) => `<button data-a="seatn" data-n="${i + 1}" class="${i >= was ? 'new' : ''}" aria-label="${sl(i + 1)}">${im('seat')}</button>`).join('');
  $(k, '.stp b').textContent = n; $(k, '.stp small').textContent = n > 1 ? 'seats' : 'seat'; const [a, , b] = $(k, '.stp').children; a.disabled = n <= 1; b.disabled = n >= m;
  $(k, '.hint').innerHTML = s.role == 'drive' ? `${im('car')}<span>Your car has 4 passenger seats.</span>` : n > 4 ? `${im('bus')}<span>A group of ${n}. We'll look for minibuses with room for everyone.</span>` : `${im('car')}<span>Fits in an ordinary car.</span>`;
};


const home = (k, box, moved) => {
  const s = S[k], d = s.role == 'drive', gi = k.startsWith('go'), first = esc((s.name.trim() || 'Tunde').split(/\s+/)[0]), nw = gi && s.who == 'new', o = box.querySelector('.scr')?.scrollTop || 0, full = s.from && s.to;
  box.innerHTML = `<div class="scr ${moved && gi ? 'rise' : ''}"><div class="road still"><div class="sun"></div><div class="cl" style="top:190px"></div><div class="gr"></div>${im('home', 'full')}<div class="tx"><div class="role ${d ? 'd' : ''}" role="group" aria-label="Riding or driving"><button data-a="hrole" data-x="ride" aria-pressed="${!d}">${im('suitcase')}Ride</button><button data-a="hrole" data-x="drive" aria-pressed="${d}">${im('wheel')}Drive</button></div><div class="say"><p>${nw ? 'Welcome' : gi ? 'Welcome back' : 'Good morning'}, ${first}</p><h3>${d ? 'Where are you driving?' : nw ? 'Where to first?' : 'Where to today?'}</h3></div></div></div>
  <div class="up1 col"><div class="ft">${['from', 'to'].map(f => `<button data-a="place" data-n="${f}">${im(f == 'to' ? 'pin_go' : 'pin', 'i3')}<span class="g"><small>${f == 'to' ? 'To' : 'From'}</small><b class="el ${s[f] ? '' : 'ph0'}">${nameOf(s, f) || (f == 'from' ? 'Where from?' : d ? 'Where are you driving?' : 'Where are you going?')}</b></span></button>`).join('')}<button class="sw" data-a="hswap" aria-label="Swap from and to">${ic('arrows-clockwise', 'bold')}</button></div>
  <div class="two ${s.flash ? 'hop' : ''}"><button class="pk" data-a="date">${im('calendar', 'i3')}<span><small>Date</small><b class="el">${dl(s.date)}</b></span></button><button class="pk" data-a="seats">${im('seat', 'i3')}<span><small>${d ? 'Seats to offer' : 'Seats'}</small><b class="el">${sl(s.seats)}</b></span></button></div>
  <button class="cta ${full ? '' : 'off'}" data-a="run">${ic(d ? 'megaphone-simple' : 'magnifying-glass', 'bold')}<span>${d ? 'Publish a ride' : 'Find my ride'}</span></button>
  ${d ? gi && nw ? `<div><h4>Before your first trip</h4>${papers(s)}</div>` : `<div><h4>Requests</h4><div class="es">${im('suitcase')}<h4>Riders will show up here</h4><small>Publish a ride and people going your way can ask to join.</small></div></div>`
    : `<div><h4>Trips near you</h4>${s.loc == 'off' ? `<div class="es">${im('pin', '', 'style="width:84px;margin:6px"')}<h4>Who's driving past you?</h4><small>Turn on location to see rides that pass close by.</small><button class="b2" data-a="locon">Turn on location</button></div>` : TR.slice(0, 3).map(tcard).join('')}</div>`}</div></div>${nav}`; s.flash = 0;
  box.querySelector('.scr').scrollTop = o;
};
const splash = k => { const s = S[k]; clearTimeout(s.tm); s.step = 'splash'; $(k, '.stg').innerHTML = ''; go(k); s.tm = setTimeout(() => next(k), 1300); };
const next = k => { const s = S[k], q = seq(k, s); $(k, '.ov').innerHTML = ''; s.step = q[Math.min(q.indexOf(s.step) + 1, q.length - 1)]; go(k); };
const check = k => { const s = S[k]; let ok = true, one; for (const f of NEED[s.step] || []) { const e = $(k, `[data-f=${f}]`), m = bad(f, s[f]); e.setAttribute('aria-invalid', !!m); e.parentElement.querySelector('.er').textContent = m; if (m && ok) { ok = false; one = e; } } one?.focus({ preventScroll: true }); return ok; };
const codeIn = (k, e) => { const s = S[k]; e.value = s.code = e.value.replace(/\D/g, '').slice(0, 6); const b = $(k, '.cs'); b.classList.remove('bad'); $(k, '.msg4').textContent = ''; [...b.children].forEach((x, i) => { x.textContent = s.code[i] || ''; x.className = i == s.code.length ? 'cur' : s.code[i] ? 'has' : ''; });
  if (s.code.length == 6) setTimeout(() => { if (s.step != 'code' || s.code.length < 6) return; if (s.code == '000000') { b.classList.add('bad'); $(k, '.msg4').textContent = "That code didn't work. Check it and try again."; e.value = s.code = ''; [...b.children].forEach(x => { x.textContent = ''; x.className = ''; }); } else { s.code = ''; next(k); } }, 320); };
setInterval(() => lab.querySelectorAll('.rsd').forEach(e => { const n = e.n = (e.n ?? 60) - 1; if (n > 0) e.textContent = `Send again in 0:${String(n).padStart(2, '0')}`; else if (n == 0) e.outerHTML = '<button data-a="say" data-t="New code sent.">Send again</button>'; }), 1000);

// ---------------- search
const nameOf = (s, f) => s[f] == 'cur' ? 'Current location' : s[f] || '', at = (s, f) => s[f] == 'cur' ? { n: 'Current location', x: 7.46, y: 9.07 } : pl(s[f]);
const LMAP = `<svg viewBox="0 0 900 1000" class="lmap" aria-hidden="true"><rect width="900" height="1000" fill="#DCEBDD"/><path d="M-20 700q170-60 260 60t240 40 440 90v130H-20z" fill="#A9D3FA"/><path d="M80 90q120-60 200 10t20 170-190 60-30-240zM600 320q160-50 220 60t-60 190-200-30 40-220zM330 560q90-30 130 30t-30 110-120-20 20-120z" fill="#B9DFBB"/><g fill="none" stroke="#fff" stroke-linecap="round"><path stroke-width="22" d="M-20 420C200 380 320 470 480 440S760 300 920 330M420-20C400 200 470 330 480 440S430 820 460 1020"/><path stroke-width="11" d="M-20 180 920 90M200-20 150 1020M660-20 720 1020M-20 620 920 560M300 200 620 680M560 100 900 760M-20 860 920 800M60 420 420 760"/></g></svg>`;
const KM = [[3.6, 11.7], [4.6, 10.6], [4.9, 9.4], [5.9, 8.8], [6.75, 7.8], [6.7, 6.5], [6.4, 5.4]], BN = [[10.4, 8.4], [8.53, 7.73], [6.77, 7.78]], HW = [['Lagos', 'Ibadan', 'Ilorin'], ['Ilorin', 'Lokoja'], ['Lokoja', 'Abaji', 'Gwagwalada', 'Abuja', 'Kaduna', 'Kano'], ['Abuja', 'Minna', 'Ilorin'], ['Abuja', 'Jos', 'Kaduna'], ['Ibadan', 'Lokoja'], ['Minna', 'Kaduna']];
const ROUTE = (a, b) => { const c = n => { const p = typeof n == 'string' ? pl(n) : n; return p; }; const g = {}; for (const h of HW) for (let i = 1; i < h.length; i++) { (g[h[i]] ??= []).push(h[i - 1]); (g[h[i - 1]] ??= []).push(h[i]); } const hub = p => Object.keys(g).sort((m, n) => Math.hypot(pl(m).x - p.x, pl(m).y - p.y) - Math.hypot(pl(n).x - p.x, pl(n).y - p.y))[0], A = hub(a), Z = hub(b), D = { [A]: 0 }, V = {}, Q = [A]; while (Q.length) { Q.sort((m, n) => D[m] - D[n]); const u = Q.shift(); for (const w of g[u]) { const d = D[u] + Math.hypot(pl(u).x - pl(w).x, pl(u).y - pl(w).y); if (d < (D[w] ?? 1e9)) { D[w] = d; V[w] = u; Q.push(w); } } } const o = []; for (let u = Z; u; u = V[u]) o.unshift(c(u)); if (A == Z) return [a, b]; return [a, ...o.slice(1, -1), b]; };
// a real-coordinates map: pins and roads share one projection
const nmap = (w, h, pts, o = {}) => {
  let x0 = Math.min(...pts.map(p => p.x)), x1 = Math.max(...pts.map(p => p.x)), y0 = Math.min(...pts.map(p => p.y)), y1 = Math.max(...pts.map(p => p.y)); const sp = Math.max((x1 - x0) / (w - 130), (y1 - y0) / (h - (o.t || 90) - (o.b || 50)), .0042), cx = (x0 + x1) / 2, cy = (y0 + y1) / 2, X = p => w / 2 + (p.x - cx) / sp, Y = p => (o.t || 90) + (h - (o.t || 90) - (o.b || 50)) / 2 - (p.y - cy) / sp;
  const P = pts.map(p => [X(p), Y(p)]); if (!o.r) for (let n = 0; n < 40; n++) for (let i = 0; i < P.length; i++) for (let j = 0; j < i; j++) { const dx = P[i][0] - P[j][0] || .5, dy = P[i][1] - P[j][1] || .5, d = Math.hypot(dx, dy); if (d < 46) { const m = (46 - d) / 2 / d; P[i][0] += dx * m; P[i][1] += dy * m; P[j][0] -= dx * m; P[j][1] -= dy * m; } }
  const L = a => a.map((p, i) => (i ? 'L' : 'M') + X(p).toFixed(1) + ' ' + Y(p).toFixed(1)).join(''), q = a => a.map(([x, y]) => ({ x, y }));
  return `<div class="nm" style="height:${h}px"><svg viewBox="0 0 ${w} ${h}" width="100%" height="${h}" preserveAspectRatio="xMidYMid slice"><rect width="${w}" height="${h}" fill="#DCEBDD"/><g fill="none" stroke-linejoin="round" stroke-linecap="round"><path d="${L(q(KM))}" stroke="#A9D3FA" stroke-width="16"/><path d="${L(q(BN))}" stroke="#A9D3FA" stroke-width="12"/>${HW.map(r => `<path d="${L(r.map(pl))}" stroke="#fff" stroke-width="7"/>`).join('')}${o.r ? `<path d="${L(o.r)}" stroke="#fff" stroke-width="13"/><path class="rte" pathLength="1" d="${L(o.r)}" stroke="#1A5FE0" stroke-width="7"/>` : ''}</g></svg>${pts.map((p, i) => `<span class="np ${o.sel == i ? 'on' : ''}" style="left:${(P[i][0] / w * 100).toFixed(2)}%;top:${P[i][1].toFixed(1)}px;animation-delay:${i * 60}ms">${o.r ? im(i ? 'pin_go' : 'pin') + `<b>${esc(p.n)}</b>` : `<button data-a="pick" data-n="${p.n}" aria-label="${p.n}">${i + 1}</button>`}</span>`).join('')}</div>`;
};
const me = s => s.loc == 'on' ? '<i class="me4"></i>' : '';
const lm = (s, y = 0) => `<div class="lmw" style="--y:${y}px">${LMAP}${me(s)}</div>`;
const RECENT = ['Lokoja', 'Kaduna', 'Jabi Park'];
const prow = (p, i, num) => `<button class="pr4" data-a="pick" data-n="${p.n}">${num ? `<em>${i + 1}</em>` : ''}${im(p.art)}<span class="g"><b class="el">${p.n}</b><small>${p.k}, ${p.w}</small></span></button>`;
const curRow = s => s.loc == 'on' ? `<button class="pr4 cur4" data-a="pick" data-n="cur"><span class="cd4">${ic('navigation-arrow')}</span><span class="g"><b>Current location</b><small>Near Jabi, Abuja</small></span></button>` : `<div class="lo4">${im('pin')}<span class="g"><b>Location is off</b><small>Turn it on to start from where you are.</small></span><button data-a="locon">Turn on</button></div>`;
const match = q => { q = q.trim().toLowerCase(); return PL.filter(p => p.n.toLowerCase().includes(q) || p.w.toLowerCase().startsWith(q)).sort((a, b) => b.n.toLowerCase().startsWith(q) - a.n.toLowerCase().startsWith(q)); };
const keys = () => `<div class="kb">${['qwertyuiop', 'asdfghjkl', 'zxcvbnm'].map((r, i) => `<div>${[...r].map(c => `<button data-a="kb" data-n="${c}" tabindex="-1">${c}</button>`).join('')}${i == 2 ? `<button class="w" data-a="kb" data-n="<" tabindex="-1" aria-label="Delete">${ic('backspace')}</button>` : ''}</div>`).join('')}<div><button class="w" tabindex="-1" data-a="say" data-t="Numbers">123</button><button class="spc" data-a="kb" data-n=" " tabindex="-1">space</button><button class="w" data-a="top1" tabindex="-1">Go</button></div></div>`;
const inp = (k, s, f) => s.act == f ? `<div class="fi on">${ic('magnifying-glass', 'bold')}<input data-q value="${esc(s.q)}" inputmode="none" autocomplete="off" spellcheck="false" placeholder="${f == 'to' ? 'Where to?' : 'Where from?'}" aria-label="${f == 'to' ? 'Where to' : 'Where from'}"><button data-a="clr" class="x4" aria-label="Clear">${ic('x-circle')}</button><button class="mpb" data-a="pin" aria-label="Choose on the map">${im('pin')}</button></div>` : `<button class="fi" data-a="act" data-n="${f}"><i class="${f == 'to' ? 'sq' : 'dt'}"></i><span class="el ${s[f] ? '' : 'mu'}">${nameOf(s, f) || (f == 'to' ? 'Where to?' : 'Where from?')}</span></button>`;
const res = k => {
  const s = S[k], v = 'c', q = s.q.trim(), L = match(q), box = $(k, '.rs4'); if (!box) return;
  const none = `<div class="es">${im('quiet')}<h4>No place called "${esc(q)}"</h4><small>Check the spelling, or drop a pin on the map.</small><button class="b2" data-a="pin">Choose on the map</button></div>`;
  if (q.length < 2) { const R = RECENT.filter(n => n != s[s.act == 'to' ? 'from' : 'to']).map(pl); if (v == 'c') { $(k, '.nmw').innerHTML = nmap(382, 330, R, { t: 170, b: 30 }); box.innerHTML = (s.act == 'from' ? curRow(s) : '') + R.map((p, i) => prow(p, i, 1)).join(''); } else box.innerHTML = (s.act == 'from' ? curRow(s) : '') + `<h5>Recent</h5>` + R.map(prow2).join(''); return; }
  if (v == 'c') { const T = L.slice(0, 5); $(k, '.nmw').innerHTML = nmap(382, 330, T.length ? T : [pl('Abuja'), pl('Lokoja')].map(p => p), { t: 170, b: 30 }); if (!T.length) $(k, '.nmw').querySelectorAll('.np').forEach(e => e.remove()); box.innerHTML = T.length ? T.map((p, i) => prow(p, i, 1)).join('') : none; box.scrollLeft = 0; }
  else box.innerHTML = L.length ? L.slice(0, 6).map(prow2).join('') : none;
};
const prow2 = p => prow(p, 0, 0);
const load = k => { const s = S[k], b = $(k, '.rs4'); clearTimeout(s.tm); if (s.q.trim().length < 2) return res(k); if (!b.querySelector('.sk4')) b.innerHTML = '<div class="sk4"></div>'.repeat(3); s.tm = setTimeout(() => res(k), 280); };
const find = k => {
  const s = S[k], v = 'c', st = $(k, '.stg'), X = `<button class="bk" data-a="x" aria-label="${s.step == 'start' ? 'Back to Home' : 'Back'}">${ic('arrow-left', 'bold')}</button>`; clearTimeout(s.tm);
  const moved = s.was != s.step; s.was = s.step; st.className = `stg fd4 f${v} f-${s.step}`;
  if (s.step == 'home') { if (!st.querySelector('.scr')) st.innerHTML = ''; return home(k, st, moved); }
  if (s.step == 'start') st.innerHTML = lm(s, v == 'c' ? 74 : 0) + X + (v == 'a' ? `<div class="btm"><i class="hn4"></i><button class="wt" data-a="type">${im('search')}Where to?</button>${s.loc == 'off' ? curRow(s) : ''}${RECENT.slice(0, s.loc == 'off' ? 2 : 3).map(n => prow2(pl(n))).join('')}</div>`
    : v == 'b' ? `<div class="btm clr">${s.loc == 'off' ? `<div class="wb">${curRow(s)}</div>` : ''}<div class="pcs big">${['Lokoja', 'Lagos', 'Kaduna', 'Minna'].map(n => `<button data-a="pick" data-n="${n}">${im(pl(n).art)}<b>${n}</b><small>${pl(n).w}</small></button>`).join('')}</div><button class="wt fl4" data-a="type">${im('search')}Where to?</button></div>`
    : `<div class="flt"><button class="fi" data-a="act" data-n="from"><i class="dt"></i><span class="el ${s.from ? '' : 'mu'}">${nameOf(s, 'from') || 'Where from?'}</span></button><button class="fi" data-a="act" data-n="to"><i class="sq"></i><span class="mu">Where to?</span></button></div><div class="btm clr">${s.loc == 'off' ? `<div class="wb">${curRow(s)}</div>` : ''}<div class="wb">${RECENT.slice(0, 2).map(n => prow2(pl(n))).join('')}</div></div>`);
  if (s.step == 'type') st.innerHTML = v == 'a' ? `<div class="yr"><div class="row sp yh"><button class="bk0" data-a="x" aria-label="Close">${ic('x', 'bold')}</button><b>Your route</b><button class="bk0" data-a="swap" aria-label="Swap">${ic('arrows-clockwise', 'bold')}</button></div><div class="fs">${inp(k, s, 'from')}${inp(k, s, 'to')}</div><div class="rs4"></div></div>${keys()}`
    : v == 'b' ? `${lm(s)}<div class="veil"></div>${X}<div class="low5"><div class="rs4 up"></div><div class="fs">${s.act == 'to' ? inp(k, s, 'from') + inp(k, s, 'to') : inp(k, s, 'to') + inp(k, s, 'from')}</div>${keys()}</div>`
    : `<div class="nmw"></div><div class="flt">${inp(k, s, 'from')}${inp(k, s, 'to')}</div>${X}<div class="low5"><div class="rs4 sd"></div>${keys()}</div>`;
  if (s.step == 'type') { res(k); if (s.fc) $(k, '[data-q]')?.focus({ preventScroll: true }); }
  if (s.step == 'pin') { st.innerHTML = `${lm(s)}${X}<div class="pin4">${im(s.act == 'to' ? 'pin_go' : 'pin')}<i></i></div><div class="btm"><i class="hn4"></i><small class="mu">${s.act == 'to' ? 'Going to' : 'Leaving from'}</small><h4 class="pn4">Jabi Park</h4><p class="mu" style="margin-bottom:14px">Move the map to place the pin.</p>${cta('Use this spot', 'pinok')}</div>`; drag(k); }
  if (s.step == 'set') { const a = at(s, 'from'), b = at(s, 'to'); st.innerHTML = nmap(382, 500, [a, b], { r: ROUTE(a, b), t: 130, b: 70 }) + X + `<div class="btm"><i class="hn4"></i><div class="fs">${['from', 'to'].map(f => `<button class="fi" data-a="act" data-n="${f}"><i class="${f == 'to' ? 'sq' : 'dt'}"></i><span class="el">${nameOf(s, f)}</span><small>Change</small></button>`).join('')}</div><div style="height:14px"></div>${cta(s.role == 'drive' ? 'Set date and seats' : 'Pick date and seats', 'back2')}</div>`; }
};
const drag = k => { const s = S[k], m = $(k, '.lmw'), p = $(k, '.pin4'), spots = ['Jabi Park', 'Utako Park', 'Zuba Market', 'Gwagwalada']; m.style.cursor = 'grab'; m.style.touchAction = 'none';
  m.onpointerdown = e => { const x = e.clientX - s.px, y = e.clientY - s.py; p.classList.add('up'); try { m.setPointerCapture(e.pointerId); } catch {} m.onpointermove = e => { s.px = Math.max(-190, Math.min(190, e.clientX - x)); s.py = Math.max(-90, Math.min(90, e.clientY - y)); m.style.transform = `translate(${s.px}px,${s.py}px)`; }; m.onpointerup = m.onpointercancel = () => { m.onpointermove = null; p.classList.remove('up'); s.spot = spots[(s.px < 0 ? 1 : 0) + (s.py < 0 ? 2 : 0)]; if (!s.px && !s.py) s.spot = spots[0]; $(k, '.pn4').textContent = s.spot; }; }; };
const pickP = (k, n) => { const s = S[k]; const o = s.act == 'to' ? 'from' : 'to'; if (s[o] == n) { return say(k, 'Pick two different places.'); } s[s.act] = n; s.q = ''; if (s[o]) s.step = 'set'; else { s.act = o; s.step = 'type'; } find(k); };

const nav = `<nav class="nav" aria-label="App"><button aria-current="page">${ic('house')}Home</button><button data-a="say" data-t="Your Trips page is being built.">${ic('ticket', 'bold')}Trips</button><button data-a="say" data-t="Profile comes in a later round.">${ic('smiley', 'bold')}Profile</button></nav>`;
// ---------------- interactions
const ACT = {
  say: (k, s, b) => say(k, b.dataset.t || 'This opens the next screen.'), next: k => check(k) && (S[k].step != 'i2' && S[k].step != 'role' || S[k].ok ? next(k) : say(k, 'Pick one to continue.')),
  prev: (k, s) => { if (s.step == 'look') { s.step = 'i0'; s.picked = 0; return go(k); } const q = seq(k, s); s.step = q[Math.max(1, q.indexOf(s.step) - 1)]; s.code = ''; go(k); }, skip: (k, s) => { s.step = 'i2'; go(k); },
  role: (k, s, b) => { s.role = b.dataset.r; s.ok = 1; go(k); }, signin: (k, s) => { s.who = 'back'; s.step = 'back'; go(k); sync(k); }, dest: (k, s, b) => { s.dest = +b.dataset.n; go(k); }, look: (k, s) => { s.step = 'look'; go(k); }, join: (k, s) => { s.picked = 0; s.step = 'i2'; go(k); }, tohome: (k, s) => { s.step = 'home'; go(k); }, paper: (k, s, b) => { const n = b.dataset.n ?? (s.pap[0] ? 1 : 0); if (isNaN(n)) return say(k, n == 'id' ? 'Your ID check opens here.' : 'Your car details open here.'); s.pap[n] = 1; draw(k); say(k, 'Sent. We will tell you when it is checked.'); },
  hrole: (k, s, b) => { s.role = b.dataset.x; s.seats = s.role == 'drive' ? 4 : 1; draw(k); }, place: (k, s, b) => { if (k.startsWith('go')) return say(k, 'This opens Search. Try it in the Search tab.'); s.old = [s.from, s.to]; s.act = b.dataset.n; s.q = ''; s.fc = 1; s.step = s.act == 'to' && !s.to && s.from ? 'start' : 'type'; find(k); }, hswap: (k, s) => { if (!s.to) return say(k, 'Pick where you are going first.'); [s.from, s.to] = [s.to, s.from]; draw(k); },
  back2: (k, s) => { s.step = 'home'; s.flash = 1; find(k); }, run: (k, s, b) => { if (!s.from || !s.to) return say(k, s.from ? 'Pick where you are going first.' : 'Pick where you are leaving from first.'); b.classList.add('go'); setTimeout(() => { b.classList.remove('go'); say(k, s.role == 'drive' ? 'Next: your route, time and price.' : 'This opens your approved map of rides.'); }, 850); },
  date: (k, s) => calendar(k, s), calby: (k, s, b) => $(k, '.cal').by(+b.dataset.n), day: (k, s, b) => { if ($(k, '.cal').moved) return; s.date = +b.dataset.n; $(k, '.ov').innerHTML = ''; draw(k); },
  seats: (k, s) => { sheet(k, `<h4>${s.role == 'drive' ? 'How many seats are free?' : 'How many of you?'}</h4><div class="sg"></div><div class="stp"><button data-a="seatby" data-n="-1" aria-label="One less">${ic('minus', 'bold')}</button><div><b></b><br><small></small></div><button data-a="seatby" data-n="1" aria-label="One more">${ic('plus', 'bold')}</button></div><div class="hint"></div>${cta('Done', 'close')}`); seatDraw(k, s, s.seats); },
  seatby: (k, s, b) => setSeats(k, s, s.seats + +b.dataset.n), seatn: (k, s, b) => setSeats(k, s, +b.dataset.n),
  ask: (k, s) => { $(k, '.ov').innerHTML = ''; if (s.step == 'home') return say(k, `${TR[s.trip].who.split(' ')[0]} has your request.`); s.picked = 1; s.role = 'ride'; s.ok = 1; s.step = s.step == 'look' ? 'form' : 'asked'; go(k); },
  trip: (k, s, b) => { s.trip = +b.dataset.n; sheet(k, tripd(s)); },
  sys: (k, s) => sys(k, 'Use your saved passkey?', () => { s.step = 'home'; go(k); }), mkkey: k => sys(k, 'Create a passkey for The Transporter?', () => { next(k); say(k, 'Passkey saved.'); }), close: k => $(k, '.ov').innerHTML = '',
  idgo: (k, s) => { s.idst++; go(k); }, seat: (k, s, b) => { s.seats = Math.max(1, Math.min(14, s.seats + +b.dataset.n)); $(k, '.stp b').textContent = s.seats; },
  type: (k, s) => { s.act = s.from ? 'to' : 'from'; s.step = 'type'; s.fc = 1; find(k); }, act: (k, s, b) => { s.via = s.step == 'set'; s.act = b.dataset.n; s.q = ''; s.step = 'type'; s.fc = 1; find(k); }, x: (k, s) => { if (s.step == 'pin') s.step = 'type'; else if (s.step == 'type' && s.from && s.to && s.via) s.step = 'set'; else { s.step = 'home'; [s.from, s.to] = s.old; } s.via = 0; s.q = ''; s.fc = 0; find(k); },
  pick: (k, s, b) => pickP(k, b.dataset.n), pin: (k, s) => { s.step = 'pin'; s.px = s.py = 0; s.spot = 'Jabi Park'; find(k); }, pinok: (k, s) => pickP(k, s.spot), locon: (k, s) => { s.loc = 'on'; s.from ||= 'cur'; draw(k); sync(k); },
  swap: (k, s, b) => { [s.from, s.to] = [s.to, s.from]; s.act = s.from ? 'to' : 'from'; s.q = ''; find(k); }, clr: (k, s) => { s.q = ''; $(k, '[data-q]').value = ''; load(k); }, top1: k => $(k, '.rs4 [data-a=pick]')?.click(),
  kb: (k, s, b) => { const e = $(k, '[data-q]'), c = b.dataset.n; s.q = e.value = c == '<' ? e.value.slice(0, -1) : e.value + (e.value ? c : c.toUpperCase()); load(k); },
};
const sys = (k, t, f) => { $(k, '.ov').innerHTML = `<div class="shade"></div><div class="sheet sy" role="dialog" aria-label="${t}"><small class="mu">The phone's own screen</small><h4>${t}</h4><p class="row"><span class="cd4">${ic('fingerprint', 'bold')}</span>${esc(S[k].email || 'tunde@example.com')}</p>${cta('Continue', 'sysok')}<button class="b4" data-a="close">Cancel</button></div>`; ACT.sysok = k2 => { $(k2, '.ov').innerHTML = ''; f(); }; };
const setSeats = (k, s, n) => { const was = s.seats; s.seats = Math.max(1, Math.min(seatMax(s), n)); seatDraw(k, s, was); draw(k); };
const draw = k => k.startsWith('go') ? go(k) : find(k);
const sync = k => lab.querySelectorAll(`[data-variant=${k}] [data-o]`).forEach(b => b.setAttribute('aria-pressed', S[k][b.dataset.o] == b.dataset.x));
const G = { scene: 'flow', time: 'day' }; let topic, picking = () => document.body.classList.contains('pick');
const show = (t, still) => { topic = t; lab.querySelectorAll('.v').forEach(e => e.hidden = e.dataset.tp != t); document.querySelectorAll('[data-tab]').forEach(b => b.setAttribute('aria-pressed', b.dataset.tab == t)); for (const k in PH) if (k.startsWith(t)) { sync(k); if (t == 'go' && !still) splash(k); else draw(k); } };
const fill = k => { const s = S[k]; if (s.step == 'code') { const e = $(k, '.cd6 input'); e.value = '482913'; return codeIn(k, e); } const smp = { name: 'Tunde Bakare', email: 'tunde@example.com', phone: '0803 123 4567', make: 'Toyota', model: 'Camry', color: 'Blue', plate: 'ABC 123 XY' }; for (const f of NEED[s.step] || []) s[f] = smp[f]; if (/i2|role/.test(s.step)) s.ok = 1; if (/look|first/.test(s.step)) { s.trip = 2; return ACT.ask(k, s); } if (s.step == 'home') return; if (/asked|ready/.test(s.step)) return ACT.tohome(k, s); if (NEED[s.step]) go(k); next(k); };
document.addEventListener('click', e => {
  const b = e.target.closest('button,.shade'); if (!b || picking()) return; if (b.dataset.tab) return show(b.dataset.tab); const k = b.closest('[data-variant]')?.dataset.variant; if (!k) return; const s = S[k];
  if (b.dataset.o) { const o = b.dataset.o; s[o] = b.dataset.x; $(k, '.ov').innerHTML = ''; if (o == 'loc') { s.from = s.loc == 'on' ? 'cur' : s.from == 'cur' ? null : s.from; if (s.step == 'set' && !s.from) s.step = 'home'; } sync(k); if (o == 'who') { const w = s.who; Object.assign(s, base(), { who: w }); splash(k); } else { draw(k); } return; }
  if (b.dataset.l) { if (b.dataset.l == 'fill') return fill(k); const w = s.who, l = s.loc; clearTimeout(s.tm); Object.assign(s, base(), { who: w, loc: l }, k.startsWith('go') ? {} : fresh(k)); $(k, '.ov').innerHTML = ''; if (l == 'off') s.from = null; if (k.startsWith('go')) splash(k); else find(k); return; }
  ACT[b.dataset.a]?.(k, s, b);
});
lab.addEventListener('input', e => { const t = e.target, k = t.closest('[data-variant]')?.dataset.variant; if (!k) return; if (t.dataset.f) { S[k][t.dataset.f] = t.value; if (t.getAttribute('aria-invalid') == 'true' && !bad(t.dataset.f, t.value)) { t.setAttribute('aria-invalid', false); t.parentElement.querySelector('.er').textContent = ''; } if (t.dataset.f == 'plate') $(k, '.plate b').textContent = t.value.toUpperCase() || 'ABC 123 XY'; } else if ('q' in t.dataset) { S[k].q = t.value; load(k); } else if (t.closest('.cd6')) codeIn(k, t); });
lab.addEventListener('keydown', e => { const k = e.target.closest?.('[data-variant]')?.dataset.variant; if (!k) return; if (e.key == 'Enter' && e.target.dataset.f) { e.preventDefault(); ACT.next(k); } if (e.key == 'Enter' && 'q' in e.target.dataset) ACT.top1(k); if (e.key == 'Escape') $(k, '.ov').innerHTML = ''; });
// swipe between intro pages in A
lab.addEventListener('pointerdown', e => { const st = e.target.closest('.ga'); if (!st || e.target.closest('button,input')) return; const k = st.closest('[data-variant]').dataset.variant, x = e.clientX; addEventListener('pointerup', u => { const s = S[k], d = u.clientX - x; if (Math.abs(d) < 45 || !/^i\d/.test(s.step)) return; const n = Math.max(0, Math.min(2, +s.step[1] - Math.sign(d))); s.step = 'i' + n; go(k); }, { once: true }); });

const [ht, hs, hx] = location.hash.slice(1).split(':');
if (TOP[ht] && hs) { for (const k in PH) if (k.startsWith(ht)) { const s = S[k]; Object.assign(s, { name: 'Tunde Bakare', email: 'tunde@example.com', ok: 1 }); if (hx == 'drive') s.role = 'drive'; if (hx == 'back') s.who = 'back'; if (hx == 'off') { s.loc = 'off'; s.from = null; } if (hx == 'pick') s.picked = 1; if (ht == 'find') { s.step = hs; if (hs == 'type') s.q = hx || ''; s.old = ['cur', null]; if (hs == 'set' || hx == 'full') s.to = 'Lokoja'; if (hx == 'full') s.flash = 1; } else { const q = seq(k, s); s.step = q.includes(hs) || hs == 'look' && k == 'go-c' ? hs : q[Math.min(+hs || 4, q.length - 1)]; } } show(ht, true); } else show(TOP[ht] ? ht : 'go');

// ---- feedback overlay
const KEY = 'transporter-lab-flow2'; let F = { c: [], o: '' };
try { F = JSON.parse(localStorage.getItem(KEY)) || F; } catch {}
const id = x => document.getElementById(x), fba = id('fba'), fbl = id('fbl'), fp = id('fp');
let hot;
const sv = () => { try { localStorage.setItem(KEY, JSON.stringify(F)); } catch {} fbl.hidden = !F.c.length && !F.o; fbl.textContent = `Review ${F.c.length} comment${F.c.length == 1 ? '' : 's'}`; };
const pick = on => { document.body.classList.toggle('pick', on); fba.textContent = on ? 'Cancel' : 'Add feedback'; hot?.classList.remove('hl'); };
const sel = el => { const p = []; while (el && !el.classList.contains('ph')) { const c = [...el.classList].find(x => x != 'hl'); p.unshift(el.dataset.a ? `[data-a=${el.dataset.a}]` : el.tagName.toLowerCase() + (c ? '.' + c : '')); el = el.parentElement; } return p.slice(-3).join(' > '); };
fba.onclick = () => { fp.hidden = true; pick(!picking()); };
document.addEventListener('pointerover', e => { if (!picking()) return; hot?.classList.remove('hl'); hot = e.target.closest('.ph *'); hot?.classList.add('hl'); });
document.addEventListener('click', e => {
  if (!picking()) return; const el = e.target.closest('.ph *'); if (!el) return; e.preventDefault(); e.stopPropagation();
  const c = { v: el.closest('[data-variant]').dataset.variant, s: sel(el), d: (el.textContent.trim().replace(/\s+/g, ' ') || el.getAttribute('src') || 'area').slice(0, 50), m: S[el.closest('[data-variant]').dataset.variant].step }; pick(false);
  fp.hidden = false; fp.innerHTML = `<label for="fbt"><b>${TOP[c.v.split('-')[0]]}, ${PH[c.v].t}</b>: ${esc(c.d)}</label><textarea id="fbt" rows="3" placeholder="What do you think of this?"></textarea><button id="fbs">Save</button>`;
  const t = id('fbt'); t.focus(); id('fbs').onclick = () => { if (t.value.trim()) { c.t = t.value.trim(); F.c.push(c); sv(); } fp.hidden = true; };
}, true);
const md = () => `## Design Lab Feedback, first launch and search, round 2\n\n**Target:** Splash, onboarding, auth, search\n**Comments:** ${F.c.length}\n\n` + Object.keys(PH).map(k => { const l = F.c.filter(c => c.v == k); return l.length ? `### ${TOP[k.split('-')[0]]} ${PH[k].t}\n` + l.map((c, i) => `${i + 1}. **${c.d}** (\`${c.s}\`, ${c.m})\n   "${c.t}"`).join('\n') + '\n\n' : ''; }).join('') + `### Overall Direction\n${F.o}`;
const review = () => {
  fp.hidden = false;
  fp.innerHTML = `<b>Your comments</b><ol>${F.c.map((c, i) => `<li>${TOP[c.v.split('-')[0]]} ${PH[c.v]?.t}: ${esc(c.t)}<button data-d="${i}">Remove</button></li>`).join('')}</ol><label for="fbo"><b>Overall direction</b></label><textarea id="fbo" rows="3" placeholder="For example: First launch A, Search is ready to build">${esc(F.o)}</textarea><p class="err" id="fbe" role="status"></p><button id="fbc">Copy all feedback</button>`;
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
