package br.furb.sd.estacoes.entity;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "carregador")
public class Carregador {

    @Id
    private Long id;

    @Column(name = "estacao_id")
    private Long estacaoId;

    private String codigo;

    @Column(name = "tipo_conector")
    private String tipoConector;

    @Column(name = "potencia_maxima_kw")
    private BigDecimal potenciaMaximaKw;

    /** Tarifa da energia (R$/kWh) neste carregador. */
    @Column(name = "preco_kwh")
    private BigDecimal precoKwh;

    @Enumerated(EnumType.STRING)
    private StatusCarregador status;

    protected Carregador() {
    }

    public void ocupar() {
        if (status != StatusCarregador.DISPONIVEL) {
            throw new IllegalStateException("Carregador " + codigo + " não está disponível");
        }
        status = StatusCarregador.OCUPADO;
    }

    public void liberar() {
        if (status == StatusCarregador.OCUPADO) {
            status = StatusCarregador.DISPONIVEL;
        }
    }

    public Long getId() {
        return id;
    }

    public Long getEstacaoId() {
        return estacaoId;
    }

    public String getCodigo() {
        return codigo;
    }

    public String getTipoConector() {
        return tipoConector;
    }

    public BigDecimal getPotenciaMaximaKw() {
        return potenciaMaximaKw;
    }

    public BigDecimal getPrecoKwh() {
        return precoKwh;
    }

    public StatusCarregador getStatus() {
        return status;
    }
}
