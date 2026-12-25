/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain.alert;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.stream.Stream;

import jakarta.enterprise.inject.Instance;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.debezium.platform.data.model.AlertStateValue;
import io.debezium.platform.data.model.ChannelType;
import io.debezium.platform.data.model.NotificationChannelEntity;
import io.debezium.platform.data.model.Operator;
import io.debezium.platform.data.model.Severity;
import io.debezium.platform.environment.notifications.AlertNotification;
import io.debezium.platform.environment.notifications.NotificationResult;
import io.debezium.platform.environment.notifications.Notifier;
import io.vertx.core.Future;
import io.vertx.core.Vertx;

@ExtendWith(MockitoExtension.class)
class NotificationDispatcherTest {

    @Mock
    Instance<Notifier> notifiers;

    @Mock
    EntityManager em;

    @Mock
    TypedQuery<NotificationChannelEntity> channelQuery;

    @Mock
    Notifier webhookNotifier;

    @Mock
    Notifier emailNotifier;

    @Mock
    Vertx vertx;

    NotificationDispatcher dispatcher;

    @BeforeEach
    void setUp() {
        dispatcher = new NotificationDispatcher(notifiers, em, vertx);
    }

    @Test
    void onNotificationReadyDeliversOffThread() {
        when(vertx.executeBlocking(any(Callable.class), anyBoolean()))
                .thenReturn(Future.succeededFuture());

        dispatcher.onNotificationReady(ready(1L));

        verify(vertx).executeBlocking(any(Callable.class), eq(false));
    }

    @Test
    void onNotificationReadySkipsWhenNoChannels() {
        dispatcher.onNotificationReady(ready());

        verify(vertx, never()).executeBlocking(any(Callable.class), eq(false));
    }

    @Test
    void deliverSendsToMatchingNotifier() {
        NotificationChannelEntity channel = createChannel(1L, "webhook-channel", ChannelType.WEBHOOK, true);
        mockChannels(channel);

        when(webhookNotifier.type()).thenReturn(ChannelType.WEBHOOK);
        when(notifiers.stream()).thenReturn(Stream.of(webhookNotifier));
        when(webhookNotifier.send(any(), any())).thenReturn(new NotificationResult(true, "OK"));

        dispatcher.deliver(ready(1L));

        verify(webhookNotifier).send(any(), any());
    }

    @Test
    void deliverSkipsDisabledChannels() {
        NotificationChannelEntity channel = createChannel(1L, "webhook-channel", ChannelType.WEBHOOK, false);
        mockChannels(channel);

        dispatcher.deliver(ready(1L));

        verify(notifiers, never()).stream();
    }

    @Test
    void deliverHandlesMultipleChannels() {
        NotificationChannelEntity webhookChannel = createChannel(1L, "webhook-channel", ChannelType.WEBHOOK, true);
        NotificationChannelEntity emailChannel = createChannel(2L, "email-channel", ChannelType.EMAIL, true);
        mockChannels(webhookChannel, emailChannel);

        when(webhookNotifier.type()).thenReturn(ChannelType.WEBHOOK);
        when(emailNotifier.type()).thenReturn(ChannelType.EMAIL);
        when(notifiers.stream()).thenReturn(Stream.of(webhookNotifier, emailNotifier))
                .thenReturn(Stream.of(webhookNotifier, emailNotifier));
        when(webhookNotifier.send(any(), any())).thenReturn(new NotificationResult(true, "OK"));
        when(emailNotifier.send(any(), any())).thenReturn(new NotificationResult(true, "OK"));

        dispatcher.deliver(ready(1L, 2L));

        verify(webhookNotifier).send(any(), any());
        verify(emailNotifier).send(any(), any());
    }

    @Test
    void deliverContinuesWhenNotifierThrows() {
        NotificationChannelEntity webhookChannel = createChannel(1L, "webhook-channel", ChannelType.WEBHOOK, true);
        NotificationChannelEntity emailChannel = createChannel(2L, "email-channel", ChannelType.EMAIL, true);
        mockChannels(webhookChannel, emailChannel);

        when(webhookNotifier.type()).thenReturn(ChannelType.WEBHOOK);
        when(emailNotifier.type()).thenReturn(ChannelType.EMAIL);
        when(notifiers.stream()).thenReturn(Stream.of(webhookNotifier, emailNotifier))
                .thenReturn(Stream.of(webhookNotifier, emailNotifier));
        when(webhookNotifier.send(any(), any())).thenThrow(new RuntimeException("Connection refused"));
        when(emailNotifier.send(any(), any())).thenReturn(new NotificationResult(true, "OK"));

        dispatcher.deliver(ready(1L, 2L));

        verify(emailNotifier).send(any(), any());
    }

    @Test
    void deliverHandlesNoMatchingNotifier() {
        NotificationChannelEntity channel = createChannel(1L, "webhook-channel", ChannelType.WEBHOOK, true);
        mockChannels(channel);

        when(notifiers.stream()).thenReturn(Stream.empty());

        dispatcher.deliver(ready(1L));
    }

    private void mockChannels(NotificationChannelEntity... channels) {
        when(em.createQuery(anyString(), eq(NotificationChannelEntity.class))).thenReturn(channelQuery);
        when(channelQuery.setParameter(eq("ids"), any())).thenReturn(channelQuery);
        when(channelQuery.getResultList()).thenReturn(List.of(channels));
    }

    private AlertNotificationReady ready(Long... channelIds) {
        AlertNotification notification = new AlertNotification(
                "test-rule", "pipeline-1", null, AlertStateValue.FIRING, Severity.WARNING,
                150.0, 100.0, Operator.GREATER_THAN, "Alert fired",
                Instant.parse("2026-07-30T10:00:00Z"), null);
        return new AlertNotificationReady(notification, List.of(channelIds));
    }

    private NotificationChannelEntity createChannel(Long id, String name, ChannelType type, boolean enabled) {
        NotificationChannelEntity channel = new NotificationChannelEntity();
        channel.setId(id);
        channel.setName(name);
        channel.setType(type);
        channel.setEnabled(enabled);
        channel.setConfig(Map.of("url", "http://localhost:8080/webhook"));
        return channel;
    }
}