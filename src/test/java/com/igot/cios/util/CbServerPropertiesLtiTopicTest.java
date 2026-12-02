package com.igot.cios.util;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The topic the LTI score API queues its reports on is read from kafka.topic.lti.course.progress.report, and the
 * enrolment service listens on the same topic, so its name must stay in step with that service.
 */
class CbServerPropertiesLtiTopicTest {

    private static final String PROPERTY = "kafka.topic.lti.course.progress.report";

    private String resolveTopic(MockEnvironment environment) throws NoSuchFieldException {
        Value value = CbServerProperties.class.getDeclaredField("ltiCourseProgressReportTopic").getAnnotation(Value.class);
        return environment.resolveRequiredPlaceholders(value.value());
    }

    @Test
    void topicIsReadFromTheLtiCourseProgressReportProperty() throws NoSuchFieldException {
        MockEnvironment environment = new MockEnvironment().withProperty(PROPERTY, "dev.lti.course.progress.report");

        assertEquals("dev.lti.course.progress.report", resolveTopic(environment));
    }

    @Test
    void failsToResolveWhenThePropertyIsNotSet() {
        MockEnvironment environment = new MockEnvironment();

        assertThrows(IllegalArgumentException.class, () -> resolveTopic(environment));
    }

    @Test
    void applicationPropertiesDefineTheTopic() throws IOException {
        Properties properties = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));

        assertEquals("dev.lti.course.progress.report", properties.getProperty(PROPERTY));
    }

    @Test
    void topicCanBeSetAndRead() {
        CbServerProperties cbServerProperties = new CbServerProperties();

        cbServerProperties.setLtiCourseProgressReportTopic("topic-a");

        assertEquals("topic-a", cbServerProperties.getLtiCourseProgressReportTopic());
    }
}
