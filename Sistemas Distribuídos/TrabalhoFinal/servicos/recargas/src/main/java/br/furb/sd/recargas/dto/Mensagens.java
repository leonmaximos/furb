package br.furb.sd.recargas.dto;

import java.math.BigDecimal;
import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

/**
 * Payloads das mensagens trocadas pelo serviço Recargas (versão 1).
 * Os contratos formais estão em contracts/mensagens/*.schema.json.
 */
public final class Mensagens {

    private Mensagens() {
    }

    // ---------- Comandos enviados (Recargas -> outros serviços) ----------

    public record ReservarCarregador(String operacaoId, Long estacaoId, String tipoConector,
                                     BigDecimal potenciaMaximaVeiculoKw, BigDecimal energiaSolicitadaKwh) {
    }

    public record LiberarReserva(String operacaoId, String motivo) {
    }

    public record AutorizarPagamento(String operacaoId, String clienteId, BigDecimal valor) {
    }

    public record CancelarAutorizacao(String operacaoId, String motivo) {
    }

    // ---------- Evento publicado no tópico SNS (vários consumidores) ----------

    public record RecargaFinalizada(String operacaoId, Long estacaoId, Long carregadorId,
                                    BigDecimal energiaEntregueKwh, BigDecimal valorTotal) {
    }

    // ---------- Respostas recebidas ----------

    public record CarregadorReservado(@NotBlank String operacaoId, @NotNull UUID reservaId, @NotNull Long estacaoId,
                                      @NotNull Long carregadorId, @NotBlank String codigoCarregador,
                                      @NotNull @Positive BigDecimal potenciaAlocadaKw,
                                      @NotNull @Positive BigDecimal precoKwh) {
    }

    public record ReservaRecusada(@NotBlank String operacaoId, @NotBlank String motivo) {
    }

    public record ReservaLiberada(@NotBlank String operacaoId, String motivo) {
    }

    public record PagamentoAutorizado(@NotBlank String operacaoId, @NotBlank String autorizacaoId,
                                      @NotNull BigDecimal valor) {
    }

    public record PagamentoRecusado(@NotBlank String operacaoId, @NotBlank String motivo) {
    }

    public record AutorizacaoCancelada(@NotBlank String operacaoId, String motivo) {
    }

    public record PagamentoCapturado(@NotBlank String operacaoId, @NotBlank String autorizacaoId,
                                     @NotNull BigDecimal valorCapturado) {
    }
}
