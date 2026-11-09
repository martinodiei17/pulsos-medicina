package com.pulsos.medicina;

import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@Profile("!testlocal")
@EnableScheduling
public class ProduccionSchedulingConfig {
}
