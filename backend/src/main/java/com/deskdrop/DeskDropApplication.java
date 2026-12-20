package com.deskdrop;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.mongodb.config.EnableMongoAuditing;

@SpringBootApplication
@EnableMongoAuditing
public class DeskDropApplication {
    public static void main(String[] args) {
        SpringApplication.run(DeskDropApplication.class, args);
    }
}
