/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.domain.vault;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class VaultReferenceParserTest {

    @Test
    void shouldFindAReferenceThatIsTheWholeValue() {
        assertThat(VaultReferenceParser.parse("${vault::ecommerce/password}"))
                .containsExactly(new VaultKey("ecommerce", "password"));
    }

    @Test
    void shouldFindReferencesInsideALongerValue() {
        String jaas = "org.apache.kafka.common.security.plain.PlainLoginModule required "
                + "username=\"${vault::kafka/username}\" password=\"${vault::kafka/password}\";";

        assertThat(VaultReferenceParser.parse(jaas))
                .containsExactly(new VaultKey("kafka", "username"), new VaultKey("kafka", "password"));
    }

    @Test
    void shouldEndTheVaultNameAtTheFirstSlash() {
        assertThat(VaultReferenceParser.parse("${vault::kafka/sasl/password}"))
                .containsExactly(new VaultKey("kafka", "sasl/password"));
    }

    @Test
    void shouldFindNothingInALiteralValue() {
        assertThat(VaultReferenceParser.parse("postgres")).isEmpty();
        assertThat(VaultReferenceParser.parse("${env::PASSWORD}")).isEmpty();
        assertThat(VaultReferenceParser.parse((String) null)).isEmpty();
    }

    @Test
    void shouldWalkNestedMapsAndListsAndSkipOtherTypes() {
        Map<String, Object> config = new HashMap<>();
        config.put("hostname", "db.example.com");
        config.put("port", 5432);
        config.put("ssl", true);
        config.put("nothing", null);
        config.put("username", "${vault::ecommerce/username}");
        config.put("nested", Map.of("password", "${vault::ecommerce/password}"));
        config.put("list", List.of("plain", "${vault::kafka/password}"));

        assertThat(VaultReferenceParser.parse(config)).containsExactlyInAnyOrder(
                new VaultKey("ecommerce", "username"),
                new VaultKey("ecommerce", "password"),
                new VaultKey("kafka", "password"));
    }

    @Test
    void shouldReportEachReferenceOnce() {
        assertThat(VaultReferenceParser.parse(Map.of(
                "a", "${vault::ecommerce/password}",
                "b", "${vault::ecommerce/password}")))
                .containsExactly(new VaultKey("ecommerce", "password"));
    }

    @Test
    void shouldWriteAReferenceBackAsAnExpression() {
        assertThat(new VaultKey("ecommerce", "password").expression()).isEqualTo("${vault::ecommerce/password}");
    }

    /**
     * Debezium Server keeps an expression whose dollar sign is escaped as text. It is not a
     * reference here either: it binds nothing and is not reported as a mistake.
     */
    @Test
    void shouldLeaveAnEscapedExpressionAlone() {
        assertThat(VaultReferenceParser.parse("\\${vault::ecommerce/password}")).isEmpty();
        assertThat(VaultReferenceParser.parse("say \\${vault::ecommerce/password} aloud")).isEmpty();
        assertThat(VaultReferenceParser.malformed(Map.of("a", "\\${vault::ecommerce/password}", "b", "\\${vault::broken"))).isEmpty();
    }

    /**
     * Two backslashes are an escaped backslash, and the expression after them is live.
     */
    @Test
    void shouldCountTheBackslashesBeforeTheDollarSign() {
        assertThat(VaultReferenceParser.parse("\\\\${vault::ecommerce/password}"))
                .containsExactly(new VaultKey("ecommerce", "password"));
        assertThat(VaultReferenceParser.parse("\\\\\\${vault::ecommerce/password}")).isEmpty();
    }

    @Test
    void shouldReportAnExpressionThatStartsAReferenceAndDoesNotFinishIt() {
        assertThat(VaultReferenceParser.malformed(Map.of("password", "${vault::ecommerce/password")))
                .containsExactly("${vault::ecommerce/password");
        assertThat(VaultReferenceParser.malformed(Map.of("password", "${vault::ecommerce/}")))
                .containsExactly("${vault::ecommerce/}");
        assertThat(VaultReferenceParser.malformed(Map.of("password", "${vault::no-key}")))
                .containsExactly("${vault::no-key}");
        assertThat(VaultReferenceParser.malformed(Map.of("password", "${vault::}")))
                .containsExactly("${vault::}");
    }

    @Test
    void shouldReportTheMistakeAndKeepTheReferencesAroundIt() {
        Map<String, Object> config = Map.of("jaas", "username=\"${vault::kafka/username}\" password=\"${vault::kafka\";");

        assertThat(VaultReferenceParser.parse(config)).containsExactly(new VaultKey("kafka", "username"));
        assertThat(VaultReferenceParser.malformed(config)).hasSize(1).first().asString().startsWith("${vault::kafka\"");
    }

    @Test
    void shouldReportNothingForCompleteReferencesAndOtherExpressions() {
        assertThat(VaultReferenceParser.malformed(Map.of(
                "a", "${vault::ecommerce/password}",
                "b", "${env::PASSWORD}",
                "c", "plain"))).isEmpty();
    }

    @Test
    void shouldCutALongMistakeShort() {
        String value = "${vault::" + "x".repeat(500);

        assertThat(VaultReferenceParser.malformed(Map.of("a", value))).hasSize(1).first().asString().hasSize(60);
    }

    private static final Map<VaultKey, String> VALUES = Map.of(
            new VaultKey("kafka", "username"), "dbz",
            new VaultKey("kafka", "password"), "s3cret");

    @Test
    void shouldPutTheValueInPlaceOfAReferenceThatIsTheWholeValue() {
        assertThat(VaultReferenceParser.substitute(Map.of("password", "${vault::kafka/password}"), VALUES::get))
                .containsExactly(Map.entry("password", "s3cret"));
    }

    @Test
    void shouldPutTheValuesInsideALongerValue() {
        String jaas = "required username=\"${vault::kafka/username}\" password=\"${vault::kafka/password}\";";

        assertThat(VaultReferenceParser.substitute(Map.of("jaas", jaas), VALUES::get))
                .containsExactly(Map.entry("jaas", "required username=\"dbz\" password=\"s3cret\";"));
    }

    @Test
    void shouldLeaveAnEscapedExpressionAndAnUnfinishedOneAsTheyAreWritten() {
        Map<String, Object> config = new HashMap<>();
        config.put("escaped", "\\${vault::kafka/password}");
        config.put("unfinished", "${vault::kafka/password");
        config.put("mixed", "\\${vault::kafka/username} and ${vault::kafka/password}");

        assertThat(VaultReferenceParser.substitute(config, VALUES::get))
                .containsEntry("escaped", "\\${vault::kafka/password}")
                .containsEntry("unfinished", "${vault::kafka/password")
                .containsEntry("mixed", "\\${vault::kafka/username} and s3cret");
    }

    @Test
    void shouldPutTheValuesInNestedMapsAndListsAndKeepWhatIsNotText() {
        Map<String, Object> config = new HashMap<>();
        config.put("port", 5432);
        config.put("ssl", true);
        config.put("nothing", null);
        config.put("nested", Map.of("password", "${vault::kafka/password}"));
        config.put("list", List.of("${vault::kafka/username}", 7));

        Map<String, Object> resolved = VaultReferenceParser.substitute(config, VALUES::get);

        assertThat(resolved)
                .containsEntry("port", 5432)
                .containsEntry("ssl", true)
                .containsEntry("nothing", null)
                .containsEntry("nested", Map.of("password", "s3cret"))
                .containsEntry("list", List.of("dbz", 7));
    }

    @Test
    void shouldNotChangeTheConfigurationItIsGiven() {
        Map<String, Object> nested = new HashMap<>(Map.of("password", "${vault::kafka/password}"));
        Map<String, Object> config = new HashMap<>(Map.of("nested", nested));

        VaultReferenceParser.substitute(config, VALUES::get);

        assertThat(nested).containsEntry("password", "${vault::kafka/password}");
    }

    @Test
    void shouldNotReadAValueAsAnExpression() {
        // A value that looks like a reference is text once it is in place.
        Map<VaultKey, String> values = Map.of(new VaultKey("a", "k"), "${vault::kafka/password}");

        assertThat(VaultReferenceParser.substitute(Map.of("x", "${vault::a/k}!"), values::get))
                .containsExactly(Map.entry("x", "${vault::kafka/password}!"));
    }
}
