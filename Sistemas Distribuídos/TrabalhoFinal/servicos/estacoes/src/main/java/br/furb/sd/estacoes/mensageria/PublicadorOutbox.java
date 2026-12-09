package br.furb.sd.estacoes.mensageria;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import software.amazon.awssdk.services.sns.SnsClient;
import software.amazon.awssdk.services.sqs.SqsClient;

/**
 * Publica periodicamente as mensagens PENDENTES da outbox (polling transacional).
 *
 * - FOR UPDATE SKIP LOCKED: se houver várias réplicas, cada uma pega linhas diferentes,
 *   sem bloquear nem publicar a mesma linha ao mesmo tempo.
 * - A linha só vira PUBLICADA depois que o SQS/SNS confirmou o recebimento (resposta do SDK).
 * - Se o broker estiver fora, nada é marcado e as mensagens continuam no banco (F6).
 * - Pode haver publicação duplicada (ex.: o processo morre após publicar e antes do commit);
 *   por isso todos os consumidores são idempotentes pelo messageId.
 */
@Component
public class PublicadorOutbox {

    private static final Logger log = LoggerFactory.getLogger(PublicadorOutbox.class);
    private static final int LOTE = 50;

    private final JdbcTemplate jdbc;
    private final SqsClient sqs;
    private final SnsClient sns;
    private int falhasSeguidas = 0;
    private long proximaTentativaEm = 0;

    public PublicadorOutbox(JdbcTemplate jdbc, SqsClient sqs, SnsClient sns) {
        this.jdbc = jdbc;
        this.sqs = sqs;
        this.sns = sns;
    }

    @Scheduled(fixedDelayString = "${app.outbox-intervalo-ms}")
    @Transactional
    public void publicarPendentes() {
        if (System.currentTimeMillis() < proximaTentativaEm) {
            return; // backoff após falha de conexão com a mensageria
        }
        List<Map<String, Object>> pendentes = jdbc.queryForList("""
                SELECT id, destino, tipo, envelope FROM outbox
                WHERE status = 'PENDENTE'
                ORDER BY criado_em
                LIMIT ?
                FOR UPDATE SKIP LOCKED
                """, LOTE);

        for (Map<String, Object> linha : pendentes) {
            UUID id = (UUID) linha.get("id");
            String destino = (String) linha.get("destino");
            String tipo = (String) linha.get("tipo");
            try {
                enviar(destino, tipo, (String) linha.get("envelope"));
                jdbc.update("UPDATE outbox SET status = 'PUBLICADA', publicado_em = now() WHERE id = ?", id);
                if (falhasSeguidas > 0) {
                    log.info("Mensageria disponível novamente: retomando publicação da outbox");
                }
                falhasSeguidas = 0;
            } catch (RuntimeException e) {
                falhasSeguidas++;
                long espera = Math.min(10_000, 500L << Math.min(falhasSeguidas, 5));
                proximaTentativaEm = System.currentTimeMillis() + espera;
                jdbc.update("UPDATE outbox SET tentativas = tentativas + 1, ultimo_erro = ? WHERE id = ?",
                        resumir(e.getMessage()), id);
                log.warn("Falha ao publicar {} ({}): {}. Mensagem continua PENDENTE; nova tentativa em {} ms",
                        tipo, id, e.getClass().getSimpleName(), espera);
                return; // mantém a ordem: não tenta as próximas enquanto o broker estiver fora
            }
        }
    }

    private void enviar(String destino, String tipo, String envelope) {
        if (destino.startsWith("arn:aws:sns:")) {
            sns.publish(r -> r.topicArn(destino).message(envelope)
                    .messageAttributes(Map.of("type", software.amazon.awssdk.services.sns.model.MessageAttributeValue
                            .builder().dataType("String").stringValue(tipo).build())));
        } else {
            sqs.sendMessage(r -> r.queueUrl(destino).messageBody(envelope)
                    .messageAttributes(Map.of("type", software.amazon.awssdk.services.sqs.model.MessageAttributeValue
                            .builder().dataType("String").stringValue(tipo).build())));
        }
    }

    private static String resumir(String texto) {
        if (texto == null) {
            return null;
        }
        return texto.length() > 490 ? texto.substring(0, 490) : texto;
    }
}
