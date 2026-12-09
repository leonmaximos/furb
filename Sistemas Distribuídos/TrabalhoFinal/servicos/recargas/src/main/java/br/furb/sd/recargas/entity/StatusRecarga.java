package br.furb.sd.recargas.entity;

/**
 * Estados da operação de recarga (Saga orquestrada pelo serviço Recargas).
 *
 * AGUARDANDO_RESERVA -> AGUARDANDO_PAGAMENTO -> CONFIRMADA -> EM_ANDAMENTO -> FINALIZADA -> CONCLUIDA
 * Saídas de falha: RECUSADA (sem recurso), CANCELADA (pagamento recusado ou cliente desistiu),
 * EXPIRADA (prazo de confirmação esgotado). Estados finais nunca são reativados.
 */
public enum StatusRecarga {
    AGUARDANDO_RESERVA(false),
    AGUARDANDO_PAGAMENTO(false),
    CONFIRMADA(false),
    EM_ANDAMENTO(false),
    /** Sessão encerrada; aguardando a cobrança final no serviço de Pagamentos. */
    FINALIZADA(false),
    CONCLUIDA(true),
    RECUSADA(true),
    CANCELADA(true),
    EXPIRADA(true);

    private final boolean terminal;

    StatusRecarga(boolean terminal) {
        this.terminal = terminal;
    }

    public boolean isTerminal() {
        return terminal;
    }
}
