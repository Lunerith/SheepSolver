package com.sheepsolver;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import com.sheepsolver.desktop.SheepDesktopApplication;
import javafx.application.Application;
import java.util.Arrays;
import java.util.Map;

@SpringBootApplication
public class SheepSolverApplication {

    public static void main(String[] args) {
        if (Arrays.asList(args).contains("--cli")) {
            runCommandLine(Arrays.stream(args).filter(arg -> !arg.equals("--cli")).toArray(String[]::new));
        } else {
            Application.launch(SheepDesktopApplication.class, args);
        }
    }

    private static void runCommandLine(String[] args) {
        SpringApplication application = new SpringApplication(SheepSolverApplication.class);
        application.setWebApplicationType(WebApplicationType.NONE);
        application.setDefaultProperties(Map.of("sheep.ui", "cli"));
        application.run(args);
    }
}
