package br.furb.sd.estacoes.dto;

import jakarta.validation.constraints.NotBlank;

/** Comando de COMPENSAÇÃO (Recargas -> Estações): desfazer a reserva e devolver a potência. */
public record LiberarReserva(
        @NotBlank String operacaoId,
        @NotBlank String motivo) {
}
