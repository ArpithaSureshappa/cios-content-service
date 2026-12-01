package com.igot.cios.lti.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.igot.cios.dto.SBApiResponse;
import com.igot.cios.util.CbServerProperties;
import com.igot.cios.util.Constants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class LtiServiceImplScoreTest {

    private static final String TOPIC = "dev.lti.course.progress.report";
    private static final String CONTENT_ID = "ext_11415888305555865617";
    private static final String USER_ID = "836e2fb8-67df-4023-815a-28319535c381";
    private static final String AGS_SCORE = "{\"timestamp\":\"2026-11-25T17:22:10+0000\",\"scoreGiven\":100.0,"
            + "\"scoreMaximum\":100.0,\"activityProgress\":\"Completed\",\"gradingProgress\":\"FullyGraded\","
            + "\"userId\":\"" + USER_ID + "\"}";

    private final ObjectMapper mapper = new ObjectMapper();

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;
    @Mock
    private CbServerProperties cbServerProperties;

    private LtiServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new LtiServiceImpl(null, null, null, null, kafkaTemplate, cbServerProperties);
        lenient().when(cbServerProperties.getLtiCourseProgressReportTopic()).thenReturn(TOPIC);
    }

    private static CompletableFuture<SendResult<String, String>> acknowledgedSend() {
        return CompletableFuture.completedFuture(null);
    }

    private ObjectNode completedScore() throws Exception {
        return (ObjectNode) mapper.readTree(AGS_SCORE);
    }

    private ObjectNode scoreWith(String activityProgress, String gradingProgress) throws Exception {
        return completedScore().put("activityProgress", activityProgress).put("gradingProgress", gradingProgress);
    }

    private JsonNode sentReport() throws Exception {
        ArgumentCaptor<String> message = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(eq(TOPIC), any(), message.capture());
        return mapper.readTree(message.getValue());
    }

    private void assertBadRequest(SBApiResponse response, String message) {
        assertEquals(HttpStatus.BAD_REQUEST, response.getResponseCode());
        assertEquals(message, response.getParams().getErrmsg());
        verifyNoInteractions(kafkaTemplate);
    }

    @Test
    void completedAndFullyGradedScore_isQueuedUntouched_withTheReceiveTime() throws Exception {
        when(kafkaTemplate.send(eq(TOPIC), any(), any())).thenReturn(acknowledgedSend());
        JsonNode body = completedScore();

        SBApiResponse response = service.submitProgress(CONTENT_ID, body);

        assertEquals(HttpStatus.OK, response.getResponseCode());
        assertEquals(Constants.SCORE_RECEIVED, response.getResult().get(Constants.RESPONSE_KEY));
        JsonNode report = sentReport();
        assertEquals(CONTENT_ID, report.path("contentId").asText());
        assertEquals(body, report.path("body"));
        String receivedAt = report.path("receivedAt").asText();
        assertDoesNotThrow(() -> Instant.parse(receivedAt));
    }

    @Test
    void score_isKeyedByTheUserId() throws Exception {
        when(kafkaTemplate.send(eq(TOPIC), any(), any())).thenReturn(acknowledgedSend());

        service.submitProgress(CONTENT_ID, completedScore());

        verify(kafkaTemplate).send(eq(TOPIC), eq(USER_ID), any());
    }

    @Test
    void numericUserId_isAccepted_andUsedAsTheKey() throws Exception {
        when(kafkaTemplate.send(eq(TOPIC), any(), any())).thenReturn(acknowledgedSend());

        SBApiResponse response = service.submitProgress(CONTENT_ID, completedScore().put("userId", 12345));

        assertEquals(HttpStatus.OK, response.getResponseCode());
        verify(kafkaTemplate).send(eq(TOPIC), eq("12345"), any());
    }

    @Test
    void activityAndGradingProgress_areComparedIgnoringCase() throws Exception {
        when(kafkaTemplate.send(eq(TOPIC), any(), any())).thenReturn(acknowledgedSend());

        SBApiResponse response = service.submitProgress(CONTENT_ID, scoreWith("COMPLETED", "fullygraded"));

        assertEquals(Constants.SCORE_RECEIVED, response.getResult().get(Constants.RESPONSE_KEY));
        verify(kafkaTemplate).send(eq(TOPIC), any(), any());
    }

    @ParameterizedTest
    @CsvSource({
            "InProgress,FullyGraded",
            "Started,NotReady",
            "Initialized,NotReady",
            "Submitted,PendingManual",
            "Completed,Pending",
            "Completed,Failed",
            "Completed,NotReady",
            "Anything,Else"
    })
    void scoreThatIsNotCompletedAndFullyGraded_isSkippedWithAnExplanation_andNothingIsQueued(
            String activityProgress, String gradingProgress) throws Exception {
        SBApiResponse response = service.submitProgress(CONTENT_ID, scoreWith(activityProgress, gradingProgress));

        assertEquals(HttpStatus.OK, response.getResponseCode());
        String explanation = (String) response.getResult().get(Constants.RESPONSE_KEY);
        assertTrue(explanation.contains("'" + activityProgress + "'"));
        assertTrue(explanation.contains("'" + gradingProgress + "'"));
        assertTrue(explanation.contains("'Completed'") && explanation.contains("'FullyGraded'"));
        verifyNoInteractions(kafkaTemplate);
    }

    @ParameterizedTest
    @ValueSource(strings = {"userId", "timestamp", "activityProgress", "gradingProgress"})
    void missingMandatoryField_isABadRequest(String field) throws Exception {
        ObjectNode body = completedScore();
        body.remove(field);

        assertBadRequest(service.submitProgress(CONTENT_ID, body), Constants.MISSING_SCORE_FIELD + field);
    }

    @ParameterizedTest
    @ValueSource(strings = {"userId", "timestamp", "activityProgress", "gradingProgress"})
    void blankMandatoryField_isABadRequest(String field) throws Exception {
        assertBadRequest(service.submitProgress(CONTENT_ID, completedScore().put(field, "   ")),
                Constants.MISSING_SCORE_FIELD + field);
    }

    @ParameterizedTest
    @ValueSource(strings = {"userId", "timestamp", "activityProgress", "gradingProgress"})
    void nullMandatoryField_isABadRequest(String field) throws Exception {
        assertBadRequest(service.submitProgress(CONTENT_ID, completedScore().putNull(field)),
                Constants.MISSING_SCORE_FIELD + field);
    }

    @Test
    void missingFieldIsReportedBeforeTheCompletionCheck() throws Exception {
        ObjectNode body = scoreWith("InProgress", "Pending");
        body.remove("timestamp");

        assertBadRequest(service.submitProgress(CONTENT_ID, body), Constants.MISSING_SCORE_FIELD + "timestamp");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   "})
    void blankContentId_isABadRequest(String contentId) throws Exception {
        assertBadRequest(service.submitProgress(contentId, completedScore()), Constants.MISSING_SCORE_FIELD + "contentId");
    }

    @Test
    void missingContentId_isABadRequest() throws Exception {
        assertBadRequest(service.submitProgress(null, completedScore()), Constants.MISSING_SCORE_FIELD + "contentId");
    }

    @Test
    void missingBody_isABadRequest() {
        assertBadRequest(service.submitProgress(CONTENT_ID, null), Constants.INVALID_SCORE_BODY);
    }

    @Test
    void bodyThatIsNotAnObject_isABadRequest() throws Exception {
        assertBadRequest(service.submitProgress(CONTENT_ID, mapper.readTree("[1,2]")), Constants.INVALID_SCORE_BODY);
    }

    @Test
    void kafkaFailure_isReportedAsAnInternalError() throws Exception {
        CompletableFuture<SendResult<String, String>> failed = new CompletableFuture<>();
        failed.completeExceptionally(new IllegalStateException("broker down"));
        when(kafkaTemplate.send(eq(TOPIC), any(), any())).thenReturn(failed);

        SBApiResponse response = service.submitProgress(CONTENT_ID, completedScore());

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getResponseCode());
        assertEquals(Constants.SCORE_RECEIVE_FAILED, response.getParams().getErrmsg());
    }

    @Test
    void kafkaTimeout_isReportedAsAnInternalError() throws Exception {
        @SuppressWarnings("unchecked")
        CompletableFuture<SendResult<String, String>> neverCompletes = mock(CompletableFuture.class);
        when(neverCompletes.get(anyLong(), any(TimeUnit.class))).thenThrow(new TimeoutException("slow"));
        when(kafkaTemplate.send(eq(TOPIC), any(), any())).thenReturn(neverCompletes);

        SBApiResponse response = service.submitProgress(CONTENT_ID, completedScore());

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getResponseCode());
    }

    @Test
    void interruptedSend_keepsTheInterruptFlag_andIsReportedAsAnInternalError() throws Exception {
        @SuppressWarnings("unchecked")
        CompletableFuture<SendResult<String, String>> interrupted = mock(CompletableFuture.class);
        when(interrupted.get(anyLong(), any(TimeUnit.class))).thenThrow(new InterruptedException("stop"));
        when(kafkaTemplate.send(eq(TOPIC), any(), any())).thenReturn(interrupted);

        SBApiResponse response = service.submitProgress(CONTENT_ID, completedScore());

        try {
            assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getResponseCode());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            assertTrue(Thread.interrupted());
        }
    }
}
