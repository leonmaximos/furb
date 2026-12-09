package br.furb.sd.recargas.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import br.furb.sd.recargas.dto.Mensagens.RecargaFinalizada;
import br.furb.sd.recargas.dto.Mensagens.ReservarCarregador;
import br.furb.sd.recargas.dto.RecargaResponse;
import br.furb.sd.recargas.dto.SolicitarRecargaRequest;
import br.furb.sd.recargas.entity.EventoRecarga;
import br.furb.sd.recargas.entity.Recarga;
import br.furb.sd.recargas.entity.StatusRecarga;
import br.furb.sd.recargas.mensageria.OutboxService;
import br.furb.sd.recargas.repository.EventoRecargaRepository;
import br.furb.sd.recargas.repository.RecargaRepository;

/** Casos de uso expostos pela API REST. */
@Service
public class RecargaService {

    private final RecargaRepository recargas;
    private final EventoRecargaRepository eventos;
    private final OutboxService outbox;
    private final SagaRecarga saga;
    private final String filaEstacoes;
    private final String topicoEventos;
    private final int prazoReservaSegundos;
    private final int fatorTempo;

    public RecargaService(RecargaRepository recargas, EventoRecargaRepository eventos, OutboxService outbox,
                          SagaRecarga saga,
                          @Value("${app.fila-estacoes-url}") String filaEstacoes,
                          @Value("${app.topico-eventos-arn}") String topicoEventos,
                          @Value("${app.prazo-reserva-segundos}") int prazoReservaSegundos,
                          @Value("${app.fator-tempo-simulacao}") int fatorTempo) {
        this.recargas = recargas;
        this.eventos = eventos;
        this.outbox = outbox;
        this.saga = saga;
        this.filaEstacoes = filaEstacoes;
        this.topicoEventos = topicoEventos;
        this.prazoReservaSegundos = prazoReservaSegundos;
        this.fatorTempo = fatorTempo;
    }

    /**
     * Registra a solicitação de forma DURÁVEL (linha da recarga + comando na outbox, na mesma
     * transação) e só então o controller responde 202. O processamento continua assíncrono.
     */
    @Transactional
    public Recarga solicitar(SolicitarRecargaRequest req) {
        Recarga r = new Recarga(req.clienteId(), req.estacaoId(), req.tipoConector(),
                req.potenciaMaximaVeiculoKw(), req.energiaSolicitadaKwh(), Instant.now().plusSeconds(prazoReservaSegundos));
        recargas.save(r);
        saga.registrar(r, EventoRecarga.TRANSICAO, "Solicitação recebida (202 Accepted); pedindo reserva de carregador");
        outbox.registrar(filaEstacoes, "ReservarCarregador", r.getId().toString(), new ReservarCarregador(
                r.getId().toString(), r.getEstacaoId(), r.getTipoConector(), r.getPotenciaMaximaVeiculoKw(),
                r.getEnergiaSolicitadaKwh()));
        return r;
    }

    @Transactional
    public Recarga iniciar(UUID id) {
        Recarga r = bloquear(id);
        exigirStatus(r, StatusRecarga.CONFIRMADA);
        r.iniciarSessao(Instant.now());
        saga.transicionar(r, StatusRecarga.EM_ANDAMENTO, null, "Sessão iniciada: fornecendo "
                + r.getPotenciaAlocadaKw() + " kW pelo carregador " + r.getCodigoCarregador());
        return r;
    }

    /** Encerra a sessão, calcula energia e valor e publica o evento RecargaFinalizada (fan-out SNS). */
    @Transactional
    public Recarga finalizar(UUID id) {
        Recarga r = bloquear(id);
        exigirStatus(r, StatusRecarga.EM_ANDAMENTO);
        Instant agora = Instant.now();
        BigDecimal energia = energiaAtual(r, agora);
        BigDecimal valor = SimuladorEnergia.valor(energia, r.getPrecoKwh());
        r.encerrarSessao(agora, energia, valor);
        saga.transicionar(r, StatusRecarga.FINALIZADA, null, "Sessão encerrada: " + energia + " kWh, R$ " + valor
                + ". Evento RecargaFinalizada publicado para Estações e Pagamentos");
        outbox.registrar(topicoEventos, "RecargaFinalizada", r.getId().toString(), new RecargaFinalizada(
                r.getId().toString(), r.getEstacaoId(), r.getCarregadorId(), energia, valor));
        return r;
    }

    @Transactional
    public Recarga cancelar(UUID id) {
        Recarga r = bloquear(id);
        exigirStatus(r, StatusRecarga.CONFIRMADA);
        saga.cancelarPeloCliente(r);
        return r;
    }

    @Transactional(readOnly = true)
    public RecargaResponse consultar(UUID id) {
        Recarga r = recargas.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Recarga não encontrada: " + id));
        List<RecargaResponse.Evento> historico = eventos.findByRecargaIdOrderByIdAsc(id).stream()
                .map(RecargaResponse.Evento::de).toList();
        return resposta(r, historico);
    }

    @Transactional(readOnly = true)
    public List<RecargaResponse> listarRecentes(int limite) {
        return recargas.findAllByOrderByCriadoEmDesc(PageRequest.of(0, limite)).stream()
                .map(r -> resposta(r, List.of())).toList();
    }

    @Transactional(readOnly = true)
    public Recarga buscar(UUID id) {
        return recargas.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Recarga não encontrada: " + id));
    }

    private RecargaResponse resposta(Recarga r, List<RecargaResponse.Evento> historico) {
        BigDecimal energia = r.getStatus() == StatusRecarga.EM_ANDAMENTO ? energiaAtual(r, Instant.now()) : r.getEnergiaEntregueKwh();
        BigDecimal valor = energia == null || r.getPrecoKwh() == null ? null : SimuladorEnergia.valor(energia, r.getPrecoKwh());
        return RecargaResponse.de(r, energia, valor, historico);
    }

    private BigDecimal energiaAtual(Recarga r, Instant agora) {
        return SimuladorEnergia.energiaEntregueKwh(r.getPotenciaAlocadaKw(), r.getEnergiaSolicitadaKwh(),
                Duration.between(r.getInicioEm(), agora), fatorTempo);
    }

    private Recarga bloquear(UUID id) {
        return recargas.buscarParaAtualizacao(id)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Recarga não encontrada: " + id));
    }

    private static void exigirStatus(Recarga r, StatusRecarga esperado) {
        if (r.getStatus() != esperado) {
            throw new TransicaoInvalidaException("Operação exige status " + esperado + ", mas a recarga está em " + r.getStatus());
        }
    }
}
