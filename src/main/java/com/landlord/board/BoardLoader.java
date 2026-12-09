package com.landlord.board;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.landlord.rules.Board;
import com.landlord.rules.ColorGroup;
import com.landlord.rules.Space;
import com.landlord.rules.SpaceType;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;

/** Loads and checks the board and card data from the classpath (spec §9.6). */
public final class BoardLoader {

    private static final ObjectMapper JSON = new ObjectMapper();

    private BoardLoader() {
    }

    record BoardFile(List<Space> spaces) {
    }

    public static Board loadBoard(String classpathResource) {
        BoardFile file = read(classpathResource, BoardFile.class);
        Board board = new Board(file.spaces() == null ? List.of() : file.spaces());
        check(board);
        return board;
    }

    static void check(Board board) {
        List<Space> spaces = board.spaces();
        if (spaces.size() != Board.SIZE) {
            throw new IllegalStateException("board must have 40 spaces, found " + spaces.size());
        }
        for (int i = 0; i < spaces.size(); i++) {
            Space s = spaces.get(i);
            if (s.index() != i) {
                throw new IllegalStateException("space " + i + " has index " + s.index());
            }
            if (s.type() == SpaceType.STREET && (s.group() == null || s.rents().size() != 6 || s.houseCost() <= 0)) {
                throw new IllegalStateException("street " + s.name() + " needs a group, 6 rents and a house cost");
            }
            if (s.type() == SpaceType.ROUTE && s.rents().size() != 4) {
                throw new IllegalStateException("route " + s.name() + " needs 4 rents");
            }
        }
        for (ColorGroup g : ColorGroup.values()) {
            int expected = (g == ColorGroup.BROWN || g == ColorGroup.DARK_BLUE) ? 2 : 3;
            if (board.group(g).size() != expected) {
                throw new IllegalStateException("group " + g + " must have " + expected + " streets");
            }
        }
    }

    static <T> T read(String resource, Class<T> type) {
        try (InputStream in = Thread.currentThread().getContextClassLoader().getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("missing resource " + resource);
            }
            return JSON.readValue(in, type);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
