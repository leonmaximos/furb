package br.furb.sd.recargas.dto;

import java.math.BigDecimal;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** Corpo do POST /api/recargas. */
public record SolicitarRecargaRequest(
        @NotBlank String clienteId,
        @NotNull Long estacaoId,
        @NotBlank @Pattern(regexp = "CCS2|TIPO2|CHADEMO", message = "deve ser CCS2, TIPO2 ou CHADEMO") String tipoConector,
        @NotNull @DecimalMin("3.7") @DecimalMax("350") BigDecimal potenciaMaximaVeiculoKw,
        @NotNull @DecimalMin("1") @DecimalMax("150") BigDecimal energiaSolicitadaKwh) {
}
