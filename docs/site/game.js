// ArcSkip browser demo: a small version of the game's sim (core/sim-core), using its s13 numbers for sectors 1 to 5.
// Units are the game's own: a corridor 1080 wide, y up, 120 steps a second. It leaves out the Sweet Spot, drifting
// planets and every hazard but the asteroid. Nothing is sent anywhere; only the best score and today's run count are kept, in this browser.
'use strict';

const HZ = 120, DT = 1 / HZ, TAU = Math.PI * 2;
const LAUNCH = 760, MAX_SPEED = 1200, GRAVITY = 800, SOFT = 200 * 200, SPIN = 0.255, ORB_R = 14;
const SECTORS = [ // one entry per sector
  { from: 0,  min: 380, max: 460, dx: 260, r: 160, core: 56, speed: 400, time: 6.0, hazard: 0,  reverse: 0 },
  { from: 10, min: 360, max: 460, dx: 285, r: 154, core: 53, speed: 415, time: 5.6, hazard: 20, reverse: 30 },
  { from: 25, min: 320, max: 440, dx: 250, r: 148, core: 50, speed: 430, time: 5.2, hazard: 25, reverse: 30 },
  { from: 40, min: 300, max: 420, dx: 255, r: 142, core: 47, speed: 445, time: 4.8, hazard: 30, reverse: 35 },
  { from: 60, min: 290, max: 410, dx: 262, r: 137, core: 44, speed: 460, time: 4.5, hazard: 35, reverse: 40 },
];
// The demo's limits. Change these two numbers to make it longer or shorter, and the question about the demo in index.html to match.
const DEMO_SCORE = 40;  // a run ends here: the end of sector 3
const DEMO_RUNS = 5;    // runs a visitor gets each day, counted in their own browser
const GUIDED_THROWS = 4; // the first throws of a run show where to let go

// ---- the run ------------------------------------------------------------------------------------------------------
let run;
const chance = pct => Math.random() * 100 < pct;
const between = (a, b) => a + Math.random() * (b - a);
const clamp = (v, a, b) => Math.min(b, Math.max(a, v));

function sectorOf(score) {
  let s = 0;
  while (s + 1 < SECTORS.length && score >= SECTORS[s + 1].from) s++;
  return s;
}

function newRun() {
  run = { state: 'ready', score: 0, streak: 0, fever: false, throws: 0, host: 0, planets: [], rocks: [], clock: 0,
    x: 0, y: 0, vx: 0, vy: 0, spin: 0, angle: 2.4, ring: 0, flight: 0, arc: null, arcAge: 0, trail: [], why: '' };
  for (let i = 0; i < 5; i++) addPlanet();
  run.ring = run.planets[0].r;
  placeOnRing();
}

function addPlanet() {
  const s = SECTORS[sectorOf(run.score)], list = run.planets, prev = list[list.length - 1];
  let x = 540, y = 0;
  if (prev) {
    const off = prev.x - 540;
    const dir = off > 120 ? -1 : off < -120 ? 1 : chance(50) ? 1 : -1;
    x = clamp(prev.x + dir * between(s.dx * 0.35, s.dx), s.r + 40, 1040 - s.r);
    const sx = x - prev.x, far = s.max + 30;
    let sy = between(s.min, s.max);
    if (Math.hypot(sx, sy) > far) sy = Math.max(s.min, Math.sqrt(far * far - sx * sx));
    y = prev.y + sy;
    if (chance(s.hazard)) {
      run.rocks.push({ gap: list.length - 1, x: (prev.x + x) / 2 + (chance(50) ? 1 : -1) * between(90, 170), y: (prev.y + y) / 2,
        r: between(18, 32), sway: 60, rate: between(0.8, 1.4), phase: between(0, TAU), shape: between(0, TAU) });
    }
  }
  list.push({ x, y, r: s.r, core: s.core, speed: s.speed, shrink: (s.r - s.core - 4) / s.time, dir: chance(s.reverse) ? 1 : -1 });
}

const rockX = (k, clock) => k.x + Math.sin(k.phase + clock * k.rate) * k.sway;

function placeOnRing() {
  const p = run.planets[run.host];
  run.x = p.x + Math.cos(run.angle) * run.ring;
  run.y = p.y + Math.sin(run.angle) * run.ring;
}

/** The throw that letting go at [angle] would give. */
function throwFrom(p, angle, ring) {
  return { x: p.x + Math.cos(angle) * ring, y: p.y + Math.sin(angle) * ring,
    vx: -p.dir * Math.sin(angle) * LAUNCH, vy: p.dir * Math.cos(angle) * LAUNCH, spin: p.dir * p.speed / ring * SPIN };
}

/** One step of flight for [o]: the planet it left and the next four pull on it, and its spin bends the path. */
function fly(o, host) {
  for (let i = host; i <= host + 4 && i < run.planets.length; i++) {
    const p = run.planets[i], dx = p.x - o.x, dy = p.y - o.y, d2 = dx * dx + dy * dy, d = Math.sqrt(d2) || 1;
    const a = GRAVITY / (1 + d2 / SOFT) * DT;
    o.vx += a * dx / d;
    o.vy += a * dy / d;
  }
  const vx = o.vx, turn = o.spin * DT;
  o.vx -= turn * o.vy;
  o.vy += turn * vx;
  o.spin -= o.spin / 128;
  o.x += o.vx * DT;
  o.y += o.vy * DT;
  const v = Math.hypot(o.vx, o.vy);
  if (v > MAX_SPEED) { o.vx *= MAX_SPEED / v; o.vy *= MAX_SPEED / v; }
}

function landing(o, host) {
  for (let i = host + 1; i <= host + 4 && i < run.planets.length; i++) {
    const p = run.planets[i];
    if (Math.hypot(o.x - p.x, o.y - p.y) <= p.r) return i;
  }
  return -1;
}

const lost = (o, hostY) => o.x < -160 || o.x > 1240 || o.y < hostY - 700 || o.y > hostY + 1500;

/** The longest stretch of the ring from which a throw lands, as [from, to], or null. Rocks are not counted. */
function goodArc() {
  const p = run.planets[run.host], N = 90, ok = [];
  for (let k = 0; k < N; k++) {
    const o = throwFrom(p, k / N * TAU, run.ring);
    ok[k] = false;
    for (let t = 0; t < 200 && !lost(o, p.y); t++) {
      fly(o, run.host);
      if (landing(o, run.host) > 0) { ok[k] = true; break; }
    }
  }
  let best = 0, start = 0, len = 0;
  for (let k = 0; k < 2 * N; k++) {
    len = ok[k % N] ? len + 1 : 0;
    if (len > best && len <= N) { best = len; start = k - len + 1; }
  }
  return best ? [start / N * TAU, (start + best - 1) / N * TAU] : null;
}

function leap() {
  if (run.state === 'ready' && runsLeft() === 0) return;
  if (run.state === 'over') {
    if (runsLeft() === 0 || performance.now() - run.overAt < 400) return; // a late tap meant for the run that just ended
    camY = 0;
    newRun();
    refreshText();
    return;
  }
  if (run.state === 'fly') return;
  if (run.state === 'ready') useRun();
  Object.assign(run, throwFrom(run.planets[run.host], run.angle, run.ring));
  run.state = 'fly';
  run.flight = 0;
  run.throws++;
  canvas.classList.add('live');
  refreshText();
}

function land(i) {
  const skipped = i > run.host + 1, p = run.planets[i];
  if (skipped) {
    run.streak++;
    if (run.streak >= 5) run.fever = true;
  } else {
    run.streak = 0;
    run.fever = false;
  }
  run.score += (skipped ? 3 : 1) * (run.fever ? 2 : 1);
  run.host = i;
  run.angle = Math.atan2(run.y - p.y, run.x - p.x);
  run.ring = p.r;
  run.state = 'orbit';
  run.arc = null;
  run.arcAge = 0;
  while (run.planets.length < i + 5) addPlanet();
  run.rocks = run.rocks.filter(k => k.gap >= i);
  placeOnRing();
  if (run.score >= DEMO_SCORE) return end('You finished the demo!' + (runsLeft() ? ' The full game has 50 sectors.' : ''));
  refreshText();
}

function end(why) {
  run.state = 'over';
  run.why = why;
  run.overAt = performance.now();
  best = Math.max(best, run.score);
  try { localStorage.setItem('arcskip-demo-best', best); } catch { /* private mode */ }
  canvas.classList.remove('live');
  refreshText();
}

function step() {
  if (run.state === 'over') return;
  run.clock += DT;
  const p = run.planets[run.host];
  if (run.state === 'fly') {
    fly(run, run.host);
    run.flight++;
    for (const k of run.rocks) {
      if (Math.hypot(run.x - rockX(k, run.clock), run.y - k.y) <= k.r + ORB_R) return end('You hit an asteroid.');
    }
    const i = landing(run, run.host);
    if (i > 0) return land(i);
    if (run.flight > 480 || lost(run, p.y)) return end('You drifted into space.');
  } else {
    run.angle += p.dir * p.speed / run.ring * DT;
    if (run.state === 'orbit') run.ring -= p.shrink * DT; // before the first tap the ring waits
    if (run.ring <= p.core + 4) return end('The ring closed in.');
    placeOnRing();
    if (run.throws < GUIDED_THROWS && run.arcAge-- <= 0) { run.arc = goodArc(); run.arcAge = 30; }
  }
  run.trail.push(run.x, run.y);
  if (run.trail.length > 110) run.trail.splice(0, 2);
}

// ---- the page around it --------------------------------------------------------------------------------------------
const canvas = document.getElementById('game'), ctx = canvas.getContext('2d');
const scoreText = document.getElementById('score'), statusText = document.getElementById('status'), hint = document.getElementById('hint');
let best = 0;
try { best = Number(localStorage.getItem('arcskip-demo-best')) || 0; } catch { /* private mode */ }

// Runs used today, as "<local date> <count>". A new day starts again at zero.
let used = '';
try { used = localStorage.getItem('arcskip-demo-runs') || ''; } catch { /* private mode */ }
function runsLeft() {
  const [day, count] = used.split(' ');
  return day === new Date().toDateString().replaceAll(' ', '-') ? Math.max(0, DEMO_RUNS - (Number(count) || 0)) : DEMO_RUNS;
}
function useRun() {
  used = new Date().toDateString().replaceAll(' ', '-') + ' ' + (DEMO_RUNS - runsLeft() + 1);
  try { localStorage.setItem('arcskip-demo-runs', used); } catch { /* private mode */ }
}
const runsText = n => n + (n === 1 ? ' demo run' : ' demo runs') + ' left today.';
const NO_RUNS = 'That was your last demo run today. The full game is coming to Google Play.';

function refreshText() {
  scoreText.textContent = run.score;
  statusText.textContent = run.fever ? 'Fever ×2' : 'Sector ' + (sectorOf(run.score) + 1) + (run.state === 'ready' && best ? ', best ' + best : '');
  statusText.className = run.fever ? 'fever' : '';
  hint.hidden = run.state === 'fly' || run.state === 'orbit';
  const left = runsLeft();
  if (run.state === 'ready') hint.textContent = left ? 'Tap to leap. ' + runsText(left) : 'No demo runs left today. The full game is coming to Google Play.';
  if (run.state === 'over') hint.textContent = run.why + ' ' + (left ? 'Tap to fly again. ' + runsText(left) : NO_RUNS);
}

// ---- orbs ------------------------------------------------------------------------------------------------------------
const circle = (g, x, y, r) => { g.beginPath(); g.arc(x, y, r, 0, TAU); };
function ball(g, r, light, dark) {
  const f = g.createRadialGradient(-r * 0.35, -r * 0.35, r * 0.1, 0, 0, r);
  f.addColorStop(0, '#fff');
  f.addColorStop(0.35, light);
  f.addColorStop(1, dark);
  circle(g, 0, 0, r);
  g.fillStyle = f;
  g.fill();
}
/** Each orb is drawn around (0, 0) with radius r, heading along +x. t is in seconds. */
const ORBS = [
  { name: 'Silver', glow: '#7dd3fc', draw: (g, r) => ball(g, r, '#dde6ff', '#7d879f') },
  { name: 'Glowing Firewall', glow: '#f97316', draw(g, r, t) {
    g.fillStyle = '#ef4444';
    g.beginPath();
    for (let i = 0; i < 28; i++) {
      const a = i / 28 * TAU + t, q = i % 2 ? r : r * 1.5;
      g.lineTo(Math.cos(a) * q, Math.sin(a) * q);
    }
    g.fill();
    ball(g, r * 1.05, '#ffd9a0', '#f97316');
  } },
  { name: 'Valkyrie Interceptor', glow: '#38bdf8', draw(g, r) {
    const shape = (fill, pts) => { g.beginPath(); pts.forEach(p => g.lineTo(p[0] * r, p[1] * r)); g.closePath(); g.fillStyle = fill; g.fill(); };
    shape('#38bdf8', [[-1.2, 0.35], [-2, 0], [-1.2, -0.35]]);
    shape('#b8c4d6', [[0.5, 0], [-0.9, 1.5], [-1.3, 1.4], [-1, 0], [-1.3, -1.4], [-0.9, -1.5]]);
    shape('#eef3fa', [[2.1, 0], [0.3, 0.45], [-1.3, 0.4], [-1.3, -0.4], [0.3, -0.45]]);
    shape('#0ea5e9', [[1, 0], [0.2, 0.24], [-0.2, 0], [0.2, -0.24]]);
  } },
  { name: 'Quantum Prism', glow: '#818cf8', draw(g, r, t) {
    g.lineWidth = r * 0.16;
    ['#38bdf8', '#818cf8'].forEach((c, i) => { g.strokeStyle = c; g.beginPath(); g.ellipse(0, 0, r * 1.7, r * 0.6, t * 0.8 + i * 0.5, 0, TAU); g.stroke(); });
    g.fillStyle = '#1b1f4d';
    g.strokeStyle = '#c7d2fe';
    g.beginPath();
    [[0, -1.25], [1, 0], [0, 1.25], [-1, 0]].forEach(p => g.lineTo(p[0] * r, p[1] * r));
    g.closePath();
    g.fill();
    g.moveTo(-r, 0); g.lineTo(r, 0); g.moveTo(0, -r * 1.25); g.lineTo(0, r * 1.25);
    g.stroke();
  } },
  { name: 'Neutron Star', glow: '#67e8f9', draw(g, r, t) {
    g.save();
    g.rotate(t * 1.5);
    g.strokeStyle = '#38bdf8';
    g.lineWidth = r * 0.22;
    g.lineCap = 'round';
    g.beginPath();
    g.moveTo(-r * 2.3, 0); g.lineTo(-r * 1.2, 0); g.moveTo(r * 1.2, 0); g.lineTo(r * 2.3, 0);
    g.stroke();
    g.beginPath(); g.arc(0, 0, r * 1.5, 0.4, 1.9); g.stroke();
    g.beginPath(); g.arc(0, 0, r * 1.5, 3.5, 5); g.stroke();
    g.restore();
    ball(g, r * 0.95, '#f0fbff', '#a5e3f7');
  } },
  { name: 'Solar Eclipse', glow: '#e5c17b', draw(g, r) {
    g.strokeStyle = '#e5c17b';
    g.lineWidth = r * 0.2;
    g.fillStyle = '#000';
    circle(g, 0, 0, r * 1.05); g.fill(); g.stroke();
    g.beginPath(); g.ellipse(0, 0, r * 1.9, r * 0.6, -0.35, -0.5, Math.PI + 0.5); g.stroke();
  } },
];
let orb = ORBS[0];

ORBS.forEach((o, i) => {
  const b = document.createElement('button'), c = document.createElement('canvas'), g = c.getContext('2d');
  b.type = 'button';
  b.setAttribute('aria-pressed', i === 0);
  c.width = c.height = 144;
  g.translate(72, 72);
  g.rotate(-0.6);
  o.draw(g, 26, 0.4);
  b.append(c, o.name);
  b.addEventListener('click', () => {
    orb = o;
    for (const x of b.parentNode.children) x.setAttribute('aria-pressed', x === b);
    draw();
  });
  document.getElementById('pick').append(b);
});

// ---- drawing -----------------------------------------------------------------------------------------------------------
let W = 0, H = 0, scale = 1, centre = 0, camY = 0;
const stars = Array.from({ length: 170 }, () => ({ x: Math.random(), y: Math.random(), r: Math.random() ** 3 * 1.5 + 0.5, far: between(0.05, 0.3), blue: chance(25) }));

function resize() {
  const ratio = Math.min(devicePixelRatio || 1, 2);
  W = canvas.clientWidth;
  H = canvas.clientHeight;
  canvas.width = W * ratio;
  canvas.height = H * ratio;
  ctx.setTransform(ratio, 0, 0, ratio, 0, 0);
  scale = Math.min(W / 1000, H / 1220);
  centre = matchMedia('(max-width:860px)').matches ? W / 2 : W * 0.68;
  draw();
}

const sx = x => centre + (x - 540) * scale;
const sy = y => H * 0.74 - (y - camY) * scale;

function draw() {
  const g = ctx, t = run.clock;
  g.clearRect(0, 0, W, H);
  const sky = g.createRadialGradient(centre, H * 0.6, 0, centre, H * 0.6, Math.max(W, H) * 0.7);
  sky.addColorStop(0, '#10264a');
  sky.addColorStop(1, '#060b18');
  g.fillStyle = sky;
  g.fillRect(0, 0, W, H);
  for (const s of stars) {
    g.globalAlpha = 0.35 + s.far * 2;
    g.fillStyle = s.blue ? '#7dd3fc' : '#e2e8f0';
    circle(g, s.x * W, (s.y * H + camY * scale * s.far) % H, s.r);
    g.fill();
  }
  g.globalAlpha = 1;

  run.planets.forEach((p, i) => {
    if (i < run.host - 1 || p.y > camY + 1700) return;
    const x = sx(p.x), y = sy(p.y), c = p.core * scale, host = i === run.host;
    const past = i < run.host;
    g.globalAlpha = past ? 0.35 : 1;
    const f = g.createRadialGradient(x - c * 0.4, y - c * 0.4, c * 0.1, x, y, c);
    f.addColorStop(0, '#35558c');
    f.addColorStop(0.6, '#1d2650');
    f.addColorStop(1, '#0a0e20');
    circle(g, x, y, c);
    g.fillStyle = f;
    g.fill();
    g.beginPath();
    g.arc(x, y, c, 2.7, 5.6);
    g.strokeStyle = '#38bdf8';
    g.lineWidth = 2.5;
    g.stroke();
    if (past) return;
    const r = (host ? run.ring : p.r) * scale;
    const closing = host ? clamp((run.ring - p.core) / (p.r - p.core), 0, 1) : 1;
    circle(g, x, y, r);
    g.lineWidth = host ? 3.5 : 1.5;
    g.strokeStyle = !host ? 'rgba(186,214,245,.5)' : run.fever ? '#e5c17b' : closing < 0.35 ? '#ef4444' : '#67e8f9';
    g.stroke();
    if (host && run.state !== 'fly' && run.throws < GUIDED_THROWS && run.arc) {
      g.beginPath();
      g.arc(x, y, r, -run.arc[1], -run.arc[0]);
      g.strokeStyle = '#ffd27a';
      g.lineWidth = 9;
      g.lineCap = 'round';
      g.stroke();
    }
  });
  g.globalAlpha = 1;

  for (const k of run.rocks) {
    const x = sx(rockX(k, t)), y = sy(k.y), r = k.r * scale;
    g.beginPath();
    for (let i = 0; i < 7; i++) {
      const a = k.shape + t * 0.4 + i / 7 * TAU, q = r * (i % 2 ? 0.86 : 1.08);
      g.lineTo(x + Math.cos(a) * q, y + Math.sin(a) * q);
    }
    g.closePath();
    g.fillStyle = '#2a1220';
    g.fill();
    g.strokeStyle = '#ef4444';
    g.lineWidth = 2.5;
    g.stroke();
  }

  const n = run.trail.length;
  g.fillStyle = run.fever ? '#ff7a3d' : orb.glow;
  for (let i = 0; i < n; i += 2) {
    const q = i / n;
    g.globalAlpha = q * q * 0.5;
    circle(g, sx(run.trail[i]), sy(run.trail[i + 1]), (3 + q * 11) * scale);
    g.fill();
  }
  g.globalAlpha = 1;
  const x = sx(run.x), y = sy(run.y), halo = 70 * scale;
  const glow = g.createRadialGradient(x, y, 0, x, y, halo);
  glow.addColorStop(0, (run.fever ? '#ff7a3d' : orb.glow) + '99');
  glow.addColorStop(1, (run.fever ? '#ff7a3d' : orb.glow) + '00');
  circle(g, x, y, halo);
  g.fillStyle = glow;
  g.fill();
  const p = run.planets[run.host];
  const heading = run.state === 'fly' || run.vx ? Math.atan2(-run.vy, run.vx) : 0;
  g.save();
  g.translate(x, y);
  g.rotate(run.state === 'fly' || run.state === 'over' ? heading : -(run.angle + p.dir * Math.PI / 2));
  orb.draw(g, Math.max(18 * scale, 7), t);
  g.restore();
}

// ---- loop: runs only while the demo is on screen -----------------------------------------------------------------------
const calm = matchMedia('(prefers-reduced-motion:reduce)').matches; // then nothing moves until the first tap
let visible = false, asked = !calm, frame = 0, last = 0, debt = 0;

function tick(now) {
  frame = requestAnimationFrame(tick);
  debt += Math.min((now - last) / 1000, 0.05);
  last = now;
  while (debt >= DT) { step(); debt -= DT; }
  const p = run.planets[run.host];
  const aim = run.state === 'fly' ? Math.max(p.y, Math.min(run.y - 260, p.y + 900)) : p.y;
  camY += (aim - camY) * 0.09;
  draw();
}
function wake() {
  const on = visible && asked && !document.hidden;
  if (on && !frame) { last = performance.now(); frame = requestAnimationFrame(tick); }
  if (!on && frame) { cancelAnimationFrame(frame); frame = 0; }
}
function press() {
  if (!asked) { asked = true; wake(); return; }
  leap();
}

// A finger that is only scrolling past must not start a run, so a run starts on click and then listens to the press itself.
let pressed = false;
canvas.addEventListener('pointerdown', () => { pressed = canvas.classList.contains('live'); if (pressed) press(); });
canvas.addEventListener('click', () => { if (!pressed) press(); pressed = false; });
canvas.addEventListener('keydown', e => {
  if (e.key !== ' ' && e.key !== 'Enter') return;
  e.preventDefault();
  if (!e.repeat) press();
});
document.addEventListener('visibilitychange', wake);

newRun();
refreshText();
run.arc = goodArc();
new ResizeObserver(resize).observe(canvas);
new IntersectionObserver(es => { visible = es[es.length - 1].isIntersecting; wake(); }, { threshold: 0.2 }).observe(canvas);
