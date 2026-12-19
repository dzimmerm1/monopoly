package com.landlord.session;

import com.landlord.rules.DeckType;
import com.landlord.rules.LegalActions;
import com.landlord.rules.Pawn;
import com.landlord.rules.Phase;
import com.landlord.rules.PlayerId;
import com.landlord.rules.PlayerStatus;
import com.landlord.rules.RentWindow;
import com.landlord.rules.Result;
import com.landlord.rules.Terms;

import java.time.Instant;
import java.util.List;

/**
 * Everything one phone is told about the game. It carries exactly one cash amount, the viewer's own
 * ({@code yourCash}); the only exception is {@code results} once the game is over (spec §4.4, §10).
 * {@code pausedAt} is null unless the host has paused the game; phones freeze their countdowns at that moment.
 */
public record PlayerView(
        long version, String code, Instant serverNow, Phase phase,
        PlayerId you, int yourCash, boolean youAreHost, PlayerId current,
        List<SeatInfo> players, List<DeedInfo> deeds, int bankHouses, int bankHotels,
        int[] lastRoll, boolean pendingDouble, Instant turnDeadline, boolean paused, Instant pausedAt,
        DebtInfo debt, TradeInfo trade, RentWindow yourRentWindow,
        LegalActions legal, List<String> recentNotices, List<Result> results) {

    public record SeatInfo(PlayerId id, String nickname, Pawn pawn, int position, boolean inJail,
                           PlayerStatus status, boolean connected, boolean host, List<DeckType> jailCards) {
    }

    public record DeedInfo(int space, PlayerId owner, int buildings, boolean mortgaged) {
    }

    /** {@code creditor} is null when the money is owed to the bank. */
    public record DebtInfo(PlayerId debtor, PlayerId creditor, int amount, String reason, Instant deadline) {
    }

    /** {@code terms} is null unless the viewer is the trader or the partner. */
    public record TradeInfo(PlayerId trader, PlayerId partner, PlayerId awaiting, Instant deadline, Terms terms) {
    }
}
