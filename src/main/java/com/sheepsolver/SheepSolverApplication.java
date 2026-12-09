package com.sheepsolver;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class SheepSolverApplication {

    public static void main(String[] args) {
        SpringApplication application = new SpringApplication(SheepSolverApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.run(args);
    }
}
