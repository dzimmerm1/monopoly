package com.landlord.session;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.landlord.rules.Command;
import com.landlord.rules.Game;
import com.landlord.rules.Pawn;
import com.landlord.rules.Phase;
import com.landlord.rules.PlayerId;
import com.landlord.rules.PlayerStatus;
import com.landlord.rules.RulesTestAccess;
import com.landlord.rules.SpaceType;
import com.landlord.rules.Terms;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ViewBuilderTest {

    private static final Instant T0 = SessionFixture.T0;
    private static final int STRASBURG = 9;
    private static final int LITITZ = 11;

    private final ObjectMapper json = new ObjectMapper()
            .registerModule(new JavaTimeModule())
            .registerModule(new Jdk8Module());

    private SessionFixture fx = new SessionFixture();
    private GameSession session;
    private Game game;
    private Set<PlayerId> everyone;
    private Seat hostSeat;

    private void startGame(int players) {
        fx = new SessionFixture();
        session = fx.session("ABCDE");
        Seat host = null;
        for (int i = 1; i <= players; i++) {
            Seat s = session.join("P" + i, Pawn.values()[i - 1], T0);
            host = host == null ? s : host;
        }
        session.start(host.token(), T0);
        hostSeat = host;
        game = session.game().orElseThrow();
        everyone = Set.copyOf(game.players().stream().map(p -> p.id()).toList());
    }

    private PlayerId p(int n) {
        return new PlayerId("p" + n);
    }

    private PlayerView view(PlayerId viewer) {
        return ViewBuilder.build(session, game, viewer, everyone, T0);
    }

    private JsonNode tree(PlayerView v) throws Exception {
        return json.readTree(json.writeValueAsString(v));
    }

    private PlayerId current() {
        return game.current().id();
    }

    /** Someone other than the current player, so tests don't depend on the shuffled order. */
    private PlayerId other(PlayerId... excluding) {
        List<PlayerId> skip = List.of(excluding);
        return game.players().stream().map(p -> p.id()).filter(id -> !skip.contains(id)).findFirst().orElseThrow();
    }

    private void collectCashFields(JsonNode node, String path, List<String> found) {
        if (node.isObject()) {
            node.fields().forEachRemaining(e -> {
                if (e.getKey().toLowerCase().contains("cash")) {
                    found.add(path + "/" + e.getKey());
                }
                collectCashFields(e.getValue(), path + "/" + e.getKey(), found);
            });
        } else if (node.isArray()) {
            for (int i = 0; i < node.size(); i++) {
                collectCashFields(node.get(i), path + "[" + i + "]", found);
            }
        }
    }

    private int occurrences(String text, String needle) {
        int n = 0;
        for (int i = text.indexOf(needle); i >= 0; i = text.indexOf(needle, i + 1)) {
            n++;
        }
        return n;
    }

    @Test
    void pausedShowsInEveryView() {
        startGame(2);
        assertThat(view(p(1)).paused()).isFalse();
        assertThat(view(p(1)).pausedAt()).isNull();
        PlayerId host = game.host();
        session.command(hostSeat.token(), new Command.PauseGame(), T0.plusSeconds(3));
        for (PlayerId id : everyone) {
            PlayerView v = view(id);
            assertThat(v.paused()).isTrue();
            assertThat(v.pausedAt()).isEqualTo(T0.plusSeconds(3));
            assertThat(v.legal().canResume()).isEqualTo(id.equals(host));
            assertThat(v.legal().canRoll()).isFalse();
        }
    }

    @Test
    void onlyOwnCash() throws Exception {
        startGame(3);
        RulesTestAccess.setCash(game, p(1), 1234);
        RulesTestAccess.setCash(game, p(2), 987);

        String one = json.writeValueAsString(view(p(1)));
        String two = json.writeValueAsString(view(p(2)));

        assertThat(occurrences(one, "1234")).isEqualTo(1);
        assertThat(one).doesNotContain("987");
        assertThat(occurrences(two, "987")).isEqualTo(1);
        assertThat(two).doesNotContain("1234");
        assertThat(view(p(1)).yourCash()).isEqualTo(1234);

        for (PlayerId id : List.of(p(1), p(2), p(3))) {
            List<String> found = new ArrayList<>();
            collectCashFields(tree(view(id)), "", found);
            assertThat(found).containsExactly("/yourCash");
        }
    }

    @Test
    void rentWindowOnlyForOwner() {
        startGame(3);
        PlayerId lander = current();
        PlayerId owner = other(lander);
        PlayerId bystander = other(lander, owner);
        RulesTestAccess.giveDeed(game, STRASBURG, owner, 0, false);
        RulesTestAccess.setPosition(game, lander, 2);
        fx.dice.add(3, 4);
        game.apply(lander, new Command.Roll(), T0);

        assertThat(view(owner).yourRentWindow()).isNotNull();
        assertThat(view(owner).yourRentWindow().space()).isEqualTo(STRASBURG);
        assertThat(view(lander).yourRentWindow()).isNull();
        assertThat(view(bystander).yourRentWindow()).isNull();
    }

    @Test
    void tradeTermsOnlyForParties() {
        startGame(3);
        PlayerId trader = current();
        PlayerId partner = other(trader);
        PlayerId third = other(trader, partner);
        RulesTestAccess.giveDeed(game, STRASBURG, trader, 0, false);
        RulesTestAccess.giveDeed(game, LITITZ, partner, 0, false);
        Terms terms = new Terms(Set.of(STRASBURG), Set.of(LITITZ), 0, 0, List.of(), List.of());
        game.apply(trader, new Command.ProposeTrade(partner, terms), T0);

        assertThat(view(third).trade()).isNotNull();
        assertThat(view(third).trade().terms()).isNull();
        assertThat(view(trader).trade().terms()).isEqualTo(terms);
        assertThat(view(partner).trade().terms()).isEqualTo(terms);
        assertThat(view(third).phase()).isEqualTo(Phase.TRADE_OPEN);
    }

    /** Runs the same cash-for-nothing trade, with the partner holding the given cash, and returns the views. */
    private PlayerView[] tradeWithPartnerCash(int partnerCash) {
        startGame(3);
        PlayerId trader = current();
        PlayerId partner = other(trader);
        RulesTestAccess.setCash(game, partner, partnerCash);
        Terms terms = new Terms(Set.of(), Set.of(), 0, 500, List.of(), List.of());
        game.apply(trader, new Command.ProposeTrade(partner, terms), T0);
        return new PlayerView[] {view(trader), view(partner), null};
    }

    @Test
    void hiddenTradeCashCheck() throws Exception {
        PlayerView[] rich = tradeWithPartnerCash(1500);
        PlayerView[] poor = tradeWithPartnerCash(100);

        assertThat(rich[1].legal().canAcceptTrade()).isTrue();
        assertThat(poor[1].legal().canAcceptTrade()).isFalse();

        PlayerView traderRich = rich[0];
        PlayerView traderPoor = poor[0];
        assertThat(traderPoor.trade().awaiting()).isEqualTo(traderPoor.trade().partner());
        assertThat(traderRich.version()).isEqualTo(traderPoor.version());
        assertThat(tree(traderPoor)).isEqualTo(tree(traderRich));
    }

    @Test
    void boardViewMatchesBoard() {
        startGame(2);
        BoardView board = BoardView.of(fx.factory.board());
        assertThat(board.spaces()).hasSize(40);
        BoardView.SpaceInfo s = board.spaces().get(STRASBURG);
        assertThat(s.name()).isEqualTo("Strasburg");
        assertThat(s.type()).isEqualTo(SpaceType.STREET);
        assertThat(s.price()).isEqualTo(120);
        assertThat(s.houseCost()).isEqualTo(50);
        assertThat(s.mortgageValue()).isEqualTo(60);
    }

    @Test
    void spectatorView() {
        startGame(3);
        PlayerId host = session.host();
        PlayerId gone = other(host);
        game.apply(host, new Command.RemovePlayer(gone), T0);
        assertThat(game.player(gone).status()).isEqualTo(PlayerStatus.REMOVED);

        PlayerView v = view(gone);
        assertThat(v.legal().canRoll()).isFalse();
        assertThat(v.legal().canEndTurn()).isFalse();
        assertThat(v.legal().tradePartners()).isEmpty();
        assertThat(v.yourCash()).isZero();
        assertThat(v.deeds()).isEmpty();
        assertThat(v.players()).hasSize(3);
        assertThat(v.players().stream().filter(s -> s.id().equals(gone)).findFirst().orElseThrow().status())
                .isEqualTo(PlayerStatus.REMOVED);
        assertThat(v.lastRoll()).containsExactly(0, 0);
        assertThat(v.results()).isNull();
        assertThat(v.recentNotices()).singleElement().asString().startsWith("Turn order: ");
    }

    @Test
    void resultsOnlyWhenGameOver() {
        startGame(2);
        assertThat(view(p(1)).results()).isNull();
        game.apply(session.host(), new Command.EndGameEarly(), T0);
        PlayerView v = view(p(2));
        assertThat(v.phase()).isEqualTo(Phase.GAME_OVER);
        assertThat(v.results()).hasSize(2);
    }
}
