package com.igot.cios.lti.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.igot.cios.dto.SBApiResponse;

public interface LtiService {

    SBApiResponse testOidcConnection(String partnerCode, String loginHint, String messageHint);

    SBApiResponse initiateDeepLinking(String partnerCode, String userToken);

    SBApiResponse handleDeepLinkingReturn(String jwt, String partnerCode);

    /**
     * Accepts a Tool's score report for a course and queues it, untouched, for the enrolment service to validate and
     * process. Nothing is checked here, so that a report is not lost when another service is unavailable.
     *
     * @param contentId the iGOT id of the course
     * @param body      the Tool's AGS score ({@code userId}, {@code activityProgress}, {@code timestamp}, ...)
     */
    SBApiResponse submitProgress(String contentId, JsonNode body);
}
