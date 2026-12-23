package com.example.ticketing.common.config;

import java.time.Clock;
import java.time.Duration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
public class ClockConfig {

    private static final Duration DATABASE_PRECISION = Duration.ofNanos(1_000);

    /**
     * The application's only source of time, which tests can replace. It ticks in microseconds because that is what
     * the database stores: a value therefore stays identical after being saved and read back.
     */
    @Bean
    public Clock clock() {
        return Clock.tick(Clock.systemUTC(), DATABASE_PRECISION);
    }
}
