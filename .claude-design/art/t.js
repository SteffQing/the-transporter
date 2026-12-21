(async () => {
  const R = [], w = async t => { await new Promise(r => setTimeout(r, t)); document.querySelector('.cal')?.dispatchEvent(new Event('scroll')); }, q = (k, s) => document.querySelector(`[data-variant=${k}] ${s}`), ck = (n, c) => R.push((c ? 'ok ' : 'FAIL ') + n);
  const c = (k, s) => { const e = q(k, s); if (!e) throw k + ' missing ' + s; e.click(); };
  try {
    await w(500); const r = 'rider', d = 'driver', p = 'pick';
    c(r, '[data-a=go]'); ck('find blocked without destination', q(r, '.toast') && !q(r, '.pick2') && !q(r, '.ph').classList.contains('pick2'));
    c(r, '.bd [data-a=to]'); c(r, '.sheet [data-x=Lokoja]'); ck('picked', q(r, '[data-a=to] b').textContent == 'Lokoja');
    c(r, '.sw'); await w(450); ck('swap', q(r, '[data-a=from] b').textContent == 'Lokoja'); c(r, '.sw'); await w(450);
    // calendar
    c(r, '.bd [data-a=date]'); const cal = q(r, '.cal'), cell = cal.clientWidth / 5, at = (o, i) => { const e = q(r, `.cr2[data-o="${o}"] [data-i="${i}"]`), a = e.getBoundingClientRect(), b = cal.getBoundingClientRect(); return e.style.visibility == 'visible' ? Math.round((a.left + a.width / 2 - b.left) / cell - .5) : null; };
    ck('cal starts 0-4 / 5-9', at(0, 0) == 0 && at(0, 4) == 4 && at(5, 5) == 0 && at(5, 9) == 4);
    cal.classList.add('drag'); cal.scrollLeft = cell; await w(200);
    ck('scroll 1: day0 gone', at(0, 0) === null); ck('scroll 1: day5 left bottom, now top right', at(5, 5) === null && at(0, 5) == 4); ck('scroll 1: day10 in bottom right', at(5, 10) == 4);
    cal.scrollLeft = cell * 1.5; await w(200); const e6 = q(r, '.cr2[data-o="0"] [data-i="6"]'); ck('halfway shrinks and grows', +e6.style.opacity > .3 && +e6.style.opacity < .7);
    cal.scrollLeft = cell * 20; await w(200); ck('last day reachable', at(5, 29) == 4); ck('month label', q(r, '.mo').textContent == 'January 2027'); ck('later disabled at end', q(r, '.ch button:last-child').disabled);
    c(r, '.cr2[data-o="5"] [data-n="29"]'); ck('date set', q(r, '[data-a=date] b').textContent == 'Tue 19 Jan');
    // seats
    c(r, '.bd [data-a=seats]'); for (let i = 0; i < 20; i++) c(r, '[data-a=seatby][data-n="1"]'); ck('seat cap 14', q(r, '.stp b').textContent == '14' && q(r, '[data-a=seatby][data-n="1"]').disabled);
    const g = q(r, '.sg'); ck('14 seats fit', g.scrollHeight <= g.clientHeight + 1); c(r, '.sg [data-n="6"]'); ck('minibus hint', /minibus/.test(q(r, '.hint').textContent)); c(r, '.sheet .cta');
    c(r, '[data-a=go]'); await w(1500); ck('opens map', q(r, '.ph').classList.contains('pick2')); ck('only big rides', q(r, '.pk2').querySelectorAll('.rd').length == 2); ck('total price', /Ask for 6 seats, ₦36,000/.test(q(r, '.ft2').textContent));
    c(r, '[data-a=sort][data-n="1"]'); ck('cheapest first', /5,500/.test(q(r, '.rd').textContent)); c(r, '[data-a=back]'); ck('back', !q(r, '.ph').classList.contains('pick2'));
    for (const x of ['none', 'off']) { c(r, `[data-o=near][data-x=${x}]`); ck('near ' + x, q(r, '.es')); c(r, '.es .b2'); ck('near recovers ' + x, q(r, '.nr')); }
    ck('removed cards', !/No trips yet|Driving somewhere|Popular routes/.test(document.body.textContent));
    c(r, '[data-a=role][data-x=drive]'); ck('to driver', /Publish a ride/.test(q(r, '.cta').textContent) && !q(r, '.bd .tk')); c(r, '[data-a=role][data-x=ride]'); ck('to rider', /Find my ride/.test(q(r, '.cta').textContent));
    ck('driver no ticket', !q(d, '.bd .tk') && q(d, '.run')); c(d, '[data-x=live]'); ck('live', /Next: pick up/.test(q(d, '.run').textContent)); c(d, '[data-o=dr][data-x=none]'); ck('no ride', !q(d, '.run')); c(d, '[data-a=usual]'); ck('usual fills', q(d, '[data-a=to] b').textContent == 'Lokoja');
    c(d, '.bd [data-a=seats]'); for (let i = 0; i < 9; i++) c(d, '[data-a=seatby][data-n="1"]'); ck('driver cap 6', q(d, '.stp b').textContent == '6'); c(d, '.sheet .cta'); c(d, '[data-a=go]'); await w(1000); ck('publish', /Next step/.test(q(d, '.toast')?.textContent));
    c(p, '[data-n="2"].rd'); ck('select ride', q(p, '.rd[aria-pressed=true]').dataset.n == 2 && q(p, '.me').style.offsetDistance == '24%'); c(p, '[data-o=res][data-x=none]'); ck('no results', q(p, '.es')); c(p, '[data-a=nextday]'); ck('next day', q(p, '.rd'));
    document.querySelector('[data-x=still]').click(); ck('still', document.querySelectorAll('.full').length == 3 && !document.querySelector('.cr'));
    for (const k of [r, p, d]) for (const s of ['.scr', '.pk2']) { const e = q(k, s); ck(`${k} ${s} width`, e.scrollWidth <= e.clientWidth); }
    document.getElementById('fba').click(); q(p, '.rd').click(); document.getElementById('fbt').value = 'x'; document.getElementById('fbs').click(); ck('comment', !document.getElementById('fbl').hidden);
    document.getElementById('fbl').click(); const o = document.getElementById('fbo'); o.value = 'go'; o.oninput(); document.getElementById('fbc').click(); await w(300); ck('copy', /Copied|blocked/.test(document.getElementById('fbe').textContent));
    ck('images', [...document.images].every(i => i.naturalWidth)); ck('page width', document.documentElement.scrollWidth <= innerWidth);
  } catch (e) { R.push('ERR ' + e); }
  document.body.innerHTML = '<pre id=res>' + R.join('\n') + '</pre>';
})();
