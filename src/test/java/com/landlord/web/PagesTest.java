package com.landlord.web;

import com.landlord.rules.Command;
import com.landlord.rules.Pawn;
import com.landlord.session.GameRegistry;
import com.landlord.session.Seat;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

import java.time.InstantSource;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;

@QuarkusTest
class PagesTest {

    @Inject
    GameRegistry registry;

    @Inject
    InstantSource clock;

    @Test
    void indexHasStartAndJoin() {
        given().when().get("/index.xhtml").then()
                .statusCode(200)
                .body(containsString("Start a game"))
                .body(containsString("Join a game"))
                .body(containsString("Duck"))
                .body(containsString("Car"))
                .body(containsString("Top hat"))
                .body(containsString("Battleship"))
                .body(containsString("Dog"))
                .body(containsString("Wheelbarrow"))
                .body(containsString("Penguin"));
    }

    @Test
    void lobbyWithoutCookieRedirects() {
        String body = given().redirects().follow(false).when().get("/lobby.xhtml?code=ZZZZZ").then()
                .statusCode(302)
                .extract().header("Location");
        assertThat(body).endsWith("/index.xhtml");
        given().when().get("/lobby.xhtml?code=ZZZZZ").then()
                .statusCode(200)
                .body(containsString("Start a game"));
    }

    @Test
    void pawnSpriteServed() {
        String svg = given().when().get("/img/pawns.svg").then().statusCode(200).extract().asString();
        assertThat(svg.split("<symbol", -1).length - 1).isEqualTo(7);
    }

    /** Final review 6: pawns follow the text colour, so they stay visible on Arya's dark background. */
    @Test
    void pawnSpriteFollowsTextColour() {
        String svg = given().when().get("/img/pawns.svg").then().statusCode(200).extract().asString();
        assertThat(svg).doesNotContain("#3B2F2A");
        assertThat(svg.split("fill=\"currentColor\"", -1).length - 1).isEqualTo(7);
    }

    @Test
    void boardScriptServed() {
        String js = given().when().get("/js/board.js").then().statusCode(200).extract().asString();
        for (String name : new String[] {"mount", "render", "animate", "highlight", "onTap"}) {
            assertThat(js).as("exports " + name).containsPattern("export\\s+(async\\s+)?function\\s+" + name + "\\s*\\(");
        }
    }

    @Test
    void screensScriptServed() {
        String js = given().when().get("/js/screens.js").then().statusCode(200).extract().asString();
        assertThat(js).as("exports nextBuildable").containsPattern("export\\s+function\\s+nextBuildable\\s*\\(");
        assertThat(js).as("exports Screens").containsPattern("export\\s+const\\s+Screens\\b");
    }

    @Test
    void gamePageWithoutCookieRedirects() {
        String location = given().redirects().follow(false).when().get("/game.xhtml?code=ZZZZZ").then()
                .statusCode(302)
                .extract().header("Location");
        assertThat(location).endsWith("/index.xhtml");
    }

    @Test
    void gamePageBeforeStartGoesToLobby() {
        GameRegistry.Created created = registry.create("Dean", Pawn.DUCK);
        String code = created.session().code();
        String location = given().redirects().follow(false)
                .cookie("ll_seat_" + code, created.host().token())
                .when().get("/game.xhtml?code=" + code).then()
                .statusCode(302)
                .extract().header("Location");
        assertThat(location).endsWith("/lobby.xhtml?code=" + code);
    }

    @Test
    void gamePageHasShell() {
        GameRegistry.Created created = registry.create("Dean", Pawn.DUCK);
        String code = created.session().code();
        created.session().join("Sam", Pawn.CAR, clock.instant());
        created.session().start(created.host().token(), clock.instant());

        String body = given().redirects().follow(false)
                .cookie("ll_seat_" + code, created.host().token())
                .when().get("/game.xhtml?code=" + code).then()
                .statusCode(200)
                .extract().asString();

        for (String id : new String[] {"ll-players", "ll-board", "ll-status", "ll-cash", "ll-actions",
                "ll-notices", "ll-settings", "ll-screen"}) {
            assertThat(body).as("id " + id).contains("id=\"" + id + "\"");
        }
        for (String widget : new String[] {"buyDlg", "rentDlg", "cardDlg", "jailDlg", "decisionDlg",
                "resultsDlg", "removedDlg", "mortgageDlg", "sellAllDlg", "buildConfirmDlg", "sellDlg"}) {
            assertThat(body).as("widgetVar " + widget).contains("\"" + widget + "\"");
        }
        assertThat(body).contains("js/ll-client.js").contains("js/board.js").contains("js/screens.js").contains(code);
    }

    @Test
    void removedPlayersCookieIsCleared() {
        GameRegistry.Created created = registry.create("Dean", Pawn.DUCK);
        String code = created.session().code();
        Seat sam = created.session().join("Sam", Pawn.CAR, clock.instant());
        created.session().join("Lena", Pawn.DOG, clock.instant());
        created.session().start(created.host().token(), clock.instant());
        created.session().command(created.host().token(), new Command.RemovePlayer(sam.id()), clock.instant());

        var response = given().redirects().follow(false)
                .cookie("ll_seat_" + code, sam.token())
                .when().get("/game.xhtml?code=" + code).then()
                .statusCode(302)
                .extract();
        assertThat(response.header("Location")).endsWith("/index.xhtml");
        assertThat(response.headers().getValues("Set-Cookie"))
                .contains("ll_seat_" + code + "=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict");

        // A seat that still plays keeps its cookie.
        var host = given().redirects().follow(false)
                .cookie("ll_seat_" + code, created.host().token())
                .when().get("/game.xhtml?code=" + code).then()
                .statusCode(200)
                .extract();
        assertThat(host.headers().getValues("Set-Cookie")).noneMatch(h -> h.startsWith("ll_seat_"));
    }

    @Test
    void gamePageHasHostSettings() {
        GameRegistry.Created created = registry.create("Dean", Pawn.DUCK);
        String code = created.session().code();
        created.session().join("Sam", Pawn.CAR, clock.instant());
        created.session().start(created.host().token(), clock.instant());

        String body = given().redirects().follow(false)
                .cookie("ll_seat_" + code, created.host().token())
                .when().get("/game.xhtml?code=" + code).then()
                .statusCode(200)
                .extract().asString();

        for (String widget : new String[] {"settingsMenu", "confirmDlg", "removeDlg"}) {
            assertThat(body).as("widgetVar " + widget).contains("\"" + widget + "\"");
        }
        assertThat(body).contains("id=\"ll-confirm-body\"").contains("id=\"ll-remove-body\"");

        String js = given().when().get("/js/ll-client.js").then().statusCode(200).extract().asString();
        assertThat(js)
                .contains("End the game now and show everyone's totals?")
                .contains("It won't count as a forfeit.")
                .contains("from the game?")
                .contains("You're watching.")
                .contains(" wins!");
    }

    @Test
    void gamePageHasTradeDialogs() {
        GameRegistry.Created created = registry.create("Dean", Pawn.DUCK);
        String code = created.session().code();
        created.session().join("Sam", Pawn.CAR, clock.instant());
        created.session().start(created.host().token(), clock.instant());

        String body = given().redirects().follow(false)
                .cookie("ll_seat_" + code, created.host().token())
                .when().get("/game.xhtml?code=" + code).then()
                .statusCode(200)
                .extract().asString();

        // PrimeFaces renders a widgetVar as the widget's name in its PrimeFaces.cw(...) call.
        for (String widget : new String[] {"tradeDlg", "offerDlg"}) {
            assertThat(body).as("widgetVar " + widget).contains("\"" + widget + "\"");
        }
        assertThat(body).contains("id=\"ll-trade-body\"").contains("id=\"ll-offer-body\"");
    }
}
