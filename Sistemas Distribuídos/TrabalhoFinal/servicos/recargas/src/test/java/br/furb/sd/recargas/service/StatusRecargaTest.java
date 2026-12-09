package br.furb.sd.recargas.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Instant;

import org.junit.jupiter.api.Test;

import br.furb.sd.recargas.entity.Recarga;
import br.furb.sd.recargas.entity.StatusRecarga;

class StatusRecargaTest {

    @Test
    void estadoFinalNaoPodeSerReativado() {
        Recarga r = new Recarga("cli", 1L, "CCS2", new BigDecimal("50"), new BigDecimal("20"), Instant.now());
        r.mudarStatus(StatusRecarga.AGUARDANDO_PAGAMENTO, null);
        r.mudarStatus(StatusRecarga.EXPIRADA, "prazo");
        assertThatThrownBy(() -> r.mudarStatus(StatusRecarga.CONFIRMADA, null))
                .isInstanceOf(IllegalStateException.class);
        assertThat(r.getStatus()).isEqualTo(StatusRecarga.EXPIRADA);
    }

    @Test
    void prazoDeExpiracaoSoValeNosEstadosDeEspera() {
        Recarga r = new Recarga("cli", 1L, "CCS2", new BigDecimal("50"), new BigDecimal("20"), Instant.now());
        assertThat(r.getExpiraEm()).isNotNull();
        r.mudarStatus(StatusRecarga.AGUARDANDO_PAGAMENTO, null);
        assertThat(r.getExpiraEm()).isNotNull();
        r.mudarStatus(StatusRecarga.CONFIRMADA, null);
        assertThat(r.getExpiraEm()).isNull();
    }
}
