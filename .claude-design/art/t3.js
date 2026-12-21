(async () => {
  const R = [], w = async t => { await new Promise(r => setTimeout(r, t)); document.querySelectorAll('.note').forEach(n => n.getAnimations().forEach(a => a.finish())); }, q = (k, s) => document.querySelector(`[data-variant=${k}] ${s}`), ck = (n, c) => R.push((c ? 'ok ' : 'FAIL ') + n);
  const c = (k, s) => { const e = q(k, s); if (!e) throw k + ' missing ' + s; e.click(); };
  try {
    await w(500); const r = 'rider', d = 'driver', o = 'road';
    // snake calendar
    c(r, '.bd [data-a=date]'); const cal = q(r, '.cal'), cell = cal.clientWidth / 5;
    const at = i => { const e = q(r, `.snk [data-i="${i}"]`); if (e.style.visibility == 'hidden') return null; const a = e.getBoundingClientRect(), b = cal.getBoundingClientRect(); return [(a.left + a.width / 2 - b.left) / cell - .5, (a.top + a.height / 2 - b.top - 36) / 86]; };
    const near = (i, x, y) => { const p = at(i); return p && Math.abs(p[0] - x) < .04 && Math.abs(p[1] - y) < .04; }, to = async n => { cal.scrollLeft = n * cell; cal.dispatchEvent(new Event('scroll')); await w(60); };
    cal.classList.add('drag'); await to(0); ck('rest 0', near(0, 0, 0) && near(4, 4, 0) && near(5, 0, 1) && near(9, 4, 1) && !at(10));
    await to(.4); ck('head moves before tail', at(1)[0] < .75 && near(9, 4, 1)); await to(.5); const m = at(5); ck('day 5 travels between rows', m[0] > .3 && m[0] < 3.7 && m[1] > .3 && m[1] < .7);
    await to(1); ck('rest 1', !at(0) && near(1, 0, 0) && near(5, 4, 0) && near(6, 0, 1) && near(10, 4, 1)); await to(20); ck('last day', near(29, 4, 1)); await to(0); ck('plays back', near(0, 0, 0) && near(5, 0, 1));
    cal.by(5); await w(1500); ck('arrow by 5', near(5, 0, 0)); c(r, '.snk [data-n="12"]'); ck('date set', /Sat 2 Jan/.test(q(r, '[data-a=date] b').textContent));
    c(r, '.bd [data-a=to]'); c(r, '.sheet [data-x=Lokoja]'); c(r, '[data-a=go]'); await w(1000); ck('rider still reaches map', q(r, '.ph').classList.contains('pick2')); c(r, '[data-a=back]');
    // sticky note
    const over = () => { const n = q(d, '.note').getBoundingClientRect(), f = q(d, '.ft').getBoundingClientRect(), g = q(d, '.fw .cta').getBoundingClientRect(); return [n.top < f.top && n.bottom > f.bottom, n.bottom <= g.top + 6, n.top > g.bottom - 1]; };
    ck('note covers form, not publish button', over()[0] && over()[1]); c(d, '[data-a=stick]'); await w(900); ck('peeled below', over()[2] && !q(d, '.note.on')); c(d, '[data-a=stick]'); await w(900); ck('stuck again', over()[0]);
    const n = q(d, '.note'); n.setPointerCapture = () => {}; const ev = (t, x) => n.dispatchEvent(new PointerEvent(t, { clientX: x, bubbles: true })); ev('pointerdown', 200); ev('pointermove', 230); ev('pointerup', 230); await w(500); ck('small swipe springs back', q(d, '.note.on')); ev('pointerdown', 200); ev('pointermove', 320); ev('pointerup', 320); await w(800); ck('swipe peels', !q(d, '.note.on'));
    ck('names', /Upcoming Trip/.test(q(d, '.bd').textContent) && !/usual routes|Your ride/.test(q(d, '.bd').textContent));
    c(d, '[data-a=ans][data-x=yes]'); await w(450); ck('accept', q(d, '.toast') && document.querySelectorAll('[data-variant=driver] .ak').length == 2); c(d, '[data-a=ans][data-x=no]'); await w(450); c(d, '[data-a=ans][data-x=no]'); await w(450); ck('all answered', /All answered/.test(q(d, '.es').textContent));
    c(d, '[data-o=dr][data-x=none]'); ck('no trip', !q(d, '.note') && /Riders will show up/.test(q(d, '.es').textContent)); c(d, '[data-o=dr][data-x=soon]'); c(d, '[data-o=gps][data-x=off]'); c(d, '[data-a=start]'); ck('start blocked without location', !q(d, '.ph').classList.contains('road2') && q(d, '.gps')); c(d, '.gps button'); c(d, '[data-a=start]'); ck('start opens road', q(d, '.ph').classList.contains('road2')); c(d, '[data-a=leave]'); ck('leave', !q(d, '.ph').classList.contains('road2'));
    // on the road
    c(o, '[data-a=arrive]'); await w(2500); ck('code asked', q(o, '.kp')); const type = async s => { for (const x of s) c(o, `[data-a=key][data-n="${x}"]`); await w(400); };
    await type('0000'); ck('wrong code', /4 tries left/.test(q(o, '.msg').textContent)); await type('4721'); ck('Amina on board', /1 of 2/.test(q(o, '.cab').textContent)); await w(2400);
    c(o, '[data-a=arrive]'); await w(2500); await type('1234'); await w(2400); ck('both on board', /2 of 2/.test(q(o, '.cab').textContent)); c(o, '[data-o=gps][data-x=off]'); ck('location off blocks', q(o, '.blk .cta')); c(o, '.blk .cta'); ck('unblocked', !q(o, '.blk .cta')); c(o, '[data-a=arrive]'); await w(2500); ck('finished', /made it to Lokoja/.test(q(o, '.fin').textContent)); c(o, '[data-a=again]'); ck('replay', /Amina/.test(q(o, '.tp').textContent));
    for (const k of [r, d]) ck(k + ' width', q(k, '.scr').scrollWidth <= q(k, '.scr').clientWidth);
    document.getElementById('fba').click(); q(o, '.tp').click(); document.getElementById('fbt').value = 'x'; document.getElementById('fbs').click(); ck('comment', !document.getElementById('fbl').hidden);
    ck('images', [...document.images].every(i => i.naturalWidth)); ck('page width', document.documentElement.scrollWidth <= innerWidth);
  } catch (e) { R.push('ERR ' + e); }
  document.body.innerHTML = '<pre id=res>' + R.join('\n') + '</pre>';
})();
