package br.furb.sd.recargas.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import br.furb.sd.recargas.dto.Mensagens.AutorizacaoCancelada;
import br.furb.sd.recargas.dto.Mensagens.CarregadorReservado;
import br.furb.sd.recargas.dto.Mensagens.PagamentoAutorizado;
import br.furb.sd.recargas.dto.Mensagens.PagamentoCapturado;
import br.furb.sd.recargas.dto.Mensagens.PagamentoRecusado;
import br.furb.sd.recargas.dto.Mensagens.ReservaLiberada;
import br.furb.sd.recargas.dto.Mensagens.ReservaRecusada;
import br.furb.sd.recargas.mensageria.Envelope;
import br.furb.sd.recargas.mensageria.LeitorMensagens;
import br.furb.sd.recargas.mensageria.MensagemInvalidaException;
import br.furb.sd.recargas.mensageria.RegistroMensagens;

/** Recebe as respostas dos outros serviços e as entrega ao orquestrador, em UMA transação. */
@Service
public class ProcessadorMensagens {

    private static final Logger log = LoggerFactory.getLogger(ProcessadorMensagens.class);

    private final LeitorMensagens leitor;
    private final RegistroMensagens registro;
    private final SagaRecarga saga;

    public ProcessadorMensagens(LeitorMensagens leitor, RegistroMensagens registro, SagaRecarga saga) {
        this.leitor = leitor;
        this.registro = registro;
        this.saga = saga;
    }

    @Transactional
    public void processar(Envelope envelope) {
        Object payload = switch (envelope.type()) {
            case "CarregadorReservado" -> leitor.lerPayload(envelope, CarregadorReservado.class);
            case "ReservaRecusada" -> leitor.lerPayload(envelope, ReservaRecusada.class);
            case "ReservaLiberada" -> leitor.lerPayload(envelope, ReservaLiberada.class);
            case "PagamentoAutorizado" -> leitor.lerPayload(envelope, PagamentoAutorizado.class);
            case "PagamentoRecusado" -> leitor.lerPayload(envelope, PagamentoRecusado.class);
            case "AutorizacaoCancelada" -> leitor.lerPayload(envelope, AutorizacaoCancelada.class);
            case "PagamentoCapturado" -> leitor.lerPayload(envelope, PagamentoCapturado.class);
            default -> throw new MensagemInvalidaException("Tipo de mensagem desconhecido: " + envelope.type());
        };

        if (!registro.registrarSeNova(envelope.messageId(), envelope.type())) {
            log.info("Mensagem DUPLICADA ignorada: {} {}", envelope.type(), envelope.messageId());
            return;
        }

        switch (payload) {
            case CarregadorReservado m -> saga.carregadorReservado(m);
            case ReservaRecusada m -> saga.reservaRecusada(m);
            case ReservaLiberada m -> saga.reservaLiberada(m);
            case PagamentoAutorizado m -> saga.pagamentoAutorizado(m);
            case PagamentoRecusado m -> saga.pagamentoRecusado(m);
            case AutorizacaoCancelada m -> saga.autorizacaoCancelada(m);
            case PagamentoCapturado m -> saga.pagamentoCapturado(m);
            default -> throw new IllegalStateException("Payload não tratado");
        }
    }
}
