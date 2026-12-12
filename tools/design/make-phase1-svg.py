#!/usr/bin/env python3
"""Draws the Phase 1 objects as one SVG sheet, straight from the Kotlin source: the icon path strings are read out of AeroIcons.kt, the
tokens from Theme.kt, and the starfield uses the same seed and counts as Starfield.kt. Run from the repo root:
    python3 tools/design/make-phase1-svg.py > docs/design/phase1-objects.svg
"""
import math, re, sys

R = 'engine/render/src/main/kotlin/app/arcskip/engine/render/'
theme = open(R + 'design/Theme.kt').read()
icons_src = open(R + 'design/AeroIcons.kt').read()

def tok(name):
    m = re.search(r'const val %s = 0x([0-9A-Fa-f]{8})' % name, theme)
    v = m.group(1)
    return '#' + v[2:], int(v[:2], 16) / 255.0   # colour, alpha

def num(name):
    return float(re.search(r'const val %s = ([0-9.]+)f?' % name, theme).group(1))

INK, _ = tok('INK'); SEC, _ = tok('SECONDARY'); ACC, _ = tok('ACCENT'); GOLD, _ = tok('GOLD')
RED, _ = tok('HAZARD_RED'); AMB, _ = tok('HAZARD_AMBER'); IND, _ = tok('HAZARD_INDIGO')
SLATE, _ = tok('SLATE'); LIFT, _ = tok('SLATE_LIFT'); VC, _ = tok('VOID_CENTRE'); VE, _ = tok('VOID_EDGE')
data_block = icons_src[icons_src.index('val DATA = arrayOf('):]
ICON_DATA = re.findall(r'^\s*"([^"]+)",$', data_block, re.M)
names_m = re.search(r'val NAMES = arrayOf\(([^)]*)\)', icons_src)
ICON_NAMES = re.findall(r'"([^"]+)"', names_m.group(1))
assert len(ICON_DATA) == len(ICON_NAMES) == 17

def mix(a, b, t):
    pa = [int(a[i:i+2], 16) for i in (1, 3, 5)]; pb = [int(b[i:i+2], 16) for i in (1, 3, 5)]
    return '#%02X%02X%02X' % tuple(int(x + (y - x) * t) for x, y in zip(pa, pb))

out = []
def w(s): out.append(s)
W, H = 1240, 1900
w('<svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d" viewBox="0 0 %d %d" font-family="Inter, Helvetica, Arial, sans-serif">' % (W, H, W, H))
w('<defs>')
w('<radialGradient id="void" gradientUnits="userSpaceOnUse" cx="620" cy="%d" r="1100"><stop offset="0" stop-color="%s"/><stop offset="1" stop-color="%s"/></radialGradient>' % (H * 0.35, VC, VE))
w('<radialGradient id="body" cx="-0.35" cy="-0.35" r="1.5" gradientUnits="userSpaceOnUse"><stop offset="0" stop-color="%s"/><stop offset="0.5" stop-color="%s"/><stop offset="1" stop-color="%s"/></radialGradient>' % (LIFT, SLATE, VE))
for nm, col in (('rimB', ACC), ('rimG', GOLD)):
    w('<linearGradient id="%s" x1="-0.7071" y1="-0.7071" x2="0.7071" y2="0.7071" gradientUnits="userSpaceOnUse"><stop offset="0" stop-color="%s" stop-opacity="1"/><stop offset="0.75" stop-color="%s" stop-opacity="0"/></linearGradient>' % (nm, col, col))
w('</defs>')
w('<rect width="%d" height="%d" fill="url(#void)"/>' % (W, H))

def label(x, y, text, size=13, fill=SEC, anchor='start', spacing=1.6):
    w('<text x="%g" y="%g" font-size="%g" fill="%s" text-anchor="%s" letter-spacing="%g" font-weight="500">%s</text>' % (x, y, size, fill, anchor, spacing, text))
def hair(x1, y1, x2, y2, op=0.10):
    w('<line x1="%g" y1="%g" x2="%g" y2="%g" stroke="#FFFFFF" stroke-opacity="%g" stroke-width="1"/>' % (x1, y1, x2, y2, op))
def section(y, title):
    label(60, y, title.upper(), 12, SEC, spacing=2.4)
    hair(60, y + 12, W - 60, y + 12)

label(60, 64, 'ARCSKIP  /  PHASE 1  /  DESIGN SYSTEM + WORLD OBJECTS', 15, INK, spacing=3)
label(60, 90, 'Minimalist Aerospace Instrument. Drawn from Theme.kt, AeroIcons.kt and Starfield.kt, so it matches the Kotlin.', 12, SEC, spacing=0.3)

# ---- 1. colour tokens
section(140, '1  colour tokens')
sw = [('VOID', VC), ('VOID EDGE', VE), ('SLATE', SLATE), ('SLATE LIFT', LIFT), ('INK', INK), ('SECONDARY', SEC), ('ACCENT', ACC), ('GOLD', GOLD), ('HAZARD RED', RED), ('HAZARD AMBER', AMB), ('HAZARD INDIGO', IND)]
for i, (n, c) in enumerate(sw):
    x = 60 + i * 105
    w('<rect x="%g" y="170" width="90" height="54" rx="10" fill="%s" stroke="#FFFFFF" stroke-opacity="0.12"/>' % (x, c))
    label(x, 244, n, 9.5, SEC, spacing=1.2); label(x, 258, c, 9.5, '#64748B', spacing=0.8)

# ---- 2. starfield (same LCG as Starfield.kt)
section(310, '2  void and three star layers   (70 / 35 / 12 stars, 0.8 / 1.3 / 1.8 dp, alpha 0.25 / 0.50 / 0.80, follow 12 / 30 / 55 %)')
counts = [70, 35, 12]; rad = [0.8, 1.3, 1.8]; alph = [0.25, 0.50, 0.80]; par = [0.12, 0.30, 0.55]
s = 0x2545F491
def nxt():
    global s
    s = (s * 1664525 + 1013904223) & 0xFFFFFFFF
    return ((s >> 8) & 0xFFFF) / 65536.0
stars = []
for layer in range(3):
    for _ in range(counts[layer]):
        a = nxt(); b = nxt(); lean = (0.25 + 0.25 * nxt()) if nxt() < 0.3 else 0.04 * nxt()
        # the Kotlin draws next() for the lean test and then again for the value; keep the same order
        stars.append((layer, a, b, lean))
pw, ph = 260, 420
for p in range(4):
    x0 = 60 + p * (pw + 40)
    w('<g transform="translate(%d,340)"><clipPath id="sc%d"><rect width="%d" height="%d" rx="14"/></clipPath>' % (x0, p, pw, ph))
    w('<g clip-path="url(#sc%d)"><rect width="%d" height="%d" fill="url(#void)" transform="translate(%d,-340)"/>' % (p, pw, ph, -x0 + 0))
    w('<radialGradient id="pv%d" gradientUnits="userSpaceOnUse" cx="%g" cy="%g" r="%g"><stop offset="0" stop-color="%s"/><stop offset="1" stop-color="%s"/></radialGradient>' % (p, pw / 2, ph * 0.35, max(pw, ph) * 0.8, VC, VE))
    w('<rect width="%d" height="%d" fill="url(#pv%d)"/>' % (pw, ph, p))
    for (layer, a, b, lean) in stars:
        if p < 3 and layer != p: continue
        col = mix(INK, ACC, lean)
        w('<circle cx="%.1f" cy="%.1f" r="%.2f" fill="%s" fill-opacity="%.2f"/>' % (b * pw, a * ph, rad[layer] * 1.6, col, alph[layer]))
    w('</g><rect width="%d" height="%d" rx="14" fill="none" stroke="#FFFFFF" stroke-opacity="0.10"/></g>' % (pw, ph))
    t = ['FAR  70  0.12x', 'MID  35  0.30x', 'NEAR  12  0.55x', 'ALL THREE'][p]
    label(x0, 780, t, 10.5, SEC, spacing=1.6)

# ---- 3. planets, rings
section(830, '3  rim-lit planets and rings')
def planet(cx, cy, r, alpha=1.0, gold=False):
    rim = 'rimG' if gold else 'rimB'
    wd = 1.5 * 2
    w('<g transform="translate(%g,%g) scale(%g)" opacity="%g"><circle r="1" fill="url(#body)"/><circle r="%g" fill="none" stroke="url(#%s)" stroke-width="%g"/></g>' % (cx, cy, r, alpha, 1 - wd / r / 2, rim, wd / r))
planet(150, 960, 62); label(150, 1066, 'PLANET  r 62', 10.5, SEC, 'middle')
planet(300, 960, 34); label(300, 1066, 'r 34', 10.5, SEC, 'middle')
# non-host orbit ring, fever ring
for i, (col, op, nm) in enumerate(((ACC, 0.20, 'ORBIT RING 1dp  accent 0.20'), (GOLD, 0.30, 'FEVER  gold 0.30'))):
    cx = 460 + i * 190
    planet(cx, 960, 26)
    w('<circle cx="%g" cy="960" r="78" fill="none" stroke="%s" stroke-opacity="%g" stroke-width="2"/>' % (cx, col, op))
    for k in range(8):
        a = k / 8 * 2 * math.pi
        w('<circle cx="%.1f" cy="%.1f" r="2.2" fill="%s" fill-opacity="0.6"/>' % (cx + 78 * math.cos(a), 960 + 78 * math.sin(a), SEC))
    label(cx, 1066, nm, 10, SEC, 'middle', 1.0)
# host ring states
for i, (left, nm) in enumerate(((1.0, 'HOST  fresh'), (0.55, 'closing'), (0.12, 'about to hit core'))):
    cx = 870 + i * 120
    red = max(0, min(1, 1 - left * 1.6)); amb = max(0, min(1, 1 - left * 0.9))
    col = mix(mix(ACC, AMB, amb), RED, red)
    planet(cx, 960, 20)
    rr = 36 + 40 * left
    w('<circle cx="%g" cy="960" r="%g" fill="none" stroke="%s" stroke-opacity="0.10" stroke-width="10"/><circle cx="%g" cy="960" r="%g" fill="none" stroke="%s" stroke-opacity="0.95" stroke-width="3"/>' % (cx, rr, col, cx, rr, col))
    label(cx, 1066, nm, 9.5, SEC, 'middle', 0.8)

# ---- 4. BEST marker, sweet arc, ghosts
section(1110, '4  BEST marker, sweet spot, ghost planets')
w('<g transform="translate(0,40)">')
cx, cy, r = 150, 1230, 34
planet(cx, cy, r)
w('<circle cx="%g" cy="%g" r="%g" fill="none" stroke="%s" stroke-opacity="0.85" stroke-width="2.4" stroke-dasharray="27.5 22"/>' % (cx, cy, r + 27.5, GOLD))
pw_, ph_ = 70, 41
w('<rect x="%g" y="%g" width="%g" height="%g" rx="%g" fill="%s" fill-opacity="0.86" stroke="%s" stroke-opacity="0.65" stroke-width="1.4"/>' % (cx - pw_ / 2, cy - r - 27.5 - 19 - ph_, pw_, ph_, ph_ / 2, SLATE, GOLD))
w('<text x="%g" y="%g" font-size="23" fill="%s" text-anchor="middle" letter-spacing="3.4" font-weight="500">BEST</text>' % (cx, cy - r - 27.5 - 19 - ph_ / 2 + 8, GOLD))
label(cx, 1330, 'dashes 10dp on / 8dp off, ring 10dp out', 10, SEC, 'middle', 0.6)
# sweet arc
cx = 380
planet(cx, 1230, 26)
w('<circle cx="%g" cy="1230" r="70" fill="none" stroke="%s" stroke-opacity="0.9" stroke-width="3"/>' % (cx, ACC))
def arc(cx, cy, r, a0, a1):
    x0, y0 = cx + r * math.cos(math.radians(a0)), cy + r * math.sin(math.radians(a0))
    x1, y1 = cx + r * math.cos(math.radians(a1)), cy + r * math.sin(math.radians(a1))
    return 'M%.1f %.1f A%g %g 0 0 1 %.1f %.1f' % (x0, y0, r, r, x1, y1)
w('<path d="%s" fill="none" stroke="%s" stroke-opacity="0.16" stroke-width="25" stroke-linecap="round"/>' % (arc(cx, 1230, 86, -55, -35), GOLD))
w('<path d="%s" fill="none" stroke="%s" stroke-width="8.3" stroke-linecap="round"/>' % (arc(cx, 1230, 86, -55, -35), GOLD))
label(cx, 1330, 'SWEET SPOT  20 deg, gold', 10, SEC, 'middle', 0.6)
# ghosts
for i, (age, gold, nm) in enumerate(((0.0, False, '0 ms  0.35'), (225, False, '225 ms  0.18'), (400, False, '400 ms  0.04'), (225, True, 'LEGACY  gold'))):
    cx = 560 + i * 130
    a = 0.35 * (1 - age / 450.0)
    planet(cx, 1230, 28, a, gold)
    w('<circle cx="%g" cy="1230" r="62" fill="none" stroke="%s" stroke-opacity="%.3f" stroke-width="2"/>' % (cx, GOLD if gold else ACC, a))
    label(cx, 1330, nm, 9.5, SEC, 'middle', 0.8)
label(560, 1352, 'GHOST PLANETS  fade 0.35 to 0 in a straight line over 450 ms', 10, SEC, spacing=0.6)

w('</g>')
# ---- 5. ribbon + sparks + ripple
section(1470, '5  ribbon trail, sparks, lock ripple')
w('<g transform="translate(0,70)">')
# tapered ribbon along a curve, 80 samples, same width and alpha laws as WorldRenderer.drawRibbon
N = 80
# newest (k=0) at the right, oldest at the left
pts = [(520 - 460 * (k / (N - 1)), 1510 - 55 * math.sin((k / (N - 1)) * 3.1)) for k in range(N)]
prev = None
for k in range(N):
    x, y = pts[k]
    xa, ya = pts[max(k - 1, 0)]; xb, yb = pts[min(k + 1, N - 1)]
    dx, dy = xa - xb, ya - yb; ln = math.hypot(dx, dy) or 1; dx /= ln; dy /= ln
    q = k / (N - 1); half = (0.5 + 5.0 * (1 - q) ** 2) * 0.5 * 2   # dp to px at 2x
    cur = ((x - dy * half, y + dx * half), (x + dy * half, y - dx * half))
    if prev:
        al = 0.75 * (1 - (k - 0.5) / (N - 1))
        w('<polygon points="%.1f,%.1f %.1f,%.1f %.1f,%.1f %.1f,%.1f" fill="%s" fill-opacity="%.3f"/>' % (prev[0][0], prev[0][1], prev[1][0], prev[1][1], cur[1][0], cur[1][1], cur[0][0], cur[0][1], ACC, al))
    prev = cur
w('<circle cx="520" cy="1510" r="14" fill="#E2ECFF" stroke="%s" stroke-opacity="0.8" stroke-width="2"/>' % ACC)
label(60, 1590, '80 samples  width 5.5dp to 0.5dp (squared)  alpha 0.75 to 0', 10, SEC, spacing=0.6)
# sparks
sx, sy = 700, 1505
rs = 0x1F3D5B79
def rnd():
    global rs
    rs = (rs * 1664525 + 1013904223) & 0xFFFFFFFF
    return ((rs >> 8) & 0xFFFF) / 65536.0
for k in range(14):
    ang = rnd() * 2 * math.pi; sp = 300 * (0.35 + 0.65 * rnd()) * 0.1
    x2, y2 = sx + math.cos(ang) * sp, sy + math.sin(ang) * sp
    x1, y1 = sx + math.cos(ang) * sp * 0.55, sy + math.sin(ang) * sp * 0.55
    w('<line x1="%.1f" y1="%.1f" x2="%.1f" y2="%.1f" stroke="%s" stroke-width="2.6" stroke-linecap="round" stroke-opacity="%.2f"/>' % (x1, y1, x2, y2, INK, 0.9))
label(sx, 1590, '14 SPARKS  320 ms', 10, SEC, 'middle', 0.8)
# ripple
rx0 = 900
planet(rx0, 1505, 20)
for q, op in ((0.0, 0.7), (0.5, 0.35), (0.9, 0.08)):
    w('<circle cx="%g" cy="1505" r="%.1f" fill="none" stroke="%s" stroke-opacity="%.2f" stroke-width="%.1f"/>' % (rx0, 46 * (1 + 0.5 * q), ACC, op, (3 * (1 - q) + 1)))
label(rx0, 1590, 'LOCK RIPPLE  1.5dp thinning', 10, SEC, 'middle', 0.8)

w('</g>')
# ---- 6. glass card + icons
section(1700, '6  glass card, 24dp icons at 1.5dp')
w('<g transform="translate(0,90)">')
for i, (bc, ba, nm) in enumerate(((INK, 0.10, 'DEFAULT 10 %'), (ACC, 0.55, 'ACTIVE'), (GOLD, 0.65, 'LEGACY'))):
    x = 60 + i * 200
    w('<rect x="%g" y="1645" width="180" height="80" rx="16" fill="%s" fill-opacity="0.86"/><rect x="%g" y="1645.5" width="179" height="79" rx="15.5" fill="none" stroke="%s" stroke-opacity="%g" stroke-width="1"/>' % (x, SLATE, x + 0.5, bc, ba))
    w('<line x1="%g" y1="1647.5" x2="%g" y2="1647.5" stroke="#FFFFFF" stroke-opacity="0.08" stroke-width="1"/>' % (x + 16, x + 164))
    label(x + 90, 1690, nm, 9.5, SEC, 'middle', 1.0)
for i, d in enumerate(ICON_DATA):
    x = 700 + (i % 9) * 52; y = 1648 + (i // 9) * 52
    col = GOLD if i in (10, 14) else INK
    w('<g transform="translate(%g,%g) scale(1.5)" fill="none" stroke="%s" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round"><path d="%s"/></g>' % (x - 6, y - 6, col, d))
    label(x + 12, y + 50, ICON_NAMES[i], 7.5, '#64748B', 'middle', 0.4)
w('</g>')
w('</svg>')
sys.stdout.write('\n'.join(out))
