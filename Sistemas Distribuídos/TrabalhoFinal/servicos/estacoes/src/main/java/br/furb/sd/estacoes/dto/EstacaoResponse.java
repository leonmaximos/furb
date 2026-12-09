package br.furb.sd.estacoes.dto;

import java.math.BigDecimal;
import java.util.List;

public record EstacaoResponse(
        Long id,
        String nome,
        String cidade,
        BigDecimal capacidadeKw,
        BigDecimal potenciaAlocadaKw,
        BigDecimal potenciaDisponivelKw,
        List<CarregadorResponse> carregadores) {

    public record CarregadorResponse(
            Long id,
            String codigo,
            String tipoConector,
            BigDecimal potenciaMaximaKw,
            BigDecimal precoKwh,
            String status,
            String operacaoId,
            BigDecimal potenciaAlocadaKw) {
    }
}
