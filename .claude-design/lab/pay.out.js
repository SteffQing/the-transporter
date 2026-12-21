{
const im = (n, c = '') => `<img src="img/${n}.webp" class="${c}" alt="" draggable="false">`, ic = (n, w = 'fill') => `<i class="ph-${w} ph-${n}" aria-hidden="true"></i>`;
const N = n => '₦' + n.toLocaleString('en-NG'), esc = t => String(t).replace(/[&<>"]/g, c => '&#' + c.charCodeAt(0) + ';'), calm = matchMedia('(prefers-reduced-motion:reduce)').matches;
const TOT = 15000, PART = 10000, ACC = '0123 456 789', WIN = 1800;
const ST = { pay: 'Pay', wait: 'Checking', part: 'Too little', done: 'Paid', late: 'Time up' }, TOP = { pay: 'Payment' };
const PH = {
  'pay-a': { t: 'A. The ticket', d: 'Your seat is a ticket with the bank details on its stub. When the money lands it gets stamped, and the stub turns into your boarding code.', n: ['My pick: it is the same ticket you then see on Home, so paying feels like getting something', 'Everything you need to pay is on one screen', 'The ticket is the reward, so there is no extra success screen'] },
  'pay-b': { t: 'B. The road', d: 'The car drives down the road as your time runs down, and reaches your seat when the money lands.', n: ['Carries on from the waiting screen, with the same road and car', 'You feel the time left without reading a clock', 'A moving deadline may make some people anxious'] },
  'pay-c': { t: 'C. One step at a time', d: 'Copy the number, then the amount, then send. Each step ticks itself off.', n: ['The clearest for someone new to paying by transfer', 'Hard to send the wrong amount', 'More taps than A or B'] },
};
const S = {}, lab = document.getElementById('lab');
for (const k in PH) S[k] = { step: 'pay', left: 1694, cp: 0, sheet: '' };
lab.innerHTML = Object.entries(PH).map(([k, v]) => `<section class="v" data-variant="${k}"><h2>${v.t}</h2><p>${v.d}</p><div class="opts"><div class="opt"><div class="seg" role="group" aria-label="State">${Object.entries(ST).map(([x, t]) => `<button data-x="${x}">${t}</button>`).join('')}</div></div></div>
  <div class="ph"><div class="bar"><span>9:41</span><span class="row" style="gap:5px">${ic('cell-signal-full')}${ic('wifi-high')}${ic('battery-full')}</span></div><div class="stg"></div><div class="ov"></div></div><ul>${v.n.map(x => `<li>${x}</li>`).join('')}</ul></section>`).join('');
const $ = (k, q) => lab.querySelector(`[data-variant=${k}] ${q}`);
const say = (k, t) => { $(k, '.toast')?.remove(); const e = document.createElement('div'); e.className = 'toast'; e.setAttribute('role', 'status'); e.textContent = t; $(k, '.ph').append(e); setTimeout(() => e.remove(), 3000); };
const cta = (t, a, i = '') => `<button class="cta" data-a="${a}">${i}<span>${t}</span></button>`, mm = s => `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
const trip = () => `<div class="tkt"><div><b>Abuja</b><small>07:30</small></div>${im('car')}<div><b>Lokoja</b><small>10:45</small></div></div><p class="tkm"><span>Thu 24 Dec</span><span>2 seats</span><span>Adebayo O. ${ic('seal-check')}</span></p>`;
const acct = () => `<button class="acc" data-a="copy" data-w="num" aria-label="Copy account number 0123456789"><span class="g"><small>Kuda Bank, Transporter</small><b>${ACC}</b></span><span class="cpy">${ic('copy', 'bold')}Copy</span></button>`;
const amt = n => `<button class="acc am" data-a="copy" data-w="amt" aria-label="Copy amount"><span class="g"><small>Send exactly</small><b>${N(n)}</b></span><span class="cpy">${ic('copy', 'bold')}Copy</span></button>`;
const once = `<p class="mu nb">${ic('info')}<span>Send it in one go, from any bank app.</span></p>`;
const clock = s => `<span class="clk ${s.left < 300 ? 'hot' : ''}">${ic('clock')}<b class="tm">${mm(s.left)}</b> left</span>`;
const part = `<div class="nt5"><b>We received ${N(PART)}. ${N(TOT - PART)} is missing.</b><p>Send the rest before the time runs out, or we'll send your ${N(PART)} back.</p></div>`;
const wait = `<div class="wt5" role="status"><span class="dts"><i></i><i></i><i></i></span><span class="g"><b>Looking for your transfer</b><small>Most banks take a minute or two. You can leave this screen.</small></span></div>`;
const code = `<div class="cod"><small>Show this when you board</small><b>4 7 2 9</b></div>`;
const meet = `<div class="mt5">${im('station')}<span class="g"><small>Meet at</small><b>Jabi Park, 07:30</b></span></div>`;
const foot = s => s.step == 'pay' ? cta("I've sent the money", 'sent') + '<button class="b4" data-a="ask">Cancel booking</button>' : s.step == 'wait' ? '<button class="b5" data-a="to" data-x="pay">See the bank details again</button><button class="b4" data-a="ask">Cancel booking</button>' : s.step == 'part' ? cta(`I've sent the ${N(TOT - PART)}`, 'sent') + '<button class="b4" data-a="ask">Cancel booking</button>' : s.step == 'done' ? cta('See my trip', 'say') : cta('Find another ride', 'say') + '<button class="b4" data-a="say">Ask for these seats again</button>';
const late = `<div class="es5">${im('quiet')}<h3>Your time ran out</h3><p class="mu">Your seats are open to others again. Any money you sent goes back to the bank account you add in Profile.</p></div>`;
const HD = { pay: ['Your seats are approved', 'Pay by bank transfer to keep them.'], wait: ['Checking with the bank', ''], part: ['Almost there', ''], done: ["You're going to Lokoja", 'Your seats are confirmed.'] };
const head = s => `<div class="hd5"><h3>${HD[s.step][0]}</h3>${HD[s.step][1] ? `<p class="mu">${HD[s.step][1]}</p>` : ''}</div>`;
const V = {
  'pay-a': s => s.step == 'late' ? late : `${head(s)}<div class="tick ${s.step}"><div class="tt5">${trip()}${s.step == 'done' ? '<span class="stmp">Paid</span>' : ''}</div><div class="stub">${s.step == 'done' ? code : s.step == 'wait' ? wait : `${s.step == 'part' ? part : ''}${amt(s.step == 'part' ? TOT - PART : TOT)}${acct()}<div class="row sp ck5"><small>Pay before 10:09</small>${clock(s)}</div>`}</div></div>${s.step == 'done' ? meet : s.step == 'wait' ? `<p class="ctrd">${clock(s)}</p>` : s.step == 'pay' ? once : ''}`,
  'pay-b': s => s.step == 'late' ? late : `<div class="rdw ${s.step}"><div class="tx5">${head(s)}</div><div class="hl5"></div><div class="r5"></div>${im('pin_go', 'gl')}${im('side_car', 'cr')}</div><div class="bd5">${s.step == 'done' ? code + meet : `<div class="row sp"><b>Abuja to Lokoja, 2 seats</b>${clock(s)}</div>` + (s.step == 'wait' ? wait : (s.step == 'part' ? part : '') + `<div class="grp">${amt(s.step == 'part' ? TOT - PART : TOT)}${acct()}</div>${s.step == 'pay' ? once : ''}`)}</div>`,
  'pay-c': s => s.step == 'late' ? late : `${head(s)}${s.step == 'done' ? `<div class="big5">${im('ticket')}</div>${code}${meet}` : `<div class="row sp ck5"><b>Abuja to Lokoja, 2 seats</b>${clock(s)}</div>${s.step == 'wait' ? wait : `${s.step == 'part' ? part : ''}<ol class="st5">${[['Copy the account number', acct()], ['Copy the exact amount', amt(s.step == 'part' ? TOT - PART : TOT)], ['Send it from your bank app', '<p class="mu">One transfer, then come back here.</p>']].map(([t, b], i) => `<li class="${i < s.cp ? 'ok5' : i == s.cp ? 'on' : ''}"><em>${i < s.cp ? ic('check', 'bold') : i + 1}</em><div><b>${t}</b>${i == s.cp ? b : ''}</div></li>`).join('')}</ol>`}`}`,
};
const place = k => { const s = S[k], c = $(k, '.cr'); if (c) c.style.setProperty('--at', s.step == 'done' ? 1 : Math.min(.72, (WIN - s.left) / WIN * .72)); };
const go = (k, still) => {
  const s = S[k]; lab.querySelectorAll(`[data-variant=${k}] [data-x]`).forEach(b => b.closest('.seg') && b.setAttribute('aria-pressed', b.dataset.x == s.step));
  $(k, '.stg').innerHTML = `<div class="py ${k} s-${s.step}"><button class="bk" data-a="say" aria-label="Back">${ic('arrow-left', 'bold')}</button><div class="pb5 ${still ? '' : 'swap'}">${V[k](s)}</div><div class="pf5">${foot(s)}</div></div>`; place(k);
};
const copy = (k, b) => { const w = b.dataset.w, s = S[k], v = w == 'num' ? ACC.replace(/ /g, '') : String(s.step == 'part' ? TOT - PART : TOT); navigator.clipboard?.writeText(v).catch(() => {});
  if (k == 'pay-c') { s.cp = w == 'num' ? 1 : 2; go(k, 1); } else { const c = b.querySelector('.cpy'); c.classList.add('ok5'); c.innerHTML = ic('check', 'bold') + 'Copied'; }
  say(k, w == 'num' ? 'Account number copied.' : 'Amount copied.'); };
const ACT = {
  copy: (k, s, b) => copy(k, b), to: (k, s, b) => { s.step = b.dataset.x; go(k); }, say: k => say(k, 'This opens the next screen in the app.'),
  sent: (k, s) => { s.step = 'wait'; go(k); const t = s.t = Math.random(); setTimeout(() => { if (s.step == 'wait' && s.t == t) { s.step = 'done'; go(k); } }, 4500); },
  ask: k => { $(k, '.ov').innerHTML = `<div class="shade" data-a="close"></div><div class="sheet" role="dialog" aria-label="Cancel this booking?"><h3>Give up your seats?</h3><p class="mu" style="margin:8px 0 18px">Adebayo will be told, and the seats open to others. Any money you've sent goes back, in full, to the bank account you add in Profile.</p>${cta('Keep my seats', 'close')}<button class="b4 rd5" data-a="cancel">Cancel booking</button></div>`; $(k, '.sheet .cta').focus(); },
  close: k => { $(k, '.ov').innerHTML = ''; }, cancel: k => { $(k, '.ov').innerHTML = ''; say(k, 'Booking cancelled.'); },
};
const picking = () => document.body.classList.contains('pick');
lab.addEventListener('click', e => { if (picking()) return; const b = e.target.closest('[data-a],.seg [data-x]'); if (!b) return; const k = b.closest('[data-variant]').dataset.variant, s = S[k]; if (b.closest('.seg')) { s.step = b.dataset.x; s.cp = 0; s.t = 0; if (s.step == 'pay') s.left = 1694; $(k, '.ov').innerHTML = ''; return go(k); } ACT[b.dataset.a](k, s, b); });
document.addEventListener('keydown', e => { if (e.key == 'Escape') for (const k in PH) $(k, '.ov').innerHTML = ''; });
setInterval(() => { for (const k in PH) { const s = S[k]; if (/pay|wait|part/.test(s.step) && s.left > 0) { s.left--; const t = $(k, '.tm'); if (t) t.textContent = mm(s.left); place(k); } } }, 1000);
// ---- feedback overlay
const KEY = 'transporter-lab-pay'; let F = { c: [], o: '' };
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
const md = () => `## Design Lab Feedback, payment\n\n**Target:** Payment\n**Comments:** ${F.c.length}\n\n` + Object.keys(PH).map(k => { const l = F.c.filter(c => c.v == k); return l.length ? `### ${TOP[k.split('-')[0]]} ${PH[k].t}\n` + l.map((c, i) => `${i + 1}. **${c.d}** (\`${c.s}\`, ${c.m})\n   "${c.t}"`).join('\n') + '\n\n' : ''; }).join('') + `### Overall Direction\n${F.o}`;
const review = () => {
  fp.hidden = false;
  fp.innerHTML = `<b>Your comments</b><ol>${F.c.map((c, i) => `<li>${TOP[c.v.split('-')[0]]} ${PH[c.v]?.t}: ${esc(c.t)}<button data-d="${i}">Remove</button></li>`).join('')}</ol><label for="fbo"><b>Overall direction</b></label><textarea id="fbo" rows="3" placeholder="For example: A, with the road from B">${esc(F.o)}</textarea><p class="err" id="fbe" role="status"></p><button id="fbc">Copy all feedback</button>`;
  const o = id('fbo'), er = id('fbe'); o.oninput = () => { F.o = o.value; sv(); };
  fp.querySelectorAll('[data-d]').forEach(b => b.onclick = () => { F.c.splice(+b.dataset.d, 1); sv(); review(); });
  id('fbc').onclick = async () => {
    if (!F.o.trim()) { er.textContent = 'Add an overall direction first.'; o.focus(); return; }
    try { await navigator.clipboard.writeText(md()); er.textContent = 'Copied. Paste it into Claude Code.'; }
    catch { er.textContent = 'Copying was blocked. Copy this text instead:'; const t = document.createElement('textarea'); t.rows = 8; t.value = md(); er.after(t); t.select(); }
  };
};
fbl.onclick = () => { if (fp.hidden) review(); else fp.hidden = true; }; sv();



const h = location.hash.slice(1); for (const k in PH) { if (ST[h]) S[k].step = h; go(k); } if (h == 'cancel') for (const k in PH) ACT.ask(k);
}
