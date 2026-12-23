package com.inovexcorp.queryservice.routebuilder.cache;

import com.inovexcorp.queryservice.cache.CacheService;
import com.inovexcorp.queryservice.cache.RequestCoalescingService;
import com.inovexcorp.queryservice.cache.RequestCoalescingService.CoalescedResult;
import com.inovexcorp.queryservice.cache.RequestCoalescingService.RegistrationResult;
import com.inovexcorp.queryservice.persistence.CamelRouteTemplate;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.impl.DefaultCamelContext;
import org.apache.camel.support.DefaultExchange;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Unit tests for CacheCheckProcessor with focus on request coalescing behavior.
 */
@ExtendWith(MockitoExtension.class)
class CacheCheckProcessorTest {

    @Mock
    private CacheService cacheService;

    @Mock
    private CamelRouteTemplate routeTemplate;

    @Mock
    private Exchange exchange;

    @Mock
    private Message message;

    @Mock
    private RequestCoalescingService coalescingService;

    private CacheCheckProcessor processor;

    private static final String CACHE_KEY_PREFIX = "qtt:cache:";
    private static final String LAYER_URIS = "http://example.org/layer1";
    private static final String ROUTE_ID = "test-route";
    private static final String GRAPHMART_URI = "http://example.org/graphmart";
    private static final String SPARQL_QUERY = "SELECT * WHERE { ?s ?p ?o }";

    @BeforeEach
    void setUp() {
        processor = new CacheCheckProcessor(cacheService, routeTemplate, CACHE_KEY_PREFIX, LAYER_URIS);
    }

    // ========== Cache Disabled Tests ==========

    @Test
    void process_WhenCacheDisabled_SetsCacheHitFalse() throws Exception {
        // Arrange
        when(routeTemplate.getCacheEnabled()).thenReturn(false);

        // Act
        processor.process(exchange);

        // Assert
        verify(exchange).setProperty(CacheCheckProcessor.CACHE_HIT_PROPERTY, false);
        verify(exchange).setProperty(CacheCheckProcessor.COALESCING_LEADER_PROPERTY, false);
        verifyNoInteractions(cacheService);
    }

    @Test
    void process_WhenCacheEnabledNull_SetsCacheHitFalse() throws Exception {
        // Arrange
        when(routeTemplate.getCacheEnabled()).thenReturn(null);

        // Act
        processor.process(exchange);

        // Assert
        verify(exchange).setProperty(CacheCheckProcessor.CACHE_HIT_PROPERTY, false);
        verify(exchange).setProperty(CacheCheckProcessor.COALESCING_LEADER_PROPERTY, false);
    }

    // ========== Cache Unavailable Tests ==========

    @Test
    void process_WhenCacheUnavailable_SetsCacheHitFalse() throws Exception {
        // Arrange
        when(routeTemplate.getCacheEnabled()).thenReturn(true);
        when(cacheService.isAvailable()).thenReturn(false);

        // Act
        processor.process(exchange);

        // Assert
        verify(exchange).setProperty(CacheCheckProcessor.CACHE_HIT_PROPERTY, false);
        verify(exchange).setProperty(CacheCheckProcessor.COALESCING_LEADER_PROPERTY, false);
    }

    // ========== Cache Hit Tests ==========

    @Test
    void process_WhenCacheHit_SetsBodyAndStopsRoute() throws Exception {
        // Arrange
        String cachedResult = "{\"data\": \"cached\"}";
        setupCacheEnabled();
        when(cacheService.get(anyString())).thenReturn(Optional.of(cachedResult));

        // Act
        processor.process(exchange);

        // Assert
        verify(message).setBody(cachedResult);
        verify(exchange).setProperty(CacheCheckProcessor.CACHE_HIT_PROPERTY, true);
        verify(exchange).setProperty(CacheCheckProcessor.COALESCING_LEADER_PROPERTY, false);
        verify(exchange).setRouteStop(true);
    }

    // ========== Cache Miss with Coalescing Tests ==========

    @Test
    void process_WhenCacheMissAndLeader_ProceedsToBackend() throws Exception {
        // Arrange
        setupCacheEnabled();
        when(cacheService.get(anyString())).thenReturn(Optional.empty());
        when(cacheService.getCoalescingService()).thenReturn(coalescingService);
        when(coalescingService.isEnabled()).thenReturn(true);

        CompletableFuture<CoalescedResult> future = new CompletableFuture<>();
        RegistrationResult leaderResult = new RegistrationResult(true, future);
        when(coalescingService.registerRequest(anyString())).thenReturn(leaderResult);

        // Act
        processor.process(exchange);

        // Assert
        verify(exchange).setProperty(CacheCheckProcessor.CACHE_HIT_PROPERTY, false);
        verify(exchange).setProperty(CacheCheckProcessor.COALESCING_LEADER_PROPERTY, true);
        verify(exchange, never()).setRouteStop(anyBoolean());
    }

    @Test
    void process_WhenCacheMissAndFollower_WaitsForLeader() throws Exception {
        // Arrange
        String expectedResult = "{\"data\": \"coalesced\"}";
        setupCacheEnabled();
        when(cacheService.get(anyString())).thenReturn(Optional.empty());
        when(cacheService.getCoalescingService()).thenReturn(coalescingService);
        when(coalescingService.isEnabled()).thenReturn(true);

        CompletableFuture<CoalescedResult> future = CompletableFuture.completedFuture(
                CoalescedResult.success(expectedResult));
        RegistrationResult followerResult = new RegistrationResult(false, future);
        when(coalescingService.registerRequest(anyString())).thenReturn(followerResult);
        when(coalescingService.awaitResult(any(RegistrationResult.class)))
                .thenReturn(Optional.of(CoalescedResult.success(expectedResult)));

        // Act
        processor.process(exchange);

        // Assert
        verify(message).setBody(expectedResult);
        verify(exchange).setProperty(CacheCheckProcessor.CACHE_HIT_PROPERTY, true);
        verify(exchange).setProperty(CacheCheckProcessor.COALESCED_HIT_PROPERTY, true);
        verify(exchange).setProperty(CacheCheckProcessor.COALESCING_LEADER_PROPERTY, false);
        verify(exchange).setRouteStop(true);
    }

    @Test
    void process_WhenCoalescingTimesOut_RechecksCache() throws Exception {
        // Arrange
        String cachedResult = "{\"data\": \"cached after timeout\"}";
        setupCacheEnabled();
        // First cache check - miss
        // Second cache check - hit (leader completed after our timeout)
        when(cacheService.get(anyString()))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(cachedResult));
        when(cacheService.getCoalescingService()).thenReturn(coalescingService);
        when(coalescingService.isEnabled()).thenReturn(true);

        // First call - follower
        CompletableFuture<CoalescedResult> followerFuture = new CompletableFuture<>();
        RegistrationResult followerResult = new RegistrationResult(false, followerFuture);

        when(coalescingService.registerRequest(anyString())).thenReturn(followerResult);
        when(coalescingService.awaitResult(any(RegistrationResult.class)))
                .thenReturn(Optional.empty()); // Timeout

        // Act
        processor.process(exchange);

        // Assert - should use cached result from retry check
        verify(message).setBody(cachedResult);
        verify(exchange).setProperty(CacheCheckProcessor.CACHE_HIT_PROPERTY, true);
        verify(exchange).setRouteStop(true);
        // Should NOT force leadership since cache hit on retry
        verify(coalescingService, never()).forceLeadership(anyString());
    }

    @Test
    void process_WhenCoalescingTimesOutAndCacheMiss_ForcesLeadership() throws Exception {
        // Arrange
        setupCacheEnabled();
        // Both cache checks return empty
        when(cacheService.get(anyString())).thenReturn(Optional.empty());
        when(cacheService.getCoalescingService()).thenReturn(coalescingService);
        when(coalescingService.isEnabled()).thenReturn(true);

        // First call - follower
        CompletableFuture<CoalescedResult> followerFuture = new CompletableFuture<>();
        RegistrationResult followerResult = new RegistrationResult(false, followerFuture);
        // Force leadership call - becomes leader
        CompletableFuture<CoalescedResult> leaderFuture = new CompletableFuture<>();
        RegistrationResult leaderResult = new RegistrationResult(true, leaderFuture);

        when(coalescingService.registerRequest(anyString())).thenReturn(followerResult);
        when(coalescingService.forceLeadership(anyString())).thenReturn(leaderResult);
        when(coalescingService.awaitResult(any(RegistrationResult.class)))
                .thenReturn(Optional.empty()); // Timeout

        // Act
        processor.process(exchange);

        // Assert
        verify(exchange).setProperty(CacheCheckProcessor.CACHE_HIT_PROPERTY, false);
        verify(exchange).setProperty(CacheCheckProcessor.COALESCING_LEADER_PROPERTY, true);
        // Should use forceLeadership, not registerRequest for retry
        verify(coalescingService).forceLeadership(anyString());
        verify(coalescingService, times(1)).registerRequest(anyString()); // Only initial registration
    }

    @Test
    void process_WhenCoalescingFails_RechecksCache() throws Exception {
        // Arrange
        String cachedResult = "{\"data\": \"cached after failure\"}";
        setupCacheEnabled();
        // First cache check - miss
        // Second cache check - hit
        when(cacheService.get(anyString()))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(cachedResult));
        when(cacheService.getCoalescingService()).thenReturn(coalescingService);
        when(coalescingService.isEnabled()).thenReturn(true);

        // First call - follower
        CompletableFuture<CoalescedResult> followerFuture = new CompletableFuture<>();
        RegistrationResult followerResult = new RegistrationResult(false, followerFuture);

        when(coalescingService.registerRequest(anyString())).thenReturn(followerResult);
        when(coalescingService.awaitResult(any(RegistrationResult.class)))
                .thenReturn(Optional.of(CoalescedResult.failure("Leader failed")));

        // Act
        processor.process(exchange);

        // Assert - should use cached result from retry check
        verify(message).setBody(cachedResult);
        verify(exchange).setProperty(CacheCheckProcessor.CACHE_HIT_PROPERTY, true);
        verify(exchange).setRouteStop(true);
    }

    @Test
    void process_WhenLeaderFails_OneWaiterLeadsTheNextAttempt() throws Exception {
        // Arrange
        setupCacheEnabled();
        when(cacheService.get(anyString())).thenReturn(Optional.empty());
        when(cacheService.getCoalescingService()).thenReturn(coalescingService);
        when(coalescingService.isEnabled()).thenReturn(true);
        when(coalescingService.registerRequest(anyString()))
                .thenReturn(new RegistrationResult(false, new CompletableFuture<>()))
                .thenReturn(new RegistrationResult(true, new CompletableFuture<>()));
        when(coalescingService.awaitResult(any(RegistrationResult.class)))
                .thenReturn(Optional.of(CoalescedResult.failure("Leader failed")));

        // Act
        processor.process(exchange);

        // Assert
        verify(exchange).setProperty(CacheCheckProcessor.CACHE_HIT_PROPERTY, false);
        verify(exchange).setProperty(CacheCheckProcessor.COALESCING_LEADER_PROPERTY, true);
        verify(coalescingService, times(2)).registerRequest(anyString());
        // Taking over by force would fail the request the other waiters now wait for, and send them all to Anzo
        verify(coalescingService, never()).forceLeadership(anyString());
    }

    /** Every attempt fails: the waiting requests must reach the backend one at a time, not all at once. */
    @Test
    void aFailingBackendGetsOneAttemptAtATime() throws Exception {
        int requests = 8;
        RequestCoalescingService coalescing = RequestCoalescingService.builder()
                .enabled(true).defaultTimeoutMs(20_000).build();
        when(routeTemplate.getCacheEnabled()).thenReturn(true);
        when(routeTemplate.getRouteId()).thenReturn(ROUTE_ID);
        when(routeTemplate.getGraphMartUri()).thenReturn(GRAPHMART_URI);
        when(cacheService.isAvailable()).thenReturn(true);
        when(cacheService.get(anyString())).thenReturn(Optional.empty());
        when(cacheService.getCoalescingService()).thenReturn(coalescing);
        CacheCoalescingCleanupProcessor cleanup = new CacheCoalescingCleanupProcessor(cacheService);

        AtomicInteger attempts = new AtomicInteger();
        AtomicInteger running = new AtomicInteger();
        AtomicInteger mostAtOnce = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(requests);
        try (DefaultCamelContext camel = new DefaultCamelContext()) {
            List<Callable<Void>> calls = Collections.nCopies(requests, () -> {
                Exchange request = new DefaultExchange(camel);
                request.getIn().setBody(SPARQL_QUERY);
                processor.process(request);
                assertEquals(false, request.getProperty(CacheCheckProcessor.CACHE_HIT_PROPERTY));
                attempts.incrementAndGet();
                mostAtOnce.accumulateAndGet(running.incrementAndGet(), Math::max);
                Thread.sleep(50); // the backend call, which then fails
                running.decrementAndGet();
                cleanup.process(request);
                return null;
            });
            for (Future<Void> call : pool.invokeAll(calls)) {
                call.get();
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(requests, attempts.get(), "every request ends with its own answer");
        assertEquals(1, mostAtOnce.get(), "backend calls at the same time");
        assertEquals(0, coalescing.getInFlightCount());
        assertEquals(0, coalescing.getTimeoutCount());
    }

    /** A slow request that fails after another took over must not send the new one's waiters to the backend. */
    @Test
    void aLateFailureLeavesTheRequestThatTookOverAlone() throws Exception {
        RequestCoalescingService coalescing = RequestCoalescingService.builder()
                .enabled(true).defaultTimeoutMs(50).build();
        when(routeTemplate.getCacheEnabled()).thenReturn(true);
        when(routeTemplate.getRouteId()).thenReturn(ROUTE_ID);
        when(routeTemplate.getGraphMartUri()).thenReturn(GRAPHMART_URI);
        when(cacheService.isAvailable()).thenReturn(true);
        when(cacheService.get(anyString())).thenReturn(Optional.empty());
        when(cacheService.getCoalescingService()).thenReturn(coalescing);
        CacheCoalescingCleanupProcessor cleanup = new CacheCoalescingCleanupProcessor(cacheService);

        try (DefaultCamelContext camel = new DefaultCamelContext()) {
            Exchange slow = new DefaultExchange(camel);
            slow.getIn().setBody(SPARQL_QUERY);
            processor.process(slow);
            Exchange tookOver = new DefaultExchange(camel);
            tookOver.getIn().setBody(SPARQL_QUERY);
            processor.process(tookOver); // waits for the slow one, times out and takes over
            assertEquals(1, coalescing.getForcedTakeoverCount());

            cleanup.process(slow);
            assertEquals(1, coalescing.getInFlightCount(), "the request that took over is still running");

            cleanup.process(tookOver);
            assertEquals(0, coalescing.getInFlightCount());
        }
    }

    // ========== Coalescing Disabled Tests ==========

    @Test
    void process_WhenCoalescingDisabled_ProceedsNormally() throws Exception {
        // Arrange
        setupCacheEnabled();
        when(cacheService.get(anyString())).thenReturn(Optional.empty());
        when(cacheService.getCoalescingService()).thenReturn(coalescingService);
        when(coalescingService.isEnabled()).thenReturn(false);

        // Act
        processor.process(exchange);

        // Assert
        verify(exchange).setProperty(CacheCheckProcessor.CACHE_HIT_PROPERTY, false);
        verify(exchange).setProperty(CacheCheckProcessor.COALESCING_LEADER_PROPERTY, false);
        verify(coalescingService, never()).registerRequest(anyString());
    }

    @Test
    void process_WhenCoalescingServiceNull_ProceedsNormally() throws Exception {
        // Arrange
        setupCacheEnabled();
        when(cacheService.get(anyString())).thenReturn(Optional.empty());
        when(cacheService.getCoalescingService()).thenReturn(null);

        // Act
        processor.process(exchange);

        // Assert
        verify(exchange).setProperty(CacheCheckProcessor.CACHE_HIT_PROPERTY, false);
        verify(exchange).setProperty(CacheCheckProcessor.COALESCING_LEADER_PROPERTY, false);
    }

    // ========== Error Handling Tests ==========

    @Test
    void process_WhenExceptionOccurs_ContinuesWithFailOpen() throws Exception {
        // Arrange
        setupCacheEnabled();
        when(cacheService.get(anyString())).thenThrow(new RuntimeException("Redis error"));

        // Act
        processor.process(exchange);

        // Assert
        verify(exchange).setProperty(CacheCheckProcessor.CACHE_HIT_PROPERTY, false);
        verify(exchange).setProperty(CacheCheckProcessor.COALESCING_LEADER_PROPERTY, false);
        // Route should continue (fail-open behavior)
        verify(exchange, never()).setRouteStop(true);
    }

    // ========== Cache Key Tests ==========

    @Test
    void process_SetsCacheKeyProperty() throws Exception {
        // Arrange
        setupCacheEnabled();
        when(cacheService.get(anyString())).thenReturn(Optional.empty());
        when(cacheService.getCoalescingService()).thenReturn(coalescingService);
        when(coalescingService.isEnabled()).thenReturn(false);

        // Act
        processor.process(exchange);

        // Assert
        verify(exchange).setProperty(eq(CacheCheckProcessor.CACHE_KEY_PROPERTY), anyString());
    }

    @Test
    void theLayersHeaderIsPartOfTheCacheKey() throws Exception {
        when(routeTemplate.getCacheEnabled()).thenReturn(true);
        when(routeTemplate.getRouteId()).thenReturn(ROUTE_ID);
        when(routeTemplate.getGraphMartUri()).thenReturn(GRAPHMART_URI);
        when(cacheService.isAvailable()).thenReturn(true);
        when(cacheService.get(anyString())).thenReturn(Optional.empty());

        String configured = cacheKeyFor(null);
        String overridden = cacheKeyFor("http://example.org/layer2");

        assertNotEquals(configured, overridden);
        assertNotEquals(overridden, cacheKeyFor("http://example.org/layer3"));
        assertEquals(overridden, cacheKeyFor("http://example.org/layer2"));
        // Naming the route's own layers asks for the same data
        assertEquals(configured, cacheKeyFor(LAYER_URIS));
    }

    private String cacheKeyFor(String layersHeader) throws Exception {
        try (DefaultCamelContext camel = new DefaultCamelContext()) {
            Exchange request = new DefaultExchange(camel);
            request.getIn().setBody(SPARQL_QUERY);
            if (layersHeader != null) {
                request.getIn().setHeader("qtt-layers", layersHeader);
            }
            processor.process(request);
            return request.getProperty(CacheCheckProcessor.CACHE_KEY_PROPERTY, String.class);
        }
    }

    // ========== Helper Methods ==========

    private void setupCacheEnabled() {
        when(routeTemplate.getCacheEnabled()).thenReturn(true);
        when(routeTemplate.getRouteId()).thenReturn(ROUTE_ID);
        when(routeTemplate.getGraphMartUri()).thenReturn(GRAPHMART_URI);
        when(cacheService.isAvailable()).thenReturn(true);
        when(exchange.getIn()).thenReturn(message);
        when(message.getBody(String.class)).thenReturn(SPARQL_QUERY);
    }
}
