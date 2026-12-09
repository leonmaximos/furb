package br.furb.sd.recargas.mensageria;

import java.time.Instant;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Envelope comum a TODAS as mensagens do sistema (exigência do enunciado).
 * Contrato: contracts/envelope.schema.json
 *
 * @param messageId     identificador único da mensagem; base da deduplicação (R1)
 * @param correlationId identificador da operação de recarga que originou a mensagem
 * @param type          tipo da mensagem (ex.: ReservarCarregador)
 * @param version       versão do contrato do payload
 * @param occurredAt    instante em que o fato/comando foi gerado
 * @param payload       conteúdo específico do tipo
 */
public record Envelope(
        String messageId,
        String correlationId,
        String type,
        Integer version,
        Instant occurredAt,
        JsonNode payload) {
}
