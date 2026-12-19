package com.landlord.live;

import com.landlord.rules.ColorGroup;
import com.landlord.rules.Command;
import com.landlord.rules.DeckType;
import com.landlord.rules.PlayerId;
import com.landlord.rules.Terms;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One JSON command from a phone. Only {@code type} is always present; the other fields are used by the
 * types that need them. {@link #toCommand()} throws {@link IllegalArgumentException} for anything malformed.
 */
public record ClientMessage(String type, Map<String, Integer> houses, Integer space, String group,
                            Boolean payOffNow, String partner, TermsMessage terms, String player) {

    /** {@link Terms} with every field optional: missing spaces or cards are none, missing cash is 0. */
    public record TermsMessage(Set<Integer> giveSpaces, Set<Integer> getSpaces, Integer giveCash, Integer getCash,
                               List<DeckType> giveJailCards, List<DeckType> getJailCards) {

        Terms toTerms() {
            return new Terms(orEmpty(giveSpaces), orEmpty(getSpaces), orZero(giveCash), orZero(getCash),
                    orEmpty(giveJailCards), orEmpty(getJailCards));
        }
    }

    public Command toCommand() {
        if (type == null) {
            throw new IllegalArgumentException("no type");
        }
        return switch (type) {
            case "roll" -> new Command.Roll();
            case "endTurn" -> new Command.EndTurn();
            case "buy" -> new Command.Buy();
            case "pass" -> new Command.Pass();
            case "callRent" -> new Command.CallRent();
            case "payDebt" -> new Command.PayDebt();
            case "touch" -> new Command.Touch();
            case "build" -> new Command.Build(housesBySpace());
            case "sellBuilding" -> new Command.SellBuilding(required(space, "space"));
            case "sellGroup" -> new Command.SellGroup(ColorGroup.valueOf(required(group, "group")));
            case "mortgage" -> new Command.Mortgage(required(space, "space"));
            case "payOff" -> new Command.PayOffMortgage(required(space, "space"));
            case "decideMortgage" -> new Command.DecideTransferredMortgage(required(space, "space"),
                    required(payOffNow, "payOffNow"));
            case "payJailFine" -> new Command.PayJailFine();
            case "useJailCard" -> new Command.UseJailCard();
            case "proposeTrade" -> new Command.ProposeTrade(new PlayerId(required(partner, "partner")),
                    required(terms, "terms").toTerms());
            case "acceptTrade" -> new Command.AcceptTrade();
            case "declineTrade" -> new Command.DeclineTrade();
            case "counterTrade" -> new Command.CounterTrade(required(terms, "terms").toTerms());
            case "skipTurn" -> new Command.SkipTurn();
            case "removePlayer" -> new Command.RemovePlayer(new PlayerId(required(player, "player")));
            case "endGame" -> new Command.EndGameEarly();
            case "pauseGame" -> new Command.PauseGame();
            case "resumeGame" -> new Command.ResumeGame();
            default -> throw new IllegalArgumentException("unknown type " + type);
        };
    }

    /** JSON object keys are strings; the engine wants space indexes. */
    private Map<Integer, Integer> housesBySpace() {
        Map<Integer, Integer> out = new HashMap<>();
        required(houses, "houses").forEach((k, v) -> out.put(Integer.valueOf(k), required(v, "houses." + k)));
        return out;
    }

    private static <T> T required(T value, String field) {
        if (value == null) {
            throw new IllegalArgumentException("missing " + field);
        }
        return value;
    }

    private static <T> Set<T> orEmpty(Set<T> s) {
        return s == null ? Set.of() : s;
    }

    private static <T> List<T> orEmpty(List<T> l) {
        return l == null ? List.of() : l;
    }

    private static int orZero(Integer i) {
        return i == null ? 0 : i;
    }
}
