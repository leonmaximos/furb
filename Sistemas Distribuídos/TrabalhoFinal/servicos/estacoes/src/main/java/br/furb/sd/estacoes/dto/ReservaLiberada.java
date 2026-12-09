package br.furb.sd.estacoes.dto;

/** Resposta (Estações -> Recargas): confirmação da compensação. */
public record ReservaLiberada(String operacaoId, String motivo) {
}
