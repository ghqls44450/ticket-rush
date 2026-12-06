package com.ticketrush.requestserver;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@ConfigurationPropertiesScan
@SpringBootApplication
public class RequestServerApplication {

	public static void main(String[] args) {
		SpringApplication.run(RequestServerApplication.class, args);
	}

}
