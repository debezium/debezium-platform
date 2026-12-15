/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.connection.destination;

import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;

import io.debezium.platform.data.dto.ConnectionValidationResult;
import io.debezium.platform.domain.views.Connection;
import io.debezium.platform.environment.connection.ConnectionConfigUtils;
import io.debezium.platform.environment.connection.ConnectionValidator;
import io.debezium.util.Strings;

/**
 * Implementation of {@link ConnectionValidator} for Amazon SNS Sink connections.
 * <p>
 * Validates the connection configuration only: required properties must be present and
 * the topic ARN must be well-formed. No request is sent to AWS.
 * </p>
 */
@Named("SNS")
@ApplicationScoped
public class SnsConnectionValidator implements ConnectionValidator {

    private static final String REGION = "region";
    private static final String TOPIC_ARN = "topic.arn";
    private static final String TOPIC_ARN_PREFIX = "topic.arn.prefix";
    private static final String ARN_PREFIX = "arn:";

    @Override
    public ConnectionValidationResult validate(Connection connectionConfig) {
        if (connectionConfig == null) {
            return ConnectionValidationResult.failed("Connection configuration cannot be null");
        }

        Map<String, Object> config = connectionConfig.getConfig();
        String region = ConnectionConfigUtils.getString(config, REGION);
        if (Strings.isNullOrBlank(region)) {
            return ConnectionValidationResult.failed("Region must be specified for SNS connection");
        }

        String topicArn = ConnectionConfigUtils.getString(config, TOPIC_ARN);
        String topicArnPrefix = ConnectionConfigUtils.getString(config, TOPIC_ARN_PREFIX);
        if (Strings.isNullOrBlank(topicArn) && Strings.isNullOrBlank(topicArnPrefix)) {
            return ConnectionValidationResult.failed("Topic ARN (or topic ARN prefix) must be specified for SNS connection");
        }
        if (!Strings.isNullOrBlank(topicArn) && !topicArn.trim().startsWith(ARN_PREFIX)) {
            return ConnectionValidationResult.failed("Topic ARN must start with '" + ARN_PREFIX + "' for SNS connection");
        }

        return ConnectionValidationResult.successful();
    }
}
