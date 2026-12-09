package com.landlord.rules;

/**
 * Ownership of one property. {@code buildings} is 0 to 4 houses, or {@link Rules#HOTEL} for a hotel.
 * {@code payOffAtPar} is set while the new owner of a transferred mortgage may still pay it off
 * without the 10% interest (spec §6.5).
 */
public record Deed(PlayerId owner, int buildings, boolean mortgaged, boolean payOffAtPar) {

    public static Deed owned(PlayerId owner) {
        return new Deed(owner, 0, false, false);
    }

    public Deed withOwner(PlayerId newOwner) {
        return new Deed(newOwner, buildings, mortgaged, payOffAtPar);
    }

    public Deed withBuildings(int n) {
        return new Deed(owner, n, mortgaged, payOffAtPar);
    }

    public Deed withMortgaged(boolean m) {
        return new Deed(owner, buildings, m, m && payOffAtPar);
    }

    public Deed withPayOffAtPar(boolean p) {
        return new Deed(owner, buildings, mortgaged, p);
    }

    public boolean hasHotel() {
        return buildings == Rules.HOTEL;
    }
}
