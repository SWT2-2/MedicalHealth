package com.neusoft.cloudclinic.auth;

import com.neusoft.cloudclinic.common.security.JwtProperties;
import com.neusoft.cloudclinic.common.security.JwtTokenProvider;
import com.neusoft.cloudclinic.common.security.ServiceTokenProperties;
import com.neusoft.cloudclinic.common.security.ServiceTokenProvider;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.util.FileCopyUtils;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class AuthServiceApplicationTest {

    @Test
    void applicationScansAuthAndCommonJpaPackages() {
        EntityScan entityScan = AuthServiceApplication.class.getAnnotation(EntityScan.class);
        EnableJpaRepositories repositories = AuthServiceApplication.class.getAnnotation(EnableJpaRepositories.class);

        assertThat(entityScan).isNotNull();
        assertThat(entityScan.value())
                .contains("com.neusoft.cloudclinic.auth.domain", "com.neusoft.cloudclinic.common.domain");
        assertThat(repositories).isNotNull();
        assertThat(repositories.value())
                .contains("com.neusoft.cloudclinic.auth.repository", "com.neusoft.cloudclinic.common.repository");
    }

    @Test
    void applicationYamlBindsSecurityProvidersFromCloudclinicPrefixes() throws IOException {
        StandardEnvironment environment = loadApplicationYaml();
        JwtProperties jwtProperties = Binder.get(environment)
                .bind("cloudclinic.jwt", JwtProperties.class)
                .orElseThrow(() -> new AssertionError("cloudclinic.jwt should bind"));
        ServiceTokenProperties serviceTokenProperties = Binder.get(environment)
                .bind("cloudclinic.service-token", ServiceTokenProperties.class)
                .orElseThrow(() -> new AssertionError("cloudclinic.service-token should bind"));

        assertThat(jwtProperties.getIssuer()).isEqualTo("cloudclinic");
        assertThat(jwtProperties.getAccessTokenTtlSeconds()).isEqualTo(1800L);
        assertThat(jwtProperties.getRefreshTokenTtlSeconds()).isEqualTo(604800L);
        assertThat(serviceTokenProperties.getIssuer()).isEqualTo("cloudclinic-service");
        assertThat(serviceTokenProperties.getTtlSeconds()).isEqualTo(300L);
        assertThat(serviceTokenProperties.getAllowedClockSkewSeconds()).isEqualTo(30L);
        assertThatCode(() -> new JwtTokenProvider(jwtProperties)).doesNotThrowAnyException();
        assertThatCode(() -> new ServiceTokenProvider(serviceTokenProperties)).doesNotThrowAnyException();
    }

    @Test
    void applicationYamlAndFlywaySqlKeepFirstDatabaseInitializationContract() throws IOException {
        String applicationYaml = resourceText("application.yml");
        String schemaSql = resourceText("db/migration/V1_0_0__auth_schema.sql");

        assertThat(applicationYaml).contains("createDatabaseIfNotExist=true");
        assertThat(applicationYaml).contains("create-schemas: true");
        assertThat(applicationYaml).contains("schemas: his_auth");
        assertThat(applicationYaml).contains("default-schema: his_auth");
        assertThat(schemaSql).contains("CREATE SCHEMA IF NOT EXISTS his_auth");
        assertThat(schemaSql).contains("USE his_auth");
    }

    @Test
    void authSeedUsesFrontendPharmacyRoleContract() throws IOException {
        String seedSql = resourceText("db/migration/V1_1_0__auth_seed_demo.sql");

        assertThat(seedSql).contains("('PHARMACY', '药房人员', '药房角色'");
        assertThat(seedSql).contains("('PHARMACY', 'menu.pharmacy'");
        assertThat(seedSql).contains("'pharmacy_demo'");
        assertThat(seedSql).contains("'ACTIVE', 'PHARMACY'");
        assertThat(seedSql).contains("SELECT id, 'PHARMACY' FROM user_account WHERE account_id = 100004");
        assertThat(seedSql).doesNotContain("PHARMACIST");
    }

    @Test
    void authSeedSeparatesExaminationAndLabDoctorRoleContracts() throws IOException {
        String seedSql = resourceText("db/migration/V1_1_0__auth_seed_demo.sql");
        String acceptanceSql = resourceText("db/migration/V1_3_0__auth_demo_acceptance_contract.sql");

        assertThat(seedSql).contains("('EXAM_DOCTOR', '检查医生', '影像和医技检查角色'");
        assertThat(seedSql).contains("('LAB_DOCTOR', '检验医生', '取样化验检验角色'");
        assertThat(seedSql).contains("('EXAM_DOCTOR', 'menu.medical-tech'");
        assertThat(seedSql).contains("('LAB_DOCTOR', 'menu.medical-tech'");
        assertThat(seedSql).contains("'exam_doctor_demo'");
        assertThat(seedSql).contains("'lab_doctor_demo'");
        assertThat(seedSql).contains("SELECT id, 'EXAM_DOCTOR' FROM user_account WHERE account_id = 100005");
        assertThat(seedSql).contains("SELECT id, 'LAB_DOCTOR' FROM user_account WHERE account_id = 100006");
        assertThat(acceptanceSql).contains("'exam_doctor_demo'", "'lab_doctor_demo'");
    }

    @Test
    void authSeedProvidesCashierAndTreatmentDemoLoginContracts() throws IOException {
        String seedSql = resourceText("db/migration/V1_1_0__auth_seed_demo.sql");
        String demoSql = resourceText("db/migration/V1_4_0__auth_cashier_treatment_demo_accounts.sql");

        assertThat(seedSql).contains("('CASHIER', '收费员', '收费结算角色'");
        assertThat(seedSql).contains("('TREATMENT', '处置', '治疗处置角色'");
        assertThat(demoSql).contains("'CASHIER' AS role_code, 'menu.cashier' AS permission_code");
        assertThat(demoSql).contains("UNION ALL SELECT 'TREATMENT', 'menu.treatment'");
        assertThat(demoSql).contains("'cashier_demo'");
        assertThat(demoSql).contains("'treatment_demo'");
        assertThat(demoSql).contains("'ACTIVE', 'CASHIER'");
        assertThat(demoSql).contains("'ACTIVE', 'TREATMENT'");
        assertThat(demoSql).contains("SELECT id, 'CASHIER'");
        assertThat(demoSql).contains("SELECT id, 'TREATMENT'");
    }

    private StandardEnvironment loadApplicationYaml() throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        List<PropertySource<?>> propertySources = new YamlPropertySourceLoader()
                .load("auth-service", new ClassPathResource("application.yml"));
        for (PropertySource<?> propertySource : propertySources) {
            environment.getPropertySources().addFirst(propertySource);
        }
        return environment;
    }

    private String resourceText(String path) throws IOException {
        try (InputStreamReader reader = new InputStreamReader(
                new ClassPathResource(path).getInputStream(), StandardCharsets.UTF_8)) {
            return FileCopyUtils.copyToString(reader);
        }
    }
}
