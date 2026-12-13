package com.landlord.web;

import com.landlord.rules.Pawn;
import com.landlord.session.GameRegistry;
import com.landlord.session.JoinException;
import com.landlord.session.Seat;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@QuarkusTest
class HomeServiceTest {

    @Inject
    HomeService home;

    @Inject
    GameRegistry registry;

    @Test
    void startTrimsTheNicknameAndSeatsTheHost() {
        GameRegistry.Created created = home.startGame("  Dean  ", Pawn.DUCK);
        assertThat(created.host().nickname()).isEqualTo("Dean");
        assertThat(created.session().lobby()).hasSize(1);
        assertThat(created.session().host()).isEqualTo(created.host().id());
    }

    @Test
    void joinUpperCasesTheCodeBeforeLookup() {
        GameRegistry.Created created = home.startGame("Dean", Pawn.DUCK);
        Seat seat = home.join(" " + created.session().code().toLowerCase() + " ", " Ann ", Pawn.CAR);
        assertThat(seat.nickname()).isEqualTo("Ann");
        assertThat(created.session().lobby()).hasSize(2);
    }

    @Test
    void unknownCodeIsRefusedWithTheUserMessage() {
        assertThatThrownBy(() -> home.join("ZZZZZ", "Ann", Pawn.CAR))
                .isInstanceOf(JoinException.class)
                .hasMessage("No game with that code.");
    }

    @Test
    void sessionMessagesPassThroughUnchanged() {
        GameRegistry.Created created = home.startGame("Dean", Pawn.DUCK);
        String code = created.session().code();
        assertThatThrownBy(() -> home.join(code, "dean", Pawn.CAR))
                .isInstanceOf(JoinException.class).hasMessage("That nickname is taken.");
        assertThatThrownBy(() -> home.join(code, "Ann", Pawn.DUCK))
                .isInstanceOf(JoinException.class).hasMessage("That icon is taken.");
        assertThatThrownBy(() -> home.join(code, "   ", Pawn.CAR))
                .isInstanceOf(JoinException.class).hasMessage("Nicknames are 1 to 16 characters.");
        assertThatThrownBy(() -> home.join(code, "Ann", null))
                .isInstanceOf(JoinException.class).hasMessage("Pick an icon.");
    }

    @Test
    void takenPawnsFollowsTheCodeOnlyWhenItIsFiveCharacters() {
        GameRegistry.Created created = home.startGame("Dean", Pawn.DUCK);
        assertThat(home.takenPawns(created.session().code().toLowerCase())).containsExactly(Pawn.DUCK);
        assertThat(home.takenPawns("ZZZZZ")).isEmpty();
        assertThat(home.takenPawns("ab")).isEmpty();
        assertThat(home.takenPawns(null)).isEmpty();
    }

    @Test
    void seatForCodeAndTokenIgnoresStrangers() {
        GameRegistry.Created created = home.startGame("Dean", Pawn.DUCK);
        String code = created.session().code();
        assertThat(home.seat(code, created.host().token())).contains(created.host());
        assertThat(home.seat(code, "nope")).isEmpty();
        assertThat(home.seat(code, null)).isEmpty();
        assertThat(home.seat("ZZZZZ", created.host().token())).isEmpty();
        assertThat(registry.find(code)).isPresent();
    }
}
