package com.landlord.rules;

import java.util.List;

/**
 * One board space. {@code group} is null unless the space is a street. {@code rents} holds
 * [base, 1–4 houses, hotel] for streets, [1–4 owned] for routes, and is empty otherwise.
 */
public record Space(int index, String name, SpaceType type, ColorGroup group, int price,
                    List<Integer> rents, int houseCost, int tax) {

    public Space {
        rents = rents == null ? List.of() : List.copyOf(rents);
    }

    public int mortgageValue() {
        return price / 2;
    }

    public boolean isOwnable() {
        return type == SpaceType.STREET || type == SpaceType.ROUTE || type == SpaceType.UTILITY;
    }
}
