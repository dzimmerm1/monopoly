package com.landlord.session;

import com.landlord.rules.Pawn;
import com.landlord.rules.Player;
import com.landlord.rules.PlayerId;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LobbyTest {

    private static final Instant T0 = SessionFixture.T0;

    private final SessionFixture fx = new SessionFixture();
    private final GameSession session = fx.session("ABCDE");

    private Seat joinN(int n) {
        Seat last = null;
        for (int i = 1; i <= n; i++) {
            last = session.join("P" + i, Pawn.values()[i - 1], T0);
        }
        return last;
    }

    private void refused(Runnable action, String message) {
        assertThatThrownBy(action::run).isInstanceOf(JoinException.class).hasMessage(message);
    }

    @Test
    void codesAvoidLookAlikes() {
        InviteCodes codes = new InviteCodes(new Random(1));
        for (int i = 0; i < 1000; i++) {
            assertThat(codes.next()).hasSize(5).matches("[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{5}");
        }
    }

    @Test
    void tokensAre128BitAndDistinct() {
        SeatTokens tokens = new SeatTokens(new SecureRandom());
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 100; i++) {
            String t = tokens.next();
            assertThat(Base64.getUrlDecoder().decode(t)).hasSize(16);
            assertThat(t).doesNotContain("=");
            seen.add(t);
        }
        assertThat(seen).hasSize(100);
    }

    @Test
    void creatorIsHost() {
        Seat first = session.join("Dean", Pawn.DUCK, T0);
        session.join("Ann", Pawn.CAR, T0);
        assertThat(first.id()).isEqualTo(new PlayerId("p1"));
        assertThat(session.host()).isEqualTo(first.id());
        assertThat(session.lobby()).extracting(LobbySeatView::host).containsExactly(true, false);
        assertThat(session.seatByToken(first.token())).contains(first);
        assertThat(session.seatByToken("nope")).isEmpty();
    }

    @Test
    void nicknameMustBeUniqueIgnoringCase() {
        session.join("Dean", Pawn.DUCK, T0);
        refused(() -> session.join("dean ", Pawn.CAR, T0), "That nickname is taken.");
    }

    @Test
    void nicknameLength() {
        assertThatThrownBy(() -> session.join("  ", Pawn.DUCK, T0)).isInstanceOf(JoinException.class);
        assertThatThrownBy(() -> session.join("a".repeat(17), Pawn.DUCK, T0)).isInstanceOf(JoinException.class);
        assertThat(session.join("a".repeat(16), Pawn.DUCK, T0).nickname()).hasSize(16);
    }

    @Test
    void pawnTakenOnce() {
        session.join("Dean", Pawn.DUCK, T0);
        refused(() -> session.join("Ann", Pawn.DUCK, T0), "That icon is taken.");
        assertThat(session.takenPawns()).containsExactly(Pawn.DUCK);
    }

    @Test
    void sixPlayersMax() {
        joinN(6);
        refused(() -> session.join("Seven", Pawn.PENGUIN, T0), "This game is full.");
    }

    @Test
    void noJoiningAfterStart() {
        Seat host = session.join("Dean", Pawn.DUCK, T0);
        session.join("Ann", Pawn.CAR, T0);
        session.start(host.token(), T0);
        refused(() -> session.join("Bob", Pawn.DOG, T0), "This game has already started.");
    }

    @Test
    void startNeedsTwoToSix() {
        Seat host = session.join("Dean", Pawn.DUCK, T0);
        refused(() -> session.start(host.token(), T0), "You need at least 2 players to start.");
        session.join("Ann", Pawn.CAR, T0);
        session.start(host.token(), T0);
        assertThat(session.status()).isEqualTo(GameSession.Status.PLAYING);
        assertThat(session.game()).isPresent();
    }

    @Test
    void onlyHostStarts() {
        session.join("Dean", Pawn.DUCK, T0);
        Seat guest = session.join("Ann", Pawn.CAR, T0);
        refused(() -> session.start(guest.token(), T0), "Only the host can do that.");
        refused(() -> session.start("bogus", T0), "Only the host can do that.");
        assertThat(session.status()).isEqualTo(GameSession.Status.LOBBY);
    }

    @Test
    void hostRemovesInLobby() {
        Seat host = session.join("Dean", Pawn.DUCK, T0);
        Seat guest = session.join("Ann", Pawn.CAR, T0);
        refused(() -> session.removeFromLobby(guest.token(), host.id(), T0), "Only the host can do that.");
        refused(() -> session.removeFromLobby(host.token(), host.id(), T0), "The host can't be removed.");
        session.removeFromLobby(host.token(), guest.id(), T0);
        assertThat(session.lobby()).hasSize(1);
        assertThat(session.takenPawns()).containsExactly(Pawn.DUCK);
        assertThat(session.seatByToken(guest.token())).isEmpty();
        assertThat(session.join("Bob", Pawn.CAR, T0).id()).isEqualTo(new PlayerId("p3"));
    }

    @Test
    void lobbyChangesBumpVersionAndActivity() {
        long v0 = session.version();
        Instant later = T0.plusSeconds(30);
        session.join("Dean", Pawn.DUCK, later);
        assertThat(session.version()).isGreaterThan(v0);
        assertThat(session.lastActivity()).isEqualTo(later);
    }

    @Test
    void startAnnouncesTurnOrder() {
        Seat host = session.join("Sam", Pawn.DUCK, T0);
        session.join("Dean", Pawn.CAR, T0);
        session.join("Lena", Pawn.DOG, T0);
        session.start(host.token(), T0);
        List<String> names = session.game().orElseThrow().players().stream().map(Player::nickname).toList();
        String expected = "Turn order: " + String.join(", ", names) + ". " + names.get(0) + " goes first.";
        assertThat(session.viewFor(new PlayerId("p2"), Set.of(), T0).recentNotices()).containsExactly(expected);
    }

    @Test
    void startRandomizesOrderAndKeepsHost() {
        Seat host = null;
        for (int i = 1; i <= 6; i++) {
            Seat s = session.join("P" + i, Pawn.values()[i - 1], T0);
            if (i == 1) {
                host = s;
            }
        }
        session.start(host.token(), T0);
        List<PlayerId> order = session.game().orElseThrow().players().stream().map(Player::id).toList();
        assertThat(order).containsExactlyInAnyOrder(
                new PlayerId("p1"), new PlayerId("p2"), new PlayerId("p3"),
                new PlayerId("p4"), new PlayerId("p5"), new PlayerId("p6"));
        assertThat(order).isNotEqualTo(session.lobby().stream().map(LobbySeatView::id).toList());
        assertThat(session.game().orElseThrow().host()).isEqualTo(host.id());
        assertThat(session.host()).isEqualTo(host.id());
    }

    @Test
    void registryFindsCaseInsensitively() {
        GameRegistry registry = fx.registry(InstantSource.fixed(T0));
        GameSession created = registry.create("Dean", Pawn.DUCK).session();
        assertThat(created.lobby()).hasSize(1);
        assertThat(registry.find(created.code().toLowerCase())).containsSame(created);
        assertThat(registry.find("ZZZZZ")).isEmpty();
        assertThat(registry.all()).containsExactly(created);
    }

    @Test
    void registryRemovesIdleAfterSixHours() {
        GameRegistry registry = fx.registry(InstantSource.fixed(T0));
        GameSession idle = registry.create("Dean", Pawn.DUCK).session();
        Instant now = T0.plus(Duration.ofHours(6)).plusSeconds(60);
        GameSession recent = registry.create("Ann", Pawn.CAR).session();
        recent.join("Bob", Pawn.DOG, now.minus(Duration.ofHours(5).plusMinutes(59)));
        assertThat(Duration.between(recent.lastActivity(), now)).isEqualTo(Duration.ofHours(5).plusMinutes(59));
        registry.removeIdle(now);
        assertThat(registry.find(idle.code())).isEmpty();
        assertThat(registry.find(recent.code())).isPresent();
    }
}
