/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.connection.destination;

import java.net.URI;
import java.time.Duration;
import java.util.Map;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Named;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import io.debezium.platform.data.dto.ConnectionValidationResult;
import io.debezium.platform.domain.views.Connection;
import io.debezium.platform.environment.connection.ConnectionConfigUtils;
import io.debezium.platform.environment.connection.ConnectionValidator;
import io.debezium.util.Strings;

import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.ProfileCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.SnsClientBuilder;
import software.amazon.awssdk.services.sns.model.GetTopicAttributesRequest;
import software.amazon.awssdk.services.sns.model.ListTopicsRequest;

/**
 * Implementation of {@link ConnectionValidator} for Amazon SNS Sink connections.
 * <p>
 * Checks that the required properties are present and the topic ARN is well-formed, then
 * sends a request to SNS: {@code GetTopicAttributes} when a topic ARN is configured (so the topic
 * must exist and be accessible), otherwise {@code ListTopics} (only credentials and reachability
 * are verified, because a topic ARN prefix does not identify a single topic).
 * </p>
 * <p>
 * The client is built like the Debezium Server SNS sink does: optional {@code endpoint} override and
 * a named {@code credentials.profile}, falling back to the default AWS credentials provider chain.
 * </p>
 */
@Named("SNS")
@ApplicationScoped
public class SnsConnectionValidator implements ConnectionValidator {

    private static final String REGION = "region";
    private static final String TOPIC_ARN = "topic.arn";
    private static final String TOPIC_ARN_PREFIX = "topic.arn.prefix";
    private static final String ENDPOINT = "endpoint";
    private static final String CREDENTIALS_PROFILE = "credentials.profile";
    private static final String ARN_PREFIX = "arn:";

    private final int connectionTimeoutSeconds;

    public SnsConnectionValidator(@ConfigProperty(name = "destinations.sns.connection.timeout") int connectionTimeoutSeconds) {
        this.connectionTimeoutSeconds = connectionTimeoutSeconds;
    }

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

        String endpoint = ConnectionConfigUtils.getString(config, ENDPOINT);
        String profile = ConnectionConfigUtils.getString(config, CREDENTIALS_PROFILE);
        return checkSns(region.trim(), endpoint, profile, topicArn);
    }

    private ConnectionValidationResult checkSns(String region, String endpoint, String profile, String topicArn) {
        Duration timeout = Duration.ofSeconds(connectionTimeoutSeconds);
        AwsCredentialsProvider credentials = Strings.isNullOrBlank(profile)
                ? DefaultCredentialsProvider.builder().build()
                : ProfileCredentialsProvider.create(profile.trim());
        try (SnsClient client = buildClient(region, endpoint, credentials, timeout)) {
            if (Strings.isNullOrBlank(topicArn)) {
                client.listTopics(ListTopicsRequest.builder().build());
            }
            else {
                client.getTopicAttributes(GetTopicAttributesRequest.builder().topicArn(topicArn.trim()).build());
            }
            return ConnectionValidationResult.successful();
        }
        catch (Exception e) {
            return ConnectionValidationResult.failed("SNS connection error: " + e.getMessage());
        }
        finally {
            // The SDK does not close credential providers supplied by the caller
            if (credentials instanceof AutoCloseable closeable) {
                try {
                    closeable.close();
                }
                catch (Exception ignored) {
                    // nothing to do
                }
            }
        }
    }

    private SnsClient buildClient(String region, String endpoint, AwsCredentialsProvider credentials, Duration timeout) {
        SnsClientBuilder builder = SnsClient.builder()
                .region(Region.of(region))
                .credentialsProvider(credentials)
                .overrideConfiguration(c -> c.apiCallTimeout(timeout).apiCallAttemptTimeout(timeout));
        if (!Strings.isNullOrBlank(endpoint)) {
            builder.endpointOverride(URI.create(endpoint.trim()));
        }
        return builder.build();
    }
}
