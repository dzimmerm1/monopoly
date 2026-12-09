package com.landlord.rules;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static com.landlord.rules.GameFixture.BOARD;
import static com.landlord.rules.GameFixture.p;
import static org.assertj.core.api.Assertions.assertThat;

class RentCalculatorTest {

    private final Map<Integer, Deed> deeds = new HashMap<>();

    private void own(int space, PlayerId owner, int buildings, boolean mortgaged) {
        deeds.put(space, new Deed(owner, buildings, mortgaged, false));
    }

    @Test
    void baseRent() {
        own(1, p(1), 0, false);
        assertThat(RentCalculator.rent(BOARD, deeds, 1, 7)).isEqualTo(4);
    }

    @Test
    void doubledForFullGroup() {
        own(1, p(1), 0, false);
        own(3, p(1), 0, false);
        assertThat(RentCalculator.rent(BOARD, deeds, 1, 7)).isEqualTo(8);
    }

    @Test
    void notDoubledIfAnyInGroupMortgaged() {
        own(1, p(1), 0, false);
        own(3, p(1), 0, true);
        assertThat(RentCalculator.rent(BOARD, deeds, 1, 7)).isEqualTo(4);
    }

    @Test
    void notDoubledIfGroupSplitBetweenOwners() {
        own(1, p(1), 0, false);
        own(3, p(2), 0, false);
        assertThat(RentCalculator.rent(BOARD, deeds, 1, 7)).isEqualTo(4);
    }

    @Test
    void housesUseTable() {
        own(6, p(1), 3, false);
        own(8, p(1), 3, false);
        own(9, p(1), 3, false);
        assertThat(RentCalculator.rent(BOARD, deeds, 9, 7)).isEqualTo(320);
        own(9, p(1), Rules.HOTEL, false);
        assertThat(RentCalculator.rent(BOARD, deeds, 9, 7)).isEqualTo(510);
    }

    @Test
    void routesByCount() {
        own(5, p(1), 0, false);
        assertThat(RentCalculator.rent(BOARD, deeds, 5, 7)).isEqualTo(20);
        own(15, p(1), 0, false);
        own(25, p(1), 0, false);
        assertThat(RentCalculator.rent(BOARD, deeds, 5, 7)).isEqualTo(90);
    }

    @Test
    void routeCountIncludesMortgagedRoutesHeld() {
        own(5, p(1), 0, false);
        own(15, p(1), 0, true);
        assertThat(RentCalculator.rent(BOARD, deeds, 5, 7)).isEqualTo(45);
    }

    @Test
    void utilities() {
        own(12, p(1), 0, false);
        assertThat(RentCalculator.rent(BOARD, deeds, 12, 7)).isEqualTo(28);
        own(28, p(1), 0, false);
        assertThat(RentCalculator.rent(BOARD, deeds, 12, 7)).isEqualTo(70);
    }

    @Test
    void mortgagedPaysNothing() {
        own(9, p(1), 0, true);
        assertThat(RentCalculator.rent(BOARD, deeds, 9, 7)).isZero();
    }

    @Test
    void unownedPaysNothing() {
        assertThat(RentCalculator.rent(BOARD, deeds, 9, 7)).isZero();
    }
}
