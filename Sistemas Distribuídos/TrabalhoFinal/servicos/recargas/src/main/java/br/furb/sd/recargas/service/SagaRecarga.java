package br.furb.sd.recargas.service;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import br.furb.sd.recargas.dto.Mensagens.AutorizacaoCancelada;
import br.furb.sd.recargas.dto.Mensagens.AutorizarPagamento;
import br.furb.sd.recargas.dto.Mensagens.CancelarAutorizacao;
import br.furb.sd.recargas.dto.Mensagens.CarregadorReservado;
import br.furb.sd.recargas.dto.Mensagens.LiberarReserva;
import br.furb.sd.recargas.dto.Mensagens.PagamentoAutorizado;
import br.furb.sd.recargas.dto.Mensagens.PagamentoCapturado;
import br.furb.sd.recargas.dto.Mensagens.PagamentoRecusado;
import br.furb.sd.recargas.dto.Mensagens.ReservaLiberada;
import br.furb.sd.recargas.dto.Mensagens.ReservaRecusada;
import br.furb.sd.recargas.entity.EventoRecarga;
import br.furb.sd.recargas.entity.Recarga;
import br.furb.sd.recargas.entity.StatusRecarga;
import br.furb.sd.recargas.mensageria.OutboxService;
import br.furb.sd.recargas.repository.EventoRecargaRepository;
import br.furb.sd.recargas.repository.RecargaRepository;

/**
 * ORQUESTRADOR da Saga de recarga.
 *
 * Passos:  1) ReservarCarregador (Estações)  2) AutorizarPagamento (Pagamentos)  => CONFIRMADA
 * Compensações (comandos explícitos, idempotentes):
 *   - LiberarReserva       desfaz o passo 1 (devolve carregador e potência)
 *   - CancelarAutorizacao  desfaz o passo 2 (cancela a pré-autorização no gateway)
 *
 * Cada resposta é tratada com a recarga bloqueada (FOR UPDATE). Respostas que chegam depois de a
 * operação estar em estado final (tardias, duplicadas de negócio ou fora de ordem) NUNCA reativam
 * a operação; se trouxerem um efeito indevido (reserva ou autorização), ele é compensado.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class SagaRecarga {

    private static final Logger log = LoggerFactory.getLogger(SagaRecarga.class);

    private final RecargaRepository recargas;
    private final EventoRecargaRepository eventos;
    private final OutboxService outbox;
    private final ComprovanteService comprovantes;
    private final String filaEstacoes;
    private final String filaPagamentos;
    private final int prazoReservaSegundos;
    private final int prazoPagamentoSegundos;

    public SagaRecarga(RecargaRepository recargas, EventoRecargaRepository eventos, OutboxService outbox,
                       ComprovanteService comprovantes,
                       @Value("${app.fila-estacoes-url}") String filaEstacoes,
                       @Value("${app.fila-pagamentos-url}") String filaPagamentos,
                       @Value("${app.prazo-reserva-segundos}") int prazoReservaSegundos,
                       @Value("${app.prazo-pagamento-segundos}") int prazoPagamentoSegundos) {
        this.recargas = recargas;
        this.eventos = eventos;
        this.outbox = outbox;
        this.comprovantes = comprovantes;
        this.filaEstacoes = filaEstacoes;
        this.filaPagamentos = filaPagamentos;
        this.prazoReservaSegundos = prazoReservaSegundos;
        this.prazoPagamentoSegundos = prazoPagamentoSegundos;
    }

    // ------------------------------------------------------------------ passo 1: reserva

    public void carregadorReservado(CarregadorReservado msg) {
        Recarga r = carregar(msg.operacaoId()).orElse(null);
        if (r == null) {
            return;
        }
        if (r.getStatus() == StatusRecarga.AGUARDANDO_RESERVA) {
            var valorAutorizacao = SimuladorEnergia.valor(r.getEnergiaSolicitadaKwh(), msg.precoKwh());
            r.registrarReserva(msg.reservaId(), msg.carregadorId(), msg.codigoCarregador(),
                    msg.potenciaAlocadaKw(), msg.precoKwh(), valorAutorizacao);
            transicionar(r, StatusRecarga.AGUARDANDO_PAGAMENTO, null, "Carregador " + msg.codigoCarregador()
                    + " reservado com " + msg.potenciaAlocadaKw() + " kW; solicitando pré-autorização de R$ " + valorAutorizacao
                    + " (prazo do pagamento: " + prazoPagamentoSegundos + " s)");
            // Timeout da etapa de pagamento: a dependência externa pode ser lenta (F7).
            r.definirPrazo(Instant.now().plusSeconds(prazoPagamentoSegundos));
            outbox.registrar(filaPagamentos, "AutorizarPagamento", r.getId().toString(),
                    new AutorizarPagamento(r.getId().toString(), r.getClienteId(), valorAutorizacao));
        } else if (r.getStatus().isTerminal()) {
            // Reserva chegou depois de a operação expirar/cancelar: desfaz o efeito tardio.
            registrar(r, EventoRecarga.RESPOSTA_TARDIA, "CarregadorReservado chegou com a operação " + r.getStatus());
            solicitarLiberacaoReserva(r, "Reserva tardia para operação " + r.getStatus());
        } else {
            log.info("CarregadorReservado ignorado: recarga {} já está em {}", r.getId(), r.getStatus());
        }
    }

    public void reservaRecusada(ReservaRecusada msg) {
        Recarga r = carregar(msg.operacaoId()).orElse(null);
        if (r == null) {
            return;
        }
        if (r.getStatus() == StatusRecarga.AGUARDANDO_RESERVA) {
            // Rejeição de negócio no PRIMEIRO passo: não há nada a compensar.
            transicionar(r, StatusRecarga.RECUSADA, msg.motivo(), "Reserva recusada: " + msg.motivo());
        } else {
            log.info("ReservaRecusada ignorada: recarga {} está em {}", r.getId(), r.getStatus());
        }
    }

    // ------------------------------------------------------------------ passo 2: pagamento

    public void pagamentoAutorizado(PagamentoAutorizado msg) {
        Recarga r = carregar(msg.operacaoId()).orElse(null);
        if (r == null) {
            return;
        }
        if (r.getStatus() == StatusRecarga.AGUARDANDO_PAGAMENTO) {
            r.registrarAutorizacao(msg.autorizacaoId());
            transicionar(r, StatusRecarga.CONFIRMADA, null,
                    "Pagamento pré-autorizado (" + msg.autorizacaoId() + "). Recarga confirmada");
        } else if (r.getStatus().isTerminal()) {
            // F7: a autorização chegou DEPOIS da expiração. A operação continua EXPIRADA e o
            // dinheiro reservado no gateway é devolvido por compensação.
            registrar(r, EventoRecarga.RESPOSTA_TARDIA, "PagamentoAutorizado (" + msg.autorizacaoId()
                    + ") chegou com a operação " + r.getStatus() + "; compensando");
            solicitarCancelamentoAutorizacao(r, "Autorização tardia para operação " + r.getStatus());
        } else {
            log.info("PagamentoAutorizado ignorado: recarga {} está em {}", r.getId(), r.getStatus());
        }
    }

    public void pagamentoRecusado(PagamentoRecusado msg) {
        Recarga r = carregar(msg.operacaoId()).orElse(null);
        if (r == null) {
            return;
        }
        if (r.getStatus() == StatusRecarga.AGUARDANDO_PAGAMENTO) {
            // F1: o segundo passo falhou definitivamente -> desfaz o primeiro passo.
            transicionar(r, StatusRecarga.CANCELADA, "Pagamento recusado: " + msg.motivo(),
                    "Pagamento recusado: " + msg.motivo());
            solicitarLiberacaoReserva(r, "Pagamento recusado");
        } else {
            log.info("PagamentoRecusado ignorado: recarga {} está em {}", r.getId(), r.getStatus());
        }
    }

    // ------------------------------------------------------------------ confirmações das compensações

    public void reservaLiberada(ReservaLiberada msg) {
        carregar(msg.operacaoId()).ifPresent(r -> registrar(r, EventoRecarga.COMPENSACAO_CONFIRMADA,
                "Estações confirmou a liberação do carregador e da potência"));
    }

    public void autorizacaoCancelada(AutorizacaoCancelada msg) {
        carregar(msg.operacaoId()).ifPresent(r -> registrar(r, EventoRecarga.COMPENSACAO_CONFIRMADA,
                "Pagamentos confirmou o cancelamento da autorização"));
    }

    // ------------------------------------------------------------------ fim da recarga

    public void pagamentoCapturado(PagamentoCapturado msg) {
        Recarga r = carregar(msg.operacaoId()).orElse(null);
        if (r == null) {
            return;
        }
        if (r.getStatus() == StatusRecarga.FINALIZADA) {
            // Gravação idempotente no S3 (mesma chave). Se o S3 falhar, a exceção desfaz a transação
            // e a mensagem é reentregue mais tarde.
            String chave = comprovantes.gerar(r, msg.valorCapturado());
            r.registrarComprovante(chave);
            transicionar(r, StatusRecarga.CONCLUIDA, null, "Cobrança de R$ " + msg.valorCapturado()
                    + " capturada; comprovante salvo em s3://.../" + chave);
        } else {
            log.info("PagamentoCapturado ignorado: recarga {} está em {}", r.getId(), r.getStatus());
        }
    }

    // ------------------------------------------------------------------ expiração e cancelamento

    /** Chamado pelo job de expiração com a recarga já bloqueada. */
    public void expirar(Recarga r) {
        StatusRecarga anterior = r.getStatus();
        int prazoSegundos = anterior == StatusRecarga.AGUARDANDO_PAGAMENTO ? prazoPagamentoSegundos : prazoReservaSegundos;
        transicionar(r, StatusRecarga.EXPIRADA, "Prazo de " + prazoSegundos + " s esgotado em " + anterior,
                "Operação expirada (estava em " + anterior + ")");
        // A reserva pode existir ou estar a caminho; LiberarReserva é seguro nos dois casos (lápide).
        solicitarLiberacaoReserva(r, "Operação expirada");
        if (anterior == StatusRecarga.AGUARDANDO_PAGAMENTO) {
            // O pagamento pode estar sendo processado: pede o cancelamento preventivamente.
            solicitarCancelamentoAutorizacao(r, "Operação expirada");
        }
    }

    /** Cancelamento pelo cliente de uma recarga confirmada que ainda não começou. */
    public void cancelarPeloCliente(Recarga r) {
        transicionar(r, StatusRecarga.CANCELADA, "Cancelada pelo cliente", "Cliente cancelou a recarga");
        solicitarLiberacaoReserva(r, "Cancelada pelo cliente");
        solicitarCancelamentoAutorizacao(r, "Cancelada pelo cliente");
    }

    // ------------------------------------------------------------------ utilitários

    private void solicitarLiberacaoReserva(Recarga r, String motivo) {
        outbox.registrar(filaEstacoes, "LiberarReserva", r.getId().toString(),
                new LiberarReserva(r.getId().toString(), motivo));
        registrar(r, EventoRecarga.COMPENSACAO, "Compensação enviada: LiberarReserva (" + motivo + ")");
    }

    private void solicitarCancelamentoAutorizacao(Recarga r, String motivo) {
        outbox.registrar(filaPagamentos, "CancelarAutorizacao", r.getId().toString(),
                new CancelarAutorizacao(r.getId().toString(), motivo));
        registrar(r, EventoRecarga.COMPENSACAO, "Compensação enviada: CancelarAutorizacao (" + motivo + ")");
    }

    public void transicionar(Recarga r, StatusRecarga novo, String motivo, String descricao) {
        StatusRecarga anterior = r.getStatus();
        r.mudarStatus(novo, motivo);
        registrar(r, EventoRecarga.TRANSICAO, anterior + " -> " + novo + ": " + descricao);
        log.info("Recarga {}: {} -> {}", r.getId(), anterior, novo);
    }

    public void registrar(Recarga r, String tipo, String descricao) {
        eventos.save(new EventoRecarga(r.getId(), tipo, r.getStatus(), descricao));
    }

    private Optional<Recarga> carregar(String operacaoId) {
        Optional<Recarga> r;
        try {
            r = recargas.buscarParaAtualizacao(UUID.fromString(operacaoId));
        } catch (IllegalArgumentException e) {
            r = Optional.empty();
        }
        if (r.isEmpty()) {
            log.warn("Resposta para operação desconhecida {}: ignorada", operacaoId);
        }
        return r;
    }
}
