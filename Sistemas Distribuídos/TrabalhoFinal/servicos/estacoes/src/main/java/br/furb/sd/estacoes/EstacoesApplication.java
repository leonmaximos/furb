package br.furb.sd.estacoes;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class EstacoesApplication {

    public static void main(String[] args) {
        SpringApplication.run(EstacoesApplication.class, args);
    }
}
