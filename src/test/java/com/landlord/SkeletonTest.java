package com.landlord;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static io.restassured.RestAssured.given;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;

@QuarkusTest
class SkeletonTest {

    @Test
    void homePageRendersWithPrimeFlex() {
        given().get("/index.xhtml").then().statusCode(200)
                .body(containsString("Lanco Landlords"), containsString("primeflex.min.css"));
    }

    private static final Pattern THEME_HREF = Pattern.compile("href=\"([^\"]*theme.css[^\"]*)\"");

    @Test
    void homePageLoadsSagaAndDarkArya() {
        String body = given().get("/index.xhtml").then().statusCode(200)
                .body(containsString("primefaces-saga-blue"), containsString("primefaces-arya-blue"))
                .extract().asString();
        assertThat(body).containsPattern(
                "<link[^>]*primefaces-arya-blue[^>]*media=\"\\(prefers-color-scheme: dark\\)\"");
    }

    @Test
    void themeCssIsServed() {
        String body = given().get("/index.xhtml").then().statusCode(200).extract().asString();
        Matcher m = THEME_HREF.matcher(body);
        int found = 0;
        while (m.find()) {
            found++;
            // The href may carry ";jsessionid=..." on the first request; the resource URL works without it.
            String href = m.group(1).replace("&amp;", "&").replaceAll(";jsessionid=[^?]*", "");
            given().urlEncodingEnabled(false).get(href).then().statusCode(200);
        }
        assertThat(found).isGreaterThanOrEqualTo(2);
    }

    @Test
    void lancoCssIsServedAndLinked() {
        given().get("/index.xhtml").then().statusCode(200).body(containsString("css/lanco.css"));
        given().get("/css/lanco.css").then().statusCode(200).body(containsString("#9B2F2F"));
    }

    @Test
    void primeFlexCssIsServed() {
        given().get("/webjars/primeflex/3.3.1/primeflex.min.css").then().statusCode(200);
    }
}
