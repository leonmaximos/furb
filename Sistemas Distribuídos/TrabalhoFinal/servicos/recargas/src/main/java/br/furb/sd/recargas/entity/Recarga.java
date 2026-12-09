package br.furb.sd.recargas.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Estado persistido da Saga de recarga. */
@Entity
@Table(name = "recarga")
public class Recarga {

    @Id
    private UUID id;
    @Column(name = "cliente_id")
    private String clienteId;
    @Column(name = "estacao_id")
    private Long estacaoId;
    @Column(name = "tipo_conector")
    private String tipoConector;
    @Column(name = "potencia_maxima_veiculo_kw")
    private BigDecimal potenciaMaximaVeiculoKw;
    @Column(name = "energia_solicitada_kwh")
    private BigDecimal energiaSolicitadaKwh;
    @Enumerated(EnumType.STRING)
    private StatusRecarga status;
    private String motivo;
    @Column(name = "reserva_id")
    private UUID reservaId;
    @Column(name = "carregador_id")
    private Long carregadorId;
    @Column(name = "codigo_carregador")
    private String codigoCarregador;
    @Column(name = "potencia_alocada_kw")
    private BigDecimal potenciaAlocadaKw;
    @Column(name = "preco_kwh")
    private BigDecimal precoKwh;
    @Column(name = "valor_autorizado")
    private BigDecimal valorAutorizado;
    @Column(name = "autorizacao_id")
    private String autorizacaoId;
    @Column(name = "inicio_em")
    private Instant inicioEm;
    @Column(name = "fim_em")
    private Instant fimEm;
    @Column(name = "energia_entregue_kwh")
    private BigDecimal energiaEntregueKwh;
    @Column(name = "valor_total")
    private BigDecimal valorTotal;
    @Column(name = "comprovante_chave")
    private String comprovanteChave;
    @Column(name = "expira_em")
    private Instant expiraEm;
    @Column(name = "criado_em")
    private Instant criadoEm;
    @Column(name = "atualizado_em")
    private Instant atualizadoEm;

    protected Recarga() {
    }

    public Recarga(String clienteId, Long estacaoId, String tipoConector, BigDecimal potenciaMaximaVeiculoKw,
                   BigDecimal energiaSolicitadaKwh, Instant expiraEm) {
        this.id = UUID.randomUUID();
        this.clienteId = clienteId;
        this.estacaoId = estacaoId;
        this.tipoConector = tipoConector;
        this.potenciaMaximaVeiculoKw = potenciaMaximaVeiculoKw;
        this.energiaSolicitadaKwh = energiaSolicitadaKwh;
        this.status = StatusRecarga.AGUARDANDO_RESERVA;
        this.expiraEm = expiraEm;
        this.criadoEm = Instant.now();
        this.atualizadoEm = criadoEm;
    }

    /** Muda o status. Proíbe sair de um estado final (respostas tardias não reativam a operação). */
    public void mudarStatus(StatusRecarga novo, String motivo) {
        if (status.isTerminal()) {
            throw new IllegalStateException("Recarga " + id + " já está em estado final " + status);
        }
        this.status = novo;
        if (motivo != null) {
            this.motivo = motivo;
        }
        if (novo != StatusRecarga.AGUARDANDO_RESERVA && novo != StatusRecarga.AGUARDANDO_PAGAMENTO) {
            this.expiraEm = null; // prazo de confirmação só vale nos estados de espera
        }
        this.atualizadoEm = Instant.now();
    }

    public void registrarReserva(UUID reservaId, Long carregadorId, String codigo, BigDecimal potenciaKw,
                                 BigDecimal precoKwh, BigDecimal valorAutorizado) {
        this.reservaId = reservaId;
        this.carregadorId = carregadorId;
        this.codigoCarregador = codigo;
        this.potenciaAlocadaKw = potenciaKw;
        this.precoKwh = precoKwh;
        this.valorAutorizado = valorAutorizado;
    }

    /** Define o prazo (timeout) da etapa atual da Saga. */
    public void definirPrazo(Instant expiraEm) {
        this.expiraEm = expiraEm;
    }

    public void registrarAutorizacao(String autorizacaoId) {
        this.autorizacaoId = autorizacaoId;
    }

    public void iniciarSessao(Instant agora) {
        this.inicioEm = agora;
    }

    public void encerrarSessao(Instant agora, BigDecimal energiaKwh, BigDecimal valor) {
        this.fimEm = agora;
        this.energiaEntregueKwh = energiaKwh;
        this.valorTotal = valor;
    }

    public void registrarComprovante(String chave) {
        this.comprovanteChave = chave;
    }

    public UUID getId() { return id; }
    public String getClienteId() { return clienteId; }
    public Long getEstacaoId() { return estacaoId; }
    public String getTipoConector() { return tipoConector; }
    public BigDecimal getPotenciaMaximaVeiculoKw() { return potenciaMaximaVeiculoKw; }
    public BigDecimal getEnergiaSolicitadaKwh() { return energiaSolicitadaKwh; }
    public StatusRecarga getStatus() { return status; }
    public String getMotivo() { return motivo; }
    public UUID getReservaId() { return reservaId; }
    public Long getCarregadorId() { return carregadorId; }
    public String getCodigoCarregador() { return codigoCarregador; }
    public BigDecimal getPotenciaAlocadaKw() { return potenciaAlocadaKw; }
    public BigDecimal getPrecoKwh() { return precoKwh; }
    public BigDecimal getValorAutorizado() { return valorAutorizado; }
    public String getAutorizacaoId() { return autorizacaoId; }
    public Instant getInicioEm() { return inicioEm; }
    public Instant getFimEm() { return fimEm; }
    public BigDecimal getEnergiaEntregueKwh() { return energiaEntregueKwh; }
    public BigDecimal getValorTotal() { return valorTotal; }
    public String getComprovanteChave() { return comprovanteChave; }
    public Instant getExpiraEm() { return expiraEm; }
    public Instant getCriadoEm() { return criadoEm; }
    public Instant getAtualizadoEm() { return atualizadoEm; }
}
