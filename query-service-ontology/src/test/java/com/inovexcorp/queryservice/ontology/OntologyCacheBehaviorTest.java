package com.inovexcorp.queryservice.ontology;

import com.inovexcorp.queryservice.camel.anzo.comm.AnzoClient;
import com.inovexcorp.queryservice.camel.anzo.comm.QueryException;
import com.inovexcorp.queryservice.camel.anzo.comm.QueryResponse;
import com.inovexcorp.queryservice.ontology.model.OntologyElement;
import com.inovexcorp.queryservice.ontology.model.OntologyElementType;
import com.inovexcorp.queryservice.ontology.model.OntologyMetadata;
import com.inovexcorp.queryservice.persistence.CamelRouteTemplate;
import com.inovexcorp.queryservice.persistence.Datasources;
import com.inovexcorp.queryservice.persistence.LayerService;
import com.inovexcorp.queryservice.persistence.RouteService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Covers the cache's behaviour around failed loads, route edits, refreshes and warming.
 */
class OntologyCacheBehaviorTest {

    private RouteService routeService;
    private LayerService layerService;
    private OntologyServiceImpl service;

    /** Decides what Graph Studio returns for each query; set per test. */
    private volatile Function<String, String> graphStudio;
    /** Counts full ontology loads (one per class query). */
    private final AtomicInteger loads = new AtomicInteger();

    @BeforeEach
    void setUp() {
        routeService = mock(RouteService.class);
        layerService = mock(LayerService.class);
        graphStudio = query -> results();
        service = new OntologyServiceImpl() {
            {
                this.routeService = OntologyCacheBehaviorTest.this.routeService;
                this.layerService = OntologyCacheBehaviorTest.this.layerService;
            }

            @Override
            AnzoClient createClient(OntologySource source) {
                return fakeClient();
            }
        };
        service.activate(config(60, true));
    }

    @Test
    void failedLoadIsNotCached() throws Exception {
        route("r1", "ds1", "urn:gm1");
        graphStudio = query -> {
            throw new RuntimeException("Graph Studio down");
        };

        OntologyServiceException e = assertThrows(OntologyServiceException.class,
                () -> service.getOntologyElements("r1", OntologyElementType.ALL, null, 100));
        assertTrue(e.getMessage().contains("r1"));
        assertFalse(service.getOntologyMetadata("r1").isCached());

        graphStudio = query -> results("urn:A");
        assertEquals(List.of("urn:A"), uris(service.getOntologyElements("r1", OntologyElementType.CLASS, null, 100)));
    }

    @Test
    void partialLoadIsNotCached() throws Exception {
        route("r1", "ds1", "urn:gm1");
        // Classes succeed, properties time out
        graphStudio = query -> {
            if (query.contains("ObjectProperty")) {
                throw new RuntimeException("timeout");
            }
            return results("urn:A");
        };

        assertThrows(OntologyServiceException.class,
                () -> service.getOntologyElements("r1", OntologyElementType.ALL, null, 100));
        assertFalse(service.getOntologyMetadata("r1").isCached());
    }

    @Test
    void editingRouteSourcesLoadsTheNewOntology() throws Exception {
        CamelRouteTemplate route = route("r1", "ds1", "urn:gm1");
        graphStudio = query -> results("urn:old");
        assertEquals(List.of("urn:old"), uris(service.getOntologyElements("r1", OntologyElementType.CLASS, null, 100)));

        route.setGraphMartUri("urn:gm2");
        graphStudio = query -> results("urn:new");
        assertEquals(List.of("urn:new"), uris(service.getOntologyElements("r1", OntologyElementType.CLASS, null, 100)));

        // Changing layers is also a different source
        when(layerService.getLayerUris(route)).thenReturn(List.of("urn:layer1"));
        graphStudio = query -> results("urn:layered");
        assertEquals(List.of("urn:layered"),
                uris(service.getOntologyElements("r1", OntologyElementType.CLASS, null, 100)));
        assertEquals(3, loads.get());
    }

    @Test
    void routesWithTheSameSourcesShareOneLoad() throws Exception {
        route("r1", "ds1", "urn:gm1");
        route("r2", "ds1", "urn:gm1");

        service.getOntologyElements("r1", OntologyElementType.ALL, null, 100);
        service.getOntologyElements("r2", OntologyElementType.ALL, null, 100);
        assertEquals(1, loads.get());
    }

    @Test
    void readsAreServedFromCache() throws Exception {
        route("r1", "ds1", "urn:gm1");
        service.getOntologyElements("r1", OntologyElementType.ALL, null, 100);
        service.getOntologyElements("r1", OntologyElementType.ALL, "a", 100);
        service.getOntologyElements("r1", OntologyElementType.CLASS, null, 100);
        assertEquals(1, loads.get());
    }

    @Test
    void failedRefreshKeepsTheCachedCopy() throws Exception {
        route("r1", "ds1", "urn:gm1");
        graphStudio = query -> results("urn:A");
        service.getOntologyElements("r1", OntologyElementType.ALL, null, 100);

        graphStudio = query -> {
            throw new RuntimeException("Graph Studio down");
        };
        assertThrows(OntologyServiceException.class, () -> service.refreshOntologyCache("r1"));

        assertEquals(List.of("urn:A"), uris(service.getOntologyElements("r1", OntologyElementType.CLASS, null, 100)));
    }

    @Test
    void refreshReplacesTheCachedCopy() throws Exception {
        route("r1", "ds1", "urn:gm1");
        graphStudio = query -> results("urn:A");
        service.getOntologyElements("r1", OntologyElementType.ALL, null, 100);

        graphStudio = query -> results("urn:B");
        service.refreshOntologyCache("r1");
        assertEquals(List.of("urn:B"), uris(service.getOntologyElements("r1", OntologyElementType.CLASS, null, 100)));
    }

    @Test
    void clearDropsTheEntry() throws Exception {
        route("r1", "ds1", "urn:gm1");
        service.getOntologyElements("r1", OntologyElementType.ALL, null, 100);
        service.clearOntologyCache("r1");
        assertFalse(service.getOntologyMetadata("r1").isCached());
        service.getOntologyElements("r1", OntologyElementType.ALL, null, 100);
        assertEquals(2, loads.get());
    }

    @Test
    void warmReturnsBeforeTheLoadFinishesAndReadsShareIt() throws Exception {
        route("r1", "ds1", "urn:gm1");
        CountDownLatch release = new CountDownLatch(1);
        graphStudio = query -> {
            try {
                assertTrue(release.await(10, TimeUnit.SECONDS));
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
            return results("urn:A");
        };

        long start = System.nanoTime();
        service.warmCache("r1");
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start) < 1000, "warm should not block");
        assertEquals("loading", service.getOntologyMetadata("r1").getStatus());

        release.countDown();
        assertEquals(List.of("urn:A"), uris(service.getOntologyElements("r1", OntologyElementType.CLASS, null, 100)));
        assertEquals(1, loads.get());
    }

    @Test
    void warmIgnoresUnknownRoutes() {
        assertDoesNotThrow(() -> service.warmCache("missing"));
        assertEquals(0, loads.get());
    }

    @Test
    void metadataReportsWhenTheOntologyWasLoaded() throws Exception {
        route("r1", "ds1", "urn:gm1");
        assertNull(service.getOntologyMetadata("r1").getLastUpdated());

        service.getOntologyElements("r1", OntologyElementType.ALL, null, 100);
        OntologyMetadata first = service.getOntologyMetadata("r1");
        assertTrue(first.isCached());
        assertEquals("cached", first.getStatus());
        assertEquals(3, first.getElementCount()); // one class, one property, one individual
        assertEquals(first.getLastUpdated(), service.getOntologyMetadata("r1").getLastUpdated());
    }

    @Test
    void disabledCacheLoadsEveryTimeAndStillReportsFailures() throws Exception {
        service.modified(config(60, false));
        route("r1", "ds1", "urn:gm1");
        service.getOntologyElements("r1", OntologyElementType.ALL, null, 100);
        service.getOntologyElements("r1", OntologyElementType.ALL, null, 100);
        assertEquals(2, loads.get());

        graphStudio = query -> {
            throw new RuntimeException("down");
        };
        assertThrows(OntologyServiceException.class,
                () -> service.getOntologyElements("r1", OntologyElementType.ALL, null, 100));
    }

    @Test
    void propertyTypePrefersTheOwlTypeOverRdfProperty() {
        // GROUP_CONCAT order is arbitrary; the OWL type must win either way
        assertEquals(OntologyElementType.OBJECT_PROPERTY, OntologyServiceImpl.propertyType("Property\nObjectProperty"));
        assertEquals(OntologyElementType.OBJECT_PROPERTY, OntologyServiceImpl.propertyType("ObjectProperty\nProperty"));
        assertEquals(OntologyElementType.ANNOTATION_PROPERTY, OntologyServiceImpl.propertyType("Property\nAnnotationProperty"));
        assertEquals(OntologyElementType.DATATYPE_PROPERTY, OntologyServiceImpl.propertyType("Property\nDatatypeProperty"));
        assertEquals(OntologyElementType.PROPERTY, OntologyServiceImpl.propertyType("Property"));
        assertEquals(OntologyElementType.PROPERTY, OntologyServiceImpl.propertyType(null));
    }

    @Test
    void loadedPropertiesNeverComeBackUnknown() throws Exception {
        route("r1", "ds1", "urn:gm1");
        graphStudio = query -> query.contains("ObjectProperty")
                ? "{\"head\":{\"vars\":[\"uri\",\"type\"]},\"results\":{\"bindings\":["
                  + "{\"uri\":{\"type\":\"uri\",\"value\":\"urn:p1\"},\"type\":{\"type\":\"literal\",\"value\":\"Property\\nAnnotationProperty\"}},"
                  + "{\"uri\":{\"type\":\"uri\",\"value\":\"urn:p2\"},\"type\":{\"type\":\"literal\",\"value\":\"Property\"}}]}}"
                : results();
        List<OntologyElement> all = service.getOntologyElements("r1", OntologyElementType.ALL, null, 100);
        assertTrue(all.stream().noneMatch(e -> e.getType() == OntologyElementType.UNKNOWN));
        assertEquals(List.of("urn:p1"), uris(service.getOntologyElements("r1", OntologyElementType.ANNOTATION_PROPERTY, null, 100)));
        assertEquals(List.of("urn:p2"), uris(service.getOntologyElements("r1", OntologyElementType.PROPERTY, null, 100)));
    }

    @Test
    void sourceToStringLeavesOutThePassword() {
        var source = new OntologyServiceImpl.OntologySource("ds", "https://gs", "user", "s3cret", true, "urn:gm", "");
        assertFalse(source.toString().contains("s3cret"));
    }

    // --- helpers

    private CamelRouteTemplate route(String routeId, String dataSourceId, String graphmart) {
        Datasources ds = new Datasources();
        ds.setDataSourceId(dataSourceId);
        ds.setUrl("https://graphstudio.example");
        ds.setUsername("svc");
        ds.setPassword("pw");
        CamelRouteTemplate route = new CamelRouteTemplate();
        route.setRouteId(routeId);
        route.setGraphMartUri(graphmart);
        route.setDatasources(ds);
        when(routeService.getRoute(routeId)).thenReturn(route);
        when(layerService.getLayerUris(route)).thenReturn(List.of());
        return route;
    }

    @SuppressWarnings("unchecked")
    private AnzoClient fakeClient() {
        AnzoClient client = mock(AnzoClient.class);
        try {
            when(client.queryGraphmart(anyString(), any(), any(), any(), anyInt(), anyBoolean())).thenAnswer(inv -> {
                String query = inv.getArgument(0);
                if (query.contains("owl:Class rdfs:Class")) {
                    loads.incrementAndGet();
                }
                String body;
                try {
                    body = graphStudio.apply(query);
                } catch (RuntimeException e) {
                    throw new QueryException(e.getMessage());
                }
                HttpResponse<InputStream> http = mock(HttpResponse.class);
                when(http.body()).thenReturn(new ByteArrayInputStream(body.getBytes(StandardCharsets.UTF_8)));
                return QueryResponse.builder().query(query).response(http).queryDuration(1).build();
            });
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        return client;
    }

    /** A SPARQL JSON result with one row per URI; defaults to one URI. */
    private static String results(String... uris) {
        if (uris.length == 0) {
            uris = new String[]{"urn:default"};
        }
        StringBuilder rows = new StringBuilder();
        for (String uri : uris) {
            if (!rows.isEmpty()) {
                rows.append(',');
            }
            rows.append("{\"uri\":{\"type\":\"uri\",\"value\":\"").append(uri).append("\"}}");
        }
        return "{\"head\":{\"vars\":[\"uri\",\"label\",\"comment\",\"type\"]},\"results\":{\"bindings\":[" + rows + "]}}";
    }

    private static List<String> uris(List<OntologyElement> elements) {
        return elements.stream().map(OntologyElement::getUri).toList();
    }

    private static OntologyServiceConfig config(long ttl, boolean enabled) {
        return new OntologyServiceConfig() {
            public long cacheTtlMinutes() { return ttl; }
            public long cacheMaxEntries() { return 100; }
            public boolean cacheEnable() { return enabled; }
            public int ontologyQueryTimeout() { return 30; }
            public int ontologyMaxResults() { return 1000; }
            public Class<OntologyServiceConfig> annotationType() { return OntologyServiceConfig.class; }
        };
    }
}
