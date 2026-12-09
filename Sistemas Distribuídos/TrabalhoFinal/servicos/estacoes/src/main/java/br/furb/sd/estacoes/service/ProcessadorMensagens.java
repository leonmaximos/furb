package br.furb.sd.estacoes.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import br.furb.sd.estacoes.dto.LiberarReserva;
import br.furb.sd.estacoes.dto.RecargaFinalizada;
import br.furb.sd.estacoes.dto.ReservarCarregador;
import br.furb.sd.estacoes.mensageria.Envelope;
import br.furb.sd.estacoes.mensageria.LeitorMensagens;
import br.furb.sd.estacoes.mensageria.MensagemInvalidaException;
import br.furb.sd.estacoes.mensageria.RegistroMensagens;

/**
 * Ponto único de processamento das mensagens recebidas.
 * UMA transação local engloba: registro do messageId + efeito de negócio + mensagens na outbox.
 */
@Service
public class ProcessadorMensagens {

    private static final Logger log = LoggerFactory.getLogger(ProcessadorMensagens.class);

    private final LeitorMensagens leitor;
    private final RegistroMensagens registro;
    private final ReservaService reservas;

    public ProcessadorMensagens(LeitorMensagens leitor, RegistroMensagens registro, ReservaService reservas) {
        this.leitor = leitor;
        this.registro = registro;
        this.reservas = reservas;
    }

    @Transactional
    public void processar(Envelope envelope) {
        // Valida o payload ANTES de registrar: mensagem inválida não deve ser marcada como processada.
        Object payload = switch (envelope.type()) {
            case "ReservarCarregador" -> leitor.lerPayload(envelope, ReservarCarregador.class);
            case "LiberarReserva" -> leitor.lerPayload(envelope, LiberarReserva.class);
            case "RecargaFinalizada" -> leitor.lerPayload(envelope, RecargaFinalizada.class);
            default -> throw new MensagemInvalidaException("Tipo de mensagem desconhecido: " + envelope.type());
        };

        if (!registro.registrarSeNova(envelope.messageId(), envelope.type())) {
            log.info("Mensagem DUPLICADA ignorada: {} {}", envelope.type(), envelope.messageId());
            return;
        }

        switch (payload) {
            case ReservarCarregador cmd -> reservas.reservar(envelope.correlationId(), cmd);
            case LiberarReserva cmd -> reservas.liberar(envelope.correlationId(), cmd);
            case RecargaFinalizada evento -> reservas.concluir(evento);
            default -> throw new IllegalStateException("Payload não tratado");
        }
    }
}
