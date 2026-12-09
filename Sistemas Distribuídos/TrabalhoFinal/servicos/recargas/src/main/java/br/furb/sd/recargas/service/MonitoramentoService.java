package br.furb.sd.recargas.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import br.furb.sd.recargas.entity.EventoRecarga;
import br.furb.sd.recargas.repository.EventoRecargaRepository;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.QueueAttributeName;

/**
 * Coleta dados REAIS para o painel de monitoramento: banco local, atributos das filas SQS,
 * health checks e consultas somente leitura aos outros serviços. Nada é pré-calculado:
 * se um componente não responde, ele aparece como indisponível.
 *
 * Observação: estas chamadas HTTP síncronas existem apenas para a interface (leitura).
 * O fluxo de negócio entre os serviços é 100% assíncrono, via mensageria.
 */
@Service
public class MonitoramentoService {

    private final JdbcTemplate jdbc;
    private final EventoRecargaRepository eventos;
    private final SqsClient sqs;
    private final RestClient http;
    private final Map<String, String> filas = new LinkedHashMap<>();
    private final String estacoesUrl;
    private final String pagamentosUrl;
    private final String gatewayUrl;
    private final String awsEndpoint;

    public MonitoramentoService(JdbcTemplate jdbc, EventoRecargaRepository eventos, SqsClient sqs,
                                @Value("${app.fila-entrada-url}") String filaRecargas,
                                @Value("${app.fila-estacoes-url}") String filaEstacoes,
                                @Value("${app.fila-pagamentos-url}") String filaPagamentos,
                                @Value("${app.estacoes-url}") String estacoesUrl,
                                @Value("${app.pagamentos-url}") String pagamentosUrl,
                                @Value("${app.gateway-url}") String gatewayUrl,
                                @Value("${aws.endpoint}") String awsEndpoint) {
        this.jdbc = jdbc;
        this.eventos = eventos;
        this.sqs = sqs;
        this.estacoesUrl = estacoesUrl;
        this.pagamentosUrl = pagamentosUrl;
        this.gatewayUrl = gatewayUrl;
        this.awsEndpoint = awsEndpoint;
        for (String url : List.of(filaRecargas, filaEstacoes, filaPagamentos)) {
            filas.put(url.substring(url.lastIndexOf('/') + 1), url);
            filas.put(url.substring(url.lastIndexOf('/') + 1) + "-dlq", url + "-dlq");
        }
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofMillis(800));
        fabrica.setReadTimeout(Duration.ofMillis(2500));
        this.http = RestClient.builder().requestFactory(fabrica).build();
    }

    public Map<String, Object> coletar() {
        Map<String, Object> dados = new LinkedHashMap<>();
        dados.put("coletadoEm", Instant.now());
        dados.put("servicos", saudeDosServicos());
        dados.put("recargas", recargasLocais());
        dados.put("filas", atributosDasFilas());
        dados.put("estacoes", consultar(estacoesUrl + "/api/monitoramento"));
        dados.put("pagamentos", consultar(pagamentosUrl + "/api/resumo"));
        dados.put("eventosRecentes", eventos.findAllByOrderByIdDesc(PageRequest.of(0, 40)).stream()
                .map(e -> Map.of("recargaId", e.getRecargaId(), "tipo", e.getTipo(), "status", e.getStatus(),
                        "descricao", e.getDescricao(), "criadoEm", e.getCriadoEm()))
                .toList());
        return dados;
    }

    public Object estacoes() {
        return consultar(estacoesUrl + "/api/estacoes");
    }

    private Map<String, Object> recargasLocais() {
        Map<String, Object> r = new LinkedHashMap<>();
        Map<String, Long> porStatus = new LinkedHashMap<>();
        jdbc.query("SELECT status, count(*) AS n FROM recarga GROUP BY status ORDER BY status",
                rs -> {
                    porStatus.put(rs.getString("status"), rs.getLong("n"));
                });
        r.put("total", porStatus.values().stream().mapToLong(Long::longValue).sum());
        r.put("porStatus", porStatus);
        r.put("compensacoesEnviadas", eventos.countByTipo(EventoRecarga.COMPENSACAO));
        r.put("compensacoesConfirmadas", eventos.countByTipo(EventoRecarga.COMPENSACAO_CONFIRMADA));
        r.put("respostasTardias", eventos.countByTipo(EventoRecarga.RESPOSTA_TARDIA));
        r.put("outboxPendentes", jdbc.queryForObject("SELECT count(*) FROM outbox WHERE status = 'PENDENTE'", Long.class));
        r.put("outboxPublicadas", jdbc.queryForObject("SELECT count(*) FROM outbox WHERE status = 'PUBLICADA'", Long.class));
        r.put("mensagensProcessadas", jdbc.queryForObject("SELECT count(*) FROM mensagem_processada", Long.class));
        return r;
    }

    private List<Map<String, Object>> atributosDasFilas() {
        List<Map<String, Object>> lista = new ArrayList<>();
        for (var fila : filas.entrySet()) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("nome", fila.getKey());
            try {
                Map<QueueAttributeName, String> attrs = sqs.getQueueAttributes(r -> r.queueUrl(fila.getValue())
                        .attributeNames(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES,
                                QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE)).attributes();
                f.put("disponivel", true);
                f.put("visiveis", Long.parseLong(attrs.getOrDefault(QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES, "0")));
                f.put("emProcessamento", Long.parseLong(attrs.getOrDefault(
                        QueueAttributeName.APPROXIMATE_NUMBER_OF_MESSAGES_NOT_VISIBLE, "0")));
            } catch (SdkException e) {
                f.put("disponivel", false);
                f.put("erro", e.getClass().getSimpleName());
            }
            lista.add(f);
        }
        return lista;
    }

    private Map<String, Object> saudeDosServicos() {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("recargas", Map.of("disponivel", true));
        s.put("estacoes", saude(estacoesUrl + "/actuator/health"));
        s.put("pagamentos", saude(pagamentosUrl + "/health"));
        s.put("gateway-pagamentos (simulado)", saude(gatewayUrl + "/health"));
        s.put("ministack (SQS/SNS/S3/RDS)", saude(awsEndpoint + "/_ministack/health"));
        return s;
    }

    private Map<String, Object> saude(String url) {
        try {
            http.get().uri(url).retrieve().toBodilessEntity();
            return Map.of("disponivel", true);
        } catch (Exception e) {
            return Map.of("disponivel", false, "erro", e.getClass().getSimpleName());
        }
    }

    private Object consultar(String url) {
        try {
            return http.get().uri(url).retrieve().body(Object.class);
        } catch (Exception e) {
            return Map.of("disponivel", false, "erro", e.getClass().getSimpleName());
        }
    }
}
