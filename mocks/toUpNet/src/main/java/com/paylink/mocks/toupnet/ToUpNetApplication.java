package com.paylink.mocks.toupnet;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;

@EnableAsync
@SpringBootApplication
public class ToUpNetApplication {

	public static void main(String[] args) {
		SpringApplication.run(ToUpNetApplication.class, args);
	}

}
