package br.furb.sd.estacoes.entity;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "estacao")
public class Estacao {

    @Id
    private Long id;

    private String nome;

    private String cidade;

    /** Potência máxima (kW) que a estação pode fornecer simultaneamente. */
    @Column(name = "capacidade_kw")
    private BigDecimal capacidadeKw;

    /** Soma das potências (kW) atualmente alocadas às reservas ativas. */
    @Column(name = "potencia_alocada_kw")
    private BigDecimal potenciaAlocadaKw;

    protected Estacao() {
    }

    public BigDecimal potenciaDisponivelKw() {
        return capacidadeKw.subtract(potenciaAlocadaKw);
    }

    public void alocar(BigDecimal kw) {
        if (kw.compareTo(potenciaDisponivelKw()) > 0) {
            throw new IllegalStateException("Alocação de " + kw + " kW excede a capacidade da estação " + id);
        }
        potenciaAlocadaKw = potenciaAlocadaKw.add(kw);
    }

    public void liberar(BigDecimal kw) {
        potenciaAlocadaKw = potenciaAlocadaKw.subtract(kw).max(BigDecimal.ZERO);
    }

    public Long getId() {
        return id;
    }

    public String getNome() {
        return nome;
    }

    public String getCidade() {
        return cidade;
    }

    public BigDecimal getCapacidadeKw() {
        return capacidadeKw;
    }

    public BigDecimal getPotenciaAlocadaKw() {
        return potenciaAlocadaKw;
    }
}
