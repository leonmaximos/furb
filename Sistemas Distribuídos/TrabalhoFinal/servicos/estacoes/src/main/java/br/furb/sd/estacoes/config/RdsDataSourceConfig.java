package br.furb.sd.estacoes.config;

import java.net.URI;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.AbstractDataSource;

import com.zaxxer.hikari.HikariDataSource;

import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.rds.RdsClient;
import software.amazon.awssdk.services.rds.model.DBInstance;

/**
 * O banco deste serviço é uma instância gerenciada do Amazon RDS (emulada pelo MiniStack).
 * Em vez de fixar host/porta, o endereço é descoberto pela API do RDS (DescribeDBInstances),
 * exatamente como seria feito na AWS real.
 *
 * Se uma nova conexão falhar (ex.: a instância foi recriada e mudou de endereço), o endpoint é
 * redescoberto pela API antes de tentar de novo. O pool (Hikari) descarta as conexões quebradas.
 */
@Configuration
public class RdsDataSourceConfig {

    private static final Logger log = LoggerFactory.getLogger(RdsDataSourceConfig.class);

    @Value("${aws.endpoint}")
    private String endpoint;
    @Value("${aws.regiao}")
    private String regiao;
    @Value("${app.db.instance-id}")
    private String instanceId;
    @Value("${app.db.nome}")
    private String nomeBanco;
    @Value("${app.db.usuario}")
    private String usuario;
    @Value("${app.db.senha}")
    private String senha;

    @Bean
    public DataSource dataSource() {
        HikariDataSource pool = new HikariDataSource();
        pool.setDataSource(new DataSourceRds());
        pool.setMaximumPoolSize(10);
        pool.setConnectionTimeout(10_000);
        return pool;
    }

    /** Fonte de conexões que sabe (re)descobrir o endpoint da instância RDS. */
    private class DataSourceRds extends AbstractDataSource {

        private volatile String url;

        @Override
        public Connection getConnection() throws SQLException {
            if (url == null) {
                url = descobrirJdbcUrl(90);
            }
            try {
                return DriverManager.getConnection(url, usuario, senha);
            } catch (SQLException e) {
                log.warn("Falha ao conectar em {} ({}). Redescobrindo o endpoint pela API do RDS", url, e.getMessage());
                url = descobrirJdbcUrl(5);
                return DriverManager.getConnection(url, usuario, senha);
            }
        }

        @Override
        public Connection getConnection(String u, String s) throws SQLException {
            return getConnection();
        }
    }

    private String descobrirJdbcUrl(int maxTentativas) throws SQLException {
        try (RdsClient rds = RdsClient.builder()
                .endpointOverride(URI.create(endpoint))
                .region(Region.of(regiao))
                .build()) {
            for (int tentativa = 1; tentativa <= maxTentativas; tentativa++) {
                try {
                    DBInstance instancia = rds.describeDBInstances(r -> r.dbInstanceIdentifier(instanceId))
                            .dbInstances().get(0);
                    if ("available".equals(instancia.dbInstanceStatus())) {
                        String novaUrl = "jdbc:postgresql://%s:%d/%s".formatted(
                                instancia.endpoint().address(), instancia.endpoint().port(), nomeBanco);
                        log.info("Banco RDS '{}' descoberto em {}", instanceId, novaUrl);
                        return novaUrl;
                    }
                    log.info("Instância RDS '{}' ainda em '{}'", instanceId, instancia.dbInstanceStatus());
                } catch (Exception e) {
                    log.warn("Aguardando RDS '{}' (tentativa {}): {}", instanceId, tentativa, e.getMessage());
                }
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        throw new SQLException("Instância RDS indisponível: " + instanceId);
    }
}
