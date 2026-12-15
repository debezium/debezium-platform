/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.vault;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * A {@link SecretStoreClient} for OpenBao (or HashiCorp Vault, whose HTTP API this matches).
 * <p>
 * The platform presents the projected service account token of its own pod, the store checks it
 * with the Kubernetes API, and answers with a short-lived token of its own. That token is kept
 * for as long as this object lives, which is one check, and revoked when the check ends.
 * </p>
 * <p>
 * The exchange with the store is the one Debezium Server has in {@code OpenBaoSecretStore}, and
 * the code below the login is the same on purpose: the same limits on time and size, and the same
 * rule that nothing the store answers is repeated in an error. The platform does not depend on
 * Debezium Server, so the code is here a second time until both can share one module. Unlike
 * Debezium Server, the platform writes nothing to its log about what it read, and it ends its
 * session ({@link #close()}): it opens one for every check, where Debezium Server opens one
 * when it starts.
 * </p>
 */
public class OpenBaoClient implements SecretStoreClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(OpenBaoClient.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();
    // For one call, from the request to the last byte of the answer.
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(15);
    // A login answer or a set of credentials is a few kilobytes. The limit is there for a store,
    // or something that stands in its place, that answers without end.
    static final int MAX_RESPONSE_BYTES = 1024 * 1024;
    private static final String TOKEN_HEADER = "X-Vault-Token";
    private static final String REVOKE_PATH = "/v1/auth/token/revoke-self";

    private final String address;
    private final String authMount;
    private final String authRole;
    private final Path serviceAccountTokenPath;
    private final Duration requestTimeout;
    private final HttpClient httpClient;

    private String storeToken;

    /**
     * @param address the store's base URL
     * @param authMount the mount of the Kubernetes auth method
     * @param authRole the role the platform logs in as
     * @param serviceAccountTokenPath the projected service account token presented at login
     */
    public OpenBaoClient(String address, String authMount, String authRole, Path serviceAccountTokenPath) {
        this(address, authMount, authRole, serviceAccountTokenPath, REQUEST_TIMEOUT);
    }

    OpenBaoClient(String address, String authMount, String authRole, Path serviceAccountTokenPath, Duration requestTimeout) {
        this.address = stripTrailingSlash(address);
        this.authMount = authMount;
        this.authRole = authRole;
        this.serviceAccountTokenPath = serviceAccountTokenPath;
        this.requestTimeout = requestTimeout;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(requestTimeout)
                .build();
    }

    @Override
    public synchronized Map<String, String> read(String path) {
        if (storeToken == null) {
            storeToken = requireSendable(login());
        }

        JsonNode response = get("/v1/" + stripLeadingSlash(path), storeToken);
        JsonNode data = response.path("data");

        if (data.isMissingNode() || !data.isObject()) {
            throw new SecretStoreException("No data at '" + path + "'. The path exists but returned nothing readable, "
                    + "which usually means it is a KV v2 mount and needs the 'data/' segment.");
        }

        // KV v2 is versioned, so it wraps the payload one level deeper: the values sit under
        // data.data with the version bookkeeping beside them under data.metadata. No other engine
        // produces that pair, so the shape is detected rather than configured.
        if (data.path("data").isObject() && data.has("metadata")) {
            data = data.get("data");
        }

        Map<String, String> values = new LinkedHashMap<>();
        data.fields().forEachRemaining(field -> {
            // A JSON null is a value node whose asText() is the string "null"; skip it with the
            // nested objects and arrays rather than try a connection with the password "null".
            if (field.getValue().isValueNode() && !field.getValue().isNull()) {
                values.put(field.getKey(), field.getValue().asText());
            }
        });

        if (values.isEmpty()) {
            throw new SecretStoreException("Read no values from '" + path + "'. The path answered but contained "
                    + "nothing usable as a secret value.");
        }
        return values;
    }

    /**
     * Revokes the token of this session, and with it every lease made under it. Without this,
     * each check would leave a token behind until the time limit of its role, and a path that
     * makes credentials on demand would leave a login of the database as well.
     * <p>
     * The check is over when this is called. A store that refuses or does not answer is
     * written to the log and nothing more: the token then ends at its time limit. The HTTP
     * client is shut down in every case, with its thread and its connections.
     * </p>
     */
    @Override
    public synchronized void close() {
        try {
            if (storeToken != null) {
                HttpRequest request = requestTo(REVOKE_PATH)
                        .header(TOKEN_HEADER, storeToken)
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .build();
                send(request, REVOKE_PATH);
            }
        }
        catch (SecretStoreException e) {
            LOGGER.warn("The token of a check was not revoked and lasts until the time limit of its role: {}", e.getMessage());
        }
        finally {
            storeToken = null;
            httpClient.shutdownNow();
        }
    }

    /**
     * Exchanges the service account token of the platform's pod for a token of the store.
     */
    private String login() {
        String serviceAccountToken;
        try {
            serviceAccountToken = Files.readString(serviceAccountTokenPath, StandardCharsets.UTF_8).trim();
        }
        catch (IOException e) {
            throw new SecretStoreException("Cannot read the service account token of the platform at " + serviceAccountTokenPath
                    + ". Its pod must mount a projected token whose audience is the one the role of the secret store is bound to.", e);
        }
        if (serviceAccountToken.isEmpty()) {
            throw new SecretStoreException("The service account token of the platform at " + serviceAccountTokenPath + " is empty.");
        }

        ObjectNode body = MAPPER.createObjectNode()
                .put("role", authRole)
                .put("jwt", serviceAccountToken);

        JsonNode response = post("/v1/auth/" + authMount + "/login", body.toString());
        String token = response.path("auth").path("client_token").asText(null);

        if (token == null || token.isBlank()) {
            throw new SecretStoreException("Login to " + address + " as role '" + authRole + "' returned no client_token.");
        }
        return token;
    }

    /**
     * The token is sent as a header. The HTTP client refuses a header value that holds a line
     * break, and its refusal quotes the value. The token is therefore checked before it gets
     * there, and the error does not show it. A token of OpenBao is made of visible ASCII
     * characters only.
     */
    private String requireSendable(String token) {
        boolean sendable = !token.isEmpty() && token.chars().allMatch(c -> c > 0x20 && c < 0x7F);
        if (!sendable) {
            throw new SecretStoreException("The token for " + address + " is empty or holds a character that a token cannot hold "
                    + "(a space, a line break or a character outside ASCII). It is not shown here.");
        }
        return token;
    }

    private JsonNode post(String path, String body) {
        HttpRequest request = requestTo(path)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        return send(request, path);
    }

    private JsonNode get(String path, String token) {
        HttpRequest request = requestTo(path)
                .header(TOKEN_HEADER, token)
                .GET()
                .build();
        return send(request, path);
    }

    /**
     * A request to a path of the store. The address comes from the settings of the platform
     * and the path from the catalog, and either can be something no request can be made to: a
     * path with a space in it, an address without {@code http://}. The JDK refuses those with
     * an error of its own kind, which is answered here as any other failure to read the store.
     */
    private HttpRequest.Builder requestTo(String path) {
        try {
            return HttpRequest.newBuilder(URI.create(address + path)).timeout(requestTimeout);
        }
        catch (IllegalArgumentException e) {
            throw new SecretStoreException("No request can be made to '" + address + path + "'. Check the address of the secret store "
                    + "(pipeline.vault.address, which starts with http:// or https://) and the path, which cannot hold a space.", e);
        }
    }

    /**
     * Sends the request and waits for the whole answer, for no longer than the time limit. The
     * limit of the request itself ends when the headers arrive, so the wait is on the exchange:
     * a store that sends its headers and then nothing more does not hold a request to the platform up.
     */
    private JsonNode send(HttpRequest request, String path) {
        CompletableFuture<HttpResponse<byte[]>> exchange = httpClient.sendAsync(request, OpenBaoClient::bodyOf);
        try {
            HttpResponse<byte[]> response = exchange.get(requestTimeout.toMillis(), TimeUnit.MILLISECONDS);

            if (response.statusCode() / 100 != 2) {
                // The answer of the store is not repeated: whatever answers at this address
                // decides what it holds, and an exception ends up in a log. The reason of a
                // refusal is in the audit log of the store.
                throw new SecretStoreException("Request to " + path + " failed with HTTP " + response.statusCode()
                        + hint(response.statusCode()));
            }
            if (response.body().length > MAX_RESPONSE_BYTES) {
                throw new SecretStoreException("The answer to " + path + " is larger than " + MAX_RESPONSE_BYTES + " bytes and was not read.");
            }
            return parse(response.body(), path);
        }
        catch (TimeoutException e) {
            // Cancelling the exchange closes the connection.
            exchange.cancel(true);
            throw new SecretStoreException("Request to " + address + path + " got no complete answer within "
                    + requestTimeout.toSeconds() + " seconds.");
        }
        catch (ExecutionException e) {
            throw new SecretStoreException("Request to " + address + path + " failed.", e.getCause());
        }
        catch (InterruptedException e) {
            exchange.cancel(true);
            Thread.currentThread().interrupt();
            throw new SecretStoreException("Interrupted while calling " + address + path + ".", e);
        }
    }

    /**
     * The body of an answer the store accepted is kept, up to the limit. The body of any other
     * answer is not used, so it is not kept at all.
     */
    private static HttpResponse.BodySubscriber<byte[]> bodyOf(HttpResponse.ResponseInfo answer) {
        return answer.statusCode() / 100 == 2
                ? new BoundedBody(MAX_RESPONSE_BYTES + 1)
                : HttpResponse.BodySubscribers.replacing(new byte[0]);
    }

    /**
     * Keeps the first bytes of a body and stops reading once it has as many as it may keep. The
     * limit is one byte above the largest answer accepted, which is how an answer that is too
     * large is told from one that just fits.
     */
    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {

        private final int limit;
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private final CompletableFuture<byte[]> body = new CompletableFuture<>();
        private Flow.Subscription subscription;

        BoundedBody(int limit) {
            this.limit = limit;
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return body;
        }

        @Override
        public void onSubscribe(Flow.Subscription subscription) {
            this.subscription = subscription;
            subscription.request(1);
        }

        @Override
        public void onNext(List<ByteBuffer> buffers) {
            if (body.isDone()) {
                return;
            }
            for (ByteBuffer buffer : buffers) {
                byte[] chunk = new byte[Math.min(buffer.remaining(), limit - bytes.size())];
                buffer.get(chunk);
                bytes.writeBytes(chunk);
            }
            if (bytes.size() >= limit) {
                subscription.cancel();
                body.complete(bytes.toByteArray());
            }
            else {
                subscription.request(1);
            }
        }

        @Override
        public void onError(Throwable throwable) {
            body.completeExceptionally(throwable);
        }

        @Override
        public void onComplete() {
            body.complete(bytes.toByteArray());
        }
    }

    /**
     * A parser quotes what it could not read. The error is reported without it, for the same
     * reason an error answer is not repeated.
     */
    private static JsonNode parse(byte[] bytes, String path) {
        try {
            return MAPPER.readTree(bytes);
        }
        catch (IOException e) {
            throw new SecretStoreException("The answer to " + path + " is not valid JSON.");
        }
    }

    /**
     * What a status usually means, in words of our own.
     */
    private static String hint(int status) {
        return switch (status) {
            case 400 -> " (the store did not accept the request: check the role and the login mount)";
            case 403 -> " (the store refused: check the role, the audience of the token and the policy)";
            case 404 -> " (nothing is at this path: check the path and the login mount)";
            case 503 -> " (the store is sealed or not ready)";
            default -> "";
        };
    }

    private static String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private static String stripLeadingSlash(String value) {
        return value.startsWith("/") ? value.substring(1) : value;
    }
}
