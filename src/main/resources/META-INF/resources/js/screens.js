// Lanco Landlords Mortgage, Build and Sell screens (spec §5.5, §5.6, §6.4). Plain ES module, no framework.
// Each screen dims the board and lights the spaces the view's `legal` allows; taps open a confirmation box and
// the confirm sends the command. The server re-checks everything, so these screens only guide the player.

import { LL } from './ll-client.js';
import * as Board from './board.js';

const HOTEL = 5;
/** Phases in which the player whose turn it is may build (the engine's own-turn pause). */
const BUILD_PHASES = new Set(['AWAITING_ROLL', 'AWAITING_END']);
const DIALOG_WIDGETS = ['mortgageDlg', 'sellAllDlg', 'buildConfirmDlg', 'sellDlg'];

/**
 * The streets that may take one more building next, given the buildings already tapped but not confirmed.
 * Mirrors the engine (rules/Buildings.canAddOne, Game.canBuildOne and Game.build):
 * - a group counts only when every street in it is one of `deeds` and none is mortgaged;
 * - a street may go up only from the lowest level in its group, and never past a hotel (level 5);
 * - a house needs a house from the bank; a hotel (the 5th level) needs a hotel and gives the street's 4 houses back;
 * - the player must still afford the street's house cost after paying for everything pending.
 *
 * @param deeds the player's own deeds, [{space, buildings, mortgaged}]
 * @param pending buildings tapped but not confirmed, {space: count}
 * @param groups each color group as an array of its street indexes
 * @param houseCost (space) → the cost of one building there
 * @param cash the player's cash
 * @param bankHouses houses left in the bank
 * @param bankHotels hotels left in the bank
 * @returns the space indexes that may take one more building, ascending
 */
export function nextBuildable(deeds, pending, groups, houseCost, cash, bankHouses, bankHotels) {
    const deedAt = new Map(deeds.map((d) => [d.space, d]));
    const built = (space) => (deedAt.has(space) ? deedAt.get(space).buildings : 0);
    const level = (space) => built(space) + (pending[space] || 0);

    let houses = bankHouses;
    let hotels = bankHotels;
    let spent = 0;
    for (const [key, count] of Object.entries(pending)) {
        const space = Number(key);
        if (count <= 0) {
            continue;
        }
        spent += count * houseCost(space);
        if (built(space) + count === HOTEL) {
            houses -= count - 1; // the house steps up to 4
            hotels -= 1;
            houses += 4; // the hotel step gives the 4 houses back
        } else {
            houses -= count;
        }
    }

    const result = [];
    for (const members of groups) {
        if (!members.every((s) => deedAt.has(s) && !deedAt.get(s).mortgaged)) {
            continue;
        }
        const min = Math.min(...members.map(level));
        for (const space of members) {
            if (level(space) !== min || level(space) >= HOTEL) {
                continue;
            }
            const supplied = level(space) === HOTEL - 1 ? hotels > 0 : houses > 0;
            if (supplied && cash - spent >= houseCost(space)) {
                result.push(space);
            }
        }
    }
    return result.sort((a, b) => a - b);
}

// ------------------------------------------------------------------ screen state

/** The open screen: 'mortgage', 'build', 'sell' or null. */
let mode = null;
let onClose = null;
/** The screen Sell returns to when it was opened from there (the Mortgage screen), else null. */
let returnTo = null;
/** Build: the streets tapped, in order (Undo removes the last). */
let taps = [];
/** Mortgage: a street whose group is being sold, to mortgage once the sale shows in a view. */
let mortgageAfterSale = null;
let wired = false;

export const Screens = {
    /**
     * Opens a screen. `options.onClose` runs when it closes (e.g. to bring back the rent box it was opened from).
     * Opening, and every tap in it, sends `touch` so the turn timer restarts (spec §5.7).
     */
    open(name, options = {}) {
        wire();
        hideDialogs();
        if (options.onClose !== undefined || mode === null) {
            onClose = options.onClose || null;
        }
        returnTo = name === 'sell' && mode === 'mortgage' ? 'mortgage' : null;
        mode = name;
        taps = [];
        mortgageAfterSale = null;
        Board.showPending({});
        touch();
        refresh();
    },

    close() {
        if (mode === null) {
            return;
        }
        mode = null;
        returnTo = null;
        taps = [];
        mortgageAfterSale = null;
        hideDialogs();
        Board.showPending({});
        Board.highlight(null, null);
        const panel = byId('ll-screen');
        panel.hidden = true;
        panel.replaceChildren();
        byId('ll-actions').hidden = false;
        const done = onClose;
        onClose = null;
        if (done) {
            done();
        }
    },
};

/** Done: Sell goes back to the screen it came from; anything else closes. */
function leave() {
    if (mode === 'sell' && returnTo) {
        Screens.open(returnTo);
    } else {
        Screens.close();
    }
}

function wire() {
    if (wired) {
        return;
    }
    wired = true;
    Board.onTap(tapped);
    LL.on('view', () => {
        if (mode !== null) {
            refresh();
        }
    });
    LL.on('rejected', () => {
        mortgageAfterSale = null;
    });
}

/** Redraws the open screen from the latest view, or closes it when it no longer applies. */
function refresh() {
    const view = LL.state.view;
    if (!view || view.phase === 'GAME_OVER') {
        Screens.close();
        return;
    }
    const legal = view.legal || {};
    let lit;
    if (mode === 'build') {
        if (view.current !== view.you || !BUILD_PHASES.has(view.phase)
            || (taps.length === 0 && isEmpty(legal.buildable))) {
            Screens.close();
            return;
        }
        lit = taps.length === 0 ? list(legal.buildable) : buildNext(view);
    } else if (mode === 'sell') {
        lit = list(legal.sellable);
        if (lit.length === 0) {
            leave();
            return;
        }
    } else {
        if (mortgageAfterSale !== null && !groupHasBuildings(view, mortgageAfterSale)) {
            const space = mortgageAfterSale;
            mortgageAfterSale = null;
            if (list(legal.mortgageable).includes(space)) {
                askMortgage(space);
            }
        }
        lit = mortgageTargets(view);
        if (lit.length === 0 && mortgageAfterSale === null && !anyDialogVisible()) {
            Screens.close();
            return;
        }
    }
    Board.highlight(lit, mode);
    drawPanel(view, lit);
}

function tapped(space) {
    const view = LL.state.view;
    if (mode === null || !view) {
        return;
    }
    touch();
    const legal = view.legal || {};
    if (mode === 'build') {
        if (buildLit(view).includes(space)) {
            taps.push(space);
            Board.showPending(pendingCounts());
            refresh();
        }
    } else if (mode === 'sell') {
        if (list(legal.sellable).includes(space)) {
            askSell(view, space);
        }
    } else if (mortgageTargets(view).includes(space)) {
        const deed = deedOf(view, space);
        if (deed && deed.mortgaged) {
            askPayOff(space);
        } else if (groupHasBuildings(view, space)) {
            askSellAll(view, space);
        } else {
            askMortgage(space);
        }
    }
}

// ------------------------------------------------------------------ Mortgage (spec §5.5)

/**
 * mortgageable ∪ payOffable, plus the player's unmortgaged streets in groups that have buildings, which go
 * through "Sell all" first (the engine leaves them out of mortgageable until the group is bare).
 */
function mortgageTargets(view) {
    const legal = view.legal || {};
    const out = new Set([...list(legal.mortgageable), ...list(legal.payOffable)]);
    const sellable = list(legal.sellable);
    if (sellable.length > 0) {
        for (const deed of view.deeds || []) {
            if (deed.owner === view.you && !deed.mortgaged && groupHasBuildings(view, deed.space)
                && sellable.some((s) => sameGroup(s, deed.space))) {
                out.add(deed.space);
            }
        }
    }
    return [...out].sort((a, b) => a - b);
}

function askMortgage(space) {
    const info = spaceInfo(space);
    showDialog('mortgageDlg', 'Mortgage', 'll-mortgage-body',
        `Mortgage ${info.name} for ${LL.money(info.mortgageValue)}? `
        + `Paying it off later costs ${LL.money(payOffCost(info))}.`,
        'Mortgage', () => LL.send('mortgage', { space }));
}

function askPayOff(space) {
    const info = spaceInfo(space);
    showDialog('mortgageDlg', 'Pay off mortgage', 'll-mortgage-body',
        `Pay off ${info.name} for ${LL.money(payOffCost(info))}?`,
        'Pay off', () => LL.send('payOff', { space }));
}

/** "Sell all 5 houses on the dark blue group for $500?" — then on to the mortgage box once the sale lands. */
function askSellAll(view, space) {
    const info = spaceInfo(space);
    let houses = 0;
    let hotels = 0;
    for (const s of groupMembers(info.group)) {
        const deed = deedOf(view, s);
        const b = deed ? deed.buildings : 0;
        if (b === HOTEL) {
            hotels++;
        } else {
            houses += b;
        }
    }
    const refund = (houses + hotels * HOTEL) * Math.floor(info.houseCost / 2);
    showDialog('sellAllDlg', 'Sell buildings', 'll-sellall-body',
        `Sell all ${buildingWords(houses, hotels)} on the ${groupName(info.group)} group for ${LL.money(refund)}?`,
        'Sell all', () => {
            mortgageAfterSale = space;
            LL.send('sellGroup', { group: info.group });
        });
}

/** The engine's Game.payOffCost: the mortgage value plus 10%, rounded up. */
function payOffCost(info) {
    return info.mortgageValue + Math.floor((info.mortgageValue + 9) / 10);
}

// ------------------------------------------------------------------ Sell (spec §6.4)

function askSell(view, space) {
    const info = spaceInfo(space);
    const deed = deedOf(view, space);
    const half = Math.floor(info.houseCost / 2);
    let text = `Sell 1 house on ${info.name} for ${LL.money(half)}?`;
    if (deed && deed.buildings === HOTEL) {
        const short = hotelSaleShortOfHouses(view, info);
        text = short
            ? `Sell the hotel on ${info.name}? The bank has only ${view.bankHouses} `
                + `${view.bankHouses === 1 ? 'house' : 'houses'}, so the ${groupName(info.group)} group sells down `
                + `evenly for ${LL.money(short.refund)}.`
            : `Sell the hotel on ${info.name} for ${LL.money(half)}?`;
    }
    showDialog('sellDlg', 'Sell buildings', 'll-sell-body', text, 'Sell',
        () => LL.send('sellBuilding', { space }));
}

/** Mirrors Game.levelGroupDown: with fewer than 4 houses in the bank, breaking a hotel sells the group down. */
function hotelSaleShortOfHouses(view, info) {
    if (view.bankHouses >= 4) {
        return null;
    }
    const members = groupMembers(info.group);
    let levels = 0;
    let housesInGroup = 0;
    for (const s of members) {
        const b = deedOf(view, s) ? deedOf(view, s).buildings : 0;
        levels += b;
        housesInGroup += b === HOTEL ? 0 : b;
    }
    const placed = Math.min(view.bankHouses + housesInGroup, 4 * members.length);
    return { refund: (levels - placed) * Math.floor(info.houseCost / 2) };
}

// ------------------------------------------------------------------ Build (spec §5.6)

function pendingCounts() {
    const counts = {};
    for (const s of taps) {
        counts[s] = (counts[s] || 0) + 1;
    }
    return counts;
}

function buildArgs(view, bank) {
    const mine = (view.deeds || []).filter((d) => d.owner === view.you);
    const groups = [...new Set(mine.map((d) => spaceInfo(d.space).group).filter(Boolean))].map(groupMembers);
    const cost = (s) => spaceInfo(s).houseCost;
    return [mine, pendingCounts(), groups, cost, view.yourCash,
        bank ? view.bankHouses : Infinity, bank ? view.bankHotels : Infinity];
}

function buildNext(view) {
    return nextBuildable(...buildArgs(view, true));
}

function buildLit(view) {
    return taps.length === 0 ? list((view.legal || {}).buildable) : buildNext(view);
}

/** What the bank's supply alone is holding back, for "The bank is out of houses." */
function bankShortage(view, lit) {
    const blocked = nextBuildable(...buildArgs(view, false)).filter((s) => !lit.includes(s));
    const counts = pendingCounts();
    const level = (s) => (deedOf(view, s) ? deedOf(view, s).buildings : 0) + (counts[s] || 0);
    if (blocked.some((s) => level(s) < HOTEL - 1)) {
        return 'The bank is out of houses.';
    }
    if (blocked.length > 0) {
        return 'The bank is out of hotels.';
    }
    return null;
}

/** {houses, hotels, cost} of the pending batch: the 5th level on a street is a hotel. */
function batch(view) {
    let houses = 0;
    let hotels = 0;
    let cost = 0;
    for (const [key, count] of Object.entries(pendingCounts())) {
        const space = Number(key);
        const deed = deedOf(view, space);
        const before = deed ? deed.buildings : 0;
        if (before + count === HOTEL) {
            hotels++;
            houses += count - 1;
        } else {
            houses += count;
        }
        cost += count * spaceInfo(space).houseCost;
    }
    return { houses, hotels, cost };
}

function confirmBuild() {
    const view = LL.state.view;
    const b = batch(view);
    const body = clear('ll-buildconfirm-body');
    body.append(el('p', 'll-dlg-text', `Build ${buildingWords(b.houses, b.hotels)} for ${LL.money(b.cost)}?`));
    body.append(el('p', 'll-dlg-note', `Cash after building: ${LL.money(view.yourCash - b.cost)}`));
    const houses = pendingCounts();
    body.append(buttons(
        LL.button('Build', () => {
            hideDialogs();
            if (LL.send('build', { houses })) {
                Screens.close();
            }
        }),
        cancelButton('buildConfirmDlg')));
    showWidget('buildConfirmDlg');
}

// ------------------------------------------------------------------ the side panel

function drawPanel(view, lit) {
    byId('ll-actions').hidden = true;
    const panel = byId('ll-screen');
    panel.hidden = false;
    panel.replaceChildren();
    const legal = view.legal || {};
    const row = el('div', 'll-screen-buttons');
    if (mode === 'build') {
        panel.append(el('p', 'll-screen-title', 'Build: tap a street to add a house.'));
        const shortage = bankShortage(view, lit);
        if (shortage) {
            panel.append(el('p', 'll-screen-note', shortage));
        }
        const b = batch(view);
        const label = taps.length ? `Build ${buildingWords(b.houses, b.hotels)} for ${LL.money(b.cost)}` : 'Build';
        row.append(LL.button(label, () => {
            touch();
            confirmBuild();
        }, { disabled: taps.length === 0 }));
        row.append(LL.button('Undo', () => {
            touch();
            taps.pop();
            Board.showPending(pendingCounts());
            refresh();
        }, { disabled: taps.length === 0, cls: 'll-button-secondary' }));
    } else if (mode === 'sell') {
        panel.append(el('p', 'll-screen-title', 'Sell buildings: tap a street to sell a house.'));
    } else {
        panel.append(el('p', 'll-screen-title', 'Mortgage: tap a property to mortgage it or pay it off.'));
        if (!isEmpty(legal.sellable)) {
            row.append(LL.button('Sell buildings', () => Screens.open('sell'), { cls: 'll-button-secondary' }));
        }
    }
    row.append(LL.button(mode === 'build' && taps.length ? 'Cancel' : 'Done', () => {
        touch();
        leave();
    }, { cls: 'll-button-secondary' }));
    panel.append(row);
}

// ------------------------------------------------------------------ dialogs

function showDialog(widgetVar, title, bodyId, text, confirmLabel, onConfirm) {
    const body = clear(bodyId);
    body.append(el('p', 'll-dlg-text', text));
    body.append(buttons(
        LL.button(confirmLabel, () => {
            hideDialogs();
            onConfirm();
        }),
        cancelButton(widgetVar)));
    const w = LL.widget(widgetVar);
    if (w && w.jq) {
        w.jq.find('.ui-dialog-title').text(title);
    }
    showWidget(widgetVar);
}

function cancelButton(widgetVar) {
    return LL.button('Cancel', () => {
        touch();
        mortgageAfterSale = null;
        LL.widget(widgetVar)?.hide();
    }, { cls: 'll-button-secondary' });
}

function buttons(...items) {
    const row = el('div', 'll-dlg-buttons');
    row.append(...items);
    return row;
}

function showWidget(widgetVar) {
    const w = LL.widget(widgetVar);
    if (w && !w.isVisible()) {
        w.show();
    }
}

function hideDialogs() {
    for (const name of DIALOG_WIDGETS) {
        const w = LL.widget(name);
        if (w && w.isVisible()) {
            w.hide();
        }
    }
}

function anyDialogVisible() {
    return DIALOG_WIDGETS.some((name) => LL.widget(name)?.isVisible());
}

// ------------------------------------------------------------------ helpers

/** Touch restarts the turn timer; the engine accepts it only from the player whose turn it is. */
function touch() {
    const view = LL.state.view;
    if (view && view.current === view.you) {
        LL.send('touch');
    }
}

function spaceInfo(index) {
    const spaces = LL.state.board ? LL.state.board.spaces : [];
    return spaces.find((s) => s.index === index) || { index, name: '', group: null, houseCost: 0, mortgageValue: 0 };
}

function groupMembers(group) {
    const spaces = LL.state.board ? LL.state.board.spaces : [];
    return spaces.filter((s) => s.type === 'STREET' && s.group === group).map((s) => s.index);
}

function sameGroup(a, b) {
    const g = spaceInfo(a).group;
    return g !== null && g === spaceInfo(b).group;
}

function deedOf(view, space) {
    return (view.deeds || []).find((d) => d.space === space);
}

function groupHasBuildings(view, space) {
    const group = spaceInfo(space).group;
    return group !== null && groupMembers(group).some((s) => (deedOf(view, s) ? deedOf(view, s).buildings : 0) > 0);
}

/** DARK_BLUE → "dark blue". */
function groupName(group) {
    return String(group).toLowerCase().replace(/_/g, ' ');
}

/** "3 houses", "1 hotel", "2 houses and 1 hotel". */
function buildingWords(houses, hotels) {
    const parts = [];
    if (houses > 0 || hotels === 0) {
        parts.push(`${houses} ${houses === 1 ? 'house' : 'houses'}`);
    }
    if (hotels > 0) {
        parts.push(`${hotels} ${hotels === 1 ? 'hotel' : 'hotels'}`);
    }
    return parts.join(' and ');
}

function list(value) {
    return Array.isArray(value) ? value : [];
}

function isEmpty(value) {
    return list(value).length === 0;
}

function el(tag, cls, text) {
    return LL.el(tag, cls, text);
}

function byId(id) {
    return document.getElementById(id);
}

function clear(id) {
    const node = byId(id);
    node.replaceChildren();
    return node;
}
