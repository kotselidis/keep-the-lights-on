// The control room: the forecast, the plan and the map. The server forecasts and keeps the books.
const $ = id => document.getElementById(id), gw = mw => (mw / 1000).toFixed(1), STATION = 500, MOST = 90, DAY = 48, BEFORE = 24, PART = 8;
const still = matchMedia('(prefers-reduced-motion: reduce)').matches;
const pounds = p => `£${(p / 1e6).toFixed(p < 1e8 ? 1 : 0)}m`;
let line, ready = false, morning, forecast, evening, plan = [0, 0, 0, 0, 0, 0], gpu = true, asked = false, again = false, playing = 0, shown = null, wishDay = '';

// the server
const ask = wish => line.readyState === 1 && line.send(JSON.stringify(wish));
function connect() {
  line = new WebSocket(`ws://${location.host}/desk`);
  line.onmessage = m => { const {kind, is} = JSON.parse(m.data); hear[kind](is); };
  line.onclose = () => { say('The demo has ended. Start it again, then reload this page.'); for (const b of document.querySelectorAll('button, input')) b.disabled = true; };
  new WebSocket(`ws://${location.host}/here`);
}
const say = text => { $('said').textContent = text; };
const make = (tag, text, name = '') => { const e = document.createElement(tag); e.textContent = text; if (name) e.className = name; return e; };
const hear = {
  hello({software, special}) {
    $('software').replaceChildren(...software.map(s => { const li = make('li', s.name); li.append(make('span', s.version)); return li; }));
    $('days').replaceChildren(...special.map(s => { const b = make('button', s.name); b.type = 'button'; b.dataset.date = s.date; b.onclick = () => day(s.date); return b; }));
    const any = make('button', 'Any day'); any.type = 'button'; any.onclick = () => day('any'); $('days').append(any);
    ask({ask: 'load'}); day(special[0].date);
  },
  load({load, waiting}) {
    for (const one of ['cpu', 'gpu']) { $(`${one}Load`).textContent = load[one] < 0 ? '?' : `${load[one]}%`; $(`${one}Bar`).style.transform = `scaleX(${Math.max(0, load[one]) / 100})`; }
    if (waiting) say(waiting); else if (!ready) { ready = true; intro(); wish(); }
  },
  morning(is) {
    morning = is; forecast = evening = shown = null; playing = 0; plan = [...is.yesterday];
    for (const [id, v] of [['warmer', 0], ['wind', 1], ['sun', 1]]) $(id).value = v;
    $('title').textContent = is.title; $('result').hidden = true; $('weather').hidden = $('quick').hidden = $('hint').hidden = false; $('now').hidden = true;
    for (const b of $('days').children) b.setAttribute('aria-pressed', b.dataset.date === is.date);
    $('go').textContent = 'Start the day'; outputs(); lock(); draw(); if (ready) { intro(); wish(); }
  },
  forecast(is) {
    asked = false;
    if (morning && is.date === morning.date) { shown = forecast?.ahead; forecast = is; since = performance.now(); $('took').textContent = `Forecast in ${is.ahead.millis < 1000 ? `${Math.round(is.ahead.millis)} ms` : `${(is.ahead.millis / 1000).toFixed(1)} s`} on the ${is.ahead.gpu ? 'GPU' : 'CPU'}`; }
    lock(); if (again) { again = false; wish(); } requestAnimationFrame(bend);
  },
  evening(is) { evening = is; playing = performance.now(); $('now').hidden = false; order = regionsInOrder(is.date); lock(); requestAnimationFrame(play); },
  sorry(text) { asked = false; busy = false; say(text); lock(); },
};
setInterval(() => ask({ask: 'load'}), 1000);
let busy = false, since = 0;
const day = date => { if (busy) return; ask({ask: 'day', date}); };
const intro = () => say('You run the power grid. Decide tonight how many stations to start for each part of tomorrow.');

/** One question at a time: what changed meanwhile is asked when the answer is here. */
function wish() {
  if (!ready || !morning || evening) return;
  if (asked) { again = true; return; }
  asked = true; $('took').textContent = 'Forecasting…';
  ask({ask: 'forecast', date: morning.date, warmer: +$('warmer').value, wind: +$('wind').value, sun: +$('sun').value, gpu});
}
function lock() {
  const off = !forecast || busy || !!evening;
  for (const id of ['warmer', 'wind', 'sun', 'yesterday', 'middle', 'careful']) $(id).disabled = off;
  $('go').disabled = !forecast || busy; for (const b of $('days').children) b.disabled = busy;
  for (const one of ['cpu', 'gpu']) $(one).setAttribute('aria-pressed', gpu === (one === 'gpu'));
}
function outputs() {
  const w = +$('warmer').value, mean = a => a.reduce((x, y) => x + y, 0) / a.length;
  $('warmerIs').textContent = morning ? `${(mean(morning.temperature) + w).toFixed(1)} °C${w ? ` (${w > 0 ? '+' : '−'}${Math.abs(w)})` : ''}` : '';
  $('windIs').textContent = morning ? `${Math.round(mean(morning.windspeed) * $('wind').value)} km/h${+$('wind').value !== 1 ? ` (${Math.round($('wind').value * 100)}%)` : ''}` : '';
  $('sunIs').textContent = +$('sun').value === 1 ? 'as forecast' : `${Math.round($('sun').value * 100)}%`;
}
for (const id of ['warmer', 'wind', 'sun']) $(id).oninput = () => { outputs(); wish(); };
for (const one of ['cpu', 'gpu']) $(one).onclick = () => { gpu = one === 'gpu'; lock(); wish(); };
$('yesterday').onclick = () => { plan = [...morning.yesterday]; draw(); };
$('middle').onclick = () => { plan = [...forecast.middle]; draw(); };
$('careful').onclick = () => { plan = [...forecast.careful]; draw(); };
$('go').onclick = () => {
  if (evening) return day('any');
  busy = true; lock();
  const changed = +$('warmer').value || +$('wind').value !== 1 || +$('sun').value !== 1;
  for (const [id, v] of [['warmer', 0], ['wind', 1], ['sun', 1]]) $(id).value = v;
  outputs(); say(changed ? 'The real day comes, with the weather that it had.' : 'The real day comes.');
  if (changed) { asked = true; ask({ask: 'forecast', date: morning.date, warmer: 0, wind: 1, sun: 1, gpu: true}); }
  ask({ask: 'play', date: morning.date, plan});
};

// the chart
const NS = 'http://www.w3.org/2000/svg', svg = $('chart');
const el = (tag, is, text) => { const e = document.createElementNS(NS, tag); for (const k in is) e.setAttribute(k, is[k]); if (text !== undefined) e.textContent = text; return e; };
let box, layers = {}, grabs = [], top_ = 40000;
const X = i => box.l + (i + BEFORE) * (box.w - box.l - box.r) / (DAY + BEFORE), Y = mw => box.h - box.b - mw / top_ * (box.h - box.t - box.b);
const path = (v, from = 0) => v.map((y, i) => `${i ? 'L' : 'M'}${X(i + from + .5).toFixed(1)} ${Y(y).toFixed(1)}`).join('');
const area = (a, b) => path(a) + b.map((y, i) => [y, i]).reverse().map(([y, i]) => `L${X(i + .5).toFixed(1)} ${Y(y).toFixed(1)}`).join('') + 'Z';
const can = k => morning.nuclear + plan[k] * STATION;

function frame() {
  const r = svg.getBoundingClientRect(); box = {w: r.width, h: r.height, l: 34, r: 6, t: 24, b: 24};
  svg.setAttribute('viewBox', `0 0 ${box.w} ${box.h}`); svg.replaceChildren(); layers = {}; grabs = [];
  for (const k of ['back', 'bars', 'fan', 'before', 'real', 'counts', 'grabs']) svg.append(layers[k] = el('g', {}));
  for (let k = 0; k < 6; k++) {
    const g = el('rect', {class: 'grab', fill: 'transparent', tabindex: 0, role: 'slider', 'aria-valuemin': 0, 'aria-valuemax': MOST, 'aria-label': `Stations from ${k * 4} to ${k * 4 + 4} o'clock`});
    const to = e => { const y = e.clientY - svg.getBoundingClientRect().top, mw = (box.h - box.b - y) / (box.h - box.t - box.b) * top_; set(k, Math.round((mw - morning.nuclear) / STATION)); };
    g.onpointerdown = e => { if (evening || busy) return; g.setPointerCapture(e.pointerId); to(e); }; g.onpointermove = e => { if (g.hasPointerCapture(e.pointerId)) to(e); };
    g.onkeydown = e => { const d = {ArrowUp: 1, ArrowRight: 1, ArrowDown: -1, ArrowLeft: -1, PageUp: 5, PageDown: -5}[e.key]; if (d && !evening && !busy) { e.preventDefault(); set(k, plan[k] + d); } };
    grabs.push(g); layers.grabs.append(g);
  }
}
const set = (k, n) => { plan[k] = Math.max(0, Math.min(MOST, n)); draw(); };

function draw(ahead = forecast?.ahead) {
  if (!morning) return;
  if (!box) frame();
  const all = [...morning.before, ...(ahead ? ahead.need[8] : []), ...(evening ? evening.need : []), ...morning.yesterday.map(n => morning.nuclear + n * STATION)];
  top_ = Math.max(25000, Math.ceil(Math.max(...all) * 1.12 / 5000) * 5000);
  const {back, bars, fan, before, real, counts} = layers;
  back.replaceChildren(); bars.replaceChildren(); fan.replaceChildren(); before.replaceChildren(); real.replaceChildren(); counts.replaceChildren();
  for (let y = 0; y <= top_; y += 10000) back.append(el('line', {x1: box.l, x2: box.w - box.r, y1: Y(y), y2: Y(y), stroke: 'rgb(255 255 255 / .09)'}), el('text', {x: box.l - 7, y: Y(y) + 4, 'text-anchor': 'end'}, y / 1000));
  back.append(el('text', {x: 2, y: 12}, 'GW'));
  for (let h = -8; h <= 24; h += box.w < 480 ? 8 : 4) back.append(el('text', {x: X(h * 2), y: box.h - 5, 'text-anchor': 'middle'}, `${String((h + 24) % 24).padStart(2, '0')}:00`));
  back.append(el('line', {x1: X(0), x2: X(0), y1: box.t - 8, y2: box.h - box.b, stroke: 'rgb(255 255 255 / .3)', 'stroke-dasharray': '3 4'}), el('text', {x: X(0) - 8, y: 12, 'text-anchor': 'end'}, 'today'), el('text', {x: X(0) + 8, y: 12}, 'tomorrow'));
  const w = X(PART) - X(0);
  for (let k = 0; k < 6; k++) {
    const x = X(k * PART), y = Y(Math.min(top_, can(k)));
    bars.append(el('rect', {x: x + 1.5, y, width: w - 3, height: Math.max(0, Y(0) - y), fill: 'rgb(90 169 255 / .2)'}), el('rect', {x: x + 1.5, y: y - 1.5, width: w - 3, height: 3, fill: '#5aa9ff'}));
    bars.append(el('rect', {x: x + 1.5, y: Y(morning.nuclear), width: w - 3, height: Y(0) - Y(morning.nuclear), fill: 'rgb(90 169 255 / .2)'}));
    counts.append(el('text', {class: 'count', x: x + w / 2, y: Math.max(box.t + 8, y - 8), 'text-anchor': 'middle'}, plan[k]));
    for (const [a, v] of Object.entries({x, y: box.t - 10, width: w, height: box.h - box.b - box.t + 10, 'aria-valuenow': plan[k], 'aria-valuetext': `${plan[k]} stations, ${gw(can(k))} gigawatts with nuclear power`})) grabs[k].setAttribute(a, v);
  }
  back.append(el('text', {x: X(0) - 8, y: Y(morning.nuclear / 2) + 4, 'text-anchor': 'end'}, 'nuclear, always on'));
  if (ahead) {
    for (let q = 0; q < 4; q++) fan.append(el('path', {d: area(ahead.need[q], ahead.need[8 - q]), fill: 'rgb(255 190 85 / .15)'}));
    fan.append(el('path', {d: path(ahead.need[4]), fill: 'none', stroke: '#ffbe55', 'stroke-width': 2}));
  }
  before.append(el('path', {d: path(morning.before, -BEFORE), fill: 'none', stroke: '#8d97ad', 'stroke-width': 2}));
  if (evening) reality(real);
}
/** The band moves to its new place. */
function bend() {
  if (evening || !forecast) return draw();
  const f = still || !shown ? 1 : Math.min(1, (performance.now() - since) / 140), e = f * (2 - f);
  draw(f < 1 ? {need: forecast.ahead.need.map((v, q) => v.map((y, i) => shown.need[q][i] + (y - shown.need[q][i]) * e))} : undefined);
  if (f < 1) requestAnimationFrame(bend);
}
const LASTS = still ? 1 : 16000;
const at = () => evening ? Math.min(DAY, (performance.now() - playing) / LASTS * DAY) : -1;
function reality(g) {
  const n = Math.max(1, Math.min(DAY, Math.floor(at()) + 1)), dark = evening.bills[0].outcome.dark;
  for (let i = 0; i < n; i++) if (dark[i] > 0) g.append(el('rect', {x: X(i), y: Y(evening.need[i]), width: X(i + 1) - X(i) + .5, height: Math.max(3, Y(evening.need[i] - dark[i]) - Y(evening.need[i])), fill: '#ff6a5a'}));
  g.append(el('path', {d: path(evening.need.slice(0, n)), fill: 'none', stroke: '#fff', 'stroke-width': 3, 'stroke-linejoin': 'round'}), el('circle', {cx: X(n - .5), cy: Y(evening.need[n - 1]), r: 4.5, fill: '#fff'}));
}
let last = -1;
function play() {
  if (!evening) return;
  const t = at(), i = Math.min(DAY - 1, Math.floor(t));
  if (i !== last) {
    last = i; draw();
    const you = evening.bills[0].outcome, dark = you.dark[i], stored = you.stored[i], now = $('now');
    now.className = dark ? 'dark' : ''; now.replaceChildren(`${String(i >> 1).padStart(2, '0')}:${i % 2 ? '30' : '00'}`, make('small', dark ? `${gw(dark)} GW missing` : `Battery ${Math.round(stored / 120)}%, wind ${gw(evening.wind[i])} GW, sun ${gw(evening.solar[i])} GW`));
  }
  if (t < DAY) requestAnimationFrame(play); else end();
}
function end() {
  last = -1; busy = false;
  const [you, machine, best] = evening.bills, hours = you.outcome.dark.filter(d => d > 0).length / 2;
  $('verdict').textContent = you.missing ? `Lights out somewhere for ${hours} ${hours === 1 ? 'hour' : 'hours'}` : you.cost < machine.cost - 5e4 ? 'The lights stayed on, for less than TiRex-2 would have paid' : 'The lights stayed on';
  say(you.missing ? 'Not enough power. The white line went over your bars, by more than the battery could give.' : `You paid ${pounds(you.cost - best.cost)} more than somebody who knows the day already.`);
  $('bills').replaceChildren(...evening.bills.map(b => { const tr = make('tr', ''), th = make('th', b.who); th.scope = 'row';
    tr.append(th, make('td', pounds(b.outcome.fuel + b.outcome.idle + b.outcome.starts)), make('td', b.missing ? pounds(b.outcome.darkness) : 'none', b.missing ? 'bad' : 'good'), make('td', pounds(b.cost))); return tr; }));
  $('result').hidden = false; $('weather').hidden = $('quick').hidden = $('hint').hidden = true; $('go').textContent = 'Another day'; lock(); $('go').disabled = false;
}

// the map
const map = $('map'), ctx = map.getContext('2d');
// longitude, latitude and people in thousands
const CITIES = [[-.12, 51.51, 9000], [-1.9, 52.48, 2600], [-2.24, 53.48, 2700], [-1.55, 53.8, 1800], [-4.25, 55.86, 1200], [-2.98, 53.41, 900], [-1.61, 54.97, 850], [-1.15, 52.95, 750], [-1.47, 53.38, 700], [-2.59, 51.45, 650], [-3.19, 55.95, 540], [-3.18, 51.48, 480], [-1.13, 52.64, 520], [-1.08, 50.82, 850], [-.14, 50.83, 480], [-1.51, 52.41, 370], [-1.4, 50.91, 380], [-1.23, 54.57, 380], [-2.18, 53.0, 370], [-1.88, 50.72, 470], [-.97, 51.45, 330], [-.34, 53.74, 320], [-2.7, 53.76, 310], [-4.14, 50.37, 260], [1.3, 52.63, 220], [-1.48, 52.92, 270], [-3.94, 51.62, 300], [-3, 51.59, 300], [-.76, 52.04, 240], [-.9, 52.24, 220], [.71, 51.54, 300], [-1.78, 51.56, 190], [-1.26, 51.75, 170], [.12, 52.2, 160], [-3.53, 50.72, 130], [-2.24, 51.86, 150], [-2.08, 51.9, 120], [1.16, 52.06, 150], [-.24, 52.57, 200], [-2.1, 57.15, 220], [-2.97, 56.46, 150], [-1.08, 53.96, 150], [-3.05, 53.82, 240], [.9, 51.89, 130], [.52, 51.27, 110], [-.42, 51.88, 260], [-.54, 53.23, 110], [-2.75, 52.71, 80], [-2.22, 52.19, 100], [1.08, 51.28, 60], [1.31, 51.13, 60], [.58, 50.86, 110], [-3.44, 56.4, 47], [-4.22, 57.48, 65], [-3.94, 56.12, 45], [-5.1, 56.82, 12], [-3.21, 57.65, 25], [-3.09, 58.44, 8], [-2.94, 54.89, 75], [-2.8, 54.05, 60], [-1.38, 54.91, 280], [-1.55, 54.53, 100], [-.4, 54.28, 60], [-.09, 53.56, 90], [.4, 52.75, 45], [1.73, 52.6, 70], [1.75, 52.48, 70], [-3.61, 55.07, 40], [-4.63, 55.46, 47], [-4.5, 55.61, 48], [-2.0, 55.77, 13], [-4.08, 52.41, 16], [-4.13, 53.23, 18], [-4.63, 53.31, 12], [-3.0, 53.05, 65], [-4.97, 51.8, 15], [-4.31, 51.86, 16], [-5.05, 50.26, 20], [-5.54, 50.12, 21], [-5.08, 50.15, 23], [-3.52, 50.46, 130], [-4.06, 51.08, 30], [-3.1, 51.02, 65], [-2.64, 50.94, 45], [-2.45, 50.61, 55], [-1.8, 51.07, 45], [-1.31, 51.06, 45], [-1.09, 51.27, 110], [-.57, 51.24, 80], [-.19, 51.11, 110], [-6.39, 58.21, 7], [-2.96, 58.98, 9], [-1.14, 60.15, 7], [-5.72, 57.28, 2], [-4.72, 57.33, 3], [-1.78, 57.5, 19]];
const REGIONS = [[-3.9, 50.6], [-3.6, 51.9], [-1.4, 51.0], [-.1, 51.5], [.9, 51.4], [.6, 52.5], [-1.9, 52.5], [-1.0, 53.0], [-2.6, 53.5], [-1.3, 53.9], [-1.8, 54.9], [-4.0, 55.8], [-3.6, 57.3]];
const nearest = (x, y) => REGIONS.map(([a, b], i) => [Math.hypot((a - x) * .58, b - y), i]).sort((a, b) => a[0] - b[0])[0][1];
let coast = [], order = REGIONS.map((_, i) => i), glows = [], outline, size = {}, level = REGIONS.map(() => 0), wisps = [];
let seed = 7; const chance = () => (seed = seed * 16807 % 2147483647) / 2147483647;
function regionsInOrder(date) { seed = [...date].reduce((h, c) => (h * 31 + c.charCodeAt()) % 2147483647, 7) || 7; chance(); return REGIONS.map((_, i) => [chance(), i]).sort((a, b) => a[0] - b[0]).map(r => r[1]); }
const MX = lon => size.x + (lon + 7.8) * size.s * .572, MY = lat => size.y + (59.6 - lat) * size.s;
function inside(x, y) { let odd = false; for (const p of coast) for (let i = 0, j = p.length - 1; i < p.length; j = i++) if (p[i][1] > y !== p[j][1] > y && x < (p[j][0] - p[i][0]) * (y - p[i][1]) / (p[j][1] - p[i][1]) + p[i][0]) odd = !odd; return odd; }
let lights = [];
function sow() {
  seed = 7; const normal = () => Math.sqrt(-2 * Math.log(chance() + 1e-9)) * Math.cos(2 * Math.PI * chance());
  for (const [x, y, people] of CITIES) { const wide = .02 + .0033 * Math.sqrt(people), region = nearest(x, y); lights.push([x, y, 1.6 + Math.sqrt(people) / 22, region]);
    for (let i = 0; i < 6 + people / 9; i++) { const a = x + normal() * wide * 1.6, b = y + normal() * wide; if (inside(a, b)) lights.push([a, b, .5 + chance() * .9, region]); } }
  for (let i = 0; i < 9000 && lights.length < 6000; i++) { const x = -5.6 + chance() * 7.4, y = 50 + chance() * 6.3; if (inside(x, y) && chance() < (y < 54 ? .8 : .3)) lights.push([x, y, .35 + chance() * .5, nearest(x, y)]); }
}
function paint() { // once for each size
  const px = Math.min(2, devicePixelRatio), w = map.clientWidth, h = map.clientHeight; map.width = w * px; map.height = h * px;
  const pad = 104, low = w > 500 || h > 600 ? 84 : 16, s = Math.min((h - pad - low) / 9.8, (w - 10) / (9.8 * .572)); size = {w, h, px, s, x: (w - 9.8 * .572 * s) / 2, y: pad + Math.max(0, (h - pad - low - 9.8 * s) / 2)};
  outline = new Path2D(); for (const p of coast) { p.forEach(([x, y], i) => i ? outline.lineTo(MX(x), MY(y)) : outline.moveTo(MX(x), MY(y))); outline.closePath(); }
  glows = REGIONS.map((_, r) => ['#ffc466', '#ff5a48'].map(colour => { const c = document.createElement('canvas'); c.width = map.width; c.height = map.height; const g = c.getContext('2d'); g.scale(px, px); g.globalCompositeOperation = 'lighter';
    for (const [x, y, big, region] of lights) if (region === r) { const a = MX(x), b = MY(y), k = Math.max(.6, s / 85), out = colour === '#ff5a48';
      if (out) { if (big < 1.7) continue; g.globalAlpha = .55; g.fillStyle = colour; g.beginPath(); g.arc(a, b, 1.6 * k, 0, 7); g.fill(); continue; }
      if (big > 1.55) { const R = big * 9 * k, f = g.createRadialGradient(a, b, 0, a, b, R); f.addColorStop(0, 'rgb(255 190 90 / .5)'); f.addColorStop(.3, 'rgb(255 160 60 / .16)'); f.addColorStop(1, 'rgb(255 140 40 / 0)'); g.globalAlpha = 1; g.fillStyle = f; g.fillRect(a - R, b - R, 2 * R, 2 * R); }
      g.globalAlpha = Math.min(1, .3 + big * .45); g.fillStyle = colour; g.beginPath(); g.arc(a, b, Math.min(1.5, .5 + big * .4) * k, 0, 7); g.fill(); }
    return c; }));
  wisps = Array.from({length: 90}, () => ({x: Math.random() * w, y: Math.random() * h, v: .6 + Math.random() * .8}));
}
let clock = performance.now();
function look(t) {
  const dt = Math.min(.1, (t - clock) / 1000); clock = t;
  if (map.clientWidth !== size.w || map.clientHeight !== size.h) paint();
  const live = evening && busy, i = live ? Math.min(DAY - 1, Math.max(0, Math.floor(at()))) : 0, max = evening ? Math.max(...evening.solar, 1) : 1, day = live ? Math.min(1, evening.solar[i] / max * 1.3) * Math.min(1, max / 6000 + .35) : 0;
  const dark = evening ? evening.bills[0].outcome.dark[live ? i : 0] : 0, off = live && dark ? Math.max(1, Math.ceil(dark / evening.demand[i] * REGIONS.length)) : 0, gone = new Set(order.slice(0, off));
  const wind = live ? evening.wind[i] / 20000 : forecast ? forecast.ahead.wind.reduce((a, b) => a + b, 0) / DAY / 20000 : .3;
  ctx.setTransform(size.px, 0, 0, size.px, 0, 0); ctx.globalCompositeOperation = 'source-over'; ctx.globalAlpha = 1; ctx.fillStyle = '#060912'; ctx.fillRect(0, 0, size.w, size.h);
  const mix = (a, b) => a.map((v, k) => Math.round(v + (b[k] - v) * day));
  ctx.fillStyle = `rgb(${mix([18, 26, 44], [58, 84, 92])})`; ctx.fill(outline); ctx.strokeStyle = `rgb(${mix([52, 68, 100], [130, 160, 170])})`; ctx.lineWidth = 1; ctx.stroke(outline);
  ctx.setTransform(1, 0, 0, 1, 0, 0); ctx.globalCompositeOperation = 'lighter';
  REGIONS.forEach((_, r) => { const want = gone.has(r) ? 0 : 1; level[r] += (want - level[r]) * (still ? 1 : Math.min(1, dt * (want ? 2.5 : 14))); ctx.globalAlpha = level[r] * (1 - .62 * day); if (glows[r]) ctx.drawImage(glows[r][0], 0, 0); if (gone.has(r)) { ctx.globalAlpha = 1 - level[r]; ctx.drawImage(glows[r][1], 0, 0); } });
  if (!still) { ctx.setTransform(size.px, 0, 0, size.px, 0, 0); ctx.strokeStyle = '#a9c8ff'; ctx.lineWidth = 1; ctx.globalAlpha = .1 + Math.min(.22, wind * .3); ctx.beginPath();
    for (const p of wisps) { const v = p.v * (12 + 230 * wind); p.x += v * dt; p.y -= v * dt * .22; if (p.x > size.w + 40) { p.x = -40; p.y = Math.random() * size.h * 1.2; } ctx.moveTo(p.x, p.y); ctx.lineTo(p.x - v * .16, p.y + v * .035); } ctx.stroke(); }
  requestAnimationFrame(look);
}
addEventListener('resize', () => { box = null; draw(); });
coast = await (await fetch('britain.json')).json(); sow(); requestAnimationFrame(look); connect();
