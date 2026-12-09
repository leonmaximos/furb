package br.furb.sd.recargas.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;

import org.junit.jupiter.api.Test;

class SimuladorEnergiaTest {

    @Test
    void energiaEhPotenciaVezesTempo() {
        // 60 kW durante 30 min simulados (30 s reais × fator 60) = 30 kWh
        BigDecimal energia = SimuladorEnergia.energiaEntregueKwh(bd("60"), bd("100"), Duration.ofSeconds(30), 60);
        assertThat(energia).isEqualByComparingTo("30.000");
    }

    @Test
    void energiaNuncaPassaDoSolicitado() {
        BigDecimal energia = SimuladorEnergia.energiaEntregueKwh(bd("60"), bd("20"), Duration.ofMinutes(10), 60);
        assertThat(energia).isEqualByComparingTo("20.000");
    }

    @Test
    void potenciaMenorDemoraMaisParaEntregarAMesmaEnergia() {
        BigDecimal rapida = SimuladorEnergia.energiaEntregueKwh(bd("60"), bd("100"), Duration.ofSeconds(10), 60);
        BigDecimal lenta = SimuladorEnergia.energiaEntregueKwh(bd("30"), bd("100"), Duration.ofSeconds(10), 60);
        assertThat(rapida).isEqualByComparingTo("10.000");
        assertThat(lenta).isEqualByComparingTo("5.000");
    }

    @Test
    void valorEhEnergiaVezesTarifaArredondadoEmCentavos() {
        assertThat(SimuladorEnergia.valor(bd("12.345"), bd("2.20"))).isEqualByComparingTo("27.16");
        assertThat(SimuladorEnergia.valor(bd("0"), bd("2.20"))).isEqualByComparingTo("0.00");
    }

    private static BigDecimal bd(String v) {
        return new BigDecimal(v);
    }
}
