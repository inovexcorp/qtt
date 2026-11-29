package com.inovexcorp.queryservice.ontology;

import com.github.benmanes.caffeine.cache.AsyncLoadingCache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.stats.CacheStats;
import com.inovexcorp.queryservice.camel.anzo.comm.AnzoClient;
import com.inovexcorp.queryservice.camel.anzo.comm.QueryResponse;
import com.inovexcorp.queryservice.camel.anzo.comm.SimpleAnzoClient;
import com.inovexcorp.queryservice.config.OsgiConfig;
import com.inovexcorp.queryservice.ontology.model.CacheStatistics;
import com.inovexcorp.queryservice.ontology.model.OntologyElement;
import com.inovexcorp.queryservice.ontology.model.OntologyElementType;
import com.inovexcorp.queryservice.ontology.model.OntologyMetadata;
import com.inovexcorp.queryservice.persistence.CamelRouteTemplate;
import com.inovexcorp.queryservice.persistence.Datasources;
import com.inovexcorp.queryservice.persistence.LayerService;
import com.inovexcorp.queryservice.persistence.RouteService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.rdf4j.query.BindingSet;
import org.eclipse.rdf4j.query.resultio.TupleQueryResultParser;
import org.eclipse.rdf4j.query.resultio.helpers.QueryResultCollector;
import org.eclipse.rdf4j.query.resultio.sparqljson.SPARQLResultsJSONParserFactory;

import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/**
 * Implementation of the OntologyService with Caffeine-based caching.
 *
 * <p>Entries are keyed by where the ontology comes from (datasource, graphmart and layers), not by route ID, so
 * editing a route's sources picks up the new ontology on the next read, and routes that read the same sources share
 * one entry. A failed load is never cached. Once an entry is older than the TTL it is still served while a fresh copy
 * loads in the background; an entry nobody reads for twice the TTL is dropped.</p>
 */
@Slf4j
@ApplicationScoped
public class OntologyServiceImpl implements OntologyService {

    private static final int DEFAULT_LIMIT = 100;
    private static final int MAX_LIMIT = 1000;

    @Inject
    RouteService routeService;

    @Inject
    LayerService layerService;

    /** Loads run on virtual threads: they spend their time waiting on Graph Studio. */
    private final ExecutorService loadExecutor = Executors.newThreadPerTaskExecutor(
            Thread.ofVirtual().name("ontology-load-", 0).factory());

    private AsyncLoadingCache<OntologySource, CachedOntology> ontologyCache;
    private long cacheTtlMinutes;
    private long cacheMaxEntries;
    private boolean cacheEnabled;
    private int queryTimeout;
    private int maxResults;

    static final String CONFIG_PID = "com.inovexcorp.queryservice.ontology";

    /**
     * Where a route's ontology is read from. Two routes with equal sources share a cache entry.
     * The password is part of the key so the loader needs no database access; it is left out of {@link #toString()}.
     */
    record OntologySource(String dataSourceId, String url, String username, String password,
                          boolean validateCertificate, String graphmartUri, String layerUris) {
        @Override
        public String toString() {
            return "OntologySource[datasource=" + dataSourceId + ", url=" + url + ", graphmart=" + graphmartUri
                    + ", layers=" + layerUris + "]";
        }
    }

    /** A loaded ontology and when it was read from Graph Studio. */
    record CachedOntology(List<OntologyElement> elements, Instant loadedAt) {
    }

    /** Thrown by the loader so a failed load is never stored in the cache. */
    static final class OntologyLoadException extends RuntimeException {
        OntologyLoadException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    @PostConstruct
    void postConstruct() {
        activate(OsgiConfig.load(OntologyServiceConfig.class, CONFIG_PID));
    }

    @PreDestroy
    void preDestroy() {
        loadExecutor.shutdownNow();
    }

    public void activate(final OntologyServiceConfig config) {
        log.info("Activating OntologyService with cache TTL: {} minutes, max entries: {}",
                config.cacheTtlMinutes(), config.cacheMaxEntries());
        configure(config);
    }

    public void modified(final OntologyServiceConfig config) {
        log.info("OntologyService configuration modified");
        configure(config);
    }

    private void configure(final OntologyServiceConfig config) {
        this.cacheTtlMinutes = Math.max(1, config.cacheTtlMinutes());
        this.cacheMaxEntries = config.cacheMaxEntries();
        this.cacheEnabled = config.cacheEnable();
        this.queryTimeout = config.ontologyQueryTimeout();
        this.maxResults = config.ontologyMaxResults();

        // Rebuild cache with new settings
        this.ontologyCache = Caffeine.newBuilder()
                .maximumSize(cacheMaxEntries)
                .refreshAfterWrite(cacheTtlMinutes, TimeUnit.MINUTES)
                .expireAfterWrite(cacheTtlMinutes * 2, TimeUnit.MINUTES)
                .executor(loadExecutor)
                .recordStats()
                .buildAsync(this::loadOntology);
    }

    @Override
    public List<OntologyElement> getOntologyElements(String routeId, OntologyElementType type, String prefix, int limit)
            throws OntologyServiceException {
        CamelRouteTemplate route = requireRoute(routeId);
        OntologySource source = sourceOf(route);

        limit = Math.min(limit > 0 ? limit : DEFAULT_LIMIT, MAX_LIMIT);

        List<OntologyElement> allElements = cacheEnabled
                ? await(source, routeId).elements()
                : loadOrThrow(source, routeId).elements();

        // Filter by type and prefix
        return allElements.stream()
                .filter(e -> type == OntologyElementType.ALL || e.getType() == type)
                .filter(e -> prefix == null || prefix.isEmpty() || matchesPrefix(e, prefix))
                .limit(limit)
                .toList();
    }

    @Override
    public OntologyMetadata getOntologyMetadata(String routeId) throws OntologyServiceException {
        CamelRouteTemplate route = requireRoute(routeId);
        OntologySource source = sourceOf(route);
        CompletableFuture<CachedOntology> future = ontologyCache.getIfPresent(source);
        CachedOntology cached = future != null && future.isDone() && !future.isCompletedExceptionally()
                ? future.join() : null;
        String status = cached != null ? "cached" : future != null && !future.isDone() ? "loading" : "not cached";

        return new OntologyMetadata(
                routeId,
                route.getGraphMartUri(),
                source.layerUris(),
                cached != null ? cached.elements().size() : 0,
                cached != null ? cached.loadedAt() : null,
                cached != null,
                status
        );
    }

    @Override
    public void refreshOntologyCache(String routeId) throws OntologyServiceException {
        CamelRouteTemplate route = requireRoute(routeId);
        OntologySource source = sourceOf(route);
        log.info("Refreshing ontology cache for route: {}", routeId);
        // Load first and only then replace, so a failed refresh keeps the copy we already have.
        CachedOntology fresh = loadOrThrow(source, routeId);
        if (cacheEnabled) {
            ontologyCache.put(source, CompletableFuture.completedFuture(fresh));
        }
    }

    @Override
    public void clearOntologyCache(String routeId) {
        CamelRouteTemplate route = routeService.getRoute(routeId);
        if (route == null) {
            log.debug("Not clearing ontology cache for unknown route: {}", routeId);
            return;
        }
        ontologyCache.synchronous().invalidate(sourceOf(route));
        log.info("Cleared ontology cache for route: {}", routeId);
    }

    @Override
    public CacheStatistics getCacheStatistics() {
        CacheStats stats = ontologyCache.synchronous().stats();
        return new CacheStatistics(
                stats.hitCount(),
                stats.missCount(),
                stats.totalLoadTime(),
                stats.evictionCount(),
                ontologyCache.synchronous().estimatedSize()
        );
    }

    /**
     * Starts loading a route's ontology in the background and returns at once. A read that arrives while the load
     * is running waits for that same load rather than starting another one.
     */
    @Override
    public void warmCache(String routeId) {
        if (!cacheEnabled) {
            return;
        }
        try {
            CamelRouteTemplate route = routeService.getRoute(routeId);
            if (route == null) {
                log.debug("Not warming ontology cache for unknown route: {}", routeId);
                return;
            }
            log.info("Warming cache for route: {}", routeId);
            ontologyCache.get(sourceOf(route)).whenComplete((loaded, error) -> {
                if (error != null) {
                    log.warn("Failed to warm ontology cache for route: {}", routeId, unwrap(error));
                }
            });
        } catch (Exception e) {
            log.warn("Failed to warm cache for route: {}", routeId, e);
        }
    }

    private CamelRouteTemplate requireRoute(String routeId) throws OntologyServiceException {
        CamelRouteTemplate route = routeService.getRoute(routeId);
        if (route == null) {
            throw new OntologyServiceException("Route not found: " + routeId);
        }
        return route;
    }

    private OntologySource sourceOf(CamelRouteTemplate route) {
        Datasources datasource = route.getDatasources();
        return new OntologySource(
                datasource.getDataSourceId(),
                datasource.getUrl(),
                datasource.getUsername(),
                datasource.getPassword(),
                datasource.isValidateCertificate(),
                route.getGraphMartUri(),
                String.join(",", layerService.getLayerUris(route)));
    }

    private CachedOntology await(OntologySource source, String routeId) throws OntologyServiceException {
        CompletableFuture<CachedOntology> future = ontologyCache.get(source);
        try {
            return future.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OntologyServiceException("Interrupted while loading ontology for route: " + routeId, e);
        } catch (ExecutionException e) {
            // Caffeine drops failed loads too, but asynchronously; remove it now so the next read retries.
            ontologyCache.asMap().remove(source, future);
            throw loadFailure(routeId, unwrap(e));
        }
    }

    private CachedOntology loadOrThrow(OntologySource source, String routeId) throws OntologyServiceException {
        try {
            return loadOntology(source);
        } catch (OntologyLoadException e) {
            throw loadFailure(routeId, e);
        }
    }

    private static OntologyServiceException loadFailure(String routeId, Throwable cause) {
        return new OntologyServiceException("Failed to load ontology for route: " + routeId, cause);
    }

    private static Throwable unwrap(Throwable t) {
        return (t instanceof CompletionException || t instanceof ExecutionException) && t.getCause() != null
                ? t.getCause() : t;
    }

    /**
     * Creates the client used to read an ontology. Tests override this.
     */
    AnzoClient createClient(OntologySource source) {
        return new SimpleAnzoClient(source.url(), source.username(), source.password(), queryTimeout,
                source.validateCertificate());
    }

    /**
     * Loads ontology elements from Anzo. Throws {@link OntologyLoadException} if any of the queries fails, so that
     * neither an empty nor a partial result is cached.
     */
    CachedOntology loadOntology(OntologySource source) {
        log.info("Loading ontology elements from Anzo for {}", source);
        AnzoClient client = createClient(source);
        List<OntologyElement> elements = new ArrayList<>();
        elements.addAll(queryClasses(client, source.graphmartUri(), source.layerUris()));
        elements.addAll(queryProperties(client, source.graphmartUri(), source.layerUris()));
        // Individuals are limited to maxResults to avoid overwhelming the cache
        elements.addAll(queryIndividuals(client, source.graphmartUri(), source.layerUris()));
        log.info("Loaded {} ontology elements for {}", elements.size(), source);
        return new CachedOntology(List.copyOf(elements), Instant.now());
    }

    /**
     * Query for OWL/RDFS classes.
     */
    private List<OntologyElement> queryClasses(AnzoClient client, String graphmartUri, String layerUris) {
        String query = String.format("""
                PREFIX owl: <http://www.w3.org/2002/07/owl#>
                PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
                PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>

                SELECT DISTINCT ?uri
                  (GROUP_CONCAT(DISTINCT ?labelX;   SEPARATOR="\\n") AS ?label)
                  (GROUP_CONCAT(DISTINCT ?commentX; SEPARATOR="\\n") AS ?comment)
                  (GROUP_CONCAT(DISTINCT ?typeX;    SEPARATOR="\\n") AS ?type)
                WHERE {
                  VALUES ?typeIri { owl:Class rdfs:Class }
                  ?uri a ?typeIri .
                  BIND(LOCALNAME(?typeIri) AS ?typeX)

                  OPTIONAL { ?uri rdfs:label   ?labelX }
                  OPTIONAL { ?uri rdfs:comment ?commentX }

                  FILTER(isIRI(?uri))
                }
                GROUP BY ?uri
                LIMIT %d
                """, maxResults
        );
        return executeQuery(client, query, graphmartUri, layerUris, OntologyElementType.CLASS, "classes");
    }

    /**
     * Query for OWL properties.
     *
     * TODO: Currently only captures URI-based domains/ranges.
     * Future enhancement: Parse complex class expressions (owl:unionOf, owl:intersectionOf)
     * from blank nodes to provide complete domain/range information.
     */
    private List<OntologyElement> queryProperties(AnzoClient client, String graphmartUri, String layerUris) {
        String query = String.format("""
                PREFIX owl: <http://www.w3.org/2002/07/owl#>
                PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
                PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
                SELECT DISTINCT ?uri
                  (GROUP_CONCAT(DISTINCT ?labelX; SEPARATOR="\\n") AS ?label)
                  (GROUP_CONCAT(DISTINCT ?commentX; SEPARATOR="\\n") AS ?comment)
                  (GROUP_CONCAT(DISTINCT ?typeX; SEPARATOR="\\n") AS ?type)
                  (GROUP_CONCAT(DISTINCT ?domainX; SEPARATOR="\\n") AS ?domains)
                  (GROUP_CONCAT(DISTINCT ?rangeX; SEPARATOR="\\n") AS ?ranges)
                WHERE {
                  VALUES ?typeIri { owl:ObjectProperty owl:DatatypeProperty owl:AnnotationProperty rdf:Property }
                  ?uri a ?typeIri .
                  BIND(LOCALNAME(?typeIri) AS ?typeX)
                  OPTIONAL { ?uri rdfs:label ?labelX }
                  OPTIONAL { ?uri rdfs:comment ?commentX }
                  OPTIONAL {
                    ?uri rdfs:domain ?domainX .
                    FILTER(isIRI(?domainX))
                  }
                  OPTIONAL {
                    ?uri rdfs:range ?rangeX .
                    FILTER(isIRI(?rangeX))
                  }
                  FILTER(isIRI(?uri))
                }
                GROUP BY ?uri
                LIMIT %d
                """, maxResults
        );
        return executeQuery(client, query, graphmartUri, layerUris, null, "properties");
    }

    /**
     * Query for OWL individuals (instances).
     */
    private List<OntologyElement> queryIndividuals(AnzoClient client, String graphmartUri, String layerUris) {
        String query = String.format("""
                PREFIX owl: <http://www.w3.org/2002/07/owl#>
                PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>
                PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>

                SELECT DISTINCT ?uri
                  (GROUP_CONCAT(DISTINCT ?labelX;   SEPARATOR="\\n") AS ?label)
                  (GROUP_CONCAT(DISTINCT ?commentX; SEPARATOR="\\n") AS ?comment)
                  (GROUP_CONCAT(DISTINCT ?typeX;    SEPARATOR="\\n") AS ?type)
                WHERE {
                  # Pick named individuals
                  ?uri a owl:NamedIndividual .

                  # Collect asserted class types for each individual (exclude owl:NamedIndividual)
                  OPTIONAL {
                    ?uri a ?t .
                    FILTER(isIRI(?t) && ?t != owl:NamedIndividual)
                    BIND(LOCALNAME(?t) AS ?typeX)
                  }

                  OPTIONAL { ?uri rdfs:label   ?labelX }
                  OPTIONAL { ?uri rdfs:comment ?commentX }

                  FILTER(isIRI(?uri))
                }
                GROUP BY ?uri
                LIMIT %d
                """, maxResults
        );
        return executeQuery(client, query, graphmartUri, layerUris, OntologyElementType.INDIVIDUAL, "individuals");
    }

    /**
     * Execute a SPARQL query and parse results into OntologyElements.
     *
     * @throws OntologyLoadException if the query or parsing fails
     */
    private List<OntologyElement> executeQuery(AnzoClient client, String query, String graphmartUri,
                                               String layerUris, OntologyElementType type, String what) {
        List<OntologyElement> elements = new ArrayList<>();

        try {
            QueryResponse response = client.queryGraphmart(
                    query,
                    graphmartUri,
                    layerUris,
                    AnzoClient.RESPONSE_FORMAT.JSON,
                    queryTimeout,
                    false
            );

            try (InputStream inputStream = response.getResponse().body()) {
                QueryResultCollector collector = new QueryResultCollector();
                TupleQueryResultParser parser = new SPARQLResultsJSONParserFactory().getParser();
                parser.setQueryResultHandler(collector);
                parser.parseQueryResult(inputStream);

                for (BindingSet bindingSet : collector.getBindingSets()) {
                    String uri = bindingSet.getValue("uri") != null ? bindingSet.getValue("uri").stringValue() : null;
                    String label = bindingSet.getValue("label") != null ? bindingSet.getValue("label").stringValue() : null;
                    String comment = bindingSet.getValue("comment") != null ? bindingSet.getValue("comment").stringValue() : null;

                    // Parse domains (only for properties)
                    String domainsStr = bindingSet.getValue("domains") != null ? bindingSet.getValue("domains").stringValue() : null;
                    List<String> domains = parseMultiValueBinding(domainsStr);

                    // Parse ranges (only for properties)
                    String rangesStr = bindingSet.getValue("ranges") != null ? bindingSet.getValue("ranges").stringValue() : null;
                    List<String> ranges = parseMultiValueBinding(rangesStr);

                    // Determine element type - use local variable to avoid overwriting for subsequent iterations
                    OntologyElementType elementType = type;
                    if (elementType == null) {
                        elementType = propertyType(bindingSet.getValue("type") != null
                                ? bindingSet.getValue("type").stringValue() : null);
                    }

                    if (uri != null) {
                        elements.add(new OntologyElement(uri, label, elementType, comment, domains, ranges));
                    }
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new OntologyLoadException("Interrupted while querying ontology " + what, e);
        } catch (Exception e) {
            throw new OntologyLoadException("Failed to query ontology " + what + ": " + e.getMessage(), e);
        }

        return elements;
    }

    /**
     * Picks the most specific type of a property from its GROUP_CONCAT'd type local names. Properties are usually
     * typed both owl:XxxProperty and rdf:Property, in no particular order; the OWL type wins, and plain
     * rdf:Property is only used when there is nothing more specific.
     */
    static OntologyElementType propertyType(String types) {
        OntologyElementType best = OntologyElementType.PROPERTY;
        for (String type : parseMultiValueBindingStatic(types)) {
            OntologyElementType candidate = switch (type) {
                case "ObjectProperty" -> OntologyElementType.OBJECT_PROPERTY;
                case "DatatypeProperty" -> OntologyElementType.DATATYPE_PROPERTY;
                case "AnnotationProperty" -> OntologyElementType.ANNOTATION_PROPERTY;
                default -> OntologyElementType.PROPERTY;
            };
            if (candidate.ordinal() < best.ordinal()) {
                best = candidate;
            }
        }
        return best;
    }

    private boolean matchesPrefix(OntologyElement element, String prefix) {
        String lowerPrefix = prefix.toLowerCase();
        return element.getUri().toLowerCase().contains(lowerPrefix)
                || element.getLabel().toLowerCase().contains(lowerPrefix);
    }

    /**
     * Parses a GROUP_CONCAT multi-value binding string into a list of URIs.
     * Values are separated by newlines (\n).
     *
     * @param value The concatenated string value (can be null or empty)
     * @return List of URIs, or empty list if value is null/empty
     */
    private List<String> parseMultiValueBinding(String value) {
        return parseMultiValueBindingStatic(value);
    }

    private static List<String> parseMultiValueBindingStatic(String value) {
        if (value == null || value.trim().isEmpty()) {
            return Collections.emptyList();
        }

        return Arrays.stream(value.split("\n"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }
}
