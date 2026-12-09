package br.furb.sd.recargas.mensageria;

import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

/** Converte o corpo da mensagem SQS em {@link Envelope} e o payload em DTO validado. */
@Component
public class LeitorMensagens {

    private final ObjectMapper mapper;
    private final Validator validator;

    public LeitorMensagens(ObjectMapper mapper, Validator validator) {
        this.mapper = mapper;
        this.validator = validator;
    }

    public Envelope lerEnvelope(String corpo) {
        Envelope envelope;
        try {
            envelope = mapper.readValue(corpo, Envelope.class);
        } catch (JsonProcessingException e) {
            throw new MensagemInvalidaException("JSON inválido: " + e.getOriginalMessage(), e);
        }
        if (envelope.messageId() == null || envelope.messageId().isBlank()
                || envelope.correlationId() == null || envelope.type() == null
                || envelope.version() == null || envelope.occurredAt() == null || envelope.payload() == null) {
            throw new MensagemInvalidaException("Envelope incompleto: messageId, correlationId, type, "
                    + "version, occurredAt e payload são obrigatórios");
        }
        return envelope;
    }

    /** Converte o payload no DTO do tipo e aplica as validações (Bean Validation) do contrato. */
    public <T> T lerPayload(Envelope envelope, Class<T> tipo) {
        if (envelope.version() != 1) {
            throw new MensagemInvalidaException("Versão não suportada de " + envelope.type() + ": " + envelope.version());
        }
        T payload;
        try {
            payload = mapper.treeToValue(envelope.payload(), tipo);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new MensagemInvalidaException("Payload inválido para " + envelope.type() + ": " + e.getMessage(), e);
        }
        Set<ConstraintViolation<T>> violacoes = validator.validate(payload);
        if (!violacoes.isEmpty()) {
            String detalhes = violacoes.stream()
                    .map(v -> v.getPropertyPath() + " " + v.getMessage())
                    .collect(Collectors.joining(", "));
            throw new MensagemInvalidaException("Payload inválido para " + envelope.type() + ": " + detalhes);
        }
        return payload;
    }
}
