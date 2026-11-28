package com.inovexcorp.queryservice.app.security;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;

/** Swagger UI at /api-docs and the OpenAPI spec at /api-docs/openapi, on by default. */
@QuarkusTest
@TestProfile(SecurityTestProfiles.SignInOff.class)
class ApiDocsTest {

    @Test
    void swaggerUiIsServedNotTheAngularApp() {
        given().when().get("/api-docs/").then().statusCode(200)
                .body(containsString("swagger-ui"))
                .body(not(containsString("<app-root")));
        // The Swagger page loads the spec from our path and adds the CSRF header to "Try it out" calls.
        given().when().get("/api-docs/index.html").then().statusCode(200)
                .body(containsString("/api-docs/openapi"))
                .body(containsString("X-Requested-With"));
    }

    @Test
    void meLinksToTheDocs() {
        given().when().get("/queryrest/api/me").then().statusCode(200).body("apiDocsUrl", equalTo("/api-docs/"));
    }

    @Test
    void specDescribesTheManagementApi() {
        given().accept("application/json").when().get("/api-docs/openapi").then().statusCode(200)
                .body("info.title", equalTo("Query Templating Tool API"))
                .body("paths.'/queryrest/api/routes'", notNullValue())
                .body("paths.'/queryrest/api/datasources'", notNullValue())
                .body("components.securitySchemes.bearer.scheme", equalTo("bearer"))
                .body("paths.'/queryrest/api/apikeys'.get.security[0].bearer", hasItem("qtt-admin"))
                // Query routes are built at runtime and are out of scope.
                .body("paths.'/query'", nullValue());
        given().when().get("/api-docs/openapi?format=json").then().statusCode(200).contentType(containsString("json"));
        given().when().get("/api-docs/openapi").then().statusCode(200).body(containsString("openapi: 3."));
    }
}
