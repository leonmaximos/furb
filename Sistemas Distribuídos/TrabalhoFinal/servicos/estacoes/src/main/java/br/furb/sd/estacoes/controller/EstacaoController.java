package br.furb.sd.estacoes.controller;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import br.furb.sd.estacoes.dto.EstacaoResponse;
import br.furb.sd.estacoes.dto.EstacaoResponse.CarregadorResponse;
import br.furb.sd.estacoes.entity.Carregador;
import br.furb.sd.estacoes.entity.Reserva;
import br.furb.sd.estacoes.entity.StatusReserva;
import br.furb.sd.estacoes.repository.CarregadorRepository;
import br.furb.sd.estacoes.repository.EstacaoRepository;
import br.furb.sd.estacoes.repository.ReservaRepository;

/** Consultas somente leitura usadas pela interface e pelos scripts de teste. */
@RestController
@RequestMapping("/api")
@Transactional(readOnly = true)
public class EstacaoController {

    private final EstacaoRepository estacoes;
    private final CarregadorRepository carregadores;
    private final ReservaRepository reservas;
    private final JdbcTemplate jdbc;
    private final String instancia;

    public EstacaoController(EstacaoRepository estacoes, CarregadorRepository carregadores,
                             ReservaRepository reservas, JdbcTemplate jdbc,
                             @Value("${app.instancia}") String instancia) {
        this.estacoes = estacoes;
        this.carregadores = carregadores;
        this.reservas = reservas;
        this.jdbc = jdbc;
        this.instancia = instancia;
    }

    @GetMapping("/estacoes")
    public List<EstacaoResponse> listar() {
        Map<Long, Reserva> ativasPorCarregador = reservas.findByStatus(StatusReserva.ATIVA).stream()
                .collect(Collectors.toMap(Reserva::getCarregadorId, Function.identity()));
        Map<Long, List<Carregador>> porEstacao = carregadores.findAllByOrderByEstacaoIdAscIdAsc().stream()
                .collect(Collectors.groupingBy(Carregador::getEstacaoId, LinkedHashMap::new, Collectors.toList()));

        return estacoes.findAll().stream()
                .sorted((a, b) -> a.getId().compareTo(b.getId()))
                .map(e -> new EstacaoResponse(e.getId(), e.getNome(), e.getCidade(), e.getCapacidadeKw(),
                        e.getPotenciaAlocadaKw(), e.potenciaDisponivelKw(),
                        porEstacao.getOrDefault(e.getId(), List.of()).stream().map(c -> {
                            Reserva r = ativasPorCarregador.get(c.getId());
                            return new CarregadorResponse(c.getId(), c.getCodigo(), c.getTipoConector(),
                                    c.getPotenciaMaximaKw(), c.getPrecoKwh(), c.getStatus().name(),
                                    r == null ? null : r.getOperacaoId(),
                                    r == null ? null : r.getPotenciaAlocadaKw());
                        }).toList()))
                .toList();
    }

    /**
     * Dados para o painel de monitoramento, incluindo a verificação das INVARIANTES no banco:
     * potência alocada = soma das reservas ativas <= capacidade, e nenhum carregador com 2 reservas.
     */
    @GetMapping("/monitoramento")
    public Map<String, Object> monitoramento() {
        Map<String, Object> dados = new LinkedHashMap<>();
        dados.put("instanciaQueRespondeu", instancia);
        dados.put("outboxPendentes", jdbc.queryForObject(
                "SELECT count(*) FROM outbox WHERE status = 'PENDENTE'", Long.class));
        dados.put("outboxPublicadas", jdbc.queryForObject(
                "SELECT count(*) FROM outbox WHERE status = 'PUBLICADA'", Long.class));
        dados.put("reservasPorStatus", contarPor("SELECT status, count(*) AS n FROM reserva GROUP BY status"));
        dados.put("mensagensPorInstancia", contarPor(
                "SELECT instancia AS status, count(*) AS n FROM mensagem_processada GROUP BY instancia"));

        List<Map<String, Object>> invariantes = jdbc.queryForList("""
                SELECT e.id AS estacao_id, e.capacidade_kw, e.potencia_alocada_kw,
                       COALESCE(SUM(r.potencia_alocada_kw) FILTER (WHERE r.status = 'ATIVA'), 0) AS soma_reservas_ativas,
                       COUNT(r.id) FILTER (WHERE r.status = 'ATIVA') AS reservas_ativas,
                       (SELECT count(*) FROM carregador c WHERE c.estacao_id = e.id AND c.status = 'OCUPADO') AS carregadores_ocupados
                FROM estacao e LEFT JOIN reserva r ON r.estacao_id = e.id
                GROUP BY e.id ORDER BY e.id
                """);
        boolean ok = invariantes.stream().allMatch(i ->
                ((BigDecimal) i.get("potencia_alocada_kw")).compareTo((BigDecimal) i.get("soma_reservas_ativas")) == 0
                        && ((BigDecimal) i.get("potencia_alocada_kw")).compareTo((BigDecimal) i.get("capacidade_kw")) <= 0
                        && ((Number) i.get("reservas_ativas")).longValue() == ((Number) i.get("carregadores_ocupados")).longValue());
        Long carregadoresComDuasReservas = jdbc.queryForObject("""
                SELECT count(*) FROM (SELECT carregador_id FROM reserva WHERE status = 'ATIVA'
                GROUP BY carregador_id HAVING count(*) > 1) x
                """, Long.class);
        dados.put("invariantes", invariantes);
        dados.put("invariantesOk", ok && carregadoresComDuasReservas == 0);
        return dados;
    }

    private Map<String, Long> contarPor(String sql) {
        Map<String, Long> resultado = new LinkedHashMap<>();
        jdbc.query(sql, rs -> {
            resultado.put(rs.getString("status"), rs.getLong("n"));
        });
        return resultado;
    }
}
