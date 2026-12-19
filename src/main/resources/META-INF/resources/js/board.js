// Lanco Landlords board: the SVG board, pawns, houses, dice and zoom (spec §2, §4.2, §4.6, §5.2, §5.6, §9.7).
// Plain ES module, no framework. ll-client.js calls mount() once the static board is known, render() with every
// view it shows, and animate() with each view's events before showing it. Every space is a <g data-space="N">.

import { pawnColor, PAWN_OUTLINE } from './pawn-colors.js';

const NS = 'http://www.w3.org/2000/svg';
const SPRITE = new URL('../img/pawns.svg', import.meta.url).pathname;

/** A 1000×1000 board: 130-unit corners and nine 82-unit spaces per side, inset by 1 unit (130·2 + 82·9 = 998). */
const SIZE = 1000;
const CORNER = 130;
const SIDE = 82;
const EDGE = 1;
const FAR = EDGE + CORNER + 9 * SIDE;

const INK = '#3B2F2A';
const CREAM = '#F5EFE0';
const RED = '#9B2F2F';
const GOLD = '#D9A21B';
const FONT = 'system-ui, -apple-system, "Segoe UI", Roboto, Helvetica, Arial, sans-serif';

/** Group colours, distinct for colour-blind players; the group name is printed too, so colour is never the only clue. */
const GROUPS = {
    BROWN: { color: '#8B5A2B', label: 'Brown', text: '#fff' },
    LIGHT_BLUE: { color: '#7FC8E8', label: 'Light blue', text: INK },
    PINK: { color: '#D4508C', label: 'Pink', text: '#fff' },
    ORANGE: { color: '#E8892B', label: 'Orange', text: INK },
    RED: { color: '#C62828', label: 'Red', text: '#fff' },
    YELLOW: { color: '#F2D33C', label: 'Yellow', text: INK },
    GREEN: { color: '#2E8B57', label: 'Green', text: '#fff' },
    DARK_BLUE: { color: '#1F3A93', label: 'Dark blue', text: '#fff' },
};

const OWNABLE = new Set(['STREET', 'ROUTE', 'UTILITY']);
const ROLL_MS = 800;
const STEP_MS = 300;
/**
 * The most a view's pawn walks may take together. With the 800 ms dice that caps a roll's animation at 4 s,
 * inside the server's 5-second animation allowance (Rules.ANIMATION_ALLOWANCE_SECONDS), so the owner's
 * 5 seconds to call rent are never spent watching a long walk; long walks just step faster.
 */
const WALK_BUDGET_MS = 3200;
const MAX_SCALE = 3;
const TAP_SLOP_PX = 10;
const DOUBLE_TAP_MS = 300;
/** Half a lone pawn's size in board units; crowded spaces draw their pawns smaller (see slots). */
const TOKEN_R = 24;

let svg = null;
let boardView = null;
/** Per space index: { g, dyn, info }. dyn holds what render() redraws (houses, mortgage, owner). */
let spaces = [];
let pawnLayer = null;
let dice = null;
/** Player id → token <g>. */
const tokens = new Map();
let latest = null;
let tapFn = null;
let lit = { spaces: null, mode: null };
/** Space index → buildings the player has tapped on the Build screen but not confirmed yet. */
let pendingBuildings = {};
let vb = { x: 0, y: 0, s: SIZE };

// ------------------------------------------------------------------ public API

/** Draws the board into svgParent (replacing whatever is there). Safe to call again, e.g. after a reconnect. */
export function mount(svgParent, view) {
    boardView = view;
    tokens.clear();
    vb = { x: 0, y: 0, s: SIZE };
    svg = node('svg', {
        class: 'll-board-svg', viewBox: `0 0 ${SIZE} ${SIZE}`, role: 'img', 'aria-label': 'Game board',
        'font-family': FONT,
    });
    svg.append(defs());
    svg.append(node('rect', { x: 0, y: 0, width: SIZE, height: SIZE, fill: CREAM }));
    drawCentre();
    spaces = view.spaces.map(drawSpace);
    dice = drawDiceLayer();
    pawnLayer = node('g', { class: 'll-pawns' });
    svg.append(pawnLayer);
    svgParent.replaceChildren(svg);
    setupZoom();
    applyViewBox();
    applyHighlight();
}

/** Draws pawns, houses, mortgage shading, ownership and the last roll from the view. */
export function render(view) {
    if (!svg || !view) {
        return;
    }
    latest = view;
    const pawnOf = new Map(view.players.map((p) => [p.id, p.pawn]));
    const deedAt = new Map((view.deeds || []).map((d) => [d.space, d]));
    for (const s of spaces) {
        if (s.dyn) {
            drawDeed(s, deedAt.get(s.info.index), pawnOf, pendingBuildings[s.info.index] || 0);
        }
    }
    drawPawns(view);
    const roll = Array.isArray(view.lastRoll) && view.lastRoll.length === 2 && view.lastRoll[0] > 0
        ? view.lastRoll : null;
    if (roll) {
        restDice(roll[0], roll[1], view.pendingDouble && roll[0] === roll[1]);
    } else {
        dice.layer.setAttribute('display', 'none');
    }
}

/** Plays the dice and pawn moves in these events. Resolves when they are done. */
export async function animate(events) {
    if (!svg || !Array.isArray(events)) {
        return;
    }
    const quick = document.hidden || matchMedia('(prefers-reduced-motion: reduce)').matches;
    const walked = (e, n) => e.type === 'Moved'
        && !(events[n + 1] && events[n + 1].type === 'WentToJail' && events[n + 1].player === e.player);
    const totalSteps = events.reduce((sum, e, n) => sum + (walked(e, n) ? walkSteps(e.from, e.to, e.passedStart) : 0), 0);
    const stepMs = totalSteps > 0 ? Math.min(STEP_MS, WALK_BUDGET_MS / totalSteps) : STEP_MS;
    for (let n = 0; n < events.length; n++) {
        const e = events[n];
        if (e.type === 'DiceRolled') {
            await rollDice(e.d1, e.d2, quick);
        } else if (e.type === 'Moved') {
            if (!walked(e, n) || quick) {
                moveToken(e.player, e.to, !walked(e, n));
            } else {
                await walk(e.player, e.from, e.to, e.passedStart, stepMs);
            }
        } else if (e.type === 'WentToJail') {
            moveToken(e.player, jailIndex(), true);
        }
    }
}

/** Dims every space but these, which glow; mode null clears it. */
export function highlight(spaceSet, mode) {
    lit = { spaces: mode ? new Set(spaceSet || []) : null, mode: mode || null };
    applyHighlight();
}

/** Draws these unconfirmed buildings ({space: count}) faded on top of the view's; {} clears them. */
export function showPending(bySpace) {
    pendingBuildings = bySpace || {};
    if (latest) {
        render(latest);
    }
}

/** A street group's band colour, text colour and label for property icons off the board; null for others. */
export function groupStyle(group) {
    return GROUPS[group] || null;
}

/**
 * A small SVG key (a "Get out of jail free" card), or the road sign, bulb or tap of a route or utility, for
 * property icons off the board (spec §4.3). info is a board space, or null for the key.
 */
export function smallIcon(info) {
    const svg = node('svg', { class: 'll-small-icon', width: 24, height: 24, viewBox: '-20 -20 40 40', 'aria-hidden': 'true' });
    if (!info) {
        svg.append(icon(0, 0, [
            ['circle', { cx: -8, cy: 0, r: 8, fill: GOLD }],
            ['circle', { cx: -8, cy: 0, r: 3, fill: CREAM }],
            ['path', { d: 'M0-2H17V2H15V8H11V2H8V6H4V2H0z', fill: GOLD }],
        ]));
    } else if (info.type === 'ROUTE') {
        svg.append(roadSign(0, 0));
    } else if (info.type === 'UTILITY') {
        svg.append(/water/i.test(info.name) ? tap(0, 0) : bulb(0, 0));
    }
    return svg;
}

/** fn(spaceIndex) is called when a space is tapped (not when the board is dragged or pinched). */
export function onTap(fn) {
    tapFn = fn;
}

// ------------------------------------------------------------------ geometry

/** Where space i sits: a corner's top-left, or a side tile's centre and rotation (strip towards the middle). */
function place(i) {
    const side = Math.floor(i / 10);
    const k = i % 10;
    if (k === 0) {
        return { corner: true, x: side === 0 || side === 3 ? FAR : EDGE, y: side === 0 || side === 1 ? FAR : EDGE };
    }
    const along = (k - 1) * SIDE + SIDE / 2;
    const mid = CORNER / 2;
    switch (side) {
        case 0: return { corner: false, cx: FAR - along, cy: FAR + mid, angle: 0 };
        case 1: return { corner: false, cx: EDGE + mid, cy: FAR - along, angle: 90 };
        case 2: return { corner: false, cx: EDGE + CORNER + along, cy: EDGE + mid, angle: 180 };
        default: return { corner: false, cx: FAR + mid, cy: EDGE + CORNER + along, angle: 270 };
    }
}

/** A point in tile coordinates (82×130, strip on top) or corner coordinates (130×130) → board coordinates. */
function toBoard(i, lx, ly) {
    const p = place(i);
    if (p.corner) {
        return { x: p.x + lx, y: p.y + ly };
    }
    const rad = (p.angle * Math.PI) / 180;
    const dx = lx - SIDE / 2;
    const dy = ly - CORNER / 2;
    return { x: p.cx + dx * Math.cos(rad) - dy * Math.sin(rad), y: p.cy + dx * Math.sin(rad) + dy * Math.cos(rad) };
}

function jailIndex() {
    const jail = boardView.spaces.find((s) => s.type === 'JAIL');
    return jail ? jail.index : 10;
}

/**
 * Where n pawns sit on space i, and how big each is drawn (board units across). A lone pawn is 2·TOKEN_R; a crowd
 * shrinks and spreads over the space so each pawn stays in view. Tiles are 82×130 in tile coordinates (colour band
 * on top), corners 130×130; the jail's cell is its top-right 90×90 and visitors stand on the L around it.
 */
function slots(i, inJail, n) {
    const info = boardView.spaces[i];
    const full = 2 * TOKEN_R;
    let local;
    let size;
    if (info && info.type === 'JAIL') {
        if (inJail) {
            size = n <= 1 ? 44 : n <= 4 ? 38 : 30;
            local = n <= 1 ? [[85, 40]]
                : n <= 4 ? [[64, 26], [106, 26], [64, 62], [106, 62]]
                    : [[56, 24], [85, 24], [114, 24], [56, 58], [85, 58], [114, 58]];
        } else {
            size = n <= 3 ? 36 : 30;
            local = n <= 3 ? [[20, 110], [20, 72], [58, 110]]
                : [[17, 113], [17, 81], [49, 113], [17, 49], [81, 113], [113, 113]];
        }
    } else if (i % 10 === 0) {
        size = n <= 1 ? full : n === 2 ? 44 : n <= 4 ? 40 : 34;
        local = n <= 1 ? [[65, 88]]
            : n === 2 ? [[40, 88], [90, 88]]
                : n <= 4 ? [[42, 66], [88, 66], [42, 106], [88, 106]]
                    : [[26, 74], [65, 74], [104, 74], [26, 110], [65, 110], [104, 110]];
    } else {
        size = n <= 1 ? full : n === 2 ? 40 : n <= 4 ? 36 : 30;
        local = n <= 1 ? [[41, 80]]
            : n === 2 ? [[21, 80], [61, 80]]
                : n <= 4 ? [[22, 62], [60, 62], [22, 98], [60, 98]]
                    : [[23, 50], [59, 50], [23, 80], [59, 80], [23, 110], [59, 110]];
    }
    const points = [];
    for (let j = 0; j < n; j++) {
        const [lx, ly] = local[j % local.length];
        points.push(toBoard(i, lx, ly));
    }
    return { points, size };
}

// ------------------------------------------------------------------ static drawing

function defs() {
    const d = node('defs');
    const pattern = node('pattern', {
        id: 'll-mortgage', width: 10, height: 10, patternUnits: 'userSpaceOnUse', patternTransform: 'rotate(45)',
    });
    pattern.append(node('rect', { width: 10, height: 10, fill: '#9E9E9E', 'fill-opacity': 0.55 }));
    pattern.append(node('rect', { width: 4, height: 10, fill: '#555', 'fill-opacity': 0.6 }));
    d.append(pattern);
    const shadow = node('filter', { id: 'll-pawn-shadow', x: '-30%', y: '-30%', width: '160%', height: '160%' });
    shadow.append(node('feDropShadow', { dx: 0, dy: 1.5, stdDeviation: 1.5, 'flood-color': INK, 'flood-opacity': 0.5 }));
    d.append(shadow);
    return d;
}

function drawCentre() {
    svg.append(text('Lanco Landlords', 500, 330, { size: 56, weight: 'bold', fill: RED }));
    svg.append(text('Lancaster County, PA', 500, 372, { size: 22, fill: INK }));
}

function drawSpace(info) {
    const i = info.index;
    const p = place(i);
    const g = node('g', { class: 'll-space', 'data-space': i });
    const title = node('title');
    title.textContent = info.name;
    g.append(title);
    let w = SIDE;
    let h = CORNER;
    if (p.corner) {
        w = CORNER;
        g.setAttribute('transform', `translate(${p.x} ${p.y})`);
        drawCorner(g, info);
    } else {
        g.setAttribute('transform', `translate(${p.cx} ${p.cy}) rotate(${p.angle}) translate(${-SIDE / 2} ${-CORNER / 2})`);
        drawTile(g, info);
    }
    const dyn = OWNABLE.has(info.type) ? node('g', { class: 'll-dyn' }) : null;
    if (dyn) {
        g.append(dyn);
    }
    g.append(node('rect', { class: 'll-glow', x: 2, y: 2, width: w - 4, height: h - 4, fill: 'none', stroke: GOLD, 'stroke-width': 5, visibility: 'hidden' }));
    g.append(node('rect', { class: 'll-shade', width: w, height: h, fill: INK, 'fill-opacity': 0 }));
    svg.append(g);
    return { g, dyn, info };
}

function drawTile(g, info) {
    g.append(node('rect', { width: SIDE, height: CORNER, fill: CREAM, stroke: INK, 'stroke-width': 1 }));
    const group = GROUPS[info.group];
    let nameTop = 18;
    if (info.type === 'STREET' && group) {
        g.append(node('rect', { width: SIDE, height: 26, fill: group.color, stroke: INK, 'stroke-width': 1 }));
        g.append(text(group.label, SIDE / 2, 23, { size: 8, fill: group.text, weight: 'bold' }));
        nameTop = 42;
    }
    const lines = wrap(info.name, 11);
    lines.forEach((line, n) => g.append(text(line, SIDE / 2, nameTop + n * 13, { size: 12, weight: '600', fit: 76 })));
    const iconY = nameTop + lines.length * 13 + 20;
    switch (info.type) {
        case 'ROUTE': g.append(roadSign(SIDE / 2, iconY)); break;
        case 'UTILITY': g.append(/water/i.test(info.name) ? tap(SIDE / 2, iconY) : bulb(SIDE / 2, iconY)); break;
        case 'MARKET_DAY': g.append(basket(SIDE / 2, iconY)); break;
        case 'TOWN_HALL': g.append(column(SIDE / 2, iconY)); break;
        case 'TAX': g.append(coin(SIDE / 2, iconY)); break;
        default: break;
    }
    if (info.price > 0) {
        g.append(text('$' + info.price, SIDE / 2, 108, { size: 12 }));
    }
}

function drawCorner(g, info) {
    g.append(node('rect', { width: CORNER, height: CORNER, fill: CREAM, stroke: INK, 'stroke-width': 1 }));
    switch (info.type) {
        case 'START':
            g.append(text('START', 65, 44, { size: 26, weight: 'bold', fill: RED }));
            g.append(node('path', { d: 'M100 112H36m0 0l12-10m-12 10l12 10', stroke: RED, 'stroke-width': 6, fill: 'none', 'stroke-linecap': 'round' }));
            break;
        case 'JAIL':
            g.append(node('rect', { x: 40, y: 0, width: 90, height: 90, fill: '#E8DFC9', stroke: INK, 'stroke-width': 2 }));
            for (let x = 52; x < 130; x += 16) {
                g.append(node('line', { x1: x, y1: 2, x2: x, y2: 88, stroke: INK, 'stroke-opacity': 0.3, 'stroke-width': 3 }));
            }
            g.append(text('JAIL', 85, 84, { size: 13, weight: 'bold' }));
            g.append(text('Just visiting', 85, 127, { size: 11 }));
            break;
        case 'FREE_PARKING':
            g.append(text('FREE', 65, 36, { size: 20, weight: 'bold' }));
            g.append(text('PARKING', 65, 58, { size: 18, weight: 'bold' }));
            break;
        case 'GO_TO_JAIL':
            g.append(text('GO TO', 65, 36, { size: 20, weight: 'bold' }));
            g.append(text('JAIL', 65, 60, { size: 22, weight: 'bold', fill: RED }));
            break;
        default:
            wrap(info.name, 10).forEach((line, n) => g.append(text(line, 65, 36 + n * 20, { size: 16, weight: 'bold' })));
    }
}

// Icons: our own simple drawings, about 36 units across, centred on (x, y).
function icon(x, y, parts) {
    const g = node('g', { transform: `translate(${x} ${y})`, stroke: INK, 'stroke-width': 1.5, 'stroke-linejoin': 'round' });
    for (const [tag, attrs] of parts) {
        g.append(node(tag, attrs));
    }
    return g;
}

function roadSign(x, y) {
    return icon(x, y, [
        ['rect', { x: -2, y: 4, width: 4, height: 16, fill: INK }],
        ['path', { d: 'M0-18L14-4 0 10-14-4z', fill: '#F2D33C' }],
        ['path', { d: 'M0 4V-8m0 0l-5 5m5-5l5 5', fill: 'none', 'stroke-width': 2.5 }],
    ]);
}

function bulb(x, y) {
    return icon(x, y, [
        ['path', { d: 'M-6 6C-6 0-12-3-12-9a12 12 0 0 1 24 0C12-3 6 0 6 6z', fill: '#F2D33C' }],
        ['rect', { x: -6, y: 6, width: 12, height: 8, fill: '#BDBDBD' }],
        ['path', { d: 'M-6 10H6M-3 17H3', fill: 'none' }],
    ]);
}

function tap(x, y) {
    return icon(x, y, [
        ['rect', { x: -16, y: -10, width: 22, height: 8, fill: '#9E9E9E' }],
        ['path', { d: 'M6-12H12V6H4V-2H6z', fill: '#9E9E9E' }],
        ['rect', { x: -10, y: -16, width: 10, height: 4, fill: INK }],
        ['path', { d: 'M8 10c-3 4-3 7 0 7s3-3 0-7z', fill: '#7FC8E8' }],
    ]);
}

function basket(x, y) {
    return icon(x, y, [
        ['path', { d: 'M-10-4a10 12 0 0 1 20 0', fill: 'none', 'stroke-width': 3 }],
        ['path', { d: 'M-16-4H16L11 14H-11z', fill: '#C8A165' }],
        ['path', { d: 'M-13 3H13M-6-4l-1 18M6-4l1 18M0-4v18', fill: 'none' }],
    ]);
}

function column(x, y) {
    return icon(x, y, [
        ['path', { d: 'M-16-12H16L0-20z', fill: '#E0E0E0' }],
        ['rect', { x: -14, y: -12, width: 28, height: 4, fill: '#E0E0E0' }],
        ['rect', { x: -9, y: -8, width: 18, height: 20, fill: '#F5F5F5' }],
        ['path', { d: 'M-3-8v20M3-8v20', fill: 'none' }],
        ['rect', { x: -14, y: 12, width: 28, height: 5, fill: '#E0E0E0' }],
    ]);
}

function coin(x, y) {
    const g = icon(x, y, [
        ['circle', { r: 14, fill: GOLD }],
        ['circle', { r: 10, fill: 'none' }],
    ]);
    g.append(text('$', 0, 6, { size: 16, weight: 'bold' }));
    return g;
}

// ------------------------------------------------------------------ deeds: houses, hotel, mortgage, owner

/** Draws the deed's buildings plus `extra` pending ones (faded until the build is confirmed). */
function drawDeed(s, deed, pawnOf, extra = 0) {
    s.dyn.replaceChildren();
    if (!deed) {
        return;
    }
    const total = deed.buildings + extra;
    if (total === 5) {
        s.dyn.append(faded(house(SIDE / 2 - 13, 1, 26, 18, RED, 'll-hotel'), extra > 0));
    } else {
        for (let n = 0; n < total; n++) {
            const x = SIDE / 2 - (total * 16 - 4) / 2 + n * 16;
            s.dyn.append(faded(house(x, 2, 12, 12, '#4F7942', 'll-house'), n >= deed.buildings));
        }
    }
    if (deed.mortgaged) {
        s.dyn.append(node('rect', { class: 'll-mortgaged', width: SIDE, height: CORNER, fill: 'url(#ll-mortgage)' }));
    }
    const pawn = pawnOf.get(deed.owner);
    if (pawn) {
        const owner = node('g', { class: 'll-owner', transform: `translate(${SIDE / 2} 121)` });
        owner.append(node('circle', { r: 8.5, fill: pawnColor(pawn), stroke: INK, 'stroke-width': 1 }));
        owner.append(node('circle', { r: 6, fill: '#fff' }));
        owner.append(pawnUse(pawn, -5, -5, 10));
        s.dyn.append(owner);
    }
}

function faded(shape, pending) {
    if (pending) {
        shape.classList.add('ll-pending');
        shape.setAttribute('opacity', '0.45');
    }
    return shape;
}

function house(x, y, w, h, fill, cls) {
    const roof = Math.round(h * 0.45);
    return node('path', {
        class: cls, fill, stroke: '#fff', 'stroke-width': 1.2,
        d: `M${x} ${y + roof}L${x + w / 2} ${y}L${x + w} ${y + roof}V${y + h}H${x}z`,
    });
}

// ------------------------------------------------------------------ pawns

function drawPawns(view) {
    const onBoard = view.players.filter((p) => p.status === 'ACTIVE');
    const groups = new Map();
    for (const p of onBoard) {
        const key = p.position + (p.inJail ? 'j' : '');
        if (!groups.has(key)) {
            groups.set(key, []);
        }
        groups.get(key).push(p);
    }
    for (const id of [...tokens.keys()]) {
        if (!onBoard.some((p) => p.id === id)) {
            tokens.get(id).remove();
            tokens.delete(id);
        }
    }
    for (const group of groups.values()) {
        const { points, size } = slots(group[0].position, group[0].inJail, group.length);
        group.forEach((p, n) => setToken(token(p.id, p.pawn), points[n], size));
    }
}

/** A pawn on the board: the icon filled in the player's colour, outlined in ink, with a soft shadow. */
function token(playerId, pawn) {
    let t = tokens.get(playerId);
    if (!t && pawn) {
        t = node('g', { class: 'll-token', 'data-player': playerId });
        t.append(node('use', {
            href: `${SPRITE}#pawn-${pawn}`, x: -TOKEN_R, y: -TOKEN_R, width: 2 * TOKEN_R, height: 2 * TOKEN_R,
            color: pawnColor(pawn), stroke: PAWN_OUTLINE, 'stroke-width': 1.3, 'stroke-linejoin': 'round',
            'paint-order': 'stroke', filter: 'url(#ll-pawn-shadow)',
        }));
        pawnLayer.append(t);
        tokens.set(playerId, t);
    }
    return t;
}

function setToken(t, point, size = 2 * TOKEN_R) {
    if (!t) {
        return;
    }
    const first = !t.dataset.placed;
    if (first) {
        // A new token appears in place rather than sliding in from the corner.
        t.style.transition = 'none';
    }
    t.style.transform = `translate(${point.x}px, ${point.y}px) scale(${size / (2 * TOKEN_R)})`;
    if (first) {
        t.getBoundingClientRect();
        t.style.transition = '';
        t.dataset.placed = '1';
    }
}

/** Puts one player's pawn alone on a space (the view that follows fans it out with any others there). */
function moveToken(playerId, index, inJail) {
    const seat = latest ? latest.players.find((p) => p.id === playerId) : null;
    const t = token(playerId, seat ? seat.pawn : null);
    if (t) {
        pawnLayer.append(t);
        const { points, size } = slots(index, inJail, 1);
        setToken(t, points[0], size);
    }
}

/** Steps the pawn one space at a time; card moves backwards ("go back 3") step backwards. */
async function walk(playerId, from, to, passedStart, stepMs) {
    const n = boardView.spaces.length;
    const step = walksBackwards(from, to, passedStart) ? -1 : 1;
    let at = from;
    while (at !== to) {
        at = (at + step + n) % n;
        moveToken(playerId, at, false);
        await sleep(stepMs);
    }
}

function walksBackwards(from, to, passedStart) {
    return !passedStart && to < from;
}

/** How many spaces walk() steps through. */
function walkSteps(from, to, passedStart) {
    const n = boardView.spaces.length;
    return walksBackwards(from, to, passedStart) ? from - to : (to - from + n) % n;
}

function pawnUse(pawn, x, y, size) {
    // The sprite draws in currentColor; on the cream board pawns stay ink.
    return node('use', { href: `${SPRITE}#pawn-${pawn}`, x, y, width: size, height: size, color: INK });
}

// ------------------------------------------------------------------ dice (spec §5.2)

const PIPS = {
    1: [[0, 0]],
    2: [[-1, -1], [1, 1]],
    3: [[-1, -1], [0, 0], [1, 1]],
    4: [[-1, -1], [1, -1], [-1, 1], [1, 1]],
    5: [[-1, -1], [1, -1], [0, 0], [-1, 1], [1, 1]],
    6: [[-1, -1], [1, -1], [-1, 0], [1, 0], [-1, 1], [1, 1]],
};
const DICE_REST = [{ x: 455, y: 500 }, { x: 545, y: 500 }];
const DICE_START = [{ x: 780, y: 800 }, { x: 820, y: 740 }];

function drawDiceLayer() {
    const layer = node('g', { class: 'll-dice', display: 'none' });
    const dieGroups = [0, 1].map(() => {
        const g = node('g', { class: 'll-die' });
        layer.append(g);
        return g;
    });
    const total = text('', 500, 620, { size: 72, weight: 'bold', fill: INK });
    total.classList.add('ll-dice-total');
    const doubles = text('', 500, 665, { size: 28, weight: 'bold', fill: RED });
    doubles.classList.add('ll-dice-doubles');
    layer.append(total, doubles);
    svg.append(layer);
    return { layer, dieGroups, total, doubles };
}

function setDie(n, value, x, y, turn) {
    const g = dice.dieGroups[n];
    g.setAttribute('transform', `translate(${x} ${y}) rotate(${turn})`);
    g.dataset.value = value;
    g.replaceChildren(node('rect', { x: -32, y: -32, width: 64, height: 64, rx: 11, fill: '#fff', stroke: INK, 'stroke-width': 2.5 }));
    for (const [px, py] of PIPS[value] || []) {
        g.append(node('circle', { cx: px * 17, cy: py * 17, r: 6, fill: INK }));
    }
}

function restDice(d1, d2, again) {
    dice.layer.removeAttribute('display');
    setDie(0, d1, DICE_REST[0].x, DICE_REST[0].y, 0);
    setDie(1, d2, DICE_REST[1].x, DICE_REST[1].y, 0);
    dice.total.textContent = String(d1 + d2);
    dice.doubles.textContent = again ? 'Doubles, roll again' : '';
}

/** Rolls both dice across the board for about 800 ms; they land side by side in the middle with the total. */
function rollDice(d1, d2, quick) {
    if (quick) {
        restDice(d1, d2, false);
        return Promise.resolve();
    }
    dice.layer.removeAttribute('display');
    dice.total.textContent = '';
    dice.doubles.textContent = '';
    const t0 = performance.now();
    let faceAt = -Infinity;
    let faces = [1, 1];
    return new Promise((resolve) => {
        const frame = (now) => {
            const t = Math.min(1, (now - t0) / ROLL_MS);
            if (t >= 1) {
                restDice(d1, d2, false);
                resolve();
                return;
            }
            if (now - faceAt > 70) {
                faces = [1 + Math.floor(Math.random() * 6), 1 + Math.floor(Math.random() * 6)];
                faceAt = now;
            }
            const k = 1 - Math.pow(1 - t, 3);
            for (let n = 0; n < 2; n++) {
                const x = DICE_START[n].x + (DICE_REST[n].x - DICE_START[n].x) * k;
                const y = DICE_START[n].y + (DICE_REST[n].y - DICE_START[n].y) * k;
                setDie(n, faces[n], x, y, (1 - k) * (n ? -540 : 540));
            }
            requestAnimationFrame(frame);
        };
        requestAnimationFrame(frame);
    });
}

// ------------------------------------------------------------------ highlight

function applyHighlight() {
    if (!svg) {
        return;
    }
    if (lit.mode) {
        svg.dataset.highlight = lit.mode;
    } else {
        delete svg.dataset.highlight;
    }
    for (const s of spaces) {
        const on = lit.mode !== null && lit.spaces.has(s.info.index);
        s.g.classList.toggle('ll-space-on', on);
        s.g.classList.toggle('ll-space-off', lit.mode !== null && !on);
    }
}

// ------------------------------------------------------------------ zoom, pan and taps (pointer events on the viewBox)

function applyViewBox() {
    vb.s = Math.min(SIZE, Math.max(SIZE / MAX_SCALE, vb.s));
    vb.x = Math.min(SIZE - vb.s, Math.max(0, vb.x));
    vb.y = Math.min(SIZE - vb.s, Math.max(0, vb.y));
    svg.setAttribute('viewBox', `${vb.x} ${vb.y} ${vb.s} ${vb.s}`);
    // At 1× a one-finger drag scrolls the page; once zoomed in, it pans the board.
    svg.style.touchAction = vb.s < SIZE ? 'none' : 'pan-x pan-y';
}

/** The SVG's drawn square on screen: its left/top and the board units per CSS pixel. */
function screenBox() {
    const r = svg.getBoundingClientRect();
    const side = Math.min(r.width, r.height) || 1;
    return { left: r.left + (r.width - side) / 2, top: r.top + (r.height - side) / 2, side };
}

function setupZoom() {
    const target = svg;
    const pointers = new Map();
    let gesture = null;
    let lastTap = { t: 0, x: 0, y: 0 };

    const pinchStart = () => {
        const [a, b] = [...pointers.values()];
        const box = screenBox();
        const mid = { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 };
        const at = { x: vb.x + (mid.x - box.left) * vb.s / box.side, y: vb.y + (mid.y - box.top) * vb.s / box.side };
        return { kind: 'pinch', d0: Math.hypot(a.x - b.x, a.y - b.y) || 1, s0: vb.s, at };
    };
    const pinchMove = () => {
        const [a, b] = [...pointers.values()];
        const box = screenBox();
        const mid = { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 };
        vb.s = Math.min(SIZE, Math.max(SIZE / MAX_SCALE, gesture.s0 * gesture.d0 / (Math.hypot(a.x - b.x, a.y - b.y) || 1)));
        vb.x = gesture.at.x - (mid.x - box.left) * vb.s / box.side;
        vb.y = gesture.at.y - (mid.y - box.top) * vb.s / box.side;
        applyViewBox();
    };
    const capture = (id) => {
        try {
            target.setPointerCapture(id);
        } catch {
            // the pointer is already gone
        }
    };

    target.addEventListener('pointerdown', (e) => {
        pointers.set(e.pointerId, { x: e.clientX, y: e.clientY, sx: e.clientX, sy: e.clientY, target: e.target });
        if (pointers.size === 1) {
            gesture = { kind: 'tap' };
        } else if (pointers.size === 2) {
            gesture = pinchStart();
            pointers.forEach((_, id) => capture(id));
        } else {
            gesture = { kind: 'none' };
        }
    });
    target.addEventListener('pointermove', (e) => {
        const p = pointers.get(e.pointerId);
        if (!p || !gesture) {
            return;
        }
        p.x = e.clientX;
        p.y = e.clientY;
        if (gesture.kind === 'tap' && Math.hypot(p.x - p.sx, p.y - p.sy) > TAP_SLOP_PX) {
            gesture = vb.s < SIZE ? { kind: 'pan', lx: p.sx, ly: p.sy } : { kind: 'none' };
            capture(e.pointerId);
        }
        if (gesture.kind === 'pan') {
            const box = screenBox();
            vb.x -= (p.x - gesture.lx) * vb.s / box.side;
            vb.y -= (p.y - gesture.ly) * vb.s / box.side;
            gesture.lx = p.x;
            gesture.ly = p.y;
            applyViewBox();
        } else if (gesture.kind === 'pinch') {
            pinchMove();
        }
    });
    const end = (e) => {
        const p = pointers.get(e.pointerId);
        if (!p) {
            return;
        }
        pointers.delete(e.pointerId);
        if (e.type === 'pointerup' && gesture && gesture.kind === 'tap' && pointers.size === 0) {
            tapped(p);
        }
        if (pointers.size === 0) {
            gesture = null;
        } else if (gesture && gesture.kind === 'pinch') {
            gesture = { kind: 'none' };
        }
    };
    target.addEventListener('pointerup', end);
    target.addEventListener('pointercancel', end);
    // iOS Safari: keep its own page zoom out of a pinch on the board.
    target.addEventListener('gesturestart', (e) => e.preventDefault());

    const tapped = (p) => {
        const now = performance.now();
        const twice = now - lastTap.t < DOUBLE_TAP_MS && Math.hypot(p.x - lastTap.x, p.y - lastTap.y) < 30;
        lastTap = twice ? { t: 0, x: 0, y: 0 } : { t: now, x: p.x, y: p.y };
        if (twice && vb.s < SIZE) {
            vb = { x: 0, y: 0, s: SIZE };
            applyViewBox();
            return;
        }
        const space = p.target && p.target.closest ? p.target.closest('[data-space]') : null;
        if (space && tapFn) {
            tapFn(Number(space.dataset.space));
        }
    };
}

// ------------------------------------------------------------------ helpers

function node(tag, attrs = {}) {
    const n = document.createElementNS(NS, tag);
    for (const [k, v] of Object.entries(attrs)) {
        n.setAttribute(k, String(v));
    }
    return n;
}

/** Centred text; fit squeezes a line that would be wider than that many units. */
function text(value, x, y, { size = 12, weight = 'normal', fill = INK, fit = 0 } = {}) {
    const t = node('text', { x, y, 'font-size': size, 'font-weight': weight, fill, 'text-anchor': 'middle' });
    t.textContent = value;
    if (fit && value.length * size * 0.6 > fit) {
        t.setAttribute('textLength', fit);
        t.setAttribute('lengthAdjust', 'spacingAndGlyphs');
    }
    return t;
}

/** Splits a name into lines of about max characters, at spaces. */
function wrap(name, max) {
    const lines = [];
    for (const word of name.split(/\s+/)) {
        const last = lines.length - 1;
        if (last >= 0 && lines[last].length + 1 + word.length <= max) {
            lines[last] += ' ' + word;
        } else {
            lines.push(word);
        }
    }
    return lines;
}

function sleep(ms) {
    return new Promise((resolve) => setTimeout(resolve, ms));
}
