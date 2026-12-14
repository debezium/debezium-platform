/*
 * Copyright Debezium Authors.
 *
 * Licensed under the Apache Software License version 2.0, available at http://www.apache.org/licenses/LICENSE-2.0
 */
package io.debezium.platform.api;

import static io.restassured.RestAssured.given;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;

import java.util.Set;

import org.junit.jupiter.api.Test;

import io.debezium.platform.VaultEnabledIamTestProfile;
import io.debezium.platform.config.security.DefaultRoleMappings;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.oidc.server.OidcWiremockTestResource;

/**
 * The settings every vault shares, as a client reads them, with IAM on: whoever may read the
 * vault catalog may read them, nobody else. The profile switches the vault integration on, so the
 * answer carries configured values; {@link VaultResourceIT} covers the defaults.
 */
@QuarkusTest
@TestProfile(VaultEnabledIamTestProfile.class)
@QuarkusTestResource(value = OidcWiremockTestResource.class, restrictToAnnotatedClass = true)
public class VaultSettingsIT {

    private static final String SETTINGS = "api/vaults/settings";

    @Test
    public void shouldReturnTheConfiguredSettingsToAnAdministrator() {
        given()
                .auth().oauth2(tokenFor("alice", DefaultRoleMappings.ADMIN))
                .when().get(SETTINGS)
                .then()
                .statusCode(200)
                .body("enabled", is(true))
                .body("address", is(VaultEnabledIamTestProfile.ADDRESS))
                .body("authRole", is(VaultEnabledIamTestProfile.AUTH_ROLE))
                .body("authMount", is(VaultEnabledIamTestProfile.AUTH_MOUNT))
                .body("audience", is(VaultEnabledIamTestProfile.AUDIENCE));
    }

    /**
     * The volume name and the token lifetime are the platform's own business: a client has no
     * use for them, so they are not part of the answer.
     */
    @Test
    public void shouldNotExposeWhatAClientDoesNotNeed() {
        given()
                .auth().oauth2(tokenFor("alice", DefaultRoleMappings.ADMIN))
                .when().get(SETTINGS)
                .then()
                .statusCode(200)
                .body("$", not(hasKey("volumeName")))
                .body("$", not(hasKey("tokenExpirationSeconds")));
    }

    @Test
    public void shouldLetAnEditorReadThem() {
        given()
                .auth().oauth2(tokenFor("dave", DefaultRoleMappings.EDITOR))
                .when().get(SETTINGS)
                .then()
                .statusCode(200)
                .body("enabled", is(true));
    }

    @Test
    public void shouldRefuseAnOperatorAndAViewer() {
        given()
                .auth().oauth2(tokenFor("carol", DefaultRoleMappings.OPERATOR))
                .when().get(SETTINGS)
                .then()
                .statusCode(403);

        given()
                .auth().oauth2(tokenFor("bob", DefaultRoleMappings.VIEWER))
                .when().get(SETTINGS)
                .then()
                .statusCode(403);
    }

    @Test
    public void shouldRefuseARequestWithoutAToken() {
        given()
                .when().get(SETTINGS)
                .then()
                .statusCode(401);
    }

    private static String tokenFor(String user, String role) {
        return OidcWiremockTestResource.getAccessToken(user, Set.of(role));
    }
}
