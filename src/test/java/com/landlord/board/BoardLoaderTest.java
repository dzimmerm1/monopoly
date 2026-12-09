package com.landlord.board;

import com.landlord.rules.Board;
import com.landlord.rules.ColorGroup;
import com.landlord.rules.SpaceType;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BoardLoaderTest {

    private final Board board = BoardLoader.loadBoard("boards/lancaster.json");

    @Test
    void loadsFortySpacesInOrder() {
        assertThat(board.spaces()).hasSize(40);
        for (int i = 0; i < 40; i++) {
            assertThat(board.space(i).index()).isEqualTo(i);
        }
    }

    @Test
    void groupsHaveExpectedSizes() {
        for (ColorGroup g : ColorGroup.values()) {
            int expected = (g == ColorGroup.BROWN || g == ColorGroup.DARK_BLUE) ? 2 : 3;
            assertThat(board.group(g)).as(g.name()).hasSize(expected);
        }
    }

    @Test
    void streetRentsFollowFormula() {
        assertThat(board.space(1).rents()).containsExactly(4, 20, 60, 160, 210, 255);      // Gap
        assertThat(board.space(9).rents()).containsExactly(8, 40, 120, 320, 415, 510);     // Strasburg
        assertThat(board.space(39).rents()).containsExactly(27, 135, 405, 1080, 1405, 1730); // Brickerville
    }

    @Test
    void namesMatchSpec() {
        assertThat(board.space(34).name()).isEqualTo("Salunga");
        assertThat(board.space(39).name()).isEqualTo("Brickerville");
        assertThat(board.space(35).name()).isEqualTo("PA Turnpike");
        assertThat(board.space(9).price()).isEqualTo(120);
        assertThat(board.space(9).mortgageValue()).isEqualTo(60);
    }

    @Test
    void nextOfTypeWraps() {
        assertThat(board.nextOfType(36, SpaceType.ROUTE)).isEqualTo(5);
        assertThat(board.nextOfType(7, SpaceType.UTILITY)).isEqualTo(12);
    }

    @Test
    void rejectsBadBoard() {
        assertThatThrownBy(() -> BoardLoader.loadBoard("boards/test-bad.json"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("40");
    }
}
