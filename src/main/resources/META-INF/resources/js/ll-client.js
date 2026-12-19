// Lanco Landlords live client: the game socket, the latest view, and the page drawn from it.
// Plain ES module, no framework. Every redraw starts from the latest view (spec §9.4); buttons come only
// from view.legal, because the server decides what is allowed.

import { pawnColor, PAWN_OUTLINE } from './pawn-colors.js';

const BACKOFF_SECONDS = [1, 2, 4, 8];
const MAX_NOTICES = 20;
const COMING_SOON = 'Coming soon';

/** Close codes the server uses (live/GameSocket, live/Broadcaster). */
const CLOSE_NOT_A_PLAYER = 4401;
const CLOSE_REMOVED = 4403;
const CLOSE_GAME_GONE = 4404;
const CLOSE_NOT_STARTED = 4409;

/** Phases in which the current player's 60-second turn timer is running (it pauses otherwise). */
const TURN_TIMER_PHASES = new Set(['AWAITING_ROLL', 'AWAITING_BUY', 'AWAITING_END']);

const DECK_NAMES = { MARKET_DAY: 'Market Day', TOWN_HALL: 'Town Hall' };

const listeners = { view: [], events: [], rejected: [] };
let socket = null;
let gameCode = null;
let attempt = 0;
let reconnectTimer = null;
let stopped = false;
/** Date.now() when the current socket last received a message (or opened). */
let lastMessageAt = 0;
/** Back on screen, a socket silent for longer than this is taken for dead and replaced. */
const SILENT_SOCKET_MS = 20000;
let board = null;
let screens = null;
let boardReady = false;
/** True while the board plays a view's dice and moves; views that arrive meanwhile wait in queued. */
let animating = false;
/** The latest view that arrived during an animation, with every event that came in since. */
let queued = null;
let ticker = null;

/** Dialogs the player closed themselves, by widgetVar → the situation key they closed it for. */
const dismissed = {};
/** Dialogs this script is hiding right now, so their onHide isn't taken for the player closing them. */
const hidingByScript = new Set();
let cardTimer = null;
/** The other player whose box has its panel open (their properties and jail cards, never cash), or null. */
let openBox = null;

export const LL = {
    /** The latest view, the static board, and the server clock offset in ms (serverNow - receivedAt). */
    state: { view: null, board: null, you: null, offset: 0 },

    connect(code) {
        gameCode = code;
        stopped = false;
        wirePlayers();
        open();
        if (!ticker) {
            ticker = setInterval(tick, 250);
        }
    },

    send(type, payload = {}) {
        if (!socket || socket.readyState !== WebSocket.OPEN) {
            growl('Not connected. Try again in a moment.');
            return false;
        }
        socket.send(JSON.stringify({ ...payload, type }));
        return true;
    },

    on(eventName, fn) {
        if (!listeners[eventName]) {
            throw new Error('unknown event ' + eventName);
        }
        listeners[eventName].push(fn);
    },

    /** Date.now() on the server's clock, so every phone counts down to the same moment. */
    now() {
        return Date.now() + LL.state.offset;
    },

    /**
     * Plugs in the board drawing (js/board.js). The module gets mount(container, boardView) once the board is
     * known, animate(events) for each view's dice and moves, then render(view).
     */
    useBoard(module) {
        board = module;
        boardReady = false;
        initBoard();
        if (boardReady && LL.state.view) {
            board.render(LL.state.view);
        }
    },

    /**
     * Plugs in the Trade, Mortgage, Build and Sell screens (js/screens.js): the bar and the rent box open them, and
     * it fills the trade offer box.
     */
    useScreens(module) {
        screens = module;
    },

    // Exposed for the screens (js/screens.js and later tasks).
    nameOf,
    countdown,
    spaceName,
    money,
    growl,
    button,
    el,
    widget,
};

// ------------------------------------------------------------------ socket

function open() {
    clearTimeout(reconnectTimer);
    const scheme = location.protocol === 'https:' ? 'wss' : 'ws';
    const ws = new WebSocket(`${scheme}://${location.host}/ws/games/${encodeURIComponent(gameCode)}`);
    socket = ws;
    lastMessageAt = Date.now();
    ws.onmessage = (e) => {
        if (socket === ws) {
            lastMessageAt = Date.now();
            receive(JSON.parse(e.data));
        }
    };
    ws.onclose = (e) => {
        if (socket === ws) {
            closed(e.code);
        }
    };
}

/**
 * A phone that slept may hold a socket that died without a close (the server's pings notice it on its side and
 * show the player as away, spec §9.5). Back on screen, a socket that has been silent too long is replaced.
 */
function wakeUp() {
    if (document.hidden || stopped || !gameCode) {
        return;
    }
    if (socket === null) {
        open(); // a reconnect was waiting on its back-off; try now
        return;
    }
    if (Date.now() - lastMessageAt > SILENT_SOCKET_MS) {
        const stale = socket;
        socket = null; // its close event, if it ever comes, is ignored
        stale.close();
        open();
    }
}

document.addEventListener('visibilitychange', wakeUp);

function closed(code) {
    socket = null;
    if (stopped) {
        return;
    }
    switch (code) {
        case CLOSE_NOT_A_PLAYER:
        case CLOSE_GAME_GONE:
            stopped = true;
            location.href = '/index.xhtml';
            return;
        case CLOSE_REMOVED:
            showRemoved();
            return;
        case CLOSE_NOT_STARTED:
            stopped = true;
            location.href = '/lobby.xhtml?code=' + encodeURIComponent(gameCode);
            return;
        default: {
            const delay = BACKOFF_SECONDS[Math.min(attempt, BACKOFF_SECONDS.length - 1)];
            attempt++;
            setConnectionBanner(true);
            reconnectTimer = setTimeout(open, delay * 1000);
        }
    }
}

function receive(msg) {
    switch (msg.type) {
        case 'welcome':
            attempt = 0;
            setConnectionBanner(false);
            LL.state.you = msg.you;
            LL.state.board = msg.board;
            initBoard();
            break;
        case 'view':
            if (msg.view && msg.view.serverNow) {
                LL.state.offset = Date.parse(msg.view.serverNow) - Date.now();
            }
            show(msg.view, msg.events || []);
            break;
        case 'rejected':
            growl(msg.reason);
            emit('rejected', msg.reason);
            break;
        case 'removed':
            showRemoved();
            break;
        default:
            break;
    }
}

function emit(name, arg) {
    for (const fn of listeners[name]) {
        try {
            fn(arg);
        } catch (err) {
            console.error(err);
        }
    }
}

function showRemoved() {
    stopped = true;
    clearTimeout(reconnectTimer);
    setConnectionBanner(false);
    widget('removedDlg')?.show();
}

function setConnectionBanner(down) {
    const el = byId('ll-connection');
    if (el) {
        el.hidden = !down;
    }
}

function initBoard() {
    if (board && LL.state.board) {
        board.mount(byId('ll-board'), LL.state.board);
        boardReady = true;
    }
}

/**
 * Shows a view: the board first plays its dice and pawn moves, then the whole page is drawn from it. Views that
 * arrive during the animation are queued and only the latest is drawn, so a quick second roll can't tear the board.
 */
function show(view, events, earlier = []) {
    showCallRentNow(view);
    if (animating) {
        queued = { view, events: queued ? queued.events.concat(events) : events };
        return;
    }
    if (!board || !boardReady) {
        present(view, earlier.concat(events));
        return;
    }
    animating = true;
    Promise.resolve()
        .then(() => board.animate(events))
        .catch((err) => console.error(err))
        .then(() => {
            animating = false;
            if (queued) {
                const next = queued;
                queued = null;
                show(next.view, next.events, earlier.concat(events));
            } else {
                present(view, earlier.concat(events));
            }
        });
}

function present(view, events) {
    LL.state.view = view;
    render(view, events);
    emit('view', view);
    emit('events', events);
}

// ------------------------------------------------------------------ rendering from the view

function render(view, events) {
    renderPlayers(view);
    renderStatus(view);
    renderCash(view);
    renderActions(view);
    renderNotices(view);
    renderSettings(view);
    renderDialogs(view, events);
    if (board && boardReady) {
        board.render(view);
    }
    tick();
}

/**
 * The player strip (spec §4.3): your own box first, with your cash, properties and jail cards, then the others in
 * turn order from whoever plays after you. Tapping another player's box opens a panel below it with their properties
 * and jail cards (never their cash); one panel at a time, and tapping again closes it.
 */
function renderPlayers(view) {
    const strip = clear('ll-players');
    const order = boxOrder(view, view.players.filter((p) => p.status !== 'REMOVED'));
    if (openBox && !order.some((p) => p.id === openBox && p.id !== view.you)) {
        openBox = null;
    }
    for (const p of order) {
        const mine = p.id === view.you;
        const item = el('div', 'll-player');
        item.dataset.player = p.id;
        if (p.id === view.current && view.phase !== 'GAME_OVER') {
            item.classList.add('ll-player-current');
        }
        if (p.status === 'BANKRUPT') {
            item.classList.add('ll-player-bankrupt');
        }
        const head = el('div', 'll-player-head');
        head.append(pawnIcon(p.pawn));
        head.append(el('span', 'll-player-name', mine ? `${p.nickname} (you)` : p.nickname));
        if (p.status === 'BANKRUPT') {
            head.append(el('span', 'll-player-tag', 'bankrupt'));
        } else if (!p.connected) {
            head.append(el('span', 'll-player-tag', 'away'));
        }
        const deadline = timerFor(view, p.id);
        if (deadline) {
            head.append(countdown(deadline));
        }
        item.append(head);
        if (mine) {
            item.classList.add('ll-player-you');
            item.append(el('div', 'll-player-cash', `Cash ${money(view.yourCash)}`));
            item.append(holdings(view, p));
        } else {
            const open = openBox === p.id;
            item.dataset.llToggle = '1';
            item.setAttribute('role', 'button');
            item.tabIndex = 0;
            item.setAttribute('aria-expanded', String(open));
            item.setAttribute('aria-label', `${p.nickname}: ${open ? 'hide' : 'show'} properties`);
            item.append(el('span', 'll-player-caret pi ' + (open ? 'pi-chevron-up' : 'pi-chevron-down')));
        }
        strip.append(item);
        if (!mine && openBox === p.id) {
            const panel = el('div', 'll-player-panel');
            panel.append(el('div', 'll-player-panel-title', `${p.nickname}'s properties`));
            panel.append(holdings(view, p));
            strip.append(panel);
        }
    }
}

/** You first, then everyone else in turn order starting with whoever plays after you. */
function boxOrder(view, players) {
    const at = players.findIndex((p) => p.id === view.you);
    return at < 0 ? players : players.slice(at).concat(players.slice(0, at));
}

/** A player's properties as small icons (js/screens.js), then their jail cards as keys. Never their cash. */
function holdings(view, p) {
    const box = el('div', 'll-player-holdings');
    const deeds = (view.deeds || []).filter((d) => d.owner === p.id).sort((a, b) => a.space - b.space);
    const cards = Array.isArray(p.jailCards) ? p.jailCards : [];
    for (const d of deeds) {
        box.append(screens ? screens.propertyIcon(d) : el('span', 'll-deed ll-deed-small', spaceName(d.space)));
    }
    for (let n = 0; n < cards.length; n++) {
        box.append(screens ? screens.jailCardIcon() : el('span', 'll-deed ll-deed-small', 'Jail card'));
    }
    if (!box.hasChildNodes()) {
        box.append(el('span', 'll-player-none', 'No properties'));
    }
    return box;
}

/** Taps (and Enter or Space) on another player's box open or close its panel, unless Trade is picking a partner. */
function wirePlayers() {
    const strip = byId('ll-players');
    if (!strip || strip.dataset.llWired) {
        return;
    }
    strip.dataset.llWired = '1';
    const toggle = (e) => {
        const item = e.target.closest('.ll-player[data-ll-toggle]');
        if (!item || strip.classList.contains('ll-players-picking')) {
            return;
        }
        e.preventDefault();
        openBox = openBox === item.dataset.player ? null : item.dataset.player;
        if (LL.state.view) {
            renderPlayers(LL.state.view);
            strip.querySelector(`.ll-player[data-player="${CSS.escape(item.dataset.player)}"]`)?.focus();
        }
    };
    strip.addEventListener('click', toggle);
    strip.addEventListener('keydown', (e) => {
        if (e.key === 'Enter' || e.key === ' ') {
            toggle(e);
        }
    });
}

/** The running timer to show next to a player: the debt timer for a debtor, the turn timer for the current one. */
function timerFor(view, playerId) {
    if (view.phase === 'GAME_OVER') {
        return null;
    }
    if (view.trade && view.trade.awaiting === playerId) {
        return view.trade.deadline;
    }
    if (view.debt && view.debt.debtor === playerId) {
        return view.debt.deadline;
    }
    if (playerId === view.current && TURN_TIMER_PHASES.has(view.phase)) {
        return view.turnDeadline;
    }
    return null;
}

function renderStatus(view) {
    const status = byId('ll-status');
    status.classList.remove('ll-status-you');
    const paused = isPaused(view);
    byId('ll-paused').hidden = !paused;
    byId('ll-game').classList.toggle('ll-game-paused', paused);
    if (view.phase === 'GAME_OVER') {
        status.textContent = 'Game over';
    } else if (paused) {
        status.textContent = 'Paused by the host';
    } else if (view.phase === 'TRADE_OPEN' && view.trade) {
        const t = view.trade;
        if (t.awaiting === view.you) {
            status.textContent = 'Answer the trade offer';
        } else if (t.trader === view.you || t.partner === view.you) {
            status.textContent = `Waiting for ${nameOf(t.awaiting)}`;
        } else {
            status.textContent = `${nameOf(t.trader)} and ${nameOf(t.partner)} are trading.`;
        }
    } else if (view.current === view.you) {
        status.textContent = 'Your turn';
        status.classList.add('ll-status-you');
    } else {
        status.textContent = `${nameOf(view.current)}'s turn`;
    }
}

function renderCash(view) {
    byId('ll-cash').textContent = `Your cash: ${money(view.yourCash)}`;
}

/**
 * The action bar. Each item has a key naming its label and what it does; a button whose key is unchanged stays the
 * same DOM node, so a view arriving mid-tap (someone else's move) can't swap the button out from under a finger.
 */
function renderActions(view) {
    const bar = byId('ll-actions');
    const kept = new Map();
    for (const child of bar.children) {
        if (child.dataset.llKey) {
            kept.set(child.dataset.llKey, child);
        }
    }
    const nodes = actionItems(view).map(([key, make, update]) => {
        const node = kept.get(key) || make();
        node.dataset.llKey = key;
        if (update) {
            update(node);
        }
        return node;
    });
    // Touch only what changed: drop what's gone first, so a kept node is only ever moved when the order changes.
    const wanted = new Set(nodes);
    for (const child of [...bar.children]) {
        if (!wanted.has(child)) {
            child.remove();
        }
    }
    nodes.forEach((node, i) => {
        if (bar.children[i] !== node) {
            bar.insertBefore(node, bar.children[i] || null);
        }
    });
}

/** The bar's items for this view, in order: [key, make()] pairs. */
function actionItems(view) {
    const legal = view.legal || {};
    const me = seat(view, view.you);
    const items = [];

    if (me && me.status === 'BANKRUPT' && view.phase !== 'GAME_OVER') {
        items.push(['watching', watching]);
        return items;
    }
    // While paused nothing can be done but the host resuming (or ending, from the settings menu).
    if (isPaused(view)) {
        if (legal.canResume) {
            items.push(['resume', () => button('Resume game', () => LL.send('resumeGame'))]);
        }
        return items;
    }
    if (view.yourRentWindow) {
        items.push(['callRent', callRentButton]);
    }
    if (legal.canTrade) {
        items.push(['trade', () => button('Trade', () => openScreen('trade'))]);
    }
    if (nonEmpty(legal.mortgageable) || nonEmpty(legal.payOffable) || nonEmpty(legal.sellable)) {
        items.push(['mortgage', () => button('Mortgage', () => openScreen('mortgage'))]);
    }
    if (nonEmpty(legal.buildable)) {
        items.push(['build', () => button('Build', () => openScreen('build'))]);
    }
    if (legal.canRoll) {
        items.push([`roll:${rollLabel(legal)}`, () => rollButton(legal), (b) => holdRoll(b, legal)]);
    }
    if (legal.canEndTurn) {
        items.push(['endTurn', () => button('End turn', () => LL.send('endTurn'))]);
    }
    // A dialog the player closed can be reopened from the bar while its situation lasts.
    for (const d of DIALOGS) {
        if (d.reopen && dismissed[d.widget] !== undefined && dismissed[d.widget] === d.key(view)) {
            items.push(['reopen:' + d.widget, () => button(d.reopen, () => {
                delete dismissed[d.widget];
                renderDialogs(LL.state.view, []);
                renderActions(LL.state.view);
            }, { cls: 'll-button-secondary' })]);
        }
    }
    return items;
}

function callRentButton() {
    return button('Call rent', () => LL.send('callRent'), { cls: 'll-call-rent' });
}

/**
 * The owner's 5 seconds to call rent run on the server's clock from the landing (spec §6.2), so Call rent goes up
 * the moment the view arrives, while the board is still playing the dice and the walk; the full redraw follows.
 */
function showCallRentNow(view) {
    const bar = byId('ll-actions');
    if (!view || !view.yourRentWindow || isPaused(view) || !bar || bar.querySelector('[data-ll-key="callRent"]')) {
        return;
    }
    const b = callRentButton();
    b.dataset.llKey = 'callRent';
    bar.prepend(b);
}

/** Roll, Roll again: held back with a 5-second countdown until legal.rollAllowedAt (spec §6.2). */
function rollButton(legal) {
    const b = button(rollLabel(legal), () => LL.send('roll'));
    holdRoll(b, legal);
    return b;
}

function rollLabel(legal) {
    return legal.rollIsRollAgain ? 'Roll again' : 'Roll';
}

/** Sets (or lifts) the roll button's countdown hold; tick() draws it. */
function holdRoll(b, legal) {
    const allowedAt = instant(legal.rollAllowedAt);
    if (allowedAt) {
        b.dataset.llRollAt = allowedAt;
        b.dataset.llLabel = rollLabel(legal);
    } else if (b.dataset.llRollAt) {
        delete b.dataset.llRollAt;
        b.disabled = false;
        b.classList.remove('ui-state-disabled');
        b.querySelector('.ui-button-text').textContent = rollLabel(legal);
    }
}

function renderNotices(view) {
    const list = clear('ll-notices');
    for (const text of (view.recentNotices || []).slice(0, MAX_NOTICES)) {
        list.append(el('li', 'll-notice', text));
    }
}

// ------------------------------------------------------------------ host settings (spec §4.5)

/** The settings menu's items (game.xhtml), each greyed out unless view.legal allows it. */
const SETTINGS_ITEMS = [
    { cls: 'll-menu-pause', allowed: (legal) => legal.canPause, hideWhenOff: true },
    { cls: 'll-menu-resume', allowed: (legal) => legal.canResume, hideWhenOff: true },
    { cls: 'll-menu-end', allowed: (legal) => legal.canEndGame },
    { cls: 'll-menu-skip', allowed: (legal) => legal.canSkipTurn },
    { cls: 'll-menu-remove', allowed: (legal) => nonEmpty(legal.removable) },
];

/**
 * The gear shows on the host's phone only, so it moves to the new host after a HostChanged. The menu itself opens
 * from game.xhtml: #ll-settings is its trigger, so the button needs no click handler of its own.
 */
function renderSettings(view) {
    const box = clear('ll-settings');
    const host = view.youAreHost && view.phase !== 'GAME_OVER';
    if (host) {
        const b = button('', () => {}, { cls: 'll-icon-button' });
        b.setAttribute('aria-label', 'Settings');
        b.setAttribute('aria-haspopup', 'menu');
        b.title = 'Settings';
        b.querySelector('.ui-button-text').append(el('span', 'pi pi-cog'));
        box.append(b);
    } else {
        widget('settingsMenu')?.hide();
        hide('removeDlg');
        hide('confirmDlg');
    }
    const legal = view.legal || {};
    for (const item of SETTINGS_ITEMS) {
        const off = !host || !item.allowed(legal);
        for (const node of document.querySelectorAll('.' + item.cls)) {
            node.classList.toggle('ui-state-disabled', off);
            node.setAttribute('aria-disabled', String(off));
            if (item.hideWhenOff) {
                // Pause and Resume take turns in the menu: only the one that applies shows.
                const row = node.closest('li') || node;
                row.hidden = off;
                row.style.display = off ? 'none' : '';
            }
        }
    }
}

/** A settings menu choice (onclick in game.xhtml). Each asks first; the server checks again when it arrives. */
window.LLSettings = (choice) => {
    widget('settingsMenu')?.hide();
    const view = LL.state.view;
    if (!view || !view.youAreHost || view.phase === 'GAME_OVER') {
        return;
    }
    const legal = view.legal || {};
    if (choice === 'pauseGame' && legal.canPause) {
        LL.send('pauseGame');
    } else if (choice === 'resumeGame' && legal.canResume) {
        LL.send('resumeGame');
    } else if (choice === 'endGame' && legal.canEndGame) {
        askFirst("End the game now and show everyone's totals?", 'End game', () => LL.send('endGame'));
    } else if (choice === 'skipTurn' && legal.canSkipTurn) {
        const who = view.current;
        askFirst(`Skip ${nameOf(who)}'s turn? It won't count as a forfeit.`, 'Skip turn', () => {
            // The answer came later: skip only the turn the host was asked about.
            if (LL.state.view && LL.state.view.current === who) {
                LL.send('skipTurn');
            } else {
                growl(`${nameOf(who)}'s turn is already over.`);
            }
        });
    } else if (choice === 'removePlayer' && nonEmpty(legal.removable)) {
        pickPlayerToRemove(view);
    }
};

/** The removable players in turn order; picking one asks to confirm. */
function pickPlayerToRemove(view) {
    const body = clear('ll-remove-body');
    body.append(el('p', 'll-dlg-text', 'Remove which player?'));
    const buttons = el('div', 'll-dlg-buttons ll-remove-list');
    for (const p of view.players.filter((x) => view.legal.removable.includes(x.id))) {
        const b = button(p.nickname, () => {
            hide('removeDlg');
            askFirst(`Remove ${p.nickname} from the game?`, 'Remove',
                () => LL.send('removePlayer', { player: p.id }));
        }, { cls: 'll-button-secondary' });
        b.querySelector('.ui-button-text').prepend(pawnIcon(p.pawn));
        buttons.append(b);
    }
    body.append(buttons);
    widget('removeDlg')?.show();
}

function askFirst(question, yesLabel, onYes) {
    const body = clear('ll-confirm-body');
    body.append(el('p', 'll-dlg-text', question));
    const buttons = el('div', 'll-dlg-buttons');
    buttons.append(button(yesLabel, () => {
        hide('confirmDlg');
        onYes();
    }));
    buttons.append(button('Cancel', () => hide('confirmDlg'), { cls: 'll-button-secondary' }));
    body.append(buttons);
    widget('confirmDlg')?.show();
}

/** A bankrupt player keeps the board and the player boxes, but has no actions (spec §7.4). */
function watching() {
    const box = el('div', 'll-watching');
    box.append(el('span', 'll-watching-text', "You're watching."), leaveLink());
    return box;
}

function leaveLink() {
    const a = el('a', 'll-leave', 'Leave');
    a.href = '/index.xhtml';
    return a;
}

// ------------------------------------------------------------------ dialogs

/**
 * Each dialog shows while its situation lasts. key(view) names the situation (null when there is none), so a
 * dialog the player closed stays closed until the situation changes; reopen labels the button that brings it back.
 */
const DIALOGS = [
    {
        widget: 'decisionDlg',
        key: (v) => {
            const pending = sorted(v.legal && v.legal.pendingMortgageDecisions);
            return pending.length ? 'decide:' + pending[0] : null;
        },
        fill: fillDecision,
    },
    {
        widget: 'rentDlg',
        reopen: 'Pay',
        key: (v) => (v.debt && v.debt.debtor === v.you && v.phase !== 'GAME_OVER'
            ? `debt:${v.debt.creditor}:${v.debt.amount}:${v.debt.reason}` : null),
        fill: fillRent,
    },
    {
        widget: 'buyDlg',
        reopen: 'Buy or pass',
        key: (v) => (v.legal && v.legal.canBuy ? 'buy:' + positionOf(v, v.you) : null),
        fill: fillBuy,
    },
    {
        widget: 'jailDlg',
        reopen: 'Jail options',
        key: (v) => {
            const me = seat(v, v.you);
            const legal = v.legal || {};
            return me && me.inJail && v.current === v.you && v.phase === 'AWAITING_ROLL'
                && (legal.canRoll || legal.canPayJailFine || legal.canUseJailCard) ? 'jail' : null;
        },
        fill: fillJail,
    },
    {
        // The trade offer (or counter) waiting on you; each counter has a new deadline, so a new key.
        widget: 'offerDlg',
        key: (v) => (screens && v.trade && v.trade.terms && v.trade.awaiting === v.you && v.phase !== 'GAME_OVER'
            ? 'offer:' + v.trade.deadline : null),
        fill: (v) => screens.fillOffer(v, openCounter),
    },
    {
        widget: 'resultsDlg',
        reopen: 'Results',
        key: (v) => (v.phase === 'GAME_OVER' && v.results ? 'results' : null),
        fill: fillResults,
    },
];

function renderDialogs(view, events) {
    for (const d of DIALOGS) {
        const key = d.key(view);
        if (key === null) {
            delete dismissed[d.widget];
            hide(d.widget);
            continue;
        }
        if (dismissed[d.widget] === key) {
            hide(d.widget);
            continue;
        }
        delete dismissed[d.widget];
        d.fill(view);
        const w = widget(d.widget);
        if (w && !w.isVisible()) {
            w.show();
        }
    }
    for (const e of events) {
        if (e.type === 'CardDrawn') {
            showCard(view, e);
        }
    }
}

/** onHide of every dialog: when the player closed it (not this script), keep it closed for this situation. */
window.LLDialogHidden = (widgetVar) => {
    if (hidingByScript.has(widgetVar)) {
        return;
    }
    const d = DIALOGS.find((x) => x.widget === widgetVar);
    const view = LL.state.view;
    if (d && view) {
        const key = d.key(view);
        if (key !== null) {
            dismissed[widgetVar] = key;
            renderActions(view);
        }
    }
};

function hide(widgetVar) {
    const w = widget(widgetVar);
    if (w && w.isVisible()) {
        hidingByScript.add(widgetVar);
        try {
            w.hide();
        } finally {
            hidingByScript.delete(widgetVar);
        }
    }
}

function fillBuy(view) {
    const body = clear('ll-buy-body');
    const space = boardSpace(positionOf(view, view.you));
    const legal = view.legal;
    body.append(el('p', 'll-dlg-text', `Buy ${space ? space.name : 'this property'} for ${money(space ? space.price : 0)}?`));
    const buttons = el('div', 'll-dlg-buttons');
    buttons.append(legal.buyAffordable
        ? button('Buy', () => LL.send('buy'))
        : button('Not enough cash', null, { disabled: true }));
    buttons.append(button('Pass', () => LL.send('pass'), { cls: 'll-button-secondary' }));
    body.append(buttons);
}

function fillRent(view) {
    const body = clear('ll-rent-body');
    const debt = view.debt;
    const legal = view.legal || {};
    body.append(el('p', 'll-dlg-text', debtText(debt)));
    const timer = el('p', 'll-dlg-timer');
    timer.append('Time to pay: ', countdown(debt.deadline));
    body.append(timer);
    const buttons = el('div', 'll-dlg-buttons');
    buttons.append(button('Pay', () => LL.send('payDebt'), { disabled: !legal.canPayDebt }));
    buttons.append(button('Mortgage', () => openScreen('mortgage'), {
        cls: 'll-button-secondary',
        disabled: !(nonEmpty(legal.mortgageable) || nonEmpty(legal.payOffable) || nonEmpty(legal.sellable)),
    }));
    buttons.append(button('Sell buildings', () => openScreen('sell'),
        { cls: 'll-button-secondary', disabled: !nonEmpty(legal.sellable) }));
    if (legal.canTrade) {
        buttons.append(button('Trade', () => openScreen('trade'), { cls: 'll-button-secondary' }));
    }
    body.append(buttons);
}

/** "Sam called rent. You owe $35 for Strasburg" (spec §6.2); other debts say what they are for. */
function debtText(debt) {
    const rentPrefix = 'rent for ';
    if (debt.creditor && debt.reason && debt.reason.startsWith(rentPrefix)) {
        return `${nameOf(debt.creditor)} called rent. You owe ${money(debt.amount)} for `
            + debt.reason.substring(rentPrefix.length);
    }
    const to = debt.creditor ? nameOf(debt.creditor) : 'the bank';
    return `You owe ${money(debt.amount)} to ${to}` + (debt.reason ? ` (${debt.reason})` : '');
}

function fillJail(view) {
    const body = clear('ll-jail-body');
    const legal = view.legal || {};
    body.append(el('p', 'll-dlg-text', 'You are in jail. Pay $50, use a card, or roll for doubles.'));
    const buttons = el('div', 'll-dlg-buttons');
    buttons.append(button('Pay $50', () => LL.send('payJailFine'), { disabled: !legal.canPayJailFine }));
    if (legal.canUseJailCard) {
        buttons.append(button('Use card', () => LL.send('useJailCard')));
    }
    if (legal.canRoll) {
        buttons.append(rollButton(legal));
    }
    body.append(buttons);
}

function fillDecision(view) {
    const body = clear('ll-decision-body');
    const space = sorted(view.legal.pendingMortgageDecisions)[0];
    const info = boardSpace(space);
    const name = info ? info.name : 'this property';
    const cost = info ? info.mortgageValue : 0;
    body.append(el('p', 'll-dlg-text',
        `Pay off the mortgage on ${name} now for ${money(cost)}, or keep it mortgaged?`));
    const buttons = el('div', 'll-dlg-buttons');
    buttons.append(button('Pay off now', () => LL.send('decideMortgage', { space, payOffNow: true })));
    buttons.append(button('Keep mortgaged', () => LL.send('decideMortgage', { space, payOffNow: false }),
        { cls: 'll-button-secondary' }));
    body.append(buttons);
}

/**
 * The final results in the server's order, the winner first (spec §7.1). After an early end every line has its
 * liquidation value; when one player is left standing, "Sam wins!" comes first and the others follow without totals.
 */
function fillResults(view) {
    const body = clear('ll-results-body');
    const standing = view.players.filter((p) => p.status === 'ACTIVE');
    const lastStanding = standing.length === 1 && view.results.length > 0
        && view.results[0].player === standing[0].id;
    let rows = view.results;
    if (lastStanding) {
        body.append(el('p', 'll-dlg-text ll-winner', `${nameOf(view.results[0].player)} wins!`));
        rows = view.results.slice(1);
    }
    if (rows.length > 0) {
        const table = el('table', 'll-results');
        const head = el('tr');
        head.append(el('th', null, '#'), el('th', null, 'Player'));
        if (!lastStanding) {
            head.append(el('th', 'll-num', 'Total'));
        }
        table.append(head);
        const firstPlace = lastStanding ? 2 : 1;
        rows.forEach((r, i) => {
            const row = el('tr', !lastStanding && i === 0 ? 'll-winner' : null);
            const who = el('td', 'll-results-player');
            const p = seat(view, r.player);
            if (p) {
                who.append(pawnIcon(p.pawn));
            }
            who.append(nameOf(r.player));
            if (p && p.status !== 'ACTIVE') {
                who.append(el('span', 'll-player-tag', p.status === 'REMOVED' ? 'removed' : 'bankrupt'));
            }
            row.append(el('td', null, String(firstPlace + i)), who);
            if (!lastStanding) {
                row.append(el('td', 'll-num', money(r.liquidationValue)));
            }
            table.append(row);
        });
        body.append(table);
    }
    const buttons = el('div', 'll-dlg-buttons ll-results-buttons');
    buttons.append(leaveLink());
    body.append(buttons);
}

/** Everyone sees the card; only the player who drew it gets OK (spec §6.8). */
function showCard(view, e) {
    const body = clear('ll-card-body');
    const face = el('div', 'll-card-face');
    face.append(el('div', 'll-card-deck', DECK_NAMES[e.deck] || e.deck));
    face.append(el('p', 'll-card-text', e.text));
    body.append(face);
    clearTimeout(cardTimer);
    if (e.player === view.you) {
        const buttons = el('div', 'll-dlg-buttons');
        buttons.append(button('OK', () => hide('cardDlg')));
        body.append(buttons);
    } else {
        body.append(el('p', 'll-dlg-note', `${nameOf(e.player)} drew this card.`));
        cardTimer = setTimeout(() => hide('cardDlg'), 6000);
    }
    widget('cardDlg')?.show();
}

// ------------------------------------------------------------------ countdowns

/**
 * Once every 250 ms: countdown text and the roll button's 5-second hold, all on server time. While the host has
 * paused the game every countdown stands still at what was left when it paused.
 */
function tick() {
    const now = clockNow();
    for (const node of document.querySelectorAll('[data-ll-deadline]')) {
        const left = secondsLeft(node.dataset.llDeadline, now);
        node.textContent = left + 's';
    }
    for (const b of document.querySelectorAll('[data-ll-roll-at]')) {
        const left = secondsLeft(b.dataset.llRollAt, now);
        b.disabled = left > 0;
        b.classList.toggle('ui-state-disabled', left > 0);
        b.querySelector('.ui-button-text').textContent = left > 0
            ? `${b.dataset.llLabel} (${left})` : b.dataset.llLabel;
    }
}

function secondsLeft(iso, now) {
    return Math.max(0, Math.ceil((Date.parse(iso) - now) / 1000));
}

function countdown(deadline) {
    const span = el('span', 'll-countdown');
    span.dataset.llDeadline = deadline;
    span.textContent = secondsLeft(deadline, clockNow()) + 's';
    return span;
}

/** The moment countdowns count to: server time, or the moment of the pause while the game is paused. */
function clockNow() {
    const view = LL.state.view;
    return isPaused(view) && view.pausedAt ? Date.parse(view.pausedAt) : LL.now();
}

function isPaused(view) {
    return Boolean(view && view.paused && view.phase !== 'GAME_OVER');
}

// ------------------------------------------------------------------ helpers

/**
 * Opens the Trade, Mortgage, Build or Sell screen (js/screens.js). Opened from the rent box, the box steps aside
 * while the screen is up and comes back when it closes, with Pay lit once the player has raised enough (spec §6.2).
 */
function openScreen(name) {
    if (!screens) {
        comingSoon();
        return;
    }
    screens.open(name, { onClose: stepAside('rentDlg') });
}

/** Counter: the offer box steps aside for the Trade box, pre-filled with the offer, and comes back on Cancel. */
function openCounter() {
    screens.open('trade', { counter: true, onClose: stepAside('offerDlg') });
}

/** Hides a dialog that is showing for its situation; returns what brings it back, or null if it wasn't showing. */
function stepAside(widgetVar) {
    const d = DIALOGS.find((x) => x.widget === widgetVar);
    const view = LL.state.view;
    const key = view ? d.key(view) : null;
    if (key === null || dismissed[widgetVar] === key) {
        return null;
    }
    dismissed[widgetVar] = key;
    hide(widgetVar);
    return () => {
        delete dismissed[widgetVar];
        if (LL.state.view) {
            renderDialogs(LL.state.view, []);
            renderActions(LL.state.view);
        }
    };
}

function comingSoon() {
    LL.send('touch');
    growl(COMING_SOON);
}

function growl(text) {
    const w = widget('growl');
    if (w) {
        w.add({ severity: 'warn', summary: text, detail: '' });
    } else {
        console.warn(text);
    }
}

function widget(name) {
    return window.PrimeFaces && window.PrimeFaces.widgets ? window.PrimeFaces.widgets[name] : undefined;
}

function nameOf(playerId) {
    const p = seat(LL.state.view, playerId);
    return p ? p.nickname : '';
}

function seat(view, playerId) {
    return view ? view.players.find((p) => p.id === playerId) : undefined;
}

function positionOf(view, playerId) {
    const p = seat(view, playerId);
    return p ? p.position : -1;
}

function boardSpace(index) {
    return LL.state.board ? LL.state.board.spaces.find((s) => s.index === index) : undefined;
}

function spaceName(index) {
    const s = boardSpace(index);
    return s ? s.name : '';
}

function money(amount) {
    return '$' + Number(amount).toLocaleString('en-US');
}

/** An Optional<Instant> arrives as the ISO string or null. */
function instant(value) {
    return typeof value === 'string' ? value : null;
}

function nonEmpty(list) {
    return Array.isArray(list) && list.length > 0;
}

function sorted(list) {
    return Array.isArray(list) ? [...list].sort((a, b) => a - b) : [];
}

/** The player's pawn in its colour (js/pawn-colors.js), on a small cream disc like the board, outlined in ink. */
function pawnIcon(pawn) {
    const ns = 'http://www.w3.org/2000/svg';
    const svg = document.createElementNS(ns, 'svg');
    svg.setAttribute('class', 'll-pawn');
    svg.setAttribute('width', '28');
    svg.setAttribute('height', '28');
    svg.setAttribute('viewBox', '0 0 32 32');
    svg.setAttribute('aria-hidden', 'true');
    const disc = document.createElementNS(ns, 'circle');
    for (const [k, v] of Object.entries({ cx: 16, cy: 16, r: 15.4, fill: '#F5EFE0', stroke: PAWN_OUTLINE, 'stroke-width': 1 })) {
        disc.setAttribute(k, String(v));
    }
    const use = document.createElementNS(ns, 'use');
    for (const [k, v] of Object.entries({
        href: '/img/pawns.svg#pawn-' + pawn, x: 4, y: 4, width: 24, height: 24, color: pawnColor(pawn),
        stroke: PAWN_OUTLINE, 'stroke-width': 1.4, 'stroke-linejoin': 'round', 'paint-order': 'stroke',
    })) {
        use.setAttribute(k, String(v));
    }
    svg.append(disc, use);
    return svg;
}

/** A PrimeFaces-styled button. onClick null makes a button that only shows text (e.g. "Not enough cash"). */
function button(label, onClick, { disabled = false, cls = null } = {}) {
    const b = el('button', 'ui-button ui-widget ui-corner-all ui-button-text-only ll-button');
    b.type = 'button';
    if (cls) {
        b.classList.add(...cls.split(' '));
    }
    b.append(el('span', 'ui-button-text ui-c', label));
    if (disabled || !onClick) {
        b.disabled = true;
        b.classList.add('ui-state-disabled');
    } else {
        b.addEventListener('click', onClick);
    }
    return b;
}

function el(tag, cls, text) {
    const node = document.createElement(tag);
    if (cls) {
        node.className = cls;
    }
    if (text !== undefined && text !== null) {
        node.textContent = text;
    }
    return node;
}

function byId(id) {
    return document.getElementById(id);
}

function clear(id) {
    const node = byId(id);
    node.replaceChildren();
    return node;
}
