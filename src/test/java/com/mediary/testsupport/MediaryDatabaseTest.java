package com.mediary.testsupport;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

import java.lang.annotation.Retention;
import java.lang.annotation.Target;

import static java.lang.annotation.ElementType.TYPE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

@Target(TYPE)
@Retention(RUNTIME)
@SpringBootTest(properties = "spring.sql.init.mode=never")
@Import(TestDatabaseConfiguration.class)
@EnabledIfEnvironmentVariable(named = "MEDIARY_TEST_DB_PASSWORD", matches = ".+")
public @interface MediaryDatabaseTest {}
