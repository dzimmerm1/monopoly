package com.landlord.rules;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * Raises cash automatically for an unpaid debt (spec §6.7): hotels, then houses, then mortgages,
 * cheapest first, stopping as soon as the player has {@code needed} in cash.
 */
public final class Liquidator {

    private Liquidator() {
    }

    /** Returns human-readable steps such as "sold 1 house on Strasburg" and "mortgaged Gap". */
    public static List<String> raise(Game g, PlayerId p, int needed) {
        Player player = g.player(p);
        Board board = g.board();
        List<String> steps = new ArrayList<>();
        Comparator<Integer> cheapestBuilding = Comparator
                .comparingInt((Integer s) -> board.space(s).houseCost())
                .thenComparingInt(s -> s);
        while (player.cash() < needed) {
            Map<Integer, Deed> deeds = g.deeds();
            Integer hotel = Buildings.sellableSpaces(board, deeds, p).stream()
                    .filter(s -> deeds.get(s).hasHotel())
                    .min(cheapestBuilding).orElse(null);
            if (hotel == null) {
                break;
            }
            g.sellOne(player, hotel);
            steps.add("sold 1 hotel on " + board.space(hotel).name());
        }
        while (player.cash() < needed) {
            Map<Integer, Deed> deeds = g.deeds();
            Integer house = Buildings.sellableSpaces(board, deeds, p).stream()
                    .min(cheapestBuilding).orElse(null);
            if (house == null) {
                break;
            }
            g.sellOne(player, house);
            steps.add("sold 1 house on " + board.space(house).name());
        }
        while (player.cash() < needed) {
            Map<Integer, Deed> deeds = g.deeds();
            Integer next = deeds.entrySet().stream()
                    .filter(e -> e.getValue().owner().equals(p) && !e.getValue().mortgaged())
                    .map(Map.Entry::getKey)
                    .filter(s -> !Buildings.groupHasBuildings(board, deeds, board.space(s).group()))
                    .min(Comparator.comparingInt((Integer s) -> board.space(s).price()).thenComparingInt(s -> s))
                    .orElse(null);
            if (next == null) {
                break;
            }
            g.mortgage(player, next);
            steps.add("mortgaged " + board.space(next).name());
        }
        return steps;
    }
}
