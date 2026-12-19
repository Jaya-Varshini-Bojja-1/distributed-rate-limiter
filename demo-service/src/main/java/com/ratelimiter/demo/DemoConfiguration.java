package com.ratelimiter.demo;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DemoConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
