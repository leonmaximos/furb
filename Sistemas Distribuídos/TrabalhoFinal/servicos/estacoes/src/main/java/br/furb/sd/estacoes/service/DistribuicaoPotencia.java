package br.furb.sd.estacoes.service;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Regra de distribuição de potência (simples e determinística):
 *
 * potência desejada = min(potência máxima do carregador, potência máxima aceita pelo veículo)
 * potência alocada  = min(potência desejada, potência ainda disponível na estação)
 *
 * Se a potência alocada ficar abaixo do mínimo útil (padrão 3,7 kW), a reserva é recusada.
 * Assim a estação nunca ultrapassa sua capacidade: quando está quase cheia, os novos
 * veículos recebem menos potência (recarga mais lenta) em vez de sobrecarregar a rede.
 */
public final class DistribuicaoPotencia {

    private DistribuicaoPotencia() {
    }

    public static Optional<BigDecimal> calcular(BigDecimal potenciaCarregadorKw, BigDecimal potenciaVeiculoKw,
                                                BigDecimal disponivelEstacaoKw, BigDecimal minimaKw) {
        BigDecimal desejada = potenciaCarregadorKw.min(potenciaVeiculoKw);
        BigDecimal alocada = desejada.min(disponivelEstacaoKw);
        if (alocada.compareTo(minimaKw) < 0) {
            return Optional.empty();
        }
        return Optional.of(alocada);
    }
}
