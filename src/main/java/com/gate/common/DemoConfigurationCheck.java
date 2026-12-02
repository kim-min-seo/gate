package com.gate.common;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.ApplicationArguments;
import org.springframework.core.env.Environment;

@Component
@Profile("demo")
public class DemoConfigurationCheck implements ApplicationRunner {
    private final Environment environment;
    public DemoConfigurationCheck(Environment environment){this.environment=environment;}
    @Override public void run(ApplicationArguments args){
        var client=environment.getProperty("TOSS_CLIENT_KEY","");
        var secret=environment.getProperty("TOSS_SECRET_KEY","");
        var password=environment.getProperty("spring.datasource.password","");
        if(!client.startsWith("test_gck_")||!secret.startsWith("test_gsk_")||client.contains("replace")||secret.contains("replace"))
            throw new IllegalStateException("Demo deployment requires configured test payment keys. Live keys are not allowed.");
        if(password.length()<16||password.contains("replace"))
            throw new IllegalStateException("Demo deployment requires a random database password of at least 16 characters.");
    }
}
