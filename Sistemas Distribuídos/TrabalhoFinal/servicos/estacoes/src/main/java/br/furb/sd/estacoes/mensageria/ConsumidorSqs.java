package br.furb.sd.estacoes.mensageria;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import br.furb.sd.estacoes.service.ProcessadorMensagens;
import jakarta.annotation.PreDestroy;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.sqs.SqsClient;
import software.amazon.awssdk.services.sqs.model.Message;
import software.amazon.awssdk.services.sqs.model.MessageSystemAttributeName;
import software.amazon.awssdk.services.sqs.model.ReceiveMessageResponse;

/**
 * Consumidor da fila de entrada do serviço (long polling no SQS).
 *
 * Garantias:
 * - A mensagem só é removida (DeleteMessage = ack) DEPOIS que a transação local confirmou.
 *   Se o processo morrer antes disso, o SQS a torna visível de novo quando o visibility
 *   timeout expira e outra réplica (ou esta, após reiniciar) a processa (F2).
 * - Em caso de erro, a mensagem não é removida; o visibility timeout é ajustado para gerar
 *   backoff exponencial. Após N recebimentos a redrive policy move a mensagem para a DLQ (F4).
 * - Se o broker cair, o laço captura a exceção, espera com backoff e tenta de novo:
 *   reconexão automática sem reinício manual (R6/F6).
 */
@Component
public class ConsumidorSqs {

    private static final Logger log = LoggerFactory.getLogger(ConsumidorSqs.class);

    private final SqsClient sqs;
    private final LeitorMensagens leitor;
    private final ProcessadorMensagens processador;
    private final String filaUrl;
    private final int lote;
    private volatile boolean ativo = true;
    private Thread thread;

    public ConsumidorSqs(SqsClient sqs, LeitorMensagens leitor, ProcessadorMensagens processador,
                         @Value("${app.fila-entrada-url}") String filaUrl,
                         @Value("${app.consumidor-lote}") int lote) {
        this.sqs = sqs;
        this.leitor = leitor;
        this.processador = processador;
        this.filaUrl = filaUrl;
        this.lote = lote;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void iniciar() {
        thread = new Thread(this::laco, "consumidor-sqs");
        thread.start();
        log.info("Consumidor iniciado na fila {}", filaUrl);
    }

    @PreDestroy
    public void parar() {
        ativo = false;
        if (thread != null) {
            thread.interrupt();
        }
    }

    private void laco() {
        int falhasSeguidas = 0;
        while (ativo) {
            try {
                ReceiveMessageResponse resposta = sqs.receiveMessage(r -> r
                        .queueUrl(filaUrl)
                        .maxNumberOfMessages(lote)
                        .waitTimeSeconds(10)
                        .messageSystemAttributeNames(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT));
                if (falhasSeguidas > 0) {
                    log.info("Conexão com a mensageria restabelecida após {} falhas", falhasSeguidas);
                    falhasSeguidas = 0;
                }
                for (Message mensagem : resposta.messages()) {
                    tratar(mensagem);
                }
            } catch (SdkException e) {
                if (!ativo) {
                    return;
                }
                falhasSeguidas++;
                long espera = Math.min(10_000, 500L << Math.min(falhasSeguidas, 5));
                log.warn("Mensageria indisponível ({}). Nova tentativa em {} ms", e.getClass().getSimpleName(), espera);
                dormir(espera);
            } catch (RuntimeException e) {
                log.error("Erro inesperado no consumidor", e);
                dormir(1000);
            }
        }
    }

    private void tratar(Message mensagem) {
        int recebimentos = Integer.parseInt(mensagem.attributes()
                .getOrDefault(MessageSystemAttributeName.APPROXIMATE_RECEIVE_COUNT, "1"));
        try {
            Envelope envelope = leitor.lerEnvelope(mensagem.body());
            MDC.put("correlationId", envelope.correlationId());
            MDC.put("messageId", envelope.messageId());
            log.info("Recebida {} (recebimento nº {})", envelope.type(), recebimentos);
            processador.processar(envelope);
            sqs.deleteMessage(r -> r.queueUrl(filaUrl).receiptHandle(mensagem.receiptHandle()));
        } catch (MensagemInvalidaException e) {
            log.error("Mensagem INVÁLIDA (recebimento nº {}), não será removida; irá para a DLQ ao atingir o limite: {}",
                    recebimentos, e.getMessage());
            adiar(mensagem, recebimentos);
        } catch (RuntimeException e) {
            log.error("Falha ao processar mensagem (recebimento nº {}): {}", recebimentos, e.toString());
            adiar(mensagem, recebimentos);
        } finally {
            MDC.clear();
        }
    }

    /** Backoff exponencial: a mensagem volta a ficar visível em 2, 4, 8... segundos (máx. 30). */
    private void adiar(Message mensagem, int recebimentos) {
        int segundos = Math.min(30, 1 << Math.min(recebimentos, 5));
        try {
            sqs.changeMessageVisibility(r -> r.queueUrl(filaUrl)
                    .receiptHandle(mensagem.receiptHandle()).visibilityTimeout(segundos));
        } catch (SdkException e) {
            log.warn("Não foi possível ajustar a visibilidade da mensagem: {}", e.getMessage());
        }
    }

    private void dormir(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            ativo = false;
        }
    }
}
