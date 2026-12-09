package br.furb.sd.recargas.mensageria;

import java.time.Instant;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Transactional Outbox: em vez de publicar direto no broker (o que poderia perder a mensagem
 * se o broker estivesse fora ou se a transação falhasse depois), a mensagem é gravada na tabela
 * outbox NA MESMA transação da alteração de negócio. O {@link PublicadorOutbox} a envia depois.
 */
@Service
public class OutboxService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public OutboxService(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public UUID registrar(String destino, String tipo, String correlationId, Object payload) {
        UUID messageId = UUID.randomUUID();
        Envelope envelope = new Envelope(messageId.toString(), correlationId, tipo, 1, Instant.now(),
                mapper.valueToTree(payload));
        try {
            jdbc.update("""
                    INSERT INTO outbox (id, destino, tipo, correlation_id, envelope)
                    VALUES (?, ?, ?, ?, ?)
                    """, messageId, destino, tipo, correlationId, mapper.writeValueAsString(envelope));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Falha ao serializar mensagem " + tipo, e);
        }
        return messageId;
    }
}
