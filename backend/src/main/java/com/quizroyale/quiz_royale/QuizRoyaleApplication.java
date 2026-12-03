package com.quizroyale.quiz_royale;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class QuizRoyaleApplication {

	public static void main(String[] args) {
		SpringApplication.run(QuizRoyaleApplication.class, args);
	}

}
