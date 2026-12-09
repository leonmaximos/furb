package br.furb.sd.recargas.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;

/**
 * Simulação do fornecimento de energia (não há carregador físico).
 *
 * Potência (kW) é a TAXA; energia (kWh) é a QUANTIDADE: energia = potência × tempo (h).
 * O tempo é acelerado por um fator (padrão 60: 1 s real = 1 min de recarga) para a demonstração.
 * A energia entregue nunca passa da energia solicitada (a recarga "para" ao atingir a meta).
 */
public final class SimuladorEnergia {

    private static final BigDecimal MS_POR_HORA = new BigDecimal(3_600_000);

    private SimuladorEnergia() {
    }

    public static BigDecimal energiaEntregueKwh(BigDecimal potenciaKw, BigDecimal energiaSolicitadaKwh,
                                                Duration decorridoReal, int fatorTempo) {
        if (decorridoReal.isNegative()) {
            return BigDecimal.ZERO.setScale(3);
        }
        BigDecimal horasSimuladas = new BigDecimal(decorridoReal.toMillis())
                .multiply(BigDecimal.valueOf(fatorTempo))
                .divide(MS_POR_HORA, 8, RoundingMode.HALF_EVEN);
        BigDecimal energia = potenciaKw.multiply(horasSimuladas);
        return energia.min(energiaSolicitadaKwh).setScale(3, RoundingMode.HALF_EVEN);
    }

    /** Valor em reais = energia (kWh) × tarifa (R$/kWh), arredondado a centavos. */
    public static BigDecimal valor(BigDecimal energiaKwh, BigDecimal precoKwh) {
        return energiaKwh.multiply(precoKwh).setScale(2, RoundingMode.HALF_EVEN);
    }
}
