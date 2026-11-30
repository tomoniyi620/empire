package com.empire.investments;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@SpringBootApplication
@EnableAsync
public class EmpireInvestmentsApplication {
    public static void main(String[] args) {
        SpringApplication.run(EmpireInvestmentsApplication.class, args);
    }
}
