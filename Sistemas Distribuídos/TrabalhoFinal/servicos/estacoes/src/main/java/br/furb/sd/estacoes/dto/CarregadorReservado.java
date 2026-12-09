package br.furb.sd.estacoes.dto;

import java.math.BigDecimal;
import java.util.UUID;

/** Resposta (Estações -> Recargas): reserva efetuada. */
public record CarregadorReservado(
        String operacaoId,
        UUID reservaId,
        Long estacaoId,
        Long carregadorId,
        String codigoCarregador,
        BigDecimal potenciaAlocadaKw,
        BigDecimal precoKwh) {
}
