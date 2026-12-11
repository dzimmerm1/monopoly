package com.landlord.web;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;

@QuarkusTest
class PagesTest {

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
}
