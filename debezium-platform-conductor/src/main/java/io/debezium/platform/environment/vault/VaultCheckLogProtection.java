/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.vault;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.logging.Filter;
import java.util.logging.Handler;
import java.util.logging.LogRecord;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;

import org.jboss.logmanager.ExtHandler;
import org.jboss.logmanager.LogContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import io.debezium.platform.config.PipelineConfigGroup;
import io.debezium.platform.config.VaultConfigGroup;
import io.quarkus.runtime.StartupEvent;

/**
 * Puts {@link VaultCheckLogFilter} on every log handler of the platform when it is set up to
 * read the secret store.
 * <p>
 * On every handler, and not on the console alone: a deployment may add a file, a socket or a
 * collector, and a record must not reach any of them with its text. The handlers are those in
 * place when the platform has started, the ones nested in another handler included. A handler
 * keeps the filter it had: both are asked.
 * </p>
 */
@ApplicationScoped
public class VaultCheckLogProtection {

    private static final Logger LOGGER = LoggerFactory.getLogger(VaultCheckLogProtection.class);

    private final VaultConfigGroup config;

    public VaultCheckLogProtection(PipelineConfigGroup pipelineConfig) {
        this.config = pipelineConfig.vault();
    }

    void onStart(@Observes StartupEvent event) {
        if (config.enabled() && config.designTime().enabled()) {
            int handlers = installOnEveryHandler();
            if (handlers == 0) {
                // Better no platform than one that promises this and does not do it.
                throw new IllegalStateException("No log handler was found to keep the text of a check with values of a vault out of "
                        + "the log. The platform does not start with pipeline.vault.design-time.enabled in this state.");
            }
            LOGGER.info("Checks that use values read from a vault write to the log without their text ({} log handler(s))", handlers);
        }
    }

    /**
     * @return the number of handlers that have the filter
     */
    static int installOnEveryHandler() {
        LogContext context = LogContext.getLogContext();

        // The root logger is named on its own: the list of names leaves it out while no code
        // holds it, and it is the one that has the handlers.
        Set<String> names = new LinkedHashSet<>();
        names.add("");
        names.addAll(Collections.list(context.getLoggerNames()));

        Set<Handler> handlers = Collections.newSetFromMap(new IdentityHashMap<>());
        for (String name : names) {
            for (Handler handler : context.getLogger(name).getHandlers()) {
                install(handler, handlers);
            }
        }
        return handlers.size();
    }

    static void install(Handler handler, Set<Handler> handlers) {
        if (!handlers.add(handler)) {
            return;
        }
        Filter present = handler.getFilter();
        if (!(present instanceof Protected)) {
            handler.setFilter(new Protected(present));
        }
        if (handler instanceof ExtHandler nesting) {
            for (Handler nested : nesting.getHandlers()) {
                install(nested, handlers);
            }
        }
    }

    /**
     * The filter of this class first, then the one the handler had. Its type tells a handler
     * that is already protected: the platform is started more than once in one process when it
     * is tested.
     */
    private static final class Protected implements Filter {

        private static final VaultCheckLogFilter WITHOUT_TEXT = new VaultCheckLogFilter();

        private final Filter before;

        private Protected(Filter before) {
            this.before = before;
        }

        @Override
        public boolean isLoggable(LogRecord record) {
            WITHOUT_TEXT.isLoggable(record);
            return before == null || before.isLoggable(record);
        }
    }
}
