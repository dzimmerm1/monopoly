package com.landlord.session;

import com.landlord.rules.Board;
import com.landlord.rules.ColorGroup;
import com.landlord.rules.SpaceType;

import java.util.List;

/** The static board as phones draw it, built once from {@link Board}. */
public record BoardView(List<SpaceInfo> spaces) {

    public record SpaceInfo(int index, String name, SpaceType type, ColorGroup group,
                            int price, int houseCost, int mortgageValue) {
    }

    public BoardView {
        spaces = List.copyOf(spaces);
    }

    public static BoardView of(Board board) {
        return new BoardView(board.spaces().stream()
                .map(s -> new SpaceInfo(s.index(), s.name(), s.type(), s.group(), s.price(),
                        s.houseCost(), s.mortgageValue()))
                .toList());
    }
}
