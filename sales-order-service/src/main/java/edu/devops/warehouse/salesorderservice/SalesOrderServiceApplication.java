package edu.devops.warehouse.salesorderservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(scanBasePackages = "edu.devops.warehouse")
@EnableScheduling
public class SalesOrderServiceApplication {
    public static void main(String[] args) {
        SpringApplication.run(SalesOrderServiceApplication.class, args);
    }
}
