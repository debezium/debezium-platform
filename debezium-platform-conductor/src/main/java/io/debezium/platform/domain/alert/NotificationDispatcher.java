/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain.alert;

import java.util.List;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.TransactionPhase;
import jakarta.enterprise.inject.Instance;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import org.jboss.logging.Logger;

import io.debezium.platform.data.model.ChannelType;
import io.debezium.platform.data.model.NotificationChannelEntity;
import io.debezium.platform.environment.notifications.NotificationResult;
import io.debezium.platform.environment.notifications.Notifier;
import io.vertx.core.Vertx;

@ApplicationScoped
public class NotificationDispatcher {

    private static final Logger LOGGER = Logger.getLogger(NotificationDispatcher.class);
    private static final String STATE_FIRED = "FIRED";
    private static final String STATE_RESOLVED = "RESOLVED";

    private final Instance<Notifier> notifiers;
    private final EntityManager em;
    private final Vertx vertx;

    public NotificationDispatcher(Instance<Notifier> notifiers, EntityManager em, Vertx vertx) {
        this.notifiers = notifiers;
        this.em = em;
        this.vertx = vertx;
    }

    /**
     * Delivers the notification after the alert transition has committed, offloaded to a worker thread
     * so a slow or unresponsive endpoint (webhook retries can block for tens of seconds) cannot block
     * the transaction-completion / alert evaluation thread.
     */
    void onNotificationReady(@Observes(during = TransactionPhase.AFTER_SUCCESS) AlertNotificationReady ready) {
        if (ready.channelIds().isEmpty()) {
            return;
        }
        String state = ready.notification().resolvedAt() == null ? STATE_FIRED : STATE_RESOLVED;
        LOGGER.infov("Alert {0} for rule ''{1}'' on pipeline ''{2}'' (severity={3})",
                state, ready.notification().ruleName(), ready.notification().pipelineId(),
                ready.notification().severity());

        vertx.executeBlocking(() -> {
            deliver(ready);
            return null;
        }, false).onFailure(e -> LOGGER.errorv(e,
                "Failed to dispatch alert notification for rule ''{0}'' on pipeline ''{1}''",
                ready.notification().ruleName(), ready.notification().pipelineId()));
    }

    void deliver(AlertNotificationReady ready) {
        List<NotificationChannelEntity> channels = loadChannels(ready.channelIds());

        for (NotificationChannelEntity channel : channels) {
            if (!channel.isEnabled()) {
                continue;
            }
            Notifier notifier = findNotifier(channel.getType());
            if (notifier == null) {
                LOGGER.warnv("No notifier implementation for channel type ''{0}''", channel.getType());
                continue;
            }
            try {
                NotificationResult result = notifier.send(ready.notification(), channel);
                if (!result.success()) {
                    LOGGER.warnv("Notification failed for channel ''{0}'': {1}", channel.getName(), result.message());
                }
            }
            catch (Exception e) {
                LOGGER.errorv(e, "Error dispatching to channel ''{0}''", channel.getName());
            }
        }
    }

    @Transactional
    List<NotificationChannelEntity> loadChannels(List<Long> channelIds) {
        return em.createQuery(
                "SELECT c FROM notification_channel c WHERE c.id IN :ids", NotificationChannelEntity.class)
                .setParameter("ids", channelIds)
                .getResultList();
    }

    private Notifier findNotifier(ChannelType type) {
        return notifiers.stream()
                .filter(n -> n.type() == type)
                .findFirst()
                .orElse(null);
    }
}