package de.bankdesk.service;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
public class AppConfig {

    /** Uhr als Bean, damit Tests ein festes Datum setzen können. */
    @Bean
    Clock clock() {
        return Clock.systemDefaultZone();
    }
}
