package br.furb.sd.recargas.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import br.furb.sd.recargas.entity.EventoRecarga;
import br.furb.sd.recargas.entity.Recarga;

public record RecargaResponse(
        UUID id,
        String clienteId,
        Long estacaoId,
        String tipoConector,
        BigDecimal potenciaMaximaVeiculoKw,
        BigDecimal energiaSolicitadaKwh,
        String status,
        boolean finalizada,
        String motivo,
        String codigoCarregador,
        BigDecimal potenciaAlocadaKw,
        BigDecimal precoKwh,
        BigDecimal valorAutorizado,
        String autorizacaoId,
        Instant inicioEm,
        Instant fimEm,
        BigDecimal energiaAtualKwh,
        BigDecimal valorAtual,
        BigDecimal energiaEntregueKwh,
        BigDecimal valorTotal,
        boolean comprovanteDisponivel,
        Instant expiraEm,
        Instant criadoEm,
        Instant atualizadoEm,
        List<Evento> historico) {

    public record Evento(String tipo, String status, String descricao, Instant criadoEm) {
        public static Evento de(EventoRecarga e) {
            return new Evento(e.getTipo(), e.getStatus(), e.getDescricao(), e.getCriadoEm());
        }
    }

    public static RecargaResponse de(Recarga r, BigDecimal energiaAtual, BigDecimal valorAtual, List<Evento> historico) {
        return new RecargaResponse(r.getId(), r.getClienteId(), r.getEstacaoId(), r.getTipoConector(),
                r.getPotenciaMaximaVeiculoKw(), r.getEnergiaSolicitadaKwh(), r.getStatus().name(),
                r.getStatus().isTerminal(), r.getMotivo(), r.getCodigoCarregador(), r.getPotenciaAlocadaKw(),
                r.getPrecoKwh(), r.getValorAutorizado(), r.getAutorizacaoId(), r.getInicioEm(), r.getFimEm(),
                energiaAtual, valorAtual, r.getEnergiaEntregueKwh(), r.getValorTotal(),
                r.getComprovanteChave() != null, r.getExpiraEm(), r.getCriadoEm(), r.getAtualizadoEm(), historico);
    }
}
