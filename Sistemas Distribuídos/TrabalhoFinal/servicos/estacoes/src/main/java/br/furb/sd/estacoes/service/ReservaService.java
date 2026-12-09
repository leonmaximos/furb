package br.furb.sd.estacoes.service;

import java.math.BigDecimal;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import br.furb.sd.estacoes.dto.CarregadorReservado;
import br.furb.sd.estacoes.dto.LiberarReserva;
import br.furb.sd.estacoes.dto.RecargaFinalizada;
import br.furb.sd.estacoes.dto.ReservaLiberada;
import br.furb.sd.estacoes.dto.ReservaRecusada;
import br.furb.sd.estacoes.dto.ReservarCarregador;
import br.furb.sd.estacoes.entity.Carregador;
import br.furb.sd.estacoes.entity.Estacao;
import br.furb.sd.estacoes.entity.Reserva;
import br.furb.sd.estacoes.entity.StatusCarregador;
import br.furb.sd.estacoes.entity.StatusReserva;
import br.furb.sd.estacoes.mensageria.OutboxService;
import br.furb.sd.estacoes.repository.CarregadorRepository;
import br.furb.sd.estacoes.repository.EstacaoRepository;
import br.furb.sd.estacoes.repository.ReservaRepository;

/**
 * Regras de reserva de carregadores e alocação de potência.
 * Todos os métodos rodam dentro da transação aberta pelo {@link ProcessadorMensagens}.
 */
@Service
@Transactional(propagation = Propagation.MANDATORY)
public class ReservaService {

    private static final Logger log = LoggerFactory.getLogger(ReservaService.class);

    private final EstacaoRepository estacoes;
    private final CarregadorRepository carregadores;
    private final ReservaRepository reservas;
    private final OutboxService outbox;
    private final String filaRecargas;
    private final BigDecimal potenciaMinimaKw;
    private final long atrasoReservaMs;

    public ReservaService(EstacaoRepository estacoes, CarregadorRepository carregadores, ReservaRepository reservas,
                          OutboxService outbox,
                          @Value("${app.fila-recargas-url}") String filaRecargas,
                          @Value("${app.potencia-minima-kw}") BigDecimal potenciaMinimaKw,
                          @Value("${app.atraso-reserva-ms}") long atrasoReservaMs) {
        this.estacoes = estacoes;
        this.carregadores = carregadores;
        this.reservas = reservas;
        this.outbox = outbox;
        this.filaRecargas = filaRecargas;
        this.potenciaMinimaKw = potenciaMinimaKw;
        this.atrasoReservaMs = atrasoReservaMs;
    }

    public void reservar(String correlationId, ReservarCarregador cmd) {
        if (reservas.existsByOperacaoId(cmd.operacaoId())) {
            // Já existe reserva (ou lápide de liberação) para a operação: nada a fazer.
            log.info("Operação {} já possui registro de reserva; comando ignorado", cmd.operacaoId());
            return;
        }

        // Lock pessimista na estação: as decisões abaixo são tomadas sem concorrência.
        Optional<Estacao> estacaoOpt = estacoes.buscarParaAtualizacao(cmd.estacaoId());
        if (estacaoOpt.isEmpty()) {
            recusar(correlationId, cmd, "Estação " + cmd.estacaoId() + " não existe");
            return;
        }
        Estacao estacao = estacaoOpt.get();

        Optional<Carregador> carregadorOpt = carregadores
                .findFirstByEstacaoIdAndTipoConectorAndStatusOrderByPotenciaMaximaKwDescIdAsc(
                        estacao.getId(), cmd.tipoConector(), StatusCarregador.DISPONIVEL);
        if (carregadorOpt.isEmpty()) {
            recusar(correlationId, cmd, "Nenhum carregador " + cmd.tipoConector() + " disponível na estação");
            return;
        }
        Carregador carregador = carregadorOpt.get();

        Optional<BigDecimal> potencia = DistribuicaoPotencia.calcular(carregador.getPotenciaMaximaKw(),
                cmd.potenciaMaximaVeiculoKw(), estacao.potenciaDisponivelKw(), potenciaMinimaKw);
        if (potencia.isEmpty()) {
            recusar(correlationId, cmd, "Capacidade energética insuficiente: " + estacao.potenciaDisponivelKw()
                    + " kW disponíveis de " + estacao.getCapacidadeKw() + " kW");
            return;
        }

        estacao.alocar(potencia.get());
        carregador.ocupar();
        Reserva reserva = reservas.save(Reserva.ativa(cmd.operacaoId(), estacao.getId(), carregador.getId(), potencia.get()));
        outbox.registrar(filaRecargas, "CarregadorReservado", correlationId, new CarregadorReservado(
                cmd.operacaoId(), reserva.getId(), estacao.getId(), carregador.getId(), carregador.getCodigo(),
                potencia.get(), carregador.getPrecoKwh()));
        log.info("Carregador {} reservado com {} kW (estação {}: {} / {} kW alocados)", carregador.getCodigo(),
                potencia.get(), estacao.getId(), estacao.getPotenciaAlocadaKw(), estacao.getCapacidadeKw());

        simularValidacaoDemorada();
    }

    /** Compensação: devolve carregador e potência. Idempotente e tolerante a mensagens fora de ordem. */
    public void liberar(String correlationId, LiberarReserva cmd) {
        encerrar(cmd.operacaoId(), StatusReserva.LIBERADA, cmd.motivo(), null);
        outbox.registrar(filaRecargas, "ReservaLiberada", correlationId,
                new ReservaLiberada(cmd.operacaoId(), cmd.motivo()));
    }

    /** Fim normal da recarga (evento RecargaFinalizada): devolve os recursos e registra a energia. */
    public void concluir(RecargaFinalizada evento) {
        encerrar(evento.operacaoId(), StatusReserva.CONCLUIDA, "Recarga finalizada", evento.energiaEntregueKwh());
    }

    private void encerrar(String operacaoId, StatusReserva novoStatus, String motivo, BigDecimal energia) {
        Optional<Reserva> reservaOpt = reservas.buscarParaAtualizacao(operacaoId);
        if (reservaOpt.isEmpty()) {
            // A liberação chegou antes da reserva: grava a lápide para bloquear a reserva atrasada.
            reservas.save(Reserva.liberadaSemAlocacao(operacaoId, motivo));
            log.info("Operação {} sem reserva: lápide registrada", operacaoId);
            return;
        }
        Reserva reserva = reservaOpt.get();
        if (!reserva.isAtiva()) {
            log.info("Reserva da operação {} já está {}; nada a liberar", operacaoId, reserva.getStatus());
            return;
        }
        Estacao estacao = estacoes.buscarParaAtualizacao(reserva.getEstacaoId()).orElseThrow();
        Carregador carregador = carregadores.findById(reserva.getCarregadorId()).orElseThrow();
        estacao.liberar(reserva.getPotenciaAlocadaKw());
        carregador.liberar();
        reserva.encerrar(novoStatus, motivo, energia);
        log.info("Reserva da operação {} {}: carregador {} livre, {} kW devolvidos", operacaoId, novoStatus,
                carregador.getCodigo(), reserva.getPotenciaAlocadaKw());
    }

    private void recusar(String correlationId, ReservarCarregador cmd, String motivo) {
        reservas.save(Reserva.recusada(cmd.operacaoId(), cmd.estacaoId(), motivo));
        outbox.registrar(filaRecargas, "ReservaRecusada", correlationId, new ReservaRecusada(cmd.operacaoId(), motivo));
        log.info("Reserva recusada para operação {}: {}", cmd.operacaoId(), motivo);
    }

    /**
     * Atraso artificial DENTRO da transação (desligado por padrão). Usado apenas no cenário F2
     * para garantir que o "docker kill" aconteça no meio do processamento, antes do commit.
     */
    private void simularValidacaoDemorada() {
        if (atrasoReservaMs <= 0) {
            return;
        }
        log.info("Validando compatibilidade elétrica do carregador ({} ms) antes de confirmar a transação", atrasoReservaMs);
        try {
            Thread.sleep(atrasoReservaMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Processamento interrompido", e);
        }
    }
}
