package com.inovexcorp.queryservice.app.security;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.QuarkusTestProfile;
import io.quarkus.test.junit.TestProfile;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.nullValue;

/** QTT_API_DOCS_ENABLED=false: both the Swagger UI and the spec answer 404 (not the Angular page). */
@QuarkusTest
@TestProfile(ApiDocsDisabledTest.Disabled.class)
class ApiDocsDisabledTest {

    public static class Disabled extends SecurityTestProfiles.SignInOff {
        @Override
        public Map<String, String> getConfigOverrides() {
            Map<String, String> config = super.getConfigOverrides();
            config.put("QTT_API_DOCS_ENABLED", "false");
            config.put("qtt.db.url", "jdbc:derby:memory:qtt-api-docs-off;create=true");
            return config;
        }
    }

    @Test
    void docsAreGone() {
        given().when().get("/api-docs/").then().statusCode(404);
        given().when().get("/api-docs/openapi").then().statusCode(404);
        // The rest of the app is unaffected.
        given().when().get("/queryrest/api/routes").then().statusCode(200);
        // The UI hides its link.
        given().when().get("/queryrest/api/me").then().statusCode(200).body("apiDocsUrl", nullValue());
    }
}
