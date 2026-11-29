package com.onetoall;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class OnetoAllApplication {

    public static void main(String[] args) {
        SpringApplication.run(OnetoAllApplication.class, args);
    }
}
