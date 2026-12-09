package br.furb.sd.estacoes.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "reserva")
public class Reserva {

    @Id
    private UUID id;

    @Column(name = "operacao_id")
    private String operacaoId;

    @Column(name = "estacao_id")
    private Long estacaoId;

    @Column(name = "carregador_id")
    private Long carregadorId;

    @Column(name = "potencia_alocada_kw")
    private BigDecimal potenciaAlocadaKw;

    @Enumerated(EnumType.STRING)
    private StatusReserva status;

    private String motivo;

    @Column(name = "energia_entregue_kwh")
    private BigDecimal energiaEntregueKwh;

    @Column(name = "criado_em")
    private Instant criadoEm;

    @Column(name = "encerrado_em")
    private Instant encerradoEm;

    protected Reserva() {
    }

    private Reserva(String operacaoId, Long estacaoId, Long carregadorId, BigDecimal potencia,
                    StatusReserva status, String motivo) {
        this.id = UUID.randomUUID();
        this.operacaoId = operacaoId;
        this.estacaoId = estacaoId;
        this.carregadorId = carregadorId;
        this.potenciaAlocadaKw = potencia;
        this.status = status;
        this.motivo = motivo;
        this.criadoEm = Instant.now();
        if (status != StatusReserva.ATIVA) {
            this.encerradoEm = criadoEm;
        }
    }

    public static Reserva ativa(String operacaoId, Long estacaoId, Long carregadorId, BigDecimal potencia) {
        return new Reserva(operacaoId, estacaoId, carregadorId, potencia, StatusReserva.ATIVA, null);
    }

    public static Reserva recusada(String operacaoId, Long estacaoId, String motivo) {
        return new Reserva(operacaoId, estacaoId, null, BigDecimal.ZERO, StatusReserva.RECUSADA, motivo);
    }

    /**
     * Registro "lápide": a liberação chegou ANTES do pedido de reserva (mensagens fora de ordem).
     * Como operacao_id é único, um ReservarCarregador atrasado para esta operação será ignorado.
     */
    public static Reserva liberadaSemAlocacao(String operacaoId, String motivo) {
        return new Reserva(operacaoId, null, null, BigDecimal.ZERO, StatusReserva.LIBERADA, motivo);
    }

    public boolean isAtiva() {
        return status == StatusReserva.ATIVA;
    }

    public void encerrar(StatusReserva novoStatus, String motivo, BigDecimal energiaEntregueKwh) {
        this.status = novoStatus;
        this.motivo = motivo;
        this.energiaEntregueKwh = energiaEntregueKwh;
        this.encerradoEm = Instant.now();
    }

    public UUID getId() {
        return id;
    }

    public String getOperacaoId() {
        return operacaoId;
    }

    public Long getEstacaoId() {
        return estacaoId;
    }

    public Long getCarregadorId() {
        return carregadorId;
    }

    public BigDecimal getPotenciaAlocadaKw() {
        return potenciaAlocadaKw;
    }

    public StatusReserva getStatus() {
        return status;
    }

    public String getMotivo() {
        return motivo;
    }
}
