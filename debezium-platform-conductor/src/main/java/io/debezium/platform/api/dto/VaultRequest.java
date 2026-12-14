/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.api.dto;

import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;

/**
 * A vault as a client registers it: a reference to credentials in the external secret store.
 * It carries no secret value.
 *
 * @param name the name a reference uses, as in {@code ${vault::<name>/<key>}}
 * @param description free text
 * @param path where a pipeline reads the credentials in the secret store
 * @param designTimePath where the conductor reads credentials for validation and discovery;
 *            optional, the runtime path is used when it is absent
 * @param items the key names a reference to this vault may use
 */
public record VaultRequest(
        @NotEmpty @Pattern(regexp = VaultRequest.NAME_PATTERN, message = "must contain only lower-case letters, digits and '-', and start and end with a letter or a digit") String name,
        String description,
        @NotBlank String path,
        String designTimePath,
        @NotEmpty List<@NotBlank @Pattern(regexp = VaultRequest.KEY_PATTERN, message = "must not contain a brace or a control character: a reference could not name it") String> items) {

    /**
     * Lower-case letters, digits and dashes, as for a Kubernetes name.
     * <p>
     * A reference is written {@code <name>/<key>} and a vault is configured under
     * {@code debezium.vault.<name>.*}, so a name can hold neither a slash nor a dot. A pipeline
     * pod receives the settings of a vault as environment variables
     * ({@code DEBEZIUM_VAULT_<NAME>_ADDRESS}), where a dash becomes an underscore and case is
     * lost: allowing underscores or capitals would let two names ({@code prod-db} and
     * {@code prod_db}, {@code Kafka} and {@code kafka}) end up as the same variables.
     * </p>
     */
    public static final String NAME_PATTERN = "[a-z0-9]([a-z0-9-]*[a-z0-9])?";

    /**
     * A key is what follows the slash in a reference, up to the closing brace, so it holds no
     * brace. Anything else a secret store accepts in a key name is allowed, a space or a colon
     * included; a line break or another control character is not. The control characters are
     * written as a range, which a client that reads the pattern from the API description
     * understands in any language.
     */
    public static final String KEY_PATTERN = "[^{}\\x00-\\x1F\\x7F]+";
}
