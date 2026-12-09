package br.furb.sd.estacoes.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/** Comando (Recargas -> Estações): reservar um carregador compatível e alocar potência. */
public record ReservarCarregador(
        @NotBlank String operacaoId,
        @NotNull Long estacaoId,
        @NotBlank String tipoConector,
        @NotNull @Positive BigDecimal potenciaMaximaVeiculoKw,
        @NotNull @Positive BigDecimal energiaSolicitadaKwh) {
}
