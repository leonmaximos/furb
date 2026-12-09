package br.furb.sd.estacoes.dto;

/** Resposta (Estações -> Recargas): rejeição DEFINITIVA de negócio (não é falha técnica). */
public record ReservaRecusada(String operacaoId, String motivo) {
}
