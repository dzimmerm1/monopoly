package com.landlord.rules;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * One game in progress: the rules engine (spec §5–§7). Mutable; the session layer guards each game
 * with its own lock. Every command is checked fully before anything changes, so a rejected command
 * leaves the game exactly as it was.
 */
public final class Game {

    public record NewPlayer(PlayerId id, String nickname, Pawn pawn) {
    }

    private final Board board;
    private final Dice dice;
    private final Map<DeckType, Deque<Card>> decks = new EnumMap<>(DeckType.class);
    /** Jail cards taken out of their decks while players hold them. */
    private final Map<DeckType, Deque<Card>> jailCardsHeld = new EnumMap<>(DeckType.class);
    private final List<Player> players = new ArrayList<>();
    private final Map<Integer, Deed> deeds = new HashMap<>();
    private PlayerId host;
    private int currentIndex;
    private Phase turnPhase = Phase.AWAITING_ROLL;
    /** Final standings, set when the game ends. */
    private List<Result> finalResults;
    private int bankHouses = Rules.BANK_HOUSES;
    private int bankHotels = Rules.BANK_HOTELS;
    private int[] lastRoll = {0, 0};
    private int doublesThisTurn;
    private boolean pendingDouble;
    private Instant turnDeadline;
    private Instant rollAllowedAt;
    private RentWindow rentWindow;
    private Debt debt;
    private final Deque<Debt> queuedDebts = new ArrayDeque<>();
    private Instant landedAt;
    /** Transferred mortgaged properties awaiting the new owner's choice: space -> deadline (spec §6.5). */
    private final Map<Integer, Instant> mortgageDecisions = new java.util.TreeMap<>();
    private TradeOffer trade;
    /** Players out of the game, in the order they left. */
    private final List<PlayerId> eliminated = new ArrayList<>();
    /** When the host paused the game, or null while it runs. */
    private Instant pausedAt;

    /** Events collected while handling the current command or tick. */
    private List<Event> out = new ArrayList<>();

    private Game(Board board, Dice dice) {
        this.board = board;
        this.dice = dice;
    }

    public static Game start(Board board, Map<DeckType, List<Card>> decks, List<NewPlayer> players,
                             PlayerId host, Dice dice, Shuffler shuffler, Instant now) {
        if (players.size() < 2 || players.size() > 6) {
            throw new IllegalArgumentException("a game needs 2 to 6 players");
        }
        Game g = new Game(board, dice);
        for (NewPlayer np : players) {
            g.players.add(new Player(np.id(), np.nickname(), np.pawn(), Rules.START_CASH));
        }
        for (DeckType d : DeckType.values()) {
            g.decks.put(d, new ArrayDeque<>(shuffler.shuffle(decks.getOrDefault(d, List.of()))));
        }
        g.host = host;
        g.turnDeadline = now.plusSeconds(Rules.TURN_SECONDS);
        return g;
    }

    // ------------------------------------------------------------------ commands

    public Outcome apply(PlayerId actor, Command command, Instant now) {
        Player who = player(actor);
        if (who == null) {
            throw new RejectedException("unknown player");
        }
        if (phase() == Phase.GAME_OVER) {
            throw new RejectedException("the game is over");
        }
        if (pausedAt != null && !(command instanceof Command.ResumeGame || command instanceof Command.EndGameEarly)) {
            throw new RejectedException("the game is paused");
        }
        out = new ArrayList<>();
        if (command instanceof Command.PauseGame || command instanceof Command.ResumeGame) {
            // Neither restarts a timer: pausing stops them all, resuming carries each on from where it stopped.
            if (command instanceof Command.PauseGame) {
                pause(who, now);
            } else {
                resume(who, now);
            }
            who.setConsecutiveForfeits(0);
            return new Outcome(out);
        }
        switch (command) {
            case Command.Roll r -> roll(who, now);
            case Command.Touch t -> requireCurrent(who);
            case Command.EndTurn e -> endTurn(who, now);
            case Command.Buy b -> buy(who);
            case Command.Pass p -> pass(who);
            case Command.CallRent c -> callRent(who, now);
            case Command.PayDebt p -> payDebt(who, now);
            case Command.Build b -> build(who, b.housesBySpace());
            case Command.SellBuilding s -> {
                requireMayManageProperty(who);
                sellOne(who, s.space());
            }
            case Command.SellGroup s -> {
                requireMayManageProperty(who);
                sellGroup(who, s.group());
            }
            case Command.Mortgage m -> {
                requireMayManageProperty(who);
                mortgage(who, m.space());
            }
            case Command.PayOffMortgage m -> payOffMortgage(who, m.space());
            case Command.DecideTransferredMortgage d -> decideTransferred(who, d.space(), d.payOffNow(), now);
            case Command.PayJailFine j -> payJailFine(who);
            case Command.UseJailCard j -> useJailCard(who);
            case Command.ProposeTrade t -> proposeTrade(who, t.partner(), t.terms(), now);
            case Command.AcceptTrade a -> acceptTrade(who, now);
            case Command.DeclineTrade d -> {
                requireAwaiting(who);
                closeTrade(now);
                out.add(new Event.TradeDeclined(who.id(), false));
            }
            case Command.CounterTrade c -> counterTrade(who, c.terms(), now);
            case Command.SkipTurn s -> hostSkip(who, now);
            case Command.RemovePlayer r -> hostRemove(who, r.player(), now);
            case Command.EndGameEarly e -> endEarly(who);
            case Command.PauseGame p -> throw new IllegalStateException("handled above");
            case Command.ResumeGame r -> throw new IllegalStateException("handled above");
        }
        cancelUnfundedTrade(now);
        afterAccepted(who, command instanceof Command.Touch, now);
        return new Outcome(out);
    }

    /** Handles timeouts. Called by the session layer about once a second. */
    public Outcome tick(Instant now) {
        out = new ArrayList<>();
        if (phase() != Phase.GAME_OVER && pausedAt == null) {
            if (trade != null && now.isAfter(trade.deadline())) {
                PlayerId by = trade.awaiting();
                closeTrade(now);
                out.add(new Event.TradeDeclined(by, true));
            }
            // A debt waits while a trade is open: the trade itself times out within 30 seconds.
            if (debt != null && trade == null && now.isAfter(debt.deadline())) {
                autoPay(now);
            }
            if (phase() != Phase.GAME_OVER) {
                expireMortgageDecisions(now);
            }
            if (phase() != Phase.GAME_OVER && !timerPaused() && now.isAfter(turnDeadline)) {
                passTurnFor(true, now);
            }
            cancelUnfundedTrade(now);
        }
        return new Outcome(out);
    }

    // ------------------------------------------------------------------ automatic payment and bankruptcy (spec §6.7, §7)

    private void autoPay(Instant now) {
        Debt d = debt;
        Player debtor = player(d.debtor());
        List<String> raisedBy = Liquidator.raise(this, d.debtor(), d.amount());
        if (debtor.cash() >= d.amount()) {
            settleDebt(raisedBy, true, now);
        } else {
            goBankrupt(debtor, now);
        }
    }

    private void goBankrupt(Player debtor, Instant now) {
        Debt d = debt;
        PlayerId creditorId = d.creditor() != null && player(d.creditor()).isActive() ? d.creditor() : null;
        Player creditor = creditorId == null ? null : player(creditorId);
        debtor.setStatus(PlayerStatus.BANKRUPT);
        eliminated.add(debtor.id());
        out.add(new Event.Bankrupt(debtor.id(), creditorId));
        passHostFrom(debtor);

        clearOpenBusiness(debtor.id(), now);

        boolean wasCurrent = debtor == current();
        if (wasCurrent && activeCount() > 1) {
            advanceTurn(now);
        }

        List<Integer> spaces = deeds.entrySet().stream()
                .filter(e -> e.getValue().owner().equals(debtor.id()))
                .map(Map.Entry::getKey).sorted().toList();
        int buildingRefund = 0;
        for (Integer space : spaces) {
            Deed deed = deeds.get(space);
            if (deed.buildings() > 0) {
                if (deed.hasHotel()) {
                    bankHotels++;
                } else {
                    bankHouses += deed.buildings();
                }
                buildingRefund += deed.buildings() * board.space(space).houseCost() / 2;
                deeds.put(space, deed.withBuildings(0));
            }
            dropMortgageDecision(space, now);
        }
        if (creditor != null) {
            creditor.addCash(debtor.cash() + buildingRefund);
            for (DeckType card : List.copyOf(debtor.jailCards())) {
                debtor.jailCardsMutable().remove(card);
                creditor.jailCardsMutable().add(card);
            }
            debtor.setCash(0);
            for (Integer space : spaces) {
                transferDeed(space, creditorId, now);
            }
        } else {
            returnAssetsToBank(debtor, now);
        }
        if (activeCount() <= 1) {
            endWithLastStanding();
        }
    }

    /**
     * Ends everything a departing player is part of: their debts are written off, debts owed to them go
     * to the bank, and a trade or rent window involving them closes.
     */
    private void clearOpenBusiness(PlayerId gone, Instant now) {
        queuedDebts.removeIf(q -> q.debtor().equals(gone));
        List<Debt> kept = queuedDebts.stream()
                .map(q -> gone.equals(q.creditor()) ? q.withCreditor(null) : q).toList();
        queuedDebts.clear();
        queuedDebts.addAll(kept);
        if (rentWindow != null && (rentWindow.owner().equals(gone) || rentWindow.lander().equals(gone))) {
            rentWindow = null;
        }
        if (trade != null && (trade.trader().equals(gone) || trade.partner().equals(gone))) {
            closeTrade(now);
        }
        if (debt != null) {
            if (debt.debtor().equals(gone)) {
                closeDebt(now);
            } else if (gone.equals(debt.creditor())) {
                debt = debt.withCreditor(null);
            }
        }
    }

    /** Buildings to the bank's supply, deeds unowned and unmortgaged, jail cards to their decks, cash gone (spec §7.3, §7.5). */
    private void returnAssetsToBank(Player p, Instant now) {
        List<Integer> spaces = deeds.entrySet().stream()
                .filter(e -> e.getValue().owner().equals(p.id()))
                .map(Map.Entry::getKey).sorted().toList();
        for (Integer space : spaces) {
            Deed deed = deeds.get(space);
            if (deed.hasHotel()) {
                bankHotels++;
            } else {
                bankHouses += deed.buildings();
            }
            dropMortgageDecision(space, now);
            deeds.remove(space);
        }
        for (DeckType card : List.copyOf(p.jailCards())) {
            returnJailCard(p, card);
        }
        p.setCash(0);
    }

    // ------------------------------------------------------------------ timers, forfeits and host actions (spec §4.5, §5.7, §7.5)

    /** A forfeit (counted) or a host skip (not counted): the turn passes as if the player had ended it. */
    private void passTurnFor(boolean counted, Instant now) {
        Player cur = current();
        if (trade != null) {
            closeTrade(now); // only the current player can have proposed it
        }
        if (turnPhase == Phase.AWAITING_BUY) {
            out.add(new Event.Passed(cur.id(), cur.position()));
            turnPhase = Phase.AWAITING_END;
        }
        pendingDouble = false;
        if (!counted) {
            out.add(new Event.TurnSkipped(cur.id()));
            advanceTurn(now);
            return;
        }
        out.add(new Event.TurnForfeited(cur.id()));
        cur.setConsecutiveForfeits(cur.consecutiveForfeits() + 1);
        if (cur.consecutiveForfeits() >= Rules.FORFEITS_TO_REMOVE) {
            removePlayer(cur, now);
        } else {
            advanceTurn(now);
        }
    }

    private void removePlayer(Player target, Instant now) {
        boolean wasCurrent = target == current();
        target.setStatus(PlayerStatus.REMOVED);
        eliminated.add(target.id());
        clearOpenBusiness(target.id(), now);
        returnAssetsToBank(target, now);
        out.add(new Event.PlayerRemoved(target.id()));
        passHostFrom(target);
        if (activeCount() <= 1) {
            endWithLastStanding();
        } else if (wasCurrent) {
            advanceTurn(now);
        }
    }

    /** A host who leaves play hands the role to the next active player in turn order. */
    private void passHostFrom(Player gone) {
        if (!gone.id().equals(host)) {
            return;
        }
        int n = players.size();
        int at = players.indexOf(gone);
        for (int step = 1; step < n; step++) {
            Player next = players.get((at + step) % n);
            if (next.isActive()) {
                host = next.id();
                out.add(new Event.HostChanged(host));
                return;
            }
        }
    }

    private void requireHost(Player who) {
        if (!who.id().equals(host)) {
            throw new RejectedException("only the host can do that");
        }
    }

    private void hostSkip(Player who, Instant now) {
        requireHost(who);
        passTurnFor(false, now);
    }

    private void hostRemove(Player who, PlayerId targetId, Instant now) {
        requireHost(who);
        Player target = player(targetId);
        if (target == null || !target.isActive()) {
            throw new RejectedException("that player isn't in the game");
        }
        if (target == who) {
            throw new RejectedException("the host can't remove themselves");
        }
        removePlayer(target, now);
    }

    private void pause(Player who, Instant now) {
        requireHost(who);
        pausedAt = now;
        out.add(new Event.GamePaused(who.id()));
    }

    /** Every deadline moves on by the time spent paused, so each timer carries on from where it stopped. */
    private void resume(Player who, Instant now) {
        requireHost(who);
        if (pausedAt == null) {
            throw new RejectedException("the game isn't paused");
        }
        java.time.Duration paused = java.time.Duration.between(pausedAt, now);
        if (paused.isNegative()) {
            paused = java.time.Duration.ZERO;
        }
        pausedAt = null;
        turnDeadline = turnDeadline.plus(paused);
        if (rollAllowedAt != null) {
            rollAllowedAt = rollAllowedAt.plus(paused);
        }
        if (landedAt != null) {
            landedAt = landedAt.plus(paused);
        }
        if (debt != null) {
            debt = debt.withDeadline(debt.deadline().plus(paused));
        }
        if (trade != null) {
            trade = new TradeOffer(trade.trader(), trade.partner(), trade.terms(), trade.awaiting(),
                    trade.deadline().plus(paused));
        }
        for (Map.Entry<Integer, Instant> e : mortgageDecisions.entrySet()) {
            e.setValue(e.getValue().plus(paused));
        }
        out.add(new Event.GameResumed(who.id()));
    }

    private void endEarly(Player who) {
        requireHost(who);
        List<Result> results = players.stream().filter(Player::isActive)
                .map(p -> new Result(p.id(), liquidationValue(p.id())))
                .sorted(java.util.Comparator.comparingInt(Result::liquidationValue).reversed())
                .toList();
        endGame(results);
    }

    public static int liquidationValue(Game g, PlayerId p) {
        return g.liquidationValue(p);
    }

    private void dropMortgageDecision(int space, Instant now) {
        if (mortgageDecisions.containsKey(space)) {
            resolveDecision(space, now);
        }
    }

    private long activeCount() {
        return players.stream().filter(Player::isActive).count();
    }

    /** The cash a player would have after selling every building and mortgaging every deed (spec §7.1). */
    public int liquidationValue(PlayerId id) {
        Player p = player(id);
        int value = p.cash();
        for (Map.Entry<Integer, Deed> e : deeds.entrySet()) {
            Deed d = e.getValue();
            if (d.owner().equals(id)) {
                Space s = board.space(e.getKey());
                value += d.buildings() * s.houseCost() / 2;
                if (!d.mortgaged()) {
                    value += s.mortgageValue();
                }
            }
        }
        return value;
    }

    private void endWithLastStanding() {
        List<Result> results = new ArrayList<>();
        for (Player p : players) {
            if (p.isActive()) {
                results.add(new Result(p.id(), liquidationValue(p.id())));
            }
        }
        for (int i = eliminated.size() - 1; i >= 0; i--) {
            results.add(new Result(eliminated.get(i), 0));
        }
        endGame(results);
    }

    void endGame(List<Result> results) {
        finalResults = List.copyOf(results);
        turnPhase = Phase.GAME_OVER;
        pausedAt = null;
        trade = null;
        debt = null;
        queuedDebts.clear();
        rentWindow = null;
        mortgageDecisions.clear();
        out.add(new Event.GameOver(results));
    }

    /** A Touch counts as a move for the turn timer and forfeits, but never extends a payment deadline. */
    private void afterAccepted(Player who, boolean touch, Instant now) {
        who.setConsecutiveForfeits(0);
        if (!touch && debt != null && debt.debtor().equals(who.id())) {
            debt = debt.withDeadline(now.plusSeconds(Rules.DEBT_SECONDS));
        }
        if (who == current() && phase() != Phase.GAME_OVER && !timerPaused()) {
            Instant reset = now.plusSeconds(Rules.TURN_SECONDS);
            if (reset.isAfter(turnDeadline)) {
                turnDeadline = reset;
            }
        }
    }

    /** The turn timer stops while someone else's answer or payment is awaited (spec §5.7). */
    private boolean timerPaused() {
        return debt != null || !mortgageDecisions.isEmpty() || trade != null;
    }

    // ------------------------------------------------------------------ turn flow

    private void roll(Player who, Instant now) {
        requireCurrent(who);
        if (!mayRoll(who)) {
            throw new RejectedException("you can't roll now");
        }
        if (rollAllowedAt != null && now.isBefore(rollAllowedAt)) {
            throw new RejectedException("wait for the countdown");
        }
        int d1 = dice.roll();
        int d2 = dice.roll();
        lastRoll = new int[]{d1, d2};
        rollAllowedAt = null;
        rentWindow = null; // uncalled rent is lost on the next roll
        landedAt = now;
        pendingDouble = false;
        out.add(new Event.DiceRolled(who.id(), d1, d2));
        turnDeadline = now.plusSeconds(Rules.ANIMATION_ALLOWANCE_SECONDS + Rules.TURN_SECONDS);
        if (who.inJail()) {
            rollFromJail(who, d1, d2, now);
            return;
        }
        boolean isDouble = d1 == d2;
        if (isDouble) {
            doublesThisTurn++;
            if (doublesThisTurn == 3) {
                sendToJail(who);
                turnPhase = Phase.AWAITING_END;
                return;
            }
        }
        turnPhase = Phase.AWAITING_END;
        moveBy(who, d1 + d2, now);
        if (isDouble && !who.inJail()) {
            pendingDouble = true;
        }
    }

    // pendingDouble is cleared by sendToJail, so going to jail by any route ends the doubles.

    private void endTurn(Player who, Instant now) {
        requireCurrent(who);
        if (phase() != Phase.AWAITING_END) {
            throw new RejectedException("you can't end your turn now");
        }
        if (pendingDouble) {
            throw new RejectedException("you rolled doubles: roll again");
        }
        advanceTurn(now);
    }

    void advanceTurn(Instant now) {
        Player was = current();
        out.add(new Event.TurnEnded(was.id()));
        int n = players.size();
        for (int step = 1; step <= n; step++) {
            int i = (currentIndex + step) % n;
            if (players.get(i).isActive()) {
                currentIndex = i;
                break;
            }
        }
        doublesThisTurn = 0;
        pendingDouble = false;
        turnPhase = Phase.AWAITING_ROLL;
        Instant startFrom = rollAllowedAt != null && rollAllowedAt.isAfter(now) ? rollAllowedAt : now;
        turnDeadline = startFrom.plusSeconds(Rules.TURN_SECONDS);
        out.add(new Event.TurnStarted(current().id()));
    }

    // ------------------------------------------------------------------ movement

    /** Moves forward by {@code steps}, paying for passing or landing on Start, then resolves the landing. */
    void moveBy(Player who, int steps, Instant now) {
        int from = who.position();
        int to = Math.floorMod(from + steps, Board.SIZE);
        boolean passedStart = steps > 0 && (from + steps) >= Board.SIZE;
        who.setPosition(to);
        if (passedStart) {
            who.addCash(Rules.PASS_START);
        }
        out.add(new Event.Moved(who.id(), from, to, passedStart));
        resolveLanding(who, now);
    }

    void resolveLanding(Player who, Instant now) {
        Space space = board.space(who.position());
        switch (space.type()) {
            case GO_TO_JAIL -> {
                sendToJail(who);
                return;
            }
            case TAX -> {
                if (chargeOrOwe(who.id(), null, space.tax(), space.name(), now)) {
                    out.add(new Event.TaxPaid(who.id(), space.tax()));
                }
                return;
            }
            case MARKET_DAY -> {
                drawCard(who, DeckType.MARKET_DAY, now);
                return;
            }
            case TOWN_HALL -> {
                drawCard(who, DeckType.TOWN_HALL, now);
                return;
            }
            default -> {
                if (!space.isOwnable()) {
                    return;
                }
            }
        }
        Deed deed = deeds.get(space.index());
        if (deed == null) {
            turnPhase = Phase.AWAITING_BUY;
        } else if (!deed.owner().equals(who.id()) && !deed.mortgaged() && player(deed.owner()).isActive()) {
            int diceTotal = lastRoll[0] + lastRoll[1];
            rentWindow = new RentWindow(deed.owner(), who.id(), space.index(), diceTotal,
                    RentCalculator.rent(board, deeds, space.index(), diceTotal));
            // The owner's 5 seconds start once the dice and walk animation is over on every phone.
            Instant from = landedAt != null ? landedAt : now;
            rollAllowedAt = from.plusSeconds(Rules.ANIMATION_ALLOWANCE_SECONDS + Rules.ROLL_COUNTDOWN_SECONDS);
        }
    }

    // ------------------------------------------------------------------ rent and debts (spec §6.2)

    private void callRent(Player who, Instant now) {
        if (rentWindow == null || !rentWindow.owner().equals(who.id())) {
            throw new RejectedException("there's no rent for you to call");
        }
        if (debt != null) {
            throw new RejectedException("wait until the open payment is settled");
        }
        int amount = rentWindow.amount(); // priced when the pawn landed
        if (amount <= 0) {
            throw new RejectedException("no rent is due");
        }
        RentWindow called = rentWindow;
        rentWindow = null;
        out.add(new Event.RentCalled(who.id(), called.lander(), called.space(), amount));
        openDebt(new Debt(called.lander(), who.id(), amount, "rent for " + board.space(called.space()).name(),
                now.plusSeconds(Rules.DEBT_SECONDS), 0));
    }

    private void payDebt(Player who, Instant now) {
        if (debt == null || !debt.debtor().equals(who.id())) {
            throw new RejectedException("you don't owe anything");
        }
        if (who.cash() < debt.amount()) {
            throw new RejectedException("not enough cash");
        }
        settleDebt(List.of(), false, now);
    }

    /**
     * Pays {@code amount} from the debtor to the creditor (null = bank) at once if they have the cash,
     * otherwise opens a {@link Debt} with a 30-second deadline. Returns true if paid at once.
     */
    boolean chargeOrOwe(PlayerId debtorId, PlayerId creditorId, int amount, String reason, Instant now) {
        Player debtor = player(debtorId);
        if (debt == null && debtor.cash() >= amount) {
            transfer(debtor, creditorId, amount);
            return true;
        }
        openDebt(new Debt(debtorId, creditorId, amount, reason, now.plusSeconds(Rules.DEBT_SECONDS), 0));
        return false;
    }

    /** Opens the debt, or queues it behind the open one. Only one debt is open at a time. */
    void openDebt(Debt d) {
        if (debt != null) {
            queuedDebts.add(d);
            return;
        }
        debt = d;
    }

    /** Pays the open debt from the debtor's cash (which must cover it) and resumes play. */
    void settleDebt(List<String> raisedBy, boolean automatic, Instant now) {
        Debt d = debt;
        transfer(player(d.debtor()), d.creditor(), d.amount());
        out.add(new Event.DebtPaid(d.debtor(), d.creditor(), d.amount(), automatic, raisedBy));
        if (d.payoutEach() > 0) {
            for (Player other : players) {
                if (other.isActive() && !other.id().equals(d.debtor())) {
                    other.addCash(d.payoutEach());
                }
            }
        }
        closeDebt(now);
    }

    /** Clears the open debt and opens the next queued one, or resumes play. */
    void closeDebt(Instant now) {
        debt = null;
        Debt next = queuedDebts.poll();
        if (next != null) {
            debt = next.withDeadline(now.plusSeconds(Rules.DEBT_SECONDS));
            return;
        }
        resumeTurnTimer(now);
    }

    /** Restarts the turn timer once nothing else is awaited (spec §5.7). */
    private void resumeTurnTimer(Instant now) {
        if (!timerPaused()) {
            turnDeadline = now.plusSeconds(Rules.TURN_SECONDS);
        }
    }

    // ------------------------------------------------------------------ building and selling (spec §5.6, §6.4)

    private void build(Player who, Map<Integer, Integer> request) {
        requireCurrent(who);
        if (phase() != Phase.AWAITING_ROLL && phase() != Phase.AWAITING_END) {
            throw new RejectedException("you can't build now");
        }
        Map<Integer, Deed> sim = new HashMap<>(deeds);
        Map<Integer, Integer> remaining = new java.util.TreeMap<>(request);
        remaining.values().removeIf(n -> n <= 0);
        if (remaining.isEmpty()) {
            throw new RejectedException("nothing to build");
        }
        int houses = bankHouses;
        int hotels = bankHotels;
        int cost = 0;
        Map<ColorGroup, int[]> perGroup = new java.util.EnumMap<>(ColorGroup.class); // {houses, hotels, cost}
        boolean progress = true;
        while (!remaining.isEmpty() && progress) {
            progress = false;
            for (Integer space : List.copyOf(remaining.keySet())) {
                if (!Buildings.canAddOne(board, sim, space, who.id())) {
                    continue;
                }
                Deed d = sim.get(space);
                Space s = board.space(space);
                int[] g = perGroup.computeIfAbsent(s.group(), k -> new int[3]);
                if (d.buildings() == 4) {
                    if (hotels == 0) {
                        throw new RejectedException("the bank is out of hotels");
                    }
                    hotels--;
                    houses += 4;
                    g[1]++;
                } else {
                    if (houses == 0) {
                        throw new RejectedException("the bank is out of houses");
                    }
                    houses--;
                    g[0]++;
                }
                sim.put(space, d.withBuildings(d.buildings() + 1));
                cost += s.houseCost();
                g[2] += s.houseCost();
                remaining.merge(space, -1, Integer::sum);
                remaining.values().removeIf(n -> n <= 0);
                progress = true;
            }
        }
        if (!remaining.isEmpty()) {
            throw new RejectedException("houses must be built evenly on a full color group you own");
        }
        if (who.cash() < cost) {
            throw new RejectedException("not enough cash");
        }
        deeds.putAll(sim);
        bankHouses = houses;
        bankHotels = hotels;
        who.addCash(-cost);
        perGroup.forEach((group, g) -> out.add(new Event.Built(who.id(), group, g[0], g[1], g[2])));
    }

    /** Sells one building from {@code space} under the even rule. Returns the refund. */
    int sellOne(Player who, int space) {
        if (!Buildings.canRemoveOne(board, deeds, space, who.id())) {
            throw new RejectedException("buildings must be sold evenly");
        }
        Space s = board.space(space);
        Deed d = deeds.get(space);
        int half = s.houseCost() / 2;
        if (!d.hasHotel()) {
            deeds.put(space, d.withBuildings(d.buildings() - 1));
            bankHouses++;
            who.addCash(half);
            out.add(new Event.BuildingsSold(who.id(), s.group(), 1, 0, half));
            return half;
        }
        if (bankHouses >= 4) {
            deeds.put(space, d.withBuildings(4));
            bankHouses -= 4;
            bankHotels++;
            who.addCash(half);
            out.add(new Event.BuildingsSold(who.id(), s.group(), 0, 1, half));
            return half;
        }
        return levelGroupDown(who, s.group());
    }

    /**
     * Breaking a hotel when the bank has fewer than 4 houses: every building in the group comes down
     * evenly, as high as the available houses allow, extra going to the lowest space index first.
     */
    private int levelGroupDown(Player who, ColorGroup group) {
        List<Space> members = board.group(group);
        int levels = 0;
        int hotelsInGroup = 0;
        int housesInGroup = 0;
        for (Space m : members) {
            Deed d = deeds.get(m.index());
            levels += d.buildings();
            if (d.hasHotel()) {
                hotelsInGroup++;
            } else {
                housesInGroup += d.buildings();
            }
        }
        int available = bankHouses + housesInGroup;
        int placed = Math.min(available, 4 * members.size());
        int each = placed / members.size();
        int extra = placed % members.size();
        for (int i = 0; i < members.size(); i++) {
            int index = members.get(i).index();
            deeds.put(index, deeds.get(index).withBuildings(each + (i < extra ? 1 : 0)));
        }
        bankHouses = available - placed;
        bankHotels += hotelsInGroup;
        int removed = levels - placed;
        int refund = removed * (members.get(0).houseCost() / 2);
        who.addCash(refund);
        out.add(new Event.BuildingsSold(who.id(), group, removed - hotelsInGroup, hotelsInGroup, refund));
        return refund;
    }

    /** Sells every building in the group. Returns the refund. */
    int sellGroup(Player who, ColorGroup group) {
        int houses = 0;
        int hotels = 0;
        int levels = 0;
        for (Space m : board.group(group)) {
            Deed d = deeds.get(m.index());
            if (d == null || !d.owner().equals(who.id())) {
                if (d != null && d.buildings() > 0) {
                    throw new RejectedException("you don't own that group");
                }
                continue;
            }
            levels += d.buildings();
            if (d.hasHotel()) {
                hotels++;
            } else {
                houses += d.buildings();
            }
        }
        if (levels == 0) {
            throw new RejectedException("there are no buildings to sell");
        }
        for (Space m : board.group(group)) {
            Deed d = deeds.get(m.index());
            if (d != null) {
                deeds.put(m.index(), d.withBuildings(0));
            }
        }
        bankHouses += houses;
        bankHotels += hotels;
        int refund = levels * (board.group(group).get(0).houseCost() / 2);
        who.addCash(refund);
        out.add(new Event.BuildingsSold(who.id(), group, levels - hotels, hotels, refund));
        return refund;
    }

    // ------------------------------------------------------------------ mortgages (spec §5.5, §6.5)

    void mortgage(Player who, int space) {
        Deed d = deeds.get(space);
        if (d == null || !d.owner().equals(who.id())) {
            throw new RejectedException("that isn't your property");
        }
        if (d.mortgaged()) {
            throw new RejectedException("it's already mortgaged");
        }
        Space s = board.space(space);
        if (Buildings.groupHasBuildings(board, deeds, s.group())) {
            throw new RejectedException("sell the buildings on this group first");
        }
        deeds.put(space, d.withMortgaged(true));
        who.addCash(s.mortgageValue());
        out.add(new Event.Mortgaged(who.id(), space, s.mortgageValue()));
    }

    private void payOffMortgage(Player who, int space) {
        if (who != current() || (phase() != Phase.AWAITING_ROLL && phase() != Phase.AWAITING_END)) {
            throw new RejectedException("you can pay off a mortgage only on your turn");
        }
        Deed d = deeds.get(space);
        if (d == null || !d.owner().equals(who.id()) || !d.mortgaged()) {
            throw new RejectedException("that isn't one of your mortgaged properties");
        }
        int cost = payOffCost(space);
        if (who.cash() < cost) {
            throw new RejectedException("not enough cash");
        }
        who.addCash(-cost);
        deeds.put(space, d.withMortgaged(false));
        out.add(new Event.MortgagePaidOff(who.id(), space, cost));
    }

    /** The cost to pay off a mortgage now: the mortgage amount, plus 10% unless at par. */
    public int payOffCost(int space) {
        Deed d = deeds.get(space);
        int value = board.space(space).mortgageValue();
        return d != null && d.payOffAtPar() ? value : value + tenPercent(value);
    }

    static int tenPercent(int value) {
        return (value + 9) / 10;
    }

    /**
     * Moves a deed to a new owner. A mortgaged deed charges the new owner the 10% fee and lets them
     * choose, within 30 seconds, to pay it off at par (spec §6.5).
     */
    void transferDeed(int space, PlayerId to, Instant now) {
        Deed d = deeds.get(space);
        deeds.put(space, d.withOwner(to));
        if (!d.mortgaged()) {
            return;
        }
        deeds.put(space, deeds.get(space).withPayOffAtPar(true));
        mortgageDecisions.put(space, now.plusSeconds(Rules.DECISION_SECONDS));
        int fee = tenPercent(board.space(space).mortgageValue());
        out.add(new Event.MortgageTransferFee(to, space, fee));
        chargeOrOwe(to, null, fee, "10% fee on " + board.space(space).name(), now);
    }

    private void decideTransferred(Player who, int space, boolean payOffNow, Instant now) {
        Deed d = deeds.get(space);
        if (!mortgageDecisions.containsKey(space) || d == null || !d.owner().equals(who.id())) {
            throw new RejectedException("there's no decision for you to make");
        }
        if (debt != null) {
            throw new RejectedException("wait until the open payment is settled");
        }
        if (payOffNow) {
            int cost = board.space(space).mortgageValue();
            if (who.cash() < cost) {
                throw new RejectedException("not enough cash");
            }
            who.addCash(-cost);
            deeds.put(space, d.withMortgaged(false));
            out.add(new Event.MortgagePaidOff(who.id(), space, cost));
        } else {
            deeds.put(space, d.withPayOffAtPar(false));
        }
        resolveDecision(space, now);
    }

    private void expireMortgageDecisions(Instant now) {
        if (debt != null) {
            return;
        }
        for (Map.Entry<Integer, Instant> e : List.copyOf(mortgageDecisions.entrySet())) {
            if (now.isAfter(e.getValue())) {
                Deed d = deeds.get(e.getKey());
                if (d != null) {
                    deeds.put(e.getKey(), d.withPayOffAtPar(false));
                }
                resolveDecision(e.getKey(), now);
            }
        }
    }

    private void resolveDecision(int space, Instant now) {
        mortgageDecisions.remove(space);
        resumeTurnTimer(now);
    }

    public java.util.Set<Integer> pendingMortgageDecisions(PlayerId owner) {
        java.util.Set<Integer> result = new java.util.TreeSet<>();
        for (Integer space : mortgageDecisions.keySet()) {
            if (deeds.get(space).owner().equals(owner)) {
                result.add(space);
            }
        }
        return result;
    }

    // ------------------------------------------------------------------ trades (spec §5.4)

    private void proposeTrade(Player who, PlayerId partnerId, Terms terms, Instant now) {
        requireCurrent(who);
        if (!mayProposeTrade(who)) {
            throw new RejectedException("you can't trade now");
        }
        Player partner = player(partnerId);
        if (partner == null || partner == who || !partner.isActive()) {
            throw new RejectedException("pick another player to trade with");
        }
        checkTerms(who, partner, terms);
        if (who.cash() < terms.giveCash()) {
            throw new RejectedException("not enough cash");
        }
        trade = new TradeOffer(who.id(), partnerId, terms, partnerId, now.plusSeconds(Rules.TRADE_SECONDS));
        out.add(new Event.TradeOpened(who.id(), partnerId));
    }

    private void counterTrade(Player who, Terms terms, Instant now) {
        requireAwaiting(who);
        Player trader = player(trade.trader());
        Player partner = player(trade.partner());
        checkTerms(trader, partner, terms);
        int counterGives = who == trader ? terms.giveCash() : terms.getCash();
        if (who.cash() < counterGives) {
            throw new RejectedException("not enough cash");
        }
        PlayerId next = who == trader ? trade.partner() : trade.trader();
        trade = new TradeOffer(trade.trader(), trade.partner(), terms, next, now.plusSeconds(Rules.TRADE_SECONDS));
        out.add(new Event.TradeCountered(who.id()));
    }

    private void acceptTrade(Player who, Instant now) {
        requireAwaiting(who);
        TradeOffer t = trade;
        Player trader = player(t.trader());
        Player partner = player(t.partner());
        Terms terms = t.terms();
        if (cancelUnfundedTrade(now)) {
            return; // only reachable if the offerer's cash changed outside a command or tick
        }
        String problem = tradeProblem(t, who);
        if (problem != null) {
            throw new RejectedException(problem);
        }
        closeTrade(now);
        trader.addCash(terms.getCash() - terms.giveCash());
        partner.addCash(terms.giveCash() - terms.getCash());
        for (DeckType card : terms.giveJailCards()) {
            trader.jailCardsMutable().remove(card);
            partner.jailCardsMutable().add(card);
        }
        for (DeckType card : terms.getJailCards()) {
            partner.jailCardsMutable().remove(card);
            trader.jailCardsMutable().add(card);
        }
        out.add(new Event.TradeCompleted(t.trader(), t.partner(), terms));
        for (Integer space : new java.util.TreeSet<>(terms.giveSpaces())) {
            transferDeed(space, t.partner(), now);
        }
        for (Integer space : new java.util.TreeSet<>(terms.getSpaces())) {
            transferDeed(space, t.trader(), now);
        }
    }

    /** True when {@code id} is the one the open trade waits on and the deal can still go through. */
    public boolean canAcceptTrade(PlayerId id) {
        return trade != null && trade.awaiting().equals(id) && tradeProblem(trade, player(id)) == null;
    }

    public Optional<TradeOffer> trade() { return Optional.ofNullable(trade); }

    /**
     * Ruling R11: an offer stands only while the side that made it (trader or counterer, whoever is not
     * awaiting) can still pay the cash it offers. Otherwise the trade closes as {@link Event.TradeCancelled},
     * which names no cause, so the answering side never learns the other is short (spec §4.4, §5.4). The
     * answering side may be short: that only blocks their own Accept. Returns true if it cancelled.
     */
    private boolean cancelUnfundedTrade(Instant now) {
        if (trade == null) {
            return false;
        }
        TradeOffer t = trade;
        boolean traderOffered = !t.awaiting().equals(t.trader());
        Player offerer = player(traderOffered ? t.trader() : t.partner());
        int offered = traderOffered ? t.terms().giveCash() : t.terms().getCash();
        if (offerer.cash() >= offered) {
            return false;
        }
        closeTrade(now);
        out.add(new Event.TradeCancelled(t.trader(), t.partner()));
        return true;
    }

    /**
     * Why the deal can't go through now, worded for the accepter, or null if it can. It looks only at public
     * state and the accepter's own cash: the other side's cash is covered by {@link #cancelUnfundedTrade}.
     */
    private String tradeProblem(TradeOffer t, Player accepter) {
        Player trader = player(t.trader());
        Player partner = player(t.partner());
        Terms terms = t.terms();
        try {
            checkTerms(trader, partner, terms);
        } catch (RejectedException e) {
            return "the deal is no longer possible: " + e.getMessage();
        }
        boolean accepterIsTrader = accepter == trader;
        int accepterGives = accepterIsTrader ? terms.giveCash() : terms.getCash();
        int accepterGets = accepterIsTrader ? terms.getCash() : terms.giveCash();
        int fees = 0;
        for (Integer space : accepterIsTrader ? terms.getSpaces() : terms.giveSpaces()) {
            if (deeds.get(space).mortgaged()) {
                fees += tenPercent(board.space(space).mortgageValue());
            }
        }
        if (accepter.cash() < accepterGives || accepter.cash() - accepterGives + accepterGets < fees) {
            return "not enough cash";
        }
        return null;
    }

    /** Ownership, buildings and jail cards for terms seen from the trader's side. Cash is checked separately. */
    private void checkTerms(Player trader, Player partner, Terms terms) {
        if (terms.isEmpty()) {
            throw new RejectedException("the trade is empty");
        }
        if (terms.giveCash() < 0 || terms.getCash() < 0) {
            throw new RejectedException("cash amounts can't be negative");
        }
        checkSpaces(trader, terms.giveSpaces());
        checkSpaces(partner, terms.getSpaces());
        checkJailCards(trader, terms.giveJailCards());
        checkJailCards(partner, terms.getJailCards());
    }

    private void checkSpaces(Player owner, java.util.Set<Integer> spaces) {
        for (Integer space : spaces) {
            Deed d = deeds.get(space);
            if (d == null || !d.owner().equals(owner.id())) {
                throw new RejectedException("that property isn't theirs to trade");
            }
            if (Buildings.groupHasBuildings(board, deeds, board.space(space).group())) {
                throw new RejectedException("sell the buildings on that group before trading it");
            }
        }
    }

    private static void checkJailCards(Player owner, List<DeckType> cards) {
        List<DeckType> held = new ArrayList<>(owner.jailCards());
        for (DeckType card : cards) {
            if (!held.remove(card)) {
                throw new RejectedException("that jail card isn't theirs to trade");
            }
        }
    }

    private void requireAwaiting(Player who) {
        if (trade == null || !trade.awaiting().equals(who.id())) {
            throw new RejectedException("there's no trade waiting on you");
        }
    }

    private void closeTrade(Instant now) {
        trade = null;
        resumeTurnTimer(now);
    }

    /** Selling and mortgaging: on your own turn, or any time while you owe money (spec §6.2). */
    private void requireMayManageProperty(Player who) {
        if (!mayManageProperty(who)) {
            throw new RejectedException("you can't do that now");
        }
    }

    // ------------------------------------------------------------------ shared checks (apply and legalActions)

    private boolean isOwing(Player who) {
        return debt != null && debt.debtor().equals(who.id());
    }

    /** Own turn between actions: rolling, building, paying off. */
    private boolean inOwnTurnPause(Player who) {
        return who == current() && (phase() == Phase.AWAITING_ROLL || phase() == Phase.AWAITING_END);
    }

    private boolean mayManageProperty(Player who) {
        return isOwing(who) || inOwnTurnPause(who);
    }

    private boolean mayRoll(Player who) {
        return who == current() && (phase() == Phase.AWAITING_ROLL || (phase() == Phase.AWAITING_END && pendingDouble));
    }

    private boolean mayProposeTrade(Player who) {
        return who == current() && (inOwnTurnPause(who) || (phase() == Phase.DEBT_DUE && isOwing(who)));
    }

    private boolean mayCallRent(Player who) {
        return rentWindow != null && rentWindow.owner().equals(who.id()) && debt == null
                && rentWindow.amount() > 0;
    }

    private boolean jailedBeforeRoll(Player who) {
        return who == current() && who.inJail() && phase() == Phase.AWAITING_ROLL;
    }

    private boolean canMortgage(Player who, int space) {
        Deed d = deeds.get(space);
        return d != null && d.owner().equals(who.id()) && !d.mortgaged()
                && !Buildings.groupHasBuildings(board, deeds, board.space(space).group());
    }

    /** One more building on {@code space} is allowed, supplied by the bank and affordable. */
    private boolean canBuildOne(Player who, int space) {
        if (!Buildings.canAddOne(board, deeds, space, who.id())) {
            return false;
        }
        boolean hotelStep = deeds.get(space).buildings() == 4;
        boolean supplied = hotelStep ? bankHotels > 0 : bankHouses > 0;
        return supplied && who.cash() >= board.space(space).houseCost();
    }

    /** What {@code id} may do right now (spec §4.2 buttons). */
    public LegalActions legalActions(PlayerId id, Instant now) {
        Player me = player(id);
        if (me == null || !me.isActive() || phase() == Phase.GAME_OVER) {
            return LegalActions.none(turnDeadline);
        }
        boolean isHost = id.equals(host);
        if (pausedAt != null) {
            return new LegalActions(false, Optional.empty(), false, false, false, false, false, false, false, false,
                    java.util.Set.of(), java.util.Set.of(), false, false, java.util.Set.of(), java.util.Set.of(),
                    java.util.Set.of(), java.util.Set.of(), false, false, java.util.Set.of(),
                    isHost, false, java.util.Set.of(), isHost, false, isHost,
                    turnDeadline, isOwing(me) ? Optional.of(debt.deadline()) : Optional.empty());
        }
        boolean canRoll = mayRoll(me);
        Optional<Instant> countdown = canRoll && rollAllowedAt != null && rollAllowedAt.isAfter(now)
                ? Optional.of(rollAllowedAt) : Optional.empty();
        boolean canBuy = me == current() && phase() == Phase.AWAITING_BUY;
        boolean canTrade = mayProposeTrade(me);
        java.util.Set<PlayerId> partners = new java.util.HashSet<>();
        java.util.Set<Integer> tradeable = new java.util.TreeSet<>();
        if (canTrade) {
            players.stream().filter(o -> o.isActive() && o != me).forEach(o -> partners.add(o.id()));
        }
        // The one answering an open trade may counter it, so their phone needs the tradeable spaces too.
        if (canTrade || (trade != null && trade.awaiting().equals(id))) {
            deeds.forEach((space, d) -> {
                if (player(d.owner()).isActive()
                        && !Buildings.groupHasBuildings(board, deeds, board.space(space).group())) {
                    tradeable.add(space);
                }
            });
        }
        java.util.Set<Integer> buildable = new java.util.TreeSet<>();
        java.util.Set<Integer> mortgageable = new java.util.TreeSet<>();
        java.util.Set<Integer> payOffable = new java.util.TreeSet<>();
        boolean manage = mayManageProperty(me);
        for (Map.Entry<Integer, Deed> e : deeds.entrySet()) {
            int space = e.getKey();
            if (!e.getValue().owner().equals(id)) {
                continue;
            }
            if (inOwnTurnPause(me) && canBuildOne(me, space)) {
                buildable.add(space);
            }
            if (manage && canMortgage(me, space)) {
                mortgageable.add(space);
            }
            if (inOwnTurnPause(me) && e.getValue().mortgaged() && me.cash() >= payOffCost(space)) {
                payOffable.add(space);
            }
        }
        java.util.Set<PlayerId> removable = new java.util.HashSet<>();
        if (isHost) {
            players.stream().filter(o -> o.isActive() && o != me).forEach(o -> removable.add(o.id()));
        }
        return new LegalActions(
                canRoll, countdown, canRoll && phase() == Phase.AWAITING_END,
                me == current() && phase() == Phase.AWAITING_END && !pendingDouble,
                canBuy, canBuy && me.cash() >= board.space(me.position()).price(), canBuy,
                mayCallRent(me), isOwing(me) && me.cash() >= debt.amount(), canTrade,
                partners, tradeable,
                trade != null && trade.awaiting().equals(id), canAcceptTrade(id),
                buildable, manage ? Buildings.sellableSpaces(board, deeds, id) : java.util.Set.of(),
                mortgageable, payOffable,
                jailedBeforeRoll(me) && me.cash() >= Rules.JAIL_FINE,
                jailedBeforeRoll(me) && !me.jailCards().isEmpty(),
                debt == null ? pendingMortgageDecisions(id) : java.util.Set.of(),
                isHost, isHost, removable, isHost, isHost, false,
                turnDeadline, isOwing(me) ? Optional.of(debt.deadline()) : Optional.empty());
    }

    private void transfer(Player from, PlayerId toOrBank, int amount) {
        from.addCash(-amount);
        if (toOrBank != null && player(toOrBank).isActive()) {
            player(toOrBank).addCash(amount);
        }
    }

    // ------------------------------------------------------------------ buying (no auctions, spec §6.1)

    private void buy(Player who) {
        requireCurrent(who);
        requirePhase(Phase.AWAITING_BUY);
        Space space = board.space(who.position());
        if (who.cash() < space.price()) {
            throw new RejectedException("not enough cash");
        }
        who.addCash(-space.price());
        deeds.put(space.index(), Deed.owned(who.id()));
        turnPhase = Phase.AWAITING_END;
        out.add(new Event.Bought(who.id(), space.index(), space.price()));
    }

    private void pass(Player who) {
        requireCurrent(who);
        requirePhase(Phase.AWAITING_BUY);
        turnPhase = Phase.AWAITING_END;
        out.add(new Event.Passed(who.id(), who.position()));
    }

    // ------------------------------------------------------------------ cards (spec §6.8)

    private void drawCard(Player who, DeckType deckType, Instant now) {
        Deque<Card> deck = decks.get(deckType);
        Card card = deck.pollFirst();
        if (card == null) {
            return; // every card is out as a kept jail card; nothing to draw
        }
        out.add(new Event.CardDrawn(who.id(), deckType, card.number(), card.text()));
        if (card.action() instanceof CardAction.JailFree) {
            who.jailCardsMutable().add(deckType);
            jailCardsHeld.computeIfAbsent(deckType, k -> new ArrayDeque<>()).add(card);
            return;
        }
        deck.addLast(card);
        switch (card.action()) {
            case CardAction.MoveTo m -> moveBy(who, Math.floorMod(m.index() - who.position(), Board.SIZE), now);
            case CardAction.MoveToNearest m -> {
                int target = board.nextOfType(who.position(), m.type());
                moveBy(who, Math.floorMod(target - who.position(), Board.SIZE), now);
            }
            case CardAction.MoveBy m -> moveBy(who, m.steps(), now);
            case CardAction.Collect c -> who.addCash(c.amount());
            case CardAction.Pay p -> chargeOrOwe(who.id(), null, p.amount(), "card", now);
            case CardAction.PayEachPlayer p -> payEachPlayer(who, p.amount(), now);
            case CardAction.CollectFromEachPlayer c -> {
                for (Player other : players) {
                    if (other.isActive() && other != who) {
                        chargeOrOwe(other.id(), who.id(), c.amount(), "card", now);
                    }
                }
            }
            case CardAction.Repairs r -> {
                int cost = 0;
                for (Deed d : deeds.values()) {
                    if (d.owner().equals(who.id())) {
                        cost += d.hasHotel() ? r.perHotel() : d.buildings() * r.perHouse();
                    }
                }
                if (cost > 0) {
                    chargeOrOwe(who.id(), null, cost, "repairs", now);
                }
            }
            case CardAction.GoToJail g -> sendToJail(who);
            case CardAction.JailFree j -> throw new IllegalStateException("handled above");
        }
    }

    private void payEachPlayer(Player who, int each, Instant now) {
        List<Player> others = players.stream().filter(o -> o.isActive() && o != who).toList();
        int total = each * others.size();
        if (debt == null && who.cash() >= total) {
            for (Player o : others) {
                transfer(who, o.id(), each);
            }
            return;
        }
        // Spec §6.8: if it can't be paid, the whole amount is owed to the bank, which pays the others once paid.
        openDebt(new Debt(who.id(), null, total, "card", now.plusSeconds(Rules.DEBT_SECONDS), each));
    }

    /** Returns a used or surrendered jail card to the bottom of its deck. */
    void returnJailCard(Player who, DeckType deckType) {
        who.jailCardsMutable().remove(deckType);
        Card card = jailCardsHeld.get(deckType).poll();
        decks.get(deckType).addLast(card);
    }

    // ------------------------------------------------------------------ jail (spec §6.6)

    private void rollFromJail(Player who, int d1, int d2, Instant now) {
        turnPhase = Phase.AWAITING_END;
        if (d1 == d2) {
            who.setInJail(false);
            out.add(new Event.LeftJail(who.id(), "doubles"));
            moveBy(who, d1 + d2, now);
            return;
        }
        who.addJailTry();
        if (who.jailTries() < Rules.MAX_JAIL_TRIES) {
            return;
        }
        who.setInJail(false);
        out.add(new Event.LeftJail(who.id(), "paid after 3 tries"));
        chargeOrOwe(who.id(), null, Rules.JAIL_FINE, "jail fine", now);
        moveBy(who, d1 + d2, now);
    }

    private void payJailFine(Player who) {
        requireJailedBeforeRoll(who);
        if (who.cash() < Rules.JAIL_FINE) {
            throw new RejectedException("not enough cash");
        }
        who.addCash(-Rules.JAIL_FINE);
        who.setInJail(false);
        out.add(new Event.LeftJail(who.id(), "paid"));
    }

    private void useJailCard(Player who) {
        requireJailedBeforeRoll(who);
        if (who.jailCards().isEmpty()) {
            throw new RejectedException("you don't have a get out of jail free card");
        }
        DeckType deckType = who.jailCards().get(0);
        returnJailCard(who, deckType);
        who.setInJail(false);
        out.add(new Event.JailCardUsed(who.id(), deckType));
        out.add(new Event.LeftJail(who.id(), "card"));
    }

    private void requireJailedBeforeRoll(Player who) {
        requireCurrent(who);
        if (!jailedBeforeRoll(who)) {
            throw new RejectedException("you can only do that in jail, before rolling");
        }
    }

    void sendToJail(Player who) {
        int from = who.position();
        who.setPosition(Board.JAIL);
        who.setInJail(true);
        pendingDouble = false;
        out.add(new Event.Moved(who.id(), from, Board.JAIL, false));
        out.add(new Event.WentToJail(who.id()));
    }

    // ------------------------------------------------------------------ checks

    private void requireCurrent(Player who) {
        if (who != current()) {
            throw new RejectedException("not your turn");
        }
    }

    private void requirePhase(Phase expected) {
        if (phase() != expected) {
            throw new RejectedException("you can't do that now");
        }
    }

    // ------------------------------------------------------------------ read-only accessors

    public Board board() { return board; }

    public Phase phase() {
        if (turnPhase == Phase.GAME_OVER) return Phase.GAME_OVER;
        if (trade != null) return Phase.TRADE_OPEN;
        if (debt != null) return Phase.DEBT_DUE;
        if (!mortgageDecisions.isEmpty()) return Phase.MORTGAGE_DECISION;
        return turnPhase;
    }

    public Player current() { return players.get(currentIndex); }

    public Player player(PlayerId id) {
        for (Player p : players) {
            if (p.id().equals(id)) {
                return p;
            }
        }
        return null;
    }

    public List<Player> players() { return Collections.unmodifiableList(players); }

    public Optional<Deed> deed(int spaceIndex) { return Optional.ofNullable(deeds.get(spaceIndex)); }

    public Map<Integer, Deed> deeds() { return Collections.unmodifiableMap(deeds); }

    public int bankHouses() { return bankHouses; }

    public int bankHotels() { return bankHotels; }

    public Instant turnDeadline() { return turnDeadline; }

    /** The final standings, or null until the game is over. */
    public List<Result> results() { return finalResults; }

    public Optional<Instant> rollAllowedAt() { return Optional.ofNullable(rollAllowedAt); }

    public PlayerId host() { return host; }

    public int[] lastRoll() { return lastRoll.clone(); }

    public boolean pendingDouble() { return pendingDouble; }

    public Optional<RentWindow> rentWindow() { return Optional.ofNullable(rentWindow); }

    public Optional<Debt> debt() { return Optional.ofNullable(debt); }

    public boolean paused() { return pausedAt != null; }

    /** When the host paused the game; empty while it runs. */
    public Optional<Instant> pausedAt() { return Optional.ofNullable(pausedAt); }

    // ------------------------------------------------------------------ test hooks (package-private)

    void testSetPosition(PlayerId id, int position) { player(id).setPosition(position); }

    void testSetCash(PlayerId id, int cash) { player(id).setCash(cash); }

    void testSetBankHouses(int n) { bankHouses = n; }

    void testSetBankHotels(int n) { bankHotels = n; }

    void testSetHost(PlayerId id) { host = id; }

    void testOpenDebt(PlayerId debtor, PlayerId creditor, int amount, Instant now) {
        openDebt(new Debt(debtor, creditor, amount, "test", now.plusSeconds(Rules.DEBT_SECONDS), 0));
    }

    void testSetCurrent(PlayerId id) { currentIndex = players.indexOf(player(id)); }

    void testPutCardOnTop(DeckType deckType, int number) {
        Deque<Card> deck = decks.get(deckType);
        Card card = deck.stream().filter(c -> c.number() == number).findFirst().orElseThrow();
        deck.remove(card);
        deck.addFirst(card);
    }

    void testGiveJailCard(PlayerId id, DeckType deckType) {
        Deque<Card> deck = decks.get(deckType);
        Card card = deck.stream().filter(c -> c.action() instanceof CardAction.JailFree).findFirst().orElseThrow();
        deck.remove(card);
        jailCardsHeld.computeIfAbsent(deckType, k -> new ArrayDeque<>()).add(card);
        player(id).jailCardsMutable().add(deckType);
    }

    List<Card> testDeck(DeckType deckType) { return List.copyOf(decks.get(deckType)); }

    void testJail(PlayerId id) {
        player(id).setPosition(Board.JAIL);
        player(id).setInJail(true);
    }

    void transferDeedForTest(int space, PlayerId to, Instant now) {
        out = new ArrayList<>();
        transferDeed(space, to, now);
    }

    void testGiveDeed(int space, PlayerId owner, int buildings, boolean mortgaged) {
        deeds.put(space, new Deed(owner, buildings, mortgaged, false));
    }
}
