package com.inovexcorp.queryservice.app.security;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.inovexcorp.queryservice.persistence.RouteService;
import com.inovexcorp.queryservice.persistence.SparqiMetricRecord;
import com.inovexcorp.queryservice.persistence.SparqiMetricService;
import com.inovexcorp.queryservice.persistence.jpa.JpaTemplate;
import com.inovexcorp.queryservice.persistence.jpa.TransactionType;
import com.inovexcorp.queryservice.routebuilder.service.RouteManagementService;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** What a real database (in-memory Derby) keeps: routes whose change fails, and SPARQi usage records on cleanup. */
@QuarkusTest
@TestProfile(SecurityTestProfiles.SignInOff.class)
class StoredDataTest {

    static WireMockServer anzo;

    @Inject
    RouteManagementService routes;

    @Inject
    RouteService storedRoutes;

    @Inject
    SparqiMetricService sparqiMetrics;

    @Inject
    JpaTemplate jpa;

    @BeforeAll
    static void startAnzo() {
        anzo = AnzoStub.start();
    }

    @AfterAll
    static void stopAnzo() {
        anzo.stop();
    }

    private static void assertUnchanged(String routeId, String template) {
        given().when().get("/queryrest/api/routes/" + routeId).then().statusCode(200)
                .body("templateContent", equalTo(template))
                .body("description", equalTo("test route"))
                .body("layerAssociations", hasSize(1));
        given().when().get("/query/" + routeId).then().statusCode(200);
    }

    @Test
    void aRouteWhoseNewSettingsDoNotWorkIsKept() {
        AnzoStub.datasource(given(), "sd-ds1", anzo);
        AnzoStub.route(given(), false, "sd-camel", "sd-ds1", "GET", "SELECT 1", Map.of()).then().statusCode(201);

        // The Camel route can't be built without a datasource
        AnzoStub.route(given(), true, "sd-camel", "sd-no-such-datasource", "GET", "SELECT 2", Map.of())
                .then().statusCode(greaterThanOrEqualTo(400));

        assertUnchanged("sd-camel", "SELECT 1");
    }

    @Test
    void aRouteWhoseChangeCannotBeSavedIsKept() {
        AnzoStub.datasource(given(), "sd-ds2", anzo);
        AnzoStub.route(given(), false, "sd-db", "sd-ds2", "GET", "SELECT 1", Map.of()).then().statusCode(201);

        // Longer than the layer column: fails after the old route was deleted and the new one added
        assertThrows(Exception.class, () -> routes.modifyRoute("sd-db", "httpMethodRestrict=GET", "sd-ds2", "changed",
                "urn:graphmart", "SELECT 2", "urn:layer:" + "x".repeat(40_000), null, null, null));

        assertUnchanged("sd-db", "SELECT 1");
        assertEquals("SELECT 1", storedRoutes.getRoute("sd-db").getTemplateContent());
    }

    @Test
    void aRouteCanMoveToAnotherDatasourceAndLayers() throws Exception {
        AnzoStub.datasource(given(), "sd-ds3", anzo);
        AnzoStub.datasource(given(), "sd-ds4", anzo);
        AnzoStub.route(given(), false, "sd-move", "sd-ds3", "GET", "SELECT 1", Map.of()).then().statusCode(201);
        AnzoStub.route(given(), false, "sd-stay", "sd-ds3", "GET", "SELECT 1", Map.of()).then().statusCode(201);

        routes.modifyRoute("sd-move", "httpMethodRestrict=GET", "sd-ds4", "moved", "urn:graphmart", "SELECT 2",
                "urn:a,urn:b", null, null, null);

        given().when().get("/queryrest/api/routes/sd-move").then().statusCode(200)
                .body("templateContent", equalTo("SELECT 2"))
                .body("datasources.dataSourceId", equalTo("sd-ds4"))
                .body("layerAssociations", hasSize(2));
        given().when().get("/query/sd-move").then().statusCode(200);
        assertUnchanged("sd-stay", "SELECT 1");
    }

    private void record(String session, int daysAgo) {
        sparqiMetrics.recordMetric(new SparqiMetricRecord(1, 2, 3, 2, session, "u", "r", "m", 0, 0.5));
        Date when = new Date(System.currentTimeMillis() - TimeUnit.DAYS.toMillis(daysAgo));
        jpa.tx(TransactionType.Required, em -> em
                .createQuery("update SparqiMetricRecord m set m.timestamp = :at where m.sessionId = :session")
                .setParameter("at", when).setParameter("session", session).executeUpdate());
    }

    @Test
    void oldSparqiUsageIsCleanedUpAndCountedByDate() {
        record("sd-old", 40);
        record("sd-recent", 2);

        LocalDateTime now = LocalDateTime.now();
        assertEquals(1, sparqiMetrics.getSummaryForDateRange(now.minusDays(50), now.minusDays(30)).getTotalSessions());

        sparqiMetrics.deleteOldRecords(30);

        List<String> left = sparqiMetrics.getAllMetrics().stream().map(SparqiMetricRecord::getSessionId)
                .filter(id -> id.startsWith("sd-")).toList();
        assertEquals(List.of("sd-recent"), left);
    }
}
