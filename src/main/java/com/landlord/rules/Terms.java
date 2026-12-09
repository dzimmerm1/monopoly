package com.landlord.rules;

import java.util.List;
import java.util.Set;

/**
 * What a trade exchanges, always seen from the trader's side: the trader gives {@code giveSpaces},
 * {@code giveCash} and {@code giveJailCards}, and gets the {@code get...} items from the partner.
 */
public record Terms(Set<Integer> giveSpaces, Set<Integer> getSpaces, int giveCash, int getCash,
                    List<DeckType> giveJailCards, List<DeckType> getJailCards) {

    public Terms {
        giveSpaces = Set.copyOf(giveSpaces);
        getSpaces = Set.copyOf(getSpaces);
        giveJailCards = List.copyOf(giveJailCards);
        getJailCards = List.copyOf(getJailCards);
    }

    public boolean isEmpty() {
        return giveSpaces.isEmpty() && getSpaces.isEmpty() && giveCash == 0 && getCash == 0
                && giveJailCards.isEmpty() && getJailCards.isEmpty();
    }
}
