package com.paylink.paylink_backend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@EnableScheduling
@SpringBootApplication
@EnableScheduling
public class PaylinkBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(PaylinkBackendApplication.class, args);
	}

}
