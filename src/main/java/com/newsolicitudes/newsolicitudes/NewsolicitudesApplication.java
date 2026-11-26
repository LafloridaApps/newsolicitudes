package com.newsolicitudes.newsolicitudes;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.web.config.EnableSpringDataWebSupport;
import org.springframework.data.web.config.EnableSpringDataWebSupport.PageSerializationMode;

@EnableSpringDataWebSupport(pageSerializationMode = PageSerializationMode.VIA_DTO)
@org.springframework.scheduling.annotation.EnableScheduling
@SpringBootApplication
public class NewsolicitudesApplication {

	public static void main(String[] args) {
		SpringApplication.run(NewsolicitudesApplication.class, args);
	}

}
