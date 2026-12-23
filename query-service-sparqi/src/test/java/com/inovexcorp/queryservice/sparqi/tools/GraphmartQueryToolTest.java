package com.inovexcorp.queryservice.sparqi.tools;

import com.inovexcorp.queryservice.cache.CacheService;
import com.inovexcorp.queryservice.camel.anzo.comm.AnzoClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Which queries SPARQi may send to the graphmart. The client fails every query; what matters is what reaches it. */
class GraphmartQueryToolTest {

    private AnzoClient anzo;
    private GraphmartQueryTool tool;

    @BeforeEach
    void setUp() throws Exception {
        anzo = mock(AnzoClient.class);
        when(anzo.queryGraphmart(anyString(), anyString(), anyString(), any(), anyInt(), anyBoolean()))
                .thenThrow(new IOException("reached Anzo"));
        CacheService cache = mock(CacheService.class);
        when(cache.get(anyString())).thenReturn(Optional.empty());
        tool = new GraphmartQueryTool(anzo, "urn:graphmart", List.of("urn:layer"), cache);
    }

    private String sentToAnzo(String query) throws Exception {
        String answer = tool.executeGraphmartQuery(query, 10);
        assertTrue(answer.contains("reached Anzo"), answer);
        ArgumentCaptor<String> sent = ArgumentCaptor.forClass(String.class);
        verify(anzo).queryGraphmart(sent.capture(), anyString(), anyString(), any(), anyInt(), anyBoolean());
        return sent.getValue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "SELECT * WHERE { ?s ?p ?o }",
            "  select ?s where { ?s ?p ?o }",
            "PREFIX ex: <http://example.org/ns#>\nSELECT ?s WHERE { ?s a ex:Person }",
            "BASE <http://example.org/>\nPREFIX : <#>\nprefix foaf:<http://xmlns.com/foaf/0.1/> SELECT ?s { ?s a :T }",
            "# people\nPREFIX ex: <http://example.org/> # delete me\nSELECT ?s WHERE { ?s a ex:Person }",
            "SELECT ?address ?payload WHERE { ?s ?address ?payload }",
            "SELECT ?created ?add WHERE { ?s ?created ?add }",
            "SELECT ?s WHERE { ?s ex:address ?a ; ex:load ?l ; load:x ?m ; ex:pre-load ?n }",
            "SELECT ?s WHERE { ?s <http://example.org/delete> \"please delete\" }",
            "SELECT ?s WHERE { ?s ?p 'drop' , \"\"\"clear \"quoted\" load\"\"\" , \"a \\\" insert\" }",
    })
    void selectQueriesAreSent(String query) throws Exception {
        assertTrue(sentToAnzo(query).startsWith(query.trim()));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "DELETE WHERE { ?s ?p ?o }",
            "INSERT DATA { <urn:a> <urn:b> <urn:c> }",
            "PREFIX ex: <http://example.org/> DELETE WHERE { ?s ex:p ?o }",
            "PREFIX SELECT: <http://example.org/> DROP ALL",
            "# SELECT\nCLEAR ALL",
            "'SELECT' DROP ALL",
            "SELECT * WHERE { ?s ?p ?o } ; DELETE WHERE { ?s ?p ?o }",
            "SELECT * WHERE { ?s ?p ?o };drop all",
            "SELECT * WHERE { ?s ?p \"#\" } ; LOAD <http://example.org/x>",
            "SELECT * WHERE { ?s ?p <urn:a#b> } ; INSERT DATA { <urn:a> <urn:b> <urn:c> }",
            "SELECT * WHERE { ?s ?p \"\\\\\" } ; CLEAR ALL #\"",
            "CONSTRUCT { ?s ?p ?o } WHERE { ?s ?p ?o }",
            "SELECTED",
    })
    void anythingElseIsRefused(String query) {
        String answer = tool.executeGraphmartQuery(query, 10);
        assertTrue(answer.contains("Only SELECT queries are allowed"), answer);
        verifyNoInteractions(anzo);
    }

    @Test
    void theLimitIsNotLostBehindATrailingComment() throws Exception {
        assertEquals("SELECT * WHERE { ?s ?p ?o } # all\nLIMIT 10", sentToAnzo("SELECT * WHERE { ?s ?p ?o } # all"));
    }

    @Test
    void aLongStringIsNoProblem() throws Exception {
        sentToAnzo("SELECT ?s WHERE { ?s ?p \"" + "\\\"x".repeat(1500) + "\" }");
    }
}
