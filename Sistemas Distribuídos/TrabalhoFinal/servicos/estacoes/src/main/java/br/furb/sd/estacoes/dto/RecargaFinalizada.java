package br.furb.sd.estacoes.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/** Evento (SNS, vários consumidores): a sessão de recarga terminou. Aqui: devolver os recursos. */
public record RecargaFinalizada(
        @NotBlank String operacaoId,
        @NotNull Long estacaoId,
        Long carregadorId,
        @NotNull @PositiveOrZero BigDecimal energiaEntregueKwh,
        @NotNull @PositiveOrZero BigDecimal valorTotal) {
}
