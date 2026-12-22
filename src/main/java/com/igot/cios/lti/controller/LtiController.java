package com.igot.cios.lti.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.igot.cios.dto.SBApiResponse;
import com.igot.cios.lti.service.LtiService;
import com.igot.cios.util.Constants;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/ciosIntegration/lti")
@Slf4j
public class LtiController {

    private final LtiService ltiService;
    @Autowired
    public LtiController(LtiService ltiService) {
        this.ltiService = ltiService;
    }

    @GetMapping("/ssotest/{partnerCode}")
    public ResponseEntity<SBApiResponse> testOidcConnection(
            @PathVariable String partnerCode,
            @RequestParam(required = false) String loginHint,
            @RequestParam(required = false) String messageHint
            ) {
        SBApiResponse response = ltiService.testOidcConnection(partnerCode, loginHint, messageHint);
        return new ResponseEntity<>(response, response.getResponseCode());
    }

    @GetMapping("/deeplinking/initiate/{partnerCode}")
    public ResponseEntity<SBApiResponse> initiateDeepLinking(
            @PathVariable String partnerCode,
            @RequestHeader(value = Constants.X_AUTH_TOKEN, required = false) String token) {

        SBApiResponse response = ltiService.initiateDeepLinking(partnerCode, token);
        // The body carries the admin's user id inside deeplinkUrl, so it must never be cached.
        return ResponseEntity.status(response.getResponseCode())
                .cacheControl(CacheControl.noStore())
                .body(response);
    }

    /**
     * Receives a Tool's signed Deep Linking response, posted from the admin's browser (no iGOT session).
     * The partner code arrives as a request param on the return URL; the JWT in the form body.
     */
    @PostMapping(value = "/deeplink/return", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<SBApiResponse> handleDeepLinkingReturn(
            @RequestParam(value = Constants.DEEPLINK_JWT_PARAM, required = false) String jwt,
            @RequestParam(value = Constants.PARTNER_CODE, required = false) String partnerCode) {
        SBApiResponse response = ltiService.handleDeepLinkingReturn(jwt, partnerCode);
        return ResponseEntity.status(response.getResponseCode())
                .cacheControl(CacheControl.noStore())
                .body(response);
    }

    /**
     * Public endpoint a Tool calls to report a learner's score for a course. Nothing is validated here, see
     * {@link LtiService#submitProgress}.
     */
    @PostMapping("/ags/lineitems/lineitem/scores")
    public ResponseEntity<SBApiResponse> submitScore(
            @RequestParam(value = Constants.CONTENTID, required = false) String contentId,
            @RequestBody(required = false) JsonNode body) {
        log.info("LtiController::submitScore contentId: {}, body: {}", contentId, body);
        SBApiResponse response = ltiService.submitProgress(contentId, body);
        return ResponseEntity.status(response.getResponseCode())
                .cacheControl(CacheControl.noStore())
                .body(response);
    }

    /**
     * IBM's Tool posts scores keyed by externalId+partnerCode instead of contentId - see
     * {@link #submitScore} for the Coursera-style flow this is disambiguated from by request params.
     */
    @PostMapping(value = "/ags/lineitems/lineitem/scores", params = {"externalId", Constants.PARTNER_CODE})
    public ResponseEntity<Void> publishScore(@RequestHeader("Authorization") String authorization,
                                             @RequestParam String externalId,
                                             @RequestParam(Constants.PARTNER_CODE) String partnerCode,
                                             @RequestBody JsonNode scoreDto) {
        log.info("LtiController::publishScore: partnerCode={}, externalId={}, scores={}, authorization={}", partnerCode, externalId, scoreDto, authorization);
        // agsService.publishScore(partnerCode, externalId, scoreDto);
        return ResponseEntity.ok().build();
    }
}
