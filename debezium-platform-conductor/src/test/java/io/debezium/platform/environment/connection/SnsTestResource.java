/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.connection;

import java.net.URI;
import java.util.Map;

import org.testcontainers.containers.localstack.LocalStackContainer;
import org.testcontainers.containers.localstack.LocalStackContainer.Service;
import org.testcontainers.utility.DockerImageName;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sns.model.CreateTopicRequest;

/**
 * Starts LocalStack with SNS and creates a topic. The AWS credentials of the container are exposed
 * through the {@code aws.accessKeyId} / {@code aws.secretAccessKey} system properties, which the
 * default AWS credentials provider chain used by the validator picks up.
 */
public class SnsTestResource implements QuarkusTestResourceLifecycleManager {

    public static final String TOPIC_NAME = "conductor-sns-it";

    private static final DockerImageName LOCALSTACK_IMAGE = DockerImageName.parse("mirror.gcr.io/localstack/localstack:4.13.1")
            .asCompatibleSubstituteFor("localstack/localstack");

    private static final LocalStackContainer LOCALSTACK = new LocalStackContainer(LOCALSTACK_IMAGE)
            .withServices(Service.SNS);

    private static String topicArn;

    public static String getEndpoint() {
        return LOCALSTACK.getEndpoint().toString();
    }

    public static String getRegion() {
        return LOCALSTACK.getRegion();
    }

    public static String getTopicArn() {
        return topicArn;
    }

    @Override
    public Map<String, String> start() {
        LOCALSTACK.start();
        System.setProperty("aws.accessKeyId", LOCALSTACK.getAccessKey());
        System.setProperty("aws.secretAccessKey", LOCALSTACK.getSecretKey());

        URI endpoint = LOCALSTACK.getEndpoint();
        try (SnsClient client = SnsClient.builder()
                .endpointOverride(endpoint)
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(LOCALSTACK.getAccessKey(), LOCALSTACK.getSecretKey())))
                .region(Region.of(LOCALSTACK.getRegion()))
                .build()) {
            topicArn = client.createTopic(CreateTopicRequest.builder().name(TOPIC_NAME).build()).topicArn();
        }
        return Map.of();
    }

    @Override
    public void stop() {
        System.clearProperty("aws.accessKeyId");
        System.clearProperty("aws.secretAccessKey");
        LOCALSTACK.stop();
    }
}
