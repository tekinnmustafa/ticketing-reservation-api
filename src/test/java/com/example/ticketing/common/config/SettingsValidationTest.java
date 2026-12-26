package com.example.ticketing.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ticketing.common.security.JwtProperties;
import com.example.ticketing.idempotency.IdempotencyProperties;
import com.example.ticketing.reservation.ReservationProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.validation.BindValidationException;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Wrong settings do not cause errors, only wrong or unsafe behaviour, so they have to be noticed at the start. */
class SettingsValidationTest {

    private final ApplicationContextRunner application = new ApplicationContextRunner()
            .withInitializer(new ConfigDataApplicationContextInitializer())
            .withUserConfiguration(Settings.class);

    @Test
    void acceptsTheDefaults() {
        application.run(context -> assertThat(context).hasNotFailed());
    }

    @Test
    void refusesToStartWithAnEmptySecret() {
        application
                .withPropertyValues("app.security.jwt.secret=")
                .run(context -> assertThat(context).getFailure().hasRootCauseInstanceOf(BindValidationException.class));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "app.security.jwt.access-token-ttl",
                "app.security.jwt.refresh-token-ttl",
                "app.reservation.pending-ttl",
                "app.reservation.expiry-check-interval",
                "app.idempotency.ttl",
                "app.cleanup-interval",
            })
    void refusesToStartWithoutAPositiveLifetime(String property) {
        for (String value : new String[] {"0s", "-1m"}) {
            application
                    .withPropertyValues(property + "=" + value)
                    .run(context -> assertThat(context)
                            .getFailure()
                            .hasRootCauseInstanceOf(BindValidationException.class));
        }
    }

    @EnableConfigurationProperties({
        JwtProperties.class,
        ReservationProperties.class,
        IdempotencyProperties.class,
        CleanupProperties.class
    })
    static class Settings {}
}
