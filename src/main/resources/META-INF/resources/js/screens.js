// Lanco Landlords Trade, Mortgage, Build and Sell screens (spec §5.4, §5.5, §5.6, §6.4). Plain ES module, no
// framework. Each screen dims the board and lights what the view's `legal` allows; taps open a confirmation box and
// the confirm sends the command. The server re-checks everything, so these screens only guide the player.

import { LL } from './ll-client.js';
import * as Board from './board.js';

const HOTEL = 5;
/** Phases in which the player whose turn it is may build (the engine's own-turn pause). */
const BUILD_PHASES = new Set(['AWAITING_ROLL', 'AWAITING_END']);
const DIALOG_WIDGETS = ['mortgageDlg', 'sellAllDlg', 'buildConfirmDlg', 'sellDlg', 'tradeDlg'];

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

/**
 * The same trade seen from the other side: what one side gives, the other gets. The server always writes terms
 * from the original trader's side, so the partner flips them to read an offer as their own, and flips their own
 * counter back before sending it. Works on arrays or sets; flipping twice gives the terms back.
 */
export function flipTerms(terms) {
    return {
        giveSpaces: terms.getSpaces,
        getSpaces: terms.giveSpaces,
        giveCash: terms.getCash,
        getCash: terms.giveCash,
        giveJailCards: terms.getJailCards,
        getJailCards: terms.giveJailCards,
    };
}

// ------------------------------------------------------------------ screen state

/** The open screen: 'trade', 'mortgage', 'build', 'sell' or null. */
let mode = null;
let onClose = null;
/** The screen Sell returns to when it was opened from there (the Mortgage screen), else null. */
let returnTo = null;
/** Build: the streets tapped, in order (Undo removes the last). */
let taps = [];
/** Mortgage: a street whose group is being sold, to mortgage once the sale shows in a view. */
let mortgageAfterSale = null;
/**
 * Trade: the deal being built, from your side, or null while picking a partner:
 * {other, counter, giveSpaces, getSpaces, giveJailCards, getJailCards (Sets), giveCash, getCash}.
 * counter is true when it answers an open offer.
 */
let deal = null;
/** Trade: the Offer button and the summary line, updated in place while cash is typed. */
let dealControls = null;
/**
 * Trade: an offer or counter sent but not yet seen in a view, {deal, offerDeadline, restore}. If the server
 * refuses it, the deal is kept to fix and resend, and a counter's offer box comes back (restore).
 */
let sentDeal = null;
/** Trade: a refused deal, {deal, offerDeadline}, that the next Trade or Counter starts from. */
let keptDeal = null;
let wired = false;

export const Screens = {
    /**
     * Opens a screen. `options.onClose` runs when it closes (e.g. to bring back the rent box it was opened from).
     * `options.counter` opens Trade straight at the box, pre-filled with the open offer, to counter it.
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
        deal = name === 'trade' ? startingDeal(LL.state.view, options.counter === true) : null;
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
        deal = null;
        dealControls = null;
        markPlayers([]);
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

    /** A small property icon for the player boxes (spec §4.3), not tappable. deed: {space, buildings, mortgaged}. */
    propertyIcon(deed) {
        return deedFace(el('span', 'll-deed ll-deed-small'), deed);
    },

    /** A small "Get out of jail free" key for the player boxes, not tappable. */
    jailCardIcon() {
        return jailCardFace(el('span', 'll-deed ll-deed-small ll-deed-card'));
    },

    /** Fills offerDlg for the player an open trade waits on; Counter calls onCounter (js/ll-client.js). */
    fillOffer(view, onCounter) {
        fillOffer(view, onCounter);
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
    LL.on('view', (view) => {
        if (sentDeal && dealLanded(view, sentDeal)) {
            sentDeal = null;
        }
        if (mode !== null) {
            refresh();
        }
    });
    LL.on('rejected', () => {
        mortgageAfterSale = null;
        dealRefused();
    });
    // Trade: the brightened names in the players' strip pick the partner.
    const strip = byId('ll-players');
    const pick = (e) => {
        const item = e.target.closest('.ll-player-lit');
        if (item && mode === 'trade' && deal === null) {
            e.preventDefault();
            pickPartner(item.dataset.player);
        }
    };
    strip.addEventListener('click', pick);
    strip.addEventListener('keydown', (e) => {
        if (e.key === 'Enter' || e.key === ' ') {
            pick(e);
        }
    });
}

/** Redraws the open screen from the latest view, or closes it when it no longer applies. */
function refresh() {
    const view = LL.state.view;
    if (!view || view.phase === 'GAME_OVER') {
        Screens.close();
        return;
    }
    if (mode === 'trade') {
        refreshTrade(view);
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
    if (mode === null || mode === 'trade' || !view) {
        return; // Trade is played in its box, not on the board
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

// ------------------------------------------------------------------ Trade (spec §5.4, §4.3)

/** The open trade's terms from your side: flipped unless you are the original trader. */
function yourSide(view, terms) {
    return view.trade.trader === view.you ? terms : flipTerms(terms);
}

function emptyDeal(other, counter) {
    return {
        other, counter,
        giveSpaces: new Set(), getSpaces: new Set(), giveJailCards: new Set(), getJailCards: new Set(),
        giveCash: 0, getCash: 0,
    };
}

/** A counter starts from the offer on the table, from your side. */
function counterDeal(view) {
    const t = view && view.trade;
    if (!t || !t.terms || t.awaiting !== view.you) {
        return null;
    }
    const mine = yourSide(view, t.terms);
    const d = emptyDeal(t.trader === view.you ? t.partner : t.trader, true);
    list(mine.giveSpaces).forEach((s) => d.giveSpaces.add(s));
    list(mine.getSpaces).forEach((s) => d.getSpaces.add(s));
    list(mine.giveJailCards).forEach((c) => d.giveJailCards.add(c));
    list(mine.getJailCards).forEach((c) => d.getJailCards.add(c));
    d.giveCash = mine.giveCash || 0;
    d.getCash = mine.getCash || 0;
    return d;
}

function pickPartner(id) {
    touch();
    deal = emptyDeal(id, false);
    refresh();
}

/** Trade: pick a partner (their names brighten), then build the offer in tradeDlg. */
function refreshTrade(view) {
    const legal = view.legal || {};
    const t = view.trade;
    if (deal && deal.counter) {
        if (!t || !t.terms || t.awaiting !== view.you) {
            Screens.close();
            return;
        }
    } else if (!legal.canTrade) {
        Screens.close();
        return;
    } else if (deal && !list(legal.tradePartners).includes(deal.other)) {
        deal = null;
        hideDialogs();
    }
    Board.highlight([], 'trade');
    const partners = deal ? [] : list(legal.tradePartners);
    markPlayers(partners);
    drawTradePanel(partners);
    if (deal) {
        pruneDeal(view);
        drawTradeDialog(view);
        showWidget('tradeDlg');
    }
}

/** Brightens these players' names in the strip (and dims the rest); [] puts the strip back. */
function markPlayers(lit) {
    const strip = byId('ll-players');
    if (!strip) {
        return;
    }
    strip.classList.toggle('ll-players-picking', lit.length > 0);
    for (const item of strip.querySelectorAll('.ll-player')) {
        const on = lit.includes(item.dataset.player);
        item.classList.toggle('ll-player-lit', on);
        if (on) {
            item.setAttribute('role', 'button');
            item.tabIndex = 0;
        } else if (item.dataset.llToggle) {
            item.setAttribute('role', 'button'); // the box opens its panel (js/ll-client.js)
            item.tabIndex = 0;
        } else {
            item.removeAttribute('role');
            item.removeAttribute('tabindex');
        }
    }
}

function drawTradePanel(partners) {
    byId('ll-actions').hidden = true;
    const panel = byId('ll-screen');
    panel.hidden = false;
    panel.replaceChildren();
    const row = el('div', 'll-screen-buttons');
    if (deal === null) {
        panel.append(el('p', 'll-screen-title', 'Trade: tap a player to trade with.'));
        for (const id of partners) {
            row.append(LL.button(LL.nameOf(id), () => pickPartner(id)));
        }
    } else {
        panel.append(el('p', 'll-screen-title', deal.counter
            ? `Counter ${LL.nameOf(deal.other)}'s offer.` : `Trade with ${LL.nameOf(deal.other)}.`));
    }
    row.append(LL.button('Cancel', () => {
        touch();
        Screens.close();
    }, { cls: 'll-button-secondary' }));
    panel.append(row);
}

/** Drops what can no longer be traded: a property that changed hands or got buildings, a card used. */
function pruneDeal(view) {
    const tradeable = list((view.legal || {}).tradeableSpaces);
    const keep = (set, owner) => {
        for (const s of [...set]) {
            const deed = deedOf(view, s);
            if (!deed || deed.owner !== owner || !tradeable.includes(s)) {
                set.delete(s);
            }
        }
    };
    keep(deal.giveSpaces, view.you);
    keep(deal.getSpaces, deal.other);
    const keepCards = (set, owner) => {
        const held = jailCardsOf(view, owner);
        for (const c of [...set]) {
            if (!held.includes(c)) {
                set.delete(c);
            }
        }
    };
    keepCards(deal.giveJailCards, view.you);
    keepCards(deal.getJailCards, deal.other);
}

/** Both players' boxes side by side; tapping an icon puts it in the offer or takes it out (spec §5.4 step 3). */
function drawTradeDialog(view) {
    const focused = document.activeElement && document.activeElement.dataset
        ? document.activeElement.dataset.llCash : undefined;
    const body = clear('ll-trade-body');
    setTitle('tradeDlg', deal.counter ? 'Counter offer' : 'Trade');
    if (deal.counter) {
        const timer = el('p', 'll-dlg-timer');
        timer.append('Time to answer: ', LL.countdown(view.trade.deadline));
        body.append(timer);
    }
    const sides = el('div', 'll-trade-sides');
    sides.append(sideBox(view, view.you, true), sideBox(view, deal.other, false));
    body.append(sides);
    const summary = el('p', 'll-dlg-note');
    body.append(summary);
    const send = LL.button(deal.counter ? 'Counter' : 'Offer', sendDeal);
    body.append(buttons(send, LL.button('Cancel', () => {
        touch();
        Screens.close();
    }, { cls: 'll-button-secondary' })));
    dealControls = { send, summary };
    updateDealControls();
    if (focused) {
        const input = body.querySelector(`[data-ll-cash="${focused}"]`);
        if (input) {
            input.focus();
        }
    }
}

function sideBox(view, playerId, mine) {
    const box = el('div', 'll-trade-side');
    box.append(el('div', 'll-trade-name', mine ? `${LL.nameOf(playerId)} (you)` : LL.nameOf(playerId)));
    const items = el('div', 'll-trade-items');
    const chosen = mine ? deal.giveSpaces : deal.getSpaces;
    const tradeable = list((view.legal || {}).tradeableSpaces);
    const deeds = (view.deeds || []).filter((d) => d.owner === playerId).sort((a, b) => a.space - b.space);
    for (const deed of deeds) {
        items.append(deedIcon(deed, tradeable.includes(deed.space), chosen));
    }
    const cards = mine ? deal.giveJailCards : deal.getJailCards;
    for (const card of jailCardsOf(view, playerId)) {
        items.append(jailCardIcon(card, cards));
    }
    if (!items.hasChildNodes()) {
        items.append(el('p', 'll-trade-none', 'No properties'));
    }
    box.append(items);

    const field = mine ? 'giveCash' : 'getCash';
    const id = `ll-trade-${field}`;
    const label = el('label', 'll-trade-cash-label', 'Cash');
    label.htmlFor = id;
    const input = el('input', 'ui-inputfield ui-inputtext ui-widget ui-state-default ui-corner-all ll-trade-cash');
    input.id = id;
    input.type = 'number';
    input.inputMode = 'numeric';
    input.min = '0';
    input.step = '1';
    input.placeholder = '0';
    input.dataset.llCash = field;
    // Your own cash caps your side; the other side shows no cap, nothing hints at their balance (spec §4.4).
    if (mine) {
        input.max = String(view.yourCash);
    }
    input.value = deal[field] ? String(deal[field]) : '';
    input.addEventListener('input', () => {
        let n = cashValue(input.value);
        const cap = LL.state.view ? LL.state.view.yourCash : 0;
        if (mine && n > cap) {
            n = cap;
            input.value = String(n);
        }
        deal[field] = n;
        updateDealControls();
    });
    input.addEventListener('change', () => {
        input.value = deal[field] ? String(deal[field]) : '';
        touch();
    });
    const cash = el('div', 'll-trade-cash-row');
    cash.append(label, input);
    box.append(cash);
    return box;
}

/** A property icon in the trade box: tapping puts it in the offer or takes it out. */
function deedIcon(deed, tradeable, chosen) {
    const b = deedFace(el('button', 'll-deed'), deed);
    b.type = 'button';
    toggleButton(b, tradeable, chosen, deed.space);
    return b;
}

/** Draws a property icon (spec §4.3) into b: colour band, short name, house marks, shading when mortgaged. */
function deedFace(b, deed) {
    const info = spaceInfo(deed.space);
    b.title = info.name;
    const style = Board.groupStyle(info.group);
    const band = el('span', 'll-deed-band');
    if (style) {
        band.style.background = style.color;
    } else {
        band.append(Board.smallIcon(info));
    }
    b.append(band, el('span', 'll-deed-name', info.name));
    if (deed.buildings > 0) {
        const marks = el('span', 'll-deed-houses');
        if (deed.buildings === HOTEL) {
            marks.append(el('span', 'll-mark-hotel'));
        } else {
            for (let n = 0; n < deed.buildings; n++) {
                marks.append(el('span', 'll-mark-house'));
            }
        }
        marks.setAttribute('aria-label', buildingWords(deed.buildings === HOTEL ? 0 : deed.buildings,
            deed.buildings === HOTEL ? 1 : 0));
        b.append(marks);
    }
    if (deed.mortgaged) {
        b.classList.add('ll-deed-mortgaged');
        b.append(el('span', 'll-deed-tag', 'mortgaged'));
    }
    return b;
}

/** A "Get out of jail free" card, shown as a key (spec §4.3); it trades like a property. */
function jailCardIcon(card, chosen) {
    const b = jailCardFace(el('button', 'll-deed ll-deed-card'));
    b.type = 'button';
    toggleButton(b, true, chosen, card);
    return b;
}

function jailCardFace(b) {
    b.title = 'Get out of jail free';
    const band = el('span', 'll-deed-band');
    band.append(Board.smallIcon(null));
    b.append(band, el('span', 'll-deed-name', 'Jail card'));
    return b;
}

function toggleButton(b, enabled, chosen, value) {
    b.setAttribute('aria-pressed', String(chosen.has(value)));
    if (!enabled) {
        b.disabled = true;
        b.classList.add('ll-deed-off');
        return;
    }
    b.addEventListener('click', () => {
        touch();
        if (chosen.has(value)) {
            chosen.delete(value);
        } else {
            chosen.add(value);
        }
        drawTradeDialog(LL.state.view);
    });
}

function updateDealControls() {
    if (!dealControls || !deal) {
        return;
    }
    const view = LL.state.view;
    const ready = !dealIsEmpty() && deal.giveCash <= view.yourCash;
    dealControls.send.disabled = !ready;
    dealControls.send.classList.toggle('ui-state-disabled', !ready);
    dealControls.summary.textContent = dealIsEmpty() ? 'Tap properties or enter cash to build an offer.'
        : `You give ${sideWords(deal.giveSpaces, deal.giveCash, deal.giveJailCards)}. `
            + `You get ${sideWords(deal.getSpaces, deal.getCash, deal.getJailCards)}.`;
}

function dealIsEmpty() {
    return deal.giveSpaces.size === 0 && deal.getSpaces.size === 0 && deal.giveJailCards.size === 0
        && deal.getJailCards.size === 0 && deal.giveCash === 0 && deal.getCash === 0;
}

/** Offer sends proposeTrade; Counter sends counterTrade, flipped back to the original trader's side. */
function sendDeal() {
    const view = LL.state.view;
    const mine = {
        giveSpaces: [...deal.giveSpaces].sort((a, b) => a - b),
        getSpaces: [...deal.getSpaces].sort((a, b) => a - b),
        giveCash: deal.giveCash,
        getCash: deal.getCash,
        giveJailCards: [...deal.giveJailCards],
        getJailCards: [...deal.getJailCards],
    };
    const sent = deal.counter
        ? LL.send('counterTrade', { terms: yourSide(view, mine) })
        : LL.send('proposeTrade', { partner: deal.other, terms: mine });
    if (sent) {
        sentDeal = {
            deal,
            offerDeadline: deal.counter ? view.trade.deadline : null,
            restore: deal.counter ? onClose : null,
        };
        if (deal.counter) {
            onClose = null; // the offer box isn't coming back unless the counter is refused (dealRefused)
        }
        Screens.close();
    }
}

/** Whether a view shows the sent deal arrived: a counter handed the trade on, a proposal opened one. */
function dealLanded(view, sent) {
    const t = view.trade;
    if (sent.deal.counter) {
        return !(t && t.awaiting === view.you && t.deadline === sent.offerDeadline);
    }
    return Boolean(t && t.trader === view.you);
}

/**
 * The server refused the offer or counter just sent: keep the deal so it can be fixed and resent. A counter's offer
 * box comes back (Counter then starts from the kept deal); a proposal reopens the Trade box if no screen is open.
 */
function dealRefused() {
    const sent = sentDeal;
    if (!sent) {
        return;
    }
    sentDeal = null;
    keptDeal = { deal: sent.deal, offerDeadline: sent.offerDeadline };
    if (sent.deal.counter) {
        if (sent.restore) {
            sent.restore();
        }
    } else if (mode === null) {
        Screens.open('trade');
    }
}

/** The deal a Trade box opens with: a kept refused deal that still fits, else the open offer (Counter) or none. */
function startingDeal(view, counter) {
    const kept = keptDeal;
    keptDeal = null;
    if (kept && view && kept.deal.counter === counter) {
        const t = view.trade;
        const fits = counter
            ? t && t.awaiting === view.you && t.deadline === kept.offerDeadline
            : list(view.legal && view.legal.tradePartners).includes(kept.deal.other);
        if (fits) {
            return kept.deal;
        }
    }
    return counter ? counterDeal(view) : null;
}

/** "Dean offers Strasburg and $200 for your Lititz." — read from the side of the one answering. */
function offerWords(view) {
    const t = view.trade;
    const mine = yourSide(view, t.terms);
    const offerer = LL.nameOf(t.awaiting === t.trader ? t.partner : t.trader);
    const gets = sideWords(mine.getSpaces, mine.getCash, mine.getJailCards);
    const gives = sideWords(mine.giveSpaces, mine.giveCash, mine.giveJailCards);
    const yours = list(mine.giveSpaces).length > 0 ? 'your ' : '';
    return `${offerer} offers ${gets} for ${yours}${gives}.`;
}

function fillOffer(view, onCounter) {
    const body = clear('ll-offer-body');
    const legal = view.legal || {};
    setTitle('offerDlg', view.trade.awaiting === view.trade.trader ? 'Counter offer' : 'Trade offer');
    body.append(el('p', 'll-dlg-text', offerWords(view)));
    const timer = el('p', 'll-dlg-timer');
    timer.append('Time to answer: ', LL.countdown(view.trade.deadline));
    body.append(timer);
    // Accept is simply off when the deal can't go through for you; no reason is given (spec §5.4 step 4).
    body.append(buttons(
        LL.button('Accept', () => LL.send('acceptTrade'), { disabled: !legal.canAcceptTrade }),
        LL.button('Decline', () => LL.send('declineTrade'), { cls: 'll-button-secondary' }),
        LL.button('Counter', onCounter, { cls: 'll-button-secondary' })));
}

/** Mirrors the server's trade notice: "Strasburg and $200", "nothing". */
function sideWords(spaces, cash, jailCards) {
    const parts = [...(spaces || [])].sort((a, b) => a - b).map((s) => spaceInfo(s).name);
    if (cash > 0) {
        parts.push(LL.money(cash));
    }
    parts.push(...[...(jailCards || [])].map(() => 'a Get out of jail free card'));
    if (parts.length === 0) {
        return 'nothing';
    }
    return parts.length === 1 ? parts[0] : `${parts.slice(0, -1).join(', ')} and ${parts[parts.length - 1]}`;
}

function jailCardsOf(view, playerId) {
    const p = (view.players || []).find((x) => x.id === playerId);
    return p ? list(p.jailCards) : [];
}

/** A whole number of dollars, at least 0. */
function cashValue(text) {
    const n = Math.floor(Number(text));
    return Number.isFinite(n) && n > 0 ? n : 0;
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
    const legal = (LL.state.view && LL.state.view.legal) || {};
    // While a transferred mortgage's 30-second decision is open it pays off at par (Game.payOffCost).
    const atPar = (legal.pendingMortgageDecisions || []).includes(space);
    const cost = atPar ? info.mortgageValue : payOffCost(info);
    showDialog('mortgageDlg', 'Pay off mortgage', 'll-mortgage-body',
        `Pay off ${info.name} for ${LL.money(cost)}?`,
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

/** The engine's Game.payOffCost outside an at-par window: the mortgage value plus 10%, rounded up. */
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
    setTitle(widgetVar, title);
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

function setTitle(widgetVar, title) {
    const w = LL.widget(widgetVar);
    if (w && w.jq) {
        w.jq.find('.ui-dialog-title').text(title);
    }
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
