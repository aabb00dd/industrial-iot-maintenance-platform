package io.forgewatch;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
public class ForgeWatch {
    public static void main(String[] args) {
        SpringApplication.run(ForgeWatch.class, args);
    }
}
