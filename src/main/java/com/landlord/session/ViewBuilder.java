package com.landlord.session;

import com.landlord.rules.Debt;
import com.landlord.rules.Game;
import com.landlord.rules.LegalActions;
import com.landlord.rules.Phase;
import com.landlord.rules.Player;
import com.landlord.rules.PlayerId;
import com.landlord.rules.RentWindow;
import com.landlord.rules.TradeOffer;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Builds what one player's phone may see. The caller holds the session lock; nothing here locks.
 * Another player's cash is never read into a view.
 */
public final class ViewBuilder {

    private ViewBuilder() {
    }

    public static PlayerView build(GameSession s, Game g, PlayerId viewer, Set<PlayerId> connected, Instant now) {
        Player me = g.player(viewer);
        PlayerId host = g.host();

        List<PlayerView.SeatInfo> seats = g.players().stream()
                .map(p -> new PlayerView.SeatInfo(p.id(), p.nickname(), p.pawn(), p.position(), p.inJail(),
                        p.status(), connected.contains(p.id()), p.id().equals(host), p.jailCards()))
                .toList();

        List<PlayerView.DeedInfo> deeds = g.deeds().entrySet().stream()
                .sorted(Comparator.comparingInt(e -> e.getKey()))
                .map(e -> new PlayerView.DeedInfo(e.getKey(), e.getValue().owner(),
                        e.getValue().buildings(), e.getValue().mortgaged()))
                .toList();

        LegalActions legal = me != null && me.isActive()
                ? g.legalActions(viewer, now)
                : LegalActions.none(g.turnDeadline());

        RentWindow rent = g.rentWindow().filter(w -> w.owner().equals(viewer)).orElse(null);

        return new PlayerView(
                s.version(), s.code(), now, g.phase(),
                viewer, me == null ? 0 : me.cash(), viewer.equals(host), g.current().id(),
                seats, deeds, g.bankHouses(), g.bankHotels(),
                g.lastRoll(), g.pendingDouble(), g.turnDeadline(), g.paused(), g.pausedAt().orElse(null),
                g.debt().map(ViewBuilder::debtInfo).orElse(null),
                g.trade().map(t -> tradeInfo(t, viewer)).orElse(null),
                rent, legal, s.recentNotices(),
                g.phase() == Phase.GAME_OVER ? g.results() : null);
    }

    private static PlayerView.DebtInfo debtInfo(Debt d) {
        return new PlayerView.DebtInfo(d.debtor(), d.creditor(), d.amount(), d.reason(), d.deadline());
    }

    private static PlayerView.TradeInfo tradeInfo(TradeOffer t, PlayerId viewer) {
        boolean party = viewer.equals(t.trader()) || viewer.equals(t.partner());
        return new PlayerView.TradeInfo(t.trader(), t.partner(), t.awaiting(), t.deadline(),
                party ? t.terms() : null);
    }

}
