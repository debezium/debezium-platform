/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.environment.vault;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;

/**
 * Unit tests for {@link OpenBaoClient} against a stub of the OpenBao HTTP API.
 */
public class OpenBaoClientTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static final String SERVICE_ACCOUNT_TOKEN = "sa-token";
    private static final String STORE_TOKEN = "tok";
    private static final String ROLE = "conductor";
    private static final String AUTH_MOUNT = "kubernetes";
    private static final String VAULT_PATH = "db/creds/pipeline";
    private static final String LOGIN_PATH = "/v1/auth/kubernetes/login";
    private static final String READ_PATH = "/v1/" + VAULT_PATH;
    private static final String REVOKE_PATH = "/v1/auth/token/revoke-self";
    private static final String LOGIN_RESPONSE = "{\"auth\":{\"client_token\":\"" + STORE_TOKEN
            + "\",\"lease_duration\":3600,\"renewable\":true}}";

    @TempDir
    Path tempDir;

    private HttpServer server;
    private String address;
    private Path tokenFile;
    private final List<RecordedRequest> requests = new CopyOnWriteArrayList<>();

    @BeforeEach
    public void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        address = "http://127.0.0.1:" + server.getAddress().getPort();
        tokenFile = tempDir.resolve("token");
        Files.writeString(tokenFile, SERVICE_ACCOUNT_TOKEN);
    }

    @AfterEach
    public void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    public void shouldLoginThenReadThePath() throws IOException {
        stubLoginAndRead("{\"data\":{\"username\":\"u\",\"password\":\"p\"}}");

        Map<String, String> values = newStore().read(VAULT_PATH);

        assertThat(values).containsExactly(entry("username", "u"), entry("password", "p"));

        RecordedRequest login = onlyRequestTo(LOGIN_PATH);
        assertThat(login.method()).isEqualTo("POST");
        JsonNode loginBody = MAPPER.readTree(login.body());
        assertThat(loginBody.path("role").asText()).isEqualTo(ROLE);
        assertThat(loginBody.path("jwt").asText()).isEqualTo(SERVICE_ACCOUNT_TOKEN);

        RecordedRequest read = onlyRequestTo(READ_PATH);
        assertThat(read.method()).isEqualTo("GET");
        assertThat(read.header("X-Vault-Token")).isEqualTo(STORE_TOKEN);
    }

    @Test
    public void shouldLoginOnlyOncePerStoreInstance() {
        stubLoginAndRead("{\"data\":{\"password\":\"p\"}}");

        OpenBaoClient store = newStore();
        store.read(VAULT_PATH);
        store.read(VAULT_PATH);

        assertThat(requestsTo(LOGIN_PATH)).hasSize(1);
        assertThat(requestsTo(READ_PATH)).hasSize(2);
    }

    @Test
    public void shouldUseTheConfiguredAuthMount() {
        stubJson("/v1/auth/k8s-prod/login", LOGIN_RESPONSE);
        stubJson(READ_PATH, "{\"data\":{\"password\":\"p\"}}");

        OpenBaoClient store = new OpenBaoClient(address, "k8s-prod", ROLE, tokenFile);

        assertThat(store.read(VAULT_PATH)).containsEntry("password", "p");
        assertThat(requestsTo("/v1/auth/k8s-prod/login")).hasSize(1);
    }

    @Test
    public void shouldTolerateTrailingSlashOnAddressAndLeadingSlashOnPath() {
        stubLoginAndRead("{\"data\":{\"password\":\"p\"}}");

        OpenBaoClient store = new OpenBaoClient(address + "/", AUTH_MOUNT, ROLE, tokenFile);

        assertThat(store.read("/" + VAULT_PATH)).containsEntry("password", "p");
        onlyRequestTo(READ_PATH);
    }

    @Test
    public void shouldUnwrapKvV2Payload() {
        stubLoginAndRead("{\"data\":{\"data\":{\"password\":\"p\"},\"metadata\":{\"version\":3}}}");

        assertThat(newStore().read(VAULT_PATH)).containsExactly(entry("password", "p"));
    }

    @Test
    public void shouldKeepOnlyScalarValuesFromAFlatPayload() {
        stubLoginAndRead("{\"data\":{\"a\":\"1\",\"nested\":{\"x\":\"y\"},\"list\":[1]}}");

        assertThat(newStore().read(VAULT_PATH)).containsExactly(entry("a", "1"));
    }

    @Test
    public void shouldRenderNumbersAndBooleansAsStrings() {
        stubLoginAndRead("{\"data\":{\"port\":5432,\"ssl\":true}}");

        assertThat(newStore().read(VAULT_PATH)).containsExactly(entry("port", "5432"), entry("ssl", "true"));
    }

    @Test
    public void shouldSkipNullValues() {
        stubLoginAndRead("{\"data\":{\"a\":null,\"b\":\"x\"}}");

        assertThat(newStore().read(VAULT_PATH)).containsExactly(entry("b", "x"));
    }

    @Test
    public void shouldFailWhenThereIsNoDataObject() {
        stubLoginAndRead("{}");

        assertThatThrownBy(() -> newStore().read(VAULT_PATH))
                .isInstanceOf(SecretStoreException.class)
                .hasMessageContaining(VAULT_PATH);
    }

    @Test
    public void shouldFailWhenDataIsNotAnObject() {
        stubLoginAndRead("{\"data\":\"text\"}");

        assertThatThrownBy(() -> newStore().read(VAULT_PATH))
                .isInstanceOf(SecretStoreException.class)
                .hasMessageContaining(VAULT_PATH);
    }

    @Test
    public void shouldFailWhenDataIsEmpty() {
        stubLoginAndRead("{\"data\":{}}");

        assertThatThrownBy(() -> newStore().read(VAULT_PATH))
                .isInstanceOf(SecretStoreException.class)
                .hasMessageContaining("Read no values");
    }

    @Test
    public void shouldFailWhenDataHasOnlyNonScalarValues() {
        stubLoginAndRead("{\"data\":{\"nested\":{\"x\":\"y\"},\"list\":[1]}}");

        assertThatThrownBy(() -> newStore().read(VAULT_PATH))
                .isInstanceOf(SecretStoreException.class)
                .hasMessageContaining("Read no values");
    }

    @Test
    public void shouldFailWithTheStatusAndWithoutTheAnswerOfTheStoreOnHttpError() {
        stubJson(LOGIN_PATH, LOGIN_RESPONSE);
        stub(READ_PATH, 403, "{\"errors\":[\"rejected token s3cret-in-the-answer\"]}");

        assertThatThrownBy(() -> newStore().read(VAULT_PATH))
                .isInstanceOf(SecretStoreException.class)
                .hasMessageContaining("403")
                .hasMessageContaining(READ_PATH)
                .satisfies(OpenBaoClientTest::assertNothingOfTheAnswer);
    }

    /**
     * The answer to a refused login can repeat what was sent, and what was sent is the token.
     */
    @Test
    public void shouldNotRepeatTheAnswerOfARefusedLogin() {
        stub(LOGIN_PATH, 403, "{\"errors\":[\"rejected token s3cret-in-the-answer\"]}");

        assertThatThrownBy(() -> newStore().read(VAULT_PATH))
                .isInstanceOf(SecretStoreException.class)
                .hasMessageContaining("403")
                .satisfies(OpenBaoClientTest::assertNothingOfTheAnswer);
    }

    @Test
    public void shouldNotQuoteAnAnswerThatIsNotJson() {
        stubJson(LOGIN_PATH, LOGIN_RESPONSE);
        stub(READ_PATH, 200, "s3cret-in-the-answer is not json");

        assertThatThrownBy(() -> newStore().read(VAULT_PATH))
                .isInstanceOf(SecretStoreException.class)
                .hasMessageContaining("not valid JSON")
                .satisfies(OpenBaoClientTest::assertNothingOfTheAnswer);
    }

    @Test
    public void shouldRefuseAnAnswerThatIsTooLarge() {
        stubJson(LOGIN_PATH, LOGIN_RESPONSE);
        stubJson(READ_PATH, "{\"data\":{\"password\":\"" + "x".repeat(OpenBaoClient.MAX_RESPONSE_BYTES) + "\"}}");

        assertThatThrownBy(() -> newStore().read(VAULT_PATH))
                .isInstanceOf(SecretStoreException.class)
                .hasMessageContaining("larger than")
                .satisfies(e -> assertThat(e.getMessage().length()).isLessThan(500));
    }

    @Test
    public void shouldNotReadAnErrorAnswerThatIsTooLarge() {
        stubJson(LOGIN_PATH, LOGIN_RESPONSE);
        stub(READ_PATH, 500, "s3cret-in-the-answer".repeat(OpenBaoClient.MAX_RESPONSE_BYTES / 10));

        assertThatThrownBy(() -> newStore().read(VAULT_PATH))
                .isInstanceOf(SecretStoreException.class)
                .hasMessageContaining("500")
                .satisfies(OpenBaoClientTest::assertNothingOfTheAnswer);
    }

    /**
     * A store that sends its headers and then stops: the time limit covers the whole answer.
     */
    @Test
    public void shouldNotWaitForeverForAnAnswerThatStopsAfterItsHeaders() {
        stubJson(LOGIN_PATH, LOGIN_RESPONSE);
        CountDownLatch release = stubStalled(READ_PATH, 200, "{\"data\":{\"password\":\"");
        OpenBaoClient store = newClient(Duration.ofMillis(500));

        try {
            assertTimeoutPreemptively(Duration.ofSeconds(10), () -> assertThatThrownBy(() -> store.read(VAULT_PATH))
                    .isInstanceOf(SecretStoreException.class)
                    .hasMessageContaining(READ_PATH)
                    .hasMessageContaining("no complete answer"));
        }
        finally {
            release.countDown();
        }
    }

    @Test
    public void shouldNotWaitForeverForAnErrorAnswerThatStopsAfterItsHeaders() {
        stubJson(LOGIN_PATH, LOGIN_RESPONSE);
        CountDownLatch release = stubStalled(READ_PATH, 500, "s3cret-in-the-answer");
        OpenBaoClient store = newClient(Duration.ofMillis(500));

        try {
            assertTimeoutPreemptively(Duration.ofSeconds(10), () -> assertThatThrownBy(() -> store.read(VAULT_PATH))
                    .isInstanceOf(SecretStoreException.class)
                    .hasMessageContaining("no complete answer")
                    .satisfies(OpenBaoClientTest::assertNothingOfTheAnswer));
        }
        finally {
            release.countDown();
        }
    }

    @Test
    public void shouldFailWhenLoginReturnsNoClientToken() {
        stubJson(LOGIN_PATH, "{\"auth\":{}}");

        assertThatThrownBy(() -> newStore().read(VAULT_PATH))
                .isInstanceOf(SecretStoreException.class)
                .hasMessageContaining(ROLE)
                .hasMessageContaining("client_token");
    }

    @Test
    public void shouldFailWhenTheTokenFileIsMissing() {
        Path missing = tempDir.resolve("missing-token");
        OpenBaoClient store = new OpenBaoClient(address, AUTH_MOUNT, ROLE, missing);

        assertThatThrownBy(() -> store.read(VAULT_PATH))
                .isInstanceOf(SecretStoreException.class)
                .hasMessageContaining(missing.toString())
                .hasCauseInstanceOf(IOException.class);
    }

    @Test
    public void shouldFailWhenTheTokenFileIsEmpty() throws IOException {
        Files.writeString(tokenFile, "  \n");

        assertThatThrownBy(() -> newStore().read(VAULT_PATH))
                .isInstanceOf(SecretStoreException.class)
                .hasMessageContaining("empty");
    }

    @Test
    public void shouldFailWhenTheStoreIsUnreachable() {
        int port = server.getAddress().getPort();
        server.stop(0);
        server = null;
        OpenBaoClient store = new OpenBaoClient("http://127.0.0.1:" + port, AUTH_MOUNT, ROLE, tokenFile);

        assertThatThrownBy(() -> store.read(VAULT_PATH))
                .isInstanceOf(SecretStoreException.class)
                .hasCauseInstanceOf(IOException.class);
    }

    @Test
    public void shouldFailAsAStoreThatCannotBeReadWhenThePathCannotBeInAUrl() {
        stubJson(LOGIN_PATH, LOGIN_RESPONSE);

        assertThatThrownBy(() -> newStore().read("secret/data/my app"))
                .isInstanceOf(SecretStoreException.class)
                .hasMessageContaining("secret/data/my app")
                .hasMessageContaining("pipeline.vault.address");
    }

    @Test
    public void shouldFailAsAStoreThatCannotBeReadWhenTheAddressHasNoScheme() {
        for (String withoutScheme : new String[]{ "openbao.example:8200", "127.0.0.1:8200" }) {
            OpenBaoClient store = new OpenBaoClient(withoutScheme, AUTH_MOUNT, ROLE, tokenFile);

            assertThatThrownBy(() -> store.read(VAULT_PATH))
                    .as(withoutScheme)
                    .isInstanceOf(SecretStoreException.class)
                    .hasMessageContaining(withoutScheme)
                    .hasMessageContaining("pipeline.vault.address");
        }
    }

    @Test
    public void shouldRevokeItsTokenWhenClosed() {
        stubLoginAndRead("{\"data\":{\"password\":\"p\"}}");
        // What OpenBao answers: no content.
        stub(REVOKE_PATH, 204, "");

        OpenBaoClient store = newStore();
        store.read(VAULT_PATH);
        assertThat(requestsTo(REVOKE_PATH)).isEmpty();

        store.close();

        RecordedRequest revoke = onlyRequestTo(REVOKE_PATH);
        assertThat(revoke.method()).isEqualTo("POST");
        assertThat(revoke.header("X-Vault-Token")).isEqualTo(STORE_TOKEN);
        assertThat(revoke.body()).isEmpty();
    }

    @Test
    public void shouldNotCallTheStoreWhenClosedBeforeAnyLogin() {
        stub(REVOKE_PATH, 204, "");

        newStore().close();

        assertThat(requests).isEmpty();
    }

    @Test
    public void shouldNotFailWhenTheStoreRefusesToRevokeTheToken() {
        stubLoginAndRead("{\"data\":{\"password\":\"p\"}}");
        stub(REVOKE_PATH, 403, "{\"errors\":[\"permission denied\"]}");

        OpenBaoClient store = newStore();
        store.read(VAULT_PATH);
        store.close();

        onlyRequestTo(REVOKE_PATH);
    }

    @Test
    public void shouldNotWaitForeverToCloseWhenTheStoreStopsAnswering() {
        stubLoginAndRead("{\"data\":{\"password\":\"p\"}}");
        CountDownLatch release = stubStalled(REVOKE_PATH, 200, "{");

        try {
            OpenBaoClient store = newClient(Duration.ofMillis(500));
            store.read(VAULT_PATH);

            assertTimeoutPreemptively(Duration.ofSeconds(10), store::close);
        }
        finally {
            release.countDown();
        }
    }

    @Test
    public void shouldNotBeUsableOnceClosed() {
        stubLoginAndRead("{\"data\":{\"password\":\"p\"}}");
        stub(REVOKE_PATH, 204, "");

        OpenBaoClient store = newStore();
        store.read(VAULT_PATH);
        store.close();

        assertThatThrownBy(() -> store.read(VAULT_PATH)).isInstanceOf(SecretStoreException.class);
        assertThat(requestsTo(READ_PATH)).hasSize(1);
    }

    /**
     * The answer to a login is not trusted more than any other answer of the store.
     */
    @Test
    public void shouldNotShowATokenFromALoginThatCannotBeSent() {
        stubJson(LOGIN_PATH, "{\"auth\":{\"client_token\":\"s3cret\\nin-token\",\"lease_duration\":3600}}");
        stubJson(READ_PATH, "{\"data\":{\"password\":\"x\"}}");

        assertThatThrownBy(() -> newStore().read(VAULT_PATH))
                .isInstanceOf(SecretStoreException.class)
                .satisfies(OpenBaoClientTest::assertNothingOfTheToken);
        assertThat(requestsTo(READ_PATH)).isEmpty();
    }

    private static void assertNothingOfTheToken(Throwable thrown) {
        for (Throwable t = thrown; t != null; t = t.getCause()) {
            assertThat(t.toString()).doesNotContain("s3cret").doesNotContain("in-token");
        }
    }

    private OpenBaoClient newStore() {
        return new OpenBaoClient(address, AUTH_MOUNT, ROLE, tokenFile);
    }

    private OpenBaoClient newClient(Duration requestTimeout) {
        return new OpenBaoClient(address, AUTH_MOUNT, ROLE, tokenFile, requestTimeout);
    }

    /**
     * Neither the exception nor any of its causes repeats what the store answered.
     */
    private static void assertNothingOfTheAnswer(Throwable thrown) {
        for (Throwable t = thrown; t != null; t = t.getCause()) {
            assertThat(String.valueOf(t.getMessage())).doesNotContain("s3cret-in-the-answer").doesNotContain("rejected token");
            assertThat(t.toString()).doesNotContain("s3cret-in-the-answer");
        }
    }

    private void stubLoginAndRead(String readResponse) {
        stubJson(LOGIN_PATH, LOGIN_RESPONSE);
        stubJson(READ_PATH, readResponse);
    }

    private void stubJson(String path, String body) {
        stub(path, 200, body);
    }

    private void stub(String path, int status, String body) {
        server.createContext(path, exchange -> {
            requests.add(new RecordedRequest(
                    exchange.getRequestMethod(),
                    exchange.getRequestURI().getPath(),
                    new LinkedHashMap<>(exchange.getRequestHeaders()),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            byte[] responseBody = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            // For this server a length of 0 means a body in chunks, and -1 means no body.
            exchange.sendResponseHeaders(status, responseBody.length == 0 ? -1 : responseBody.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(responseBody);
            }
        });
    }

    /**
     * Answers with the status, the headers and the start of a body, then sends nothing more
     * until the returned latch is released.
     */
    private CountDownLatch stubStalled(String path, int status, String startOfBody) {
        CountDownLatch release = new CountDownLatch(1);
        server.createContext(path, exchange -> {
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            // A length of 0 means a body of unknown length, sent in chunks.
            exchange.sendResponseHeaders(status, 0);
            OutputStream out = exchange.getResponseBody();
            out.write(startOfBody.getBytes(StandardCharsets.UTF_8));
            out.flush();
            try {
                release.await();
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            exchange.close();
        });
        return release;
    }

    private List<RecordedRequest> requestsTo(String path) {
        return requests.stream().filter(request -> request.path().equals(path)).toList();
    }

    private RecordedRequest onlyRequestTo(String path) {
        List<RecordedRequest> matches = requestsTo(path);
        assertThat(matches).hasSize(1);
        return matches.get(0);
    }

    private record RecordedRequest(String method, String path, Map<String, List<String>> headers, String body) {

        String header(String name) {
            return headers.entrySet().stream()
                    .filter(header -> header.getKey().equalsIgnoreCase(name))
                    .flatMap(header -> header.getValue().stream())
                    .findFirst()
                    .orElse(null);
        }
    }
}
