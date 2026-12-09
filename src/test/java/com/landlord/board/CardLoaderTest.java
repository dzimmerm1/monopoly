package com.landlord.board;

import com.landlord.rules.Board;
import com.landlord.rules.Card;
import com.landlord.rules.CardAction;
import com.landlord.rules.DeckType;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CardLoaderTest {

    private final Board board = BoardLoader.loadBoard("boards/lancaster.json");
    private final Map<DeckType, List<Card>> decks = BoardLoader.loadCards("boards/lancaster-cards.json", board);

    @Test
    void sixteenCardsPerDeck() {
        for (DeckType deck : DeckType.values()) {
            assertThat(decks.get(deck)).hasSize(16);
            assertThat(decks.get(deck).stream().map(Card::number))
                    .containsExactlyElementsOf(IntStream.rangeClosed(1, 16).boxed().toList());
        }
    }

    @Test
    void cardTextMatchesSpec() {
        Card buggy = decks.get(DeckType.MARKET_DAY).get(7);
        assertThat(buggy.text()).isEqualTo("Stuck behind a horse and buggy on Route 30. Go back 3 spaces.");
        assertThat(buggy.action()).isEqualTo(new CardAction.MoveBy(-3));
        assertThat(decks.get(DeckType.TOWN_HALL).get(15).action()).isEqualTo(new CardAction.Repairs(40, 115));
    }

    @Test
    void moveTargetsResolve() {
        assertThat(decks.get(DeckType.MARKET_DAY).get(1).action()).isEqualTo(new CardAction.MoveTo(37));
        assertThat(decks.get(DeckType.MARKET_DAY).get(15).action()).isEqualTo(new CardAction.MoveTo(15));
    }

    @Test
    void eachDeckHasOneJailAndOneJailFree() {
        for (DeckType deck : DeckType.values()) {
            assertThat(decks.get(deck).stream().filter(c -> c.action() instanceof CardAction.GoToJail)).hasSize(1);
            assertThat(decks.get(deck).stream().filter(c -> c.action() instanceof CardAction.JailFree)).hasSize(1);
        }
    }

    @Test
    void unknownTargetRejected() {
        assertThatThrownBy(() -> BoardLoader.loadCards("boards/test-bad-cards.json", board))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Nowhere Town");
    }
}
