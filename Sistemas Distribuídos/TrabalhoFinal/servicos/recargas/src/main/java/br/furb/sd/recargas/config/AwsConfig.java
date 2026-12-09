package br.furb.sd.recargas.config;

import java.net.URI;
import java.time.Duration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sqs.SqsClient;

/**
 * Clientes AWS apontando para o endpoint configurado (MiniStack localmente).
 * Credenciais vêm das variáveis AWS_ACCESS_KEY_ID / AWS_SECRET_ACCESS_KEY (cadeia padrão do SDK).
 */
@Configuration
public class AwsConfig {

    @Value("${aws.endpoint}")
    private String endpoint;

    @Value("${aws.regiao}")
    private String regiao;

    /** Timeout total generoso porque o consumidor usa long polling de até 10 s. */
    @Bean
    public SqsClient sqsClient() {
        return SqsClient.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.of(regiao))
                .overrideConfiguration(timeouts(Duration.ofSeconds(20)))
                .build();
    }

    @Bean
    public SnsClient snsClient() {
        return SnsClient.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.of(regiao))
                .overrideConfiguration(timeouts(Duration.ofSeconds(5)))
                .build();
    }

    /** S3 com path-style (http://endpoint/bucket/chave), necessário no emulador local. */
    @Bean
    public S3Client s3Client() {
        return S3Client.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.of(regiao))
                .forcePathStyle(true)
                .overrideConfiguration(timeouts(Duration.ofSeconds(5)))
                .build();
    }

    private ClientOverrideConfiguration timeouts(Duration total) {
        return ClientOverrideConfiguration.builder()
                .apiCallTimeout(total)
                .apiCallAttemptTimeout(total)
                .build();
    }
}
