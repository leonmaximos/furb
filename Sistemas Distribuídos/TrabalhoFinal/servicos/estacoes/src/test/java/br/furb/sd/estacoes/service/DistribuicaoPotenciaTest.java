package br.furb.sd.estacoes.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

class DistribuicaoPotenciaTest {

    private static final BigDecimal MINIMA = new BigDecimal("3.7");

    @Test
    void alocaPotenciaDoCarregadorQuandoHaCapacidade() {
        assertThat(DistribuicaoPotencia.calcular(bd("60"), bd("100"), bd("150"), MINIMA)).contains(bd("60"));
    }

    @Test
    void limitaPelaPotenciaAceitaPeloVeiculo() {
        assertThat(DistribuicaoPotencia.calcular(bd("60"), bd("40"), bd("150"), MINIMA)).contains(bd("40"));
    }

    @Test
    void reduzPotenciaQuandoEstacaoEstaQuaseCheia() {
        // Estação de 150 kW com 120 kW em uso: o terceiro carregador DC recebe só 30 kW.
        assertThat(DistribuicaoPotencia.calcular(bd("60"), bd("100"), bd("30"), MINIMA)).contains(bd("30"));
    }

    @Test
    void recusaQuandoSobraMenosQueOMinimo() {
        assertThat(DistribuicaoPotencia.calcular(bd("22"), bd("22"), bd("2.5"), MINIMA)).isEmpty();
        assertThat(DistribuicaoPotencia.calcular(bd("22"), bd("22"), bd("0"), MINIMA)).isEmpty();
    }

    @Test
    void aceitaExatamenteOMinimo() {
        assertThat(DistribuicaoPotencia.calcular(bd("22"), bd("22"), bd("3.7"), MINIMA)).contains(bd("3.7"));
    }

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }
}
