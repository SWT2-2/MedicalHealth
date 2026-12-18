package com.neusoft.cloudclinic.common.cache;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RedisCacheContractTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void buildsStableCacheKeys() {
        assertThat(RedisCacheKeys.authCaptcha("captcha-123"))
                .isEqualTo("cloudclinic:auth:captcha:captcha-123");
        assertThat(RedisCacheKeys.authAccountVersion(42L))
                .isEqualTo("cloudclinic:auth:account-version:42");
        assertThat(RedisCacheKeys.authRolePermissions("ADMIN"))
                .isEqualTo("cloudclinic:auth:role-perms:ADMIN");
        assertThat(RedisCacheKeys.catalogDepartments("ALL"))
                .isEqualTo("cloudclinic:catalog:departments:ALL");
        assertThat(RedisCacheKeys.catalogDepartments("ENABLED"))
                .isEqualTo("cloudclinic:catalog:departments:ENABLED");
        assertThat(RedisCacheKeys.catalogDepartments("DISABLED"))
                .isEqualTo("cloudclinic:catalog:departments:DISABLED");
        assertThat(RedisCacheKeys.catalogMedicine(7L))
                .isEqualTo("cloudclinic:catalog:medicine:7");
        assertThat(RedisCacheKeys.catalogMedicalItem(9L))
                .isEqualTo("cloudclinic:catalog:medical-item:9");
    }

    @Test
    void serializesAndDeserializesSnapshot() throws Exception {
        Set<String> roles = new LinkedHashSet<>(List.of("DOCTOR", "ADMIN"));
        AccountAuthCacheSnapshot snapshot = new AccountAuthCacheSnapshot(
                1001L, "ACTIVE", "default", roles, 3L, 8L);

        String json = objectMapper.writeValueAsString(snapshot);

        assertThat(json)
                .contains("\"accountId\":1001")
                .contains("\"accountStatus\":\"ACTIVE\"")
                .contains("\"tenant\":\"default\"")
                .contains("\"roles\":[\"DOCTOR\",\"ADMIN\"]")
                .contains("\"tokenVersion\":3")
                .contains("\"permissionsVersion\":8");
        assertThat(objectMapper.readValue(json, AccountAuthCacheSnapshot.class)).isEqualTo(snapshot);
    }

    @Test
    void ignoresUnknownFieldsWhenDeserializingSnapshot() throws Exception {
        String json = """
                {
                  "accountId": 2002,
                  "accountStatus": "ACTIVE",
                  "tenant": "default",
                  "roles": ["NURSE"],
                  "tokenVersion": 5,
                  "permissionsVersion": 11,
                  "legacyField": "ignored",
                  "nested": {"unexpected": true}
                }
                """;

        AccountAuthCacheSnapshot snapshot =
                objectMapper.readValue(json, AccountAuthCacheSnapshot.class);

        assertThat(snapshot).isEqualTo(new AccountAuthCacheSnapshot(
                2002L, "ACTIVE", "default", Set.of("NURSE"), 5L, 11L));
    }
}
