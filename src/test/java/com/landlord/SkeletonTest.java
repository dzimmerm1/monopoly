package com.landlord;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;

@QuarkusTest
class SkeletonTest {

    @Test
    void homePageRendersWithPrimeFlex() {
        given().get("/index.xhtml").then().statusCode(200)
                .body(containsString("Lanco Landlords"), containsString("primeflex.min.css"));
    }

    @Test
    void homePageUsesSagaTheme() {
        given().get("/index.xhtml").then().statusCode(200)
                .body(containsString("saga"));
    }

    @Test
    void primeFlexCssIsServed() {
        given().get("/webjars/primeflex/3.3.1/primeflex.min.css").then().statusCode(200);
    }
}
