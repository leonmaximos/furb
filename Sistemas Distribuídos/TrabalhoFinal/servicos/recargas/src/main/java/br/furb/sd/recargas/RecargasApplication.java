package br.furb.sd.recargas;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class RecargasApplication {

    public static void main(String[] args) {
        SpringApplication.run(RecargasApplication.class, args);
    }
}
